package com.manikant.valo.di

import com.manikant.valo.capture.sms.smsModule
import org.koin.core.module.Module

/** The direct-APK build adds the SMS source; `:capture:sms` is on this flavor's classpath only. */
val flavorModules: List<Module> = listOf(smsModule)
