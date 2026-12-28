package com.manikant.valo.ai.llm.litertlm.process

import android.app.Application
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import android.util.Log
import com.manikant.valo.ai.llm.litertlm.BackendAttempt
import com.manikant.valo.ai.llm.litertlm.LiteRtLlmEngine
import com.manikant.valo.ai.llm.litertlm.NoBackendLoadedException
import com.manikant.valo.ai.llm.litertlm.SharedPreferencesBackendStore
import com.manikant.valo.ai.llm.litertlm.SharedPreferencesVerifiedModelStore
import com.manikant.valo.ai.llm.litertlm.process.LlmMessages.fields
import com.manikant.valo.ai.llm.litertlm.process.LlmMessages.toMessage
import com.manikant.valo.ai.llm.remote.EngineLoader
import com.manikant.valo.ai.llm.remote.LlmLoadException
import com.manikant.valo.ai.llm.remote.LlmReply
import com.manikant.valo.ai.llm.remote.LlmServer
import com.manikant.valo.ai.llm.remote.LoadedEngine
import com.manikant.valo.ai.llm.remote.RemoteError
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Runs the LiteRT-LM model in its own process (`android:process=":llm"` in this module's
 * manifest), so a native crash or an out-of-memory kill takes down only the model; the app sees
 * the binder die and falls back to lite mode (APP_SPEC "LLM in a separate process").
 *
 * Bound only, never started: it lives while the app is bound to it, and when the app unbinds
 * (the model was unloaded, or the app saw it die) it is destroyed and the model freed. Requests
 * come in as Messenger messages ([LlmMessages]) on a handler thread and run in an [LlmServer];
 * replies go to each request's `replyTo`.
 *
 * This process doesn't start the app's Koin graph (`ValoApplication` returns early outside the
 * main process), so nothing here may use it.
 */
class LlmProcessService : Service() {

    private lateinit var thread: HandlerThread
    private lateinit var server: LlmServer
    private lateinit var messenger: Messenger

    @Volatile
    private var client: Messenger? = null

    override fun onCreate() {
        super.onCreate()
        thread = HandlerThread(THREAD).apply { start() }
        server = LlmServer(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            loader = LiteRtEngineLoader(applicationContext),
            io = Dispatchers.IO,
            reply = ::send,
        )
        messenger = Messenger(Handler(thread.looper, ::receive))
    }

    override fun onBind(intent: Intent): IBinder = messenger.binder

    override fun onDestroy() {
        // Unbound: free the model before the process may be reused or killed.
        server.shutdown()
        thread.quitSafely()
        super.onDestroy()
    }

    private fun receive(message: Message): Boolean {
        message.replyTo?.let { client = it }
        val request = runCatching { LlmMessages.decodeRequest(message.what, message.fields()) }
            .onFailure { Log.w(TAG, "Dropped a malformed request: ${it.javaClass.simpleName}") }
            .getOrNull()
        request?.let(server::handle)
        return true
    }

    private fun send(reply: LlmReply) {
        try {
            client?.send(LlmMessages.encode(reply).toMessage())
        } catch (_: RemoteException) {
            // The app is gone; the system unbinds and destroys this service.
        }
    }

    private companion object {
        const val TAG = "LlmProcessService"
        const val THREAD = "ValoLlmService"
    }
}

/** Builds and loads [LiteRtLlmEngine] in the `:llm` process from a load request's params. */
internal class LiteRtEngineLoader(private val context: Context) : EngineLoader {
    override suspend fun load(params: Map<String, String>): LoadedEngine {
        val config = liteRtLlmConfig(params)
        val backends = SharedPreferencesBackendStore(context)
        // A process killed for memory in the middle of a backend's init didn't crash it (#287).
        forgiveKilledInit(backends, config.modelVersion, lastExit(context, Application.getProcessName()))
        val engine = LiteRtLlmEngine(
            config,
            backends,
            Dispatchers.IO,
            SharedPreferencesVerifiedModelStore(context),
        )
        try {
            engine.load()
        } catch (e: NoBackendLoadedException) {
            throw loadFailure(e)
        }
        val choice = checkNotNull(engine.backendChoice) { "Loaded without a backend choice" }
        return LoadedEngine(engine, choice.backend.name.uppercase())
    }
}

/** Why no backend loaded, as the protocol says it: missing when every backend found no file. */
internal fun loadFailure(error: NoBackendLoadedException): LlmLoadException {
    val attempts = error.attempts
    return if (attempts.isNotEmpty() && attempts.all { it.outcome == BackendAttempt.Outcome.ModelMissing }) {
        LlmLoadException(RemoteError.MODEL_MISSING, "Model file missing", error)
    } else {
        LlmLoadException(
            RemoteError.LOAD_FAILED,
            attempts.joinToString("; ") { attempt ->
                listOfNotNull(attempt.backend.name.uppercase(), attempt.outcome.name, attempt.detail).joinToString(" ")
            },
            error,
        )
    }
}
