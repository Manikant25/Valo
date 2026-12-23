package com.manikant.valo.feature.lock.impl

/** What the lock screen offers. */
internal enum class LockAction {
    /** The stored setting isn't read yet: Valo and the title, no button. */
    None,

    /** Ask for biometrics or the screen lock. */
    Unlock,

    /** The phone has no screen lock any more: open, turning app lock off. */
    OpenWithoutScreenLock,
}
