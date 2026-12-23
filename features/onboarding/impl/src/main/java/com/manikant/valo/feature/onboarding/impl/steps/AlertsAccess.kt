package com.manikant.valo.feature.onboarding.impl.steps

/** Whether alerts may post: always below Android 13, else the `POST_NOTIFICATIONS` grant. */
internal enum class AlertsAccess { Unknown, Granted, Denied }
