package com.manikant.valo.capture.notifications

/**
 * Applies the user's [NotificationAppChoice] to posted notifications. Until the choice has been
 * read (a cold start, often for the listener alone) notifications from known apps are held instead
 * of passed on, then checked against the choice once it arrives: an app the user turned off is never
 * read, even in the first moments after a start. Apps the user added are only copied once the choice
 * is known. Plain Kotlin, so it is unit-tested.
 */
internal class ChoiceGate(
    private val allowList: PaymentAppAllowList,
    private val defaultSmsPackage: () -> String?,
    private val pass: (PostedNotification) -> Unit,
) {
    private val lock = Any()
    private val pending = ArrayDeque<PostedNotification>()

    /** `null` until the stored choice has been read. */
    @Volatile
    var choice: NotificationAppChoice? = null
        private set

    /**
     * Whether the listener may copy a notification from [packageName] at all: before any text is
     * looked at. Runs for every notification on the device, so the default SMS app is looked up
     * only for packages that could be read.
     */
    fun mayCopy(packageName: String): Boolean {
        val current = choice
        return allowList.isCandidate(packageName, current) &&
            (current == null || packageName !in current.removed) &&
            !allowList.isSmsApp(packageName, defaultSmsPackage())
    }

    fun onPosted(notification: PostedNotification) {
        synchronized(lock) {
            if (choice == null) {
                pending.addLast(notification)
                while (pending.size > MAX_PENDING) pending.removeFirst()
                return
            }
        }
        passIfAllowed(notification)
    }

    /** The stored choice, read or changed: anything held is checked against it now. */
    fun onChoice(next: NotificationAppChoice) {
        val held = synchronized(lock) {
            choice = next
            pending.toList().also { pending.clear() }
        }
        held.forEach(::passIfAllowed)
    }

    private fun passIfAllowed(notification: PostedNotification) {
        if (allowList.isAllowed(notification.packageName, defaultSmsPackage(), choice)) pass(notification)
    }

    private companion object {
        /** The notifications on screen when the listener connects, and a burst after it. */
        const val MAX_PENDING = 64
    }
}
