package com.manikant.valo.feature.accounts.impl

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.em

/** [text] with every run of "•" set with tighter letter-spacing, so "••1049" reads as one number. */
internal fun tightBullets(text: String): AnnotatedString = buildAnnotatedString {
    append(text)
    BULLETS.findAll(text).forEach { run ->
        addStyle(SpanStyle(letterSpacing = BULLET_TRACKING), run.range.first, run.range.last + 1)
    }
}

private val BULLETS = Regex("•+")
private val BULLET_TRACKING = (-0.14f).em
