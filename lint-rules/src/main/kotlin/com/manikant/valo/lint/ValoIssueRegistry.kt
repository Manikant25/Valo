package com.manikant.valo.lint

import com.android.tools.lint.client.api.IssueRegistry
import com.android.tools.lint.client.api.Vendor
import com.android.tools.lint.detector.api.CURRENT_API
import com.android.tools.lint.detector.api.Issue

/** Registers Valo's custom lint checks (found through META-INF/services). */
class ValoIssueRegistry : IssueRegistry() {
    override val issues: List<Issue> = listOf(HardcodedColorDetector.ISSUE, LogPrivateDataDetector.ISSUE)

    override val api: Int = CURRENT_API

    override val minApi: Int = MIN_API

    override val vendor: Vendor = Vendor(vendorName = "Valo", identifier = "com.manikant.valo:lint-rules")

    private companion object {
        /** Lint API 14 (AGP 8.x) and newer; the checks only use long-stable UAST and XML APIs. */
        const val MIN_API = 14
    }
}
