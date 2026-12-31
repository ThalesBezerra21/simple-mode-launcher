package com.modosimples.lint

import com.android.tools.lint.client.api.IssueRegistry
import com.android.tools.lint.client.api.Vendor
import com.android.tools.lint.detector.api.CURRENT_API
import com.android.tools.lint.detector.api.Issue

/** Lint rules of this project (see the detectors for what each one checks). */
class ProjectIssueRegistry : IssueRegistry() {
    override val issues: List<Issue> = listOf(
        DirectIconLoadDetector.ISSUE,
        BackgroundThreadDetector.ISSUE,
        BlockedPermissionDetector.ISSUE,
        DirectClockReadDetector.ISSUE,
        ScreenRecreateDetector.ISSUE,
    )

    override val api: Int = CURRENT_API
    override val minApi: Int = 14

    override val vendor = Vendor(vendorName = "Modo Simples", identifier = "modosimples")
}
