package com.manikant.valo.core.designsystem.theme

/**
 * The user's theme choice. `System` follows the device setting. `:core:datastore` persists it and
 * `:app` maps the stored value to this type, so the design system stays free of storage code.
 */
enum class ThemeMode { System, Light, Dark }
