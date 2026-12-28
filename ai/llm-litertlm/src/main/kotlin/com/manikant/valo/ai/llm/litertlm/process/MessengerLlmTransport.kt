package com.manikant.valo.ai.llm.litertlm.process

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import com.manikant.valo.ai.llm.litertlm.process.LlmMessages.fields
import com.manikant.valo.ai.llm.litertlm.process.LlmMessages.toMessage
import com.manikant.valo.ai.llm.remote.LlmConnection
import com.manikant.valo.ai.llm.remote.LlmConnectionListener
import com.manikant.valo.ai.llm.remote.LlmProcessDiedException
import com.manikant.valo.ai.llm.remote.LlmRequest
import com.manikant.valo.ai.llm.remote.LlmTransport
import com.manikant.valo.ai.llm.remote.LlmUnavailableException
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Binds [LlmProcessService] in the `:llm` process and talks to it over Messengers. Replies arrive
 * on a background handler thread, never the main thread.
 *
 * A death is reported once, from whichever comes first: `binderDied`, `onServiceDisconnected`,
 * `onBindingDied`, or a send that finds the binder dead. [LlmConnection.close] unbinds; the client
 * calls it on a death too, so the system doesn't start a crashed service again by itself.
 *
 * The binding is [Context.BIND_IMPORTANT] (#287): `:llm` is ranked with the app itself, so while
 * the app is in the foreground (chat open, a question or extraction running) the model's process
 * is foreground too, not the "visible" level a plain binding from a foreground app gets, nor a
 * cached one. When the app goes to the background it drops with it. Never `BIND_ABOVE_CLIENT`:
 * that would rank the model above the app and let the app be killed first.
 */
class MessengerLlmTransport(context: Context, private val connectTimeout: Duration = DEFAULT_CONNECT_TIMEOUT) :
    LlmTransport {

    private val context = context.applicationContext

    private val replies: Handler by lazy {
        Handler(HandlerThread(THREAD).apply { start() }.looper)
    }

    override suspend fun connect(listener: LlmConnectionListener): LlmConnection {
        val link = Link(listener)
        val bound = withTimeoutOrNull(connectTimeout) { link.bind() }
        if (bound == null) {
            link.close()
            throw LlmUnavailableException("The model's process didn't start within $connectTimeout")
        }
        return link
    }

    private inner class Link(private val listener: LlmConnectionListener) :
        LlmConnection,
        ServiceConnection,
        IBinder.DeathRecipient {

        private val closed = AtomicBoolean(false)
        private val reported = AtomicBoolean(false)

        @Volatile
        private var waiting: CancellableContinuation<Unit>? = null

        @Volatile
        private var service: Messenger? = null

        @Volatile
        private var binder: IBinder? = null

        private val inbox = Messenger(
            Handler(replies.looper) { message: Message ->
                if (!closed.get()) listener.onReply(LlmMessages.decodeReply(message.what, message.fields()))
                true
            },
        )

        suspend fun bind() = suspendCancellableCoroutine { continuation ->
            waiting = continuation
            continuation.invokeOnCancellation { close() }
            val intent = Intent(context, LlmProcessService::class.java)
            val started = runCatching { context.bindService(intent, this, BIND_FLAGS) }
            if (!started.getOrDefault(false)) {
                close()
                continuation.resumeWith(
                    Result.failure(
                        LlmUnavailableException("Couldn't bind the model's process", started.exceptionOrNull()),
                    ),
                )
            }
        }

        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            // After a death the system may bring the service back while still bound; the client
            // is closing this link by then, and starts a new one only within its restart policy.
            if (closed.get() || reported.get()) return
            this.binder = binder
            service = Messenger(binder)
            runCatching { binder.linkToDeath(this, 0) }.onFailure { died("linkToDeath failed") }
            waiting?.takeIf { it.isActive }?.resume(Unit)
            waiting = null
        }

        override fun onServiceDisconnected(name: ComponentName) = died("disconnected")

        override fun onBindingDied(name: ComponentName) = died("binding died")

        override fun onNullBinding(name: ComponentName) {
            waiting?.takeIf { it.isActive }?.resumeWith(
                Result.failure(LlmUnavailableException("The model's process returned no binder")),
            )
            waiting = null
            close()
        }

        override fun binderDied() = died("binder died")

        override fun send(request: LlmRequest) {
            val target = service ?: throw LlmProcessDiedException()
            val message = LlmMessages.encode(request).toMessage().apply { replyTo = inbox }
            try {
                target.send(message)
            } catch (e: RemoteException) {
                died(e.javaClass.simpleName)
                throw LlmProcessDiedException()
            }
        }

        override fun close() {
            if (!closed.compareAndSet(false, true)) return
            binder?.let { runCatching { it.unlinkToDeath(this, 0) } }
            runCatching { context.unbindService(this) }
            service = null
        }

        private fun died(reason: String) {
            if (closed.get() || !reported.compareAndSet(false, true)) return
            service = null
            listener.onDeath(reason)
            // Died before it connected: connect returns, and the client sees the death and goes again.
            waiting?.takeIf { it.isActive }?.resume(Unit)
            waiting = null
        }
    }

    private companion object {
        const val THREAD = "ValoLlmClient"
        const val BIND_FLAGS = Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT
        val DEFAULT_CONNECT_TIMEOUT = 10.seconds
    }
}
