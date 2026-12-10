package com.manikant.valo.capture.sms

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import com.manikant.valo.core.model.RawMessage
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.TransactionSource
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlin.time.Instant

/**
 * Bank SMS: the inbox history ([backfill]) and new messages as they arrive ([live], fed by
 * [SmsReceiver]). Only in the `full` build; the Play build doesn't contain this module.
 *
 * Messages from phone numbers (personal chats) are dropped here and never leave the module.
 * Deciding which of the rest are financial is the ingest pipeline's classifier's job.
 */
class SmsSource(private val context: Context, private val ioDispatcher: CoroutineDispatcher) : TransactionSource {

    private val inbox: SmsInbox = ContentResolverSmsInbox(context.contentResolver)

    private val messages = MutableSharedFlow<RawMessage>(
        replay = REPLAY,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    override val sourceType: SourceType = SourceType.SMS

    override fun live(): Flow<RawMessage> = messages.asSharedFlow()

    override fun backfill(newerThan: Instant?, olderThan: Instant?): Flow<RawMessage> = flow {
        if (granted(Manifest.permission.READ_SMS)) emitAll(inboxBackfill(inbox, newerThan, olderThan, PAGE_SIZE))
    }.flowOn(ioDispatcher)

    override fun hasAccess(): Boolean = requiredPermissions.all(::granted)

    override val requiredPermissions: List<String> =
        listOf(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS)

    /** Never blocks: called from [SmsReceiver.onReceive] on the main thread. */
    internal fun onReceived(parts: List<SmsPart>) {
        assembleParts(parts).forEach { messages.tryEmit(it) }
    }

    private fun granted(permission: String): Boolean =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private companion object {
        const val PAGE_SIZE = 200
        const val REPLAY = 32
    }
}
