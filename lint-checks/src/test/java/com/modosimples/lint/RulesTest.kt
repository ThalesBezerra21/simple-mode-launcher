package com.modosimples.lint

import com.android.tools.lint.checks.infrastructure.LintDetectorTest
import com.android.tools.lint.checks.infrastructure.TestFile
import com.android.tools.lint.detector.api.Detector
import com.android.tools.lint.detector.api.Issue

class DirectIconLoadTest : LintDetectorTest() {
    override fun getDetector(): Detector = DirectIconLoadDetector()
    override fun getIssues(): List<Issue> = listOf(DirectIconLoadDetector.ISSUE)

    fun testIconOutsideCacheIsReported() {
        lint().files(APP_ENTRY, kotlin(
            """
            package com.modosimples.launcher
            import android.content.Context
            class Screen {
                fun show(ctx: Context, app: AppEntry) = app.icon(ctx)
            }
            """
        ).indented()).run().expectWarningCount(1).expectContains("Icons.get")
    }

    fun testLauncherActivityInfoIconIsReported() {
        lint().files(kotlin(
            """
            package com.modosimples.launcher
            import android.content.pm.LauncherActivityInfo
            fun badge(info: LauncherActivityInfo) = info.getBadgedIcon(0)
            """
        ).indented()).run().expectWarningCount(1)
    }

    fun testIconCacheMayReadIcons() {
        lint().files(APP_ENTRY, kotlin(
            """
            package com.modosimples.launcher
            import android.content.Context
            object Icons {
                fun load(ctx: Context, app: AppEntry) = app.icon(ctx)
            }
            """
        ).indented()).run().expectClean()
    }
}

class BackgroundThreadTest : LintDetectorTest() {
    override fun getDetector(): Detector = BackgroundThreadDetector()
    override fun getIssues(): List<Issue> = listOf(BackgroundThreadDetector.ISSUE)

    fun testCallInOnResumeIsReported() {
        lint().files(ANNOTATION, SLOW, kotlin(
            """
            package com.modosimples.launcher
            import android.app.Activity
            class Screen : Activity() {
                override fun onResume() {
                    super.onResume()
                    Perf.section("x") { listOf(1).forEach { Slow.read(this) } }
                }
            }
            object Perf { inline fun <T> section(name: String, block: () -> T): T = block() }
            """
        ).indented()).run().expectWarningCount(1).expectContains("onResume")
    }

    fun testCallInClickIsReported() {
        lint().files(ANNOTATION, SLOW, kotlin(
            """
            package com.modosimples.launcher
            import android.app.Activity
            import android.os.Bundle
            import android.view.View
            class Screen : Activity() {
                override fun onCreate(savedInstanceState: Bundle?) {
                    super.onCreate(savedInstanceState)
                    View(this).setOnClickListener { Slow.read(this) }
                }
            }
            """
        ).indented()).run().expectWarningCount(1).expectContains("setOnClickListener")
    }

    fun testCallInBackgroundThreadIsClean() {
        lint().files(ANNOTATION, SLOW, kotlin(
            """
            package com.modosimples.launcher
            import android.app.Activity
            import android.os.Bundle
            class Screen : Activity() {
                override fun onCreate(savedInstanceState: Bundle?) {
                    super.onCreate(savedInstanceState)
                    kotlin.concurrent.thread {
                        val v = Slow.read(this)
                        runOnUiThread { title = v }
                    }
                }
            }
            """
        ).indented()).run().expectClean()
    }

    fun testUnmarkedFunctionIsClean() {
        lint().files(kotlin(
            """
            package com.modosimples.launcher
            import android.app.Activity
            class Screen : Activity() {
                override fun onResume() { super.onResume(); fast() }
                private fun fast() = 1
            }
            """
        ).indented()).run().expectClean()
    }

    private companion object {
        val ANNOTATION: TestFile = kotlin(
            """
            package com.modosimples.launcher
            annotation class BackgroundThread
            """
        ).indented()
        val SLOW: TestFile = kotlin(
            """
            package com.modosimples.launcher
            import android.content.Context
            object Slow {
                @BackgroundThread
                fun read(ctx: Context): String = ctx.packageName
            }
            """
        ).indented()
    }
}

private val APP_ENTRY: TestFile = LintDetectorTest.kotlin(
    """
    package com.modosimples.launcher
    import android.content.Context
    import android.graphics.drawable.Drawable
    class AppEntry(val pkg: String) {
        fun icon(ctx: Context): Drawable = TODO()
    }
    """
).indented()
