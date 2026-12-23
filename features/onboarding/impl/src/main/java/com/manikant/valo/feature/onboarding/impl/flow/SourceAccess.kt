package com.manikant.valo.feature.onboarding.impl.flow

import com.manikant.valo.core.data.pipeline.CaptureSourceStatus
import com.manikant.valo.core.model.SourceType

/**
 * The data sources this build has and whether Valo may read them, from the pipeline's capture
 * sources (re-read every time: the user can grant or revoke access in system settings at any
 * moment). The Play build has no SMS source, so SMS never appears there.
 */
internal class SourceAccess(private val statuses: () -> List<CaptureSourceStatus>) {

    /** Every source the user can choose on O-06, in the order shown. */
    fun available(): List<DataSource> {
        val types = statuses().map { it.sourceType }.toSet()
        return buildList {
            if (SourceType.SMS in types) add(DataSource.Sms)
            if (SourceType.NOTIFICATION in types) add(DataSource.Notifications)
            add(DataSource.Statements)
        }
    }

    /** O-06's defaults: every live source on; statements too, and they lead where there is no SMS. */
    fun defaults(): Set<DataSource> = available().toSet()

    /** The chosen sources that still need access granted, in the order O-07 asks for them. */
    fun pending(chosen: Set<DataSource>): List<CaptureSourceStatus> =
        statuses().filter { it.sourceType.toDataSource() in chosen && !it.hasAccess }

    fun status(source: DataSource): CaptureSourceStatus? = statuses().firstOrNull {
        it.sourceType.toDataSource() ==
            source
    }

    /** The sources in effect: what the user chose, or this build's defaults before they chose. */
    fun chosen(extras: OnboardingExtras): Set<DataSource> = when (extras.path) {
        // Nothing was chosen on this phone: every live source the old phone may have used.
        OnboardingPath.MovingPhones -> defaults()

        OnboardingPath.Fresh -> extras.sources ?: defaults()
    }
}

internal fun SourceType.toDataSource(): DataSource? = when (this) {
    SourceType.SMS -> DataSource.Sms
    SourceType.NOTIFICATION -> DataSource.Notifications
    SourceType.STATEMENT -> DataSource.Statements
    SourceType.SHARE, SourceType.QUICK_ADD -> null
}
