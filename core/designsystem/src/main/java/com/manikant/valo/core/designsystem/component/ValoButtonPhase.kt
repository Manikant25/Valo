package com.manikant.valo.core.designsystem.component

/** Where a [ValoProgressButton]'s work is. */
enum class ValoButtonPhase {
    /** Ready to start: the button's own label. */
    Idle,

    /** Working: a spinner beside what is happening ("Encrypting and saving…"). */
    Busy,

    /** Finished well: a tick beside what was done ("Backup saved"), on the positive fill. */
    Done,
}
