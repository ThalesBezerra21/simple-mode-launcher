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

class ScreenRecreateTest : LintDetectorTest() {
    override fun getDetector(): Detector = ScreenRecreateDetector()
    override fun getIssues(): List<Issue> = listOf(ScreenRecreateDetector.ISSUE)

    fun testRecreateInAClickIsReported() {
        lint().files(kotlin(
            """
            package com.modosimples.launcher
            import android.app.Activity
            import android.view.View
            class Screen : Activity() {
                fun build(option: View) = option.setOnClickListener { recreate() }
            }
            """
        ).indented()).run().expectWarningCount(1).expectContains("reapplyFont")
    }

    fun testRecreateOfAnotherScreenIsReported() {
        lint().files(kotlin(
            """
            package com.modosimples.launcher
            import android.app.Activity
            fun refresh(screen: Activity) = screen.recreate()
            """
        ).indented()).run().expectWarningCount(1)
    }

    fun testThemedActivityMayRecreate() {
        lint().files(kotlin(
            """
            package com.modosimples.launcher
            import android.app.Activity
            abstract class ThemedActivity : Activity() {
                override fun onResume() {
                    super.onResume()
                    recreate()
                }
            }
            """
        ).indented()).run().expectClean()
    }

    fun testOtherRecreateIsNotReported() {
        lint().files(kotlin(
            """
            package com.modosimples.launcher
            class Cache { fun recreate() = Unit }
            fun clear(cache: Cache) = cache.recreate()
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

class BlockedPermissionTest : LintDetectorTest() {
    override fun getDetector(): Detector = BlockedPermissionDetector()
    override fun getIssues(): List<Issue> = listOf(BlockedPermissionDetector.ISSUE)

    private fun check(content: String) = lint().files(manifest(
        """
        <manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.modosimples.launcher">
            $content
        </manifest>
        """
    ).indented()).run()

    fun testUsesPermissionIsReported() {
        check("""<uses-permission android:name="android.permission.READ_SMS" />""")
            .expectErrorCount(1).expectContains("Play Protect")
        check("""<uses-permission-sdk-23 android:name="android.permission.SYSTEM_ALERT_WINDOW" />""")
            .expectErrorCount(1).expectContains("banking apps")
    }

    fun testProtectedServicesAreReported() {
        check(
            """
            <application>
                <service android:name=".A" android:permission="android.permission.BIND_ACCESSIBILITY_SERVICE" />
                <service android:name=".N" android:permission="android.permission.BIND_NOTIFICATION_LISTENER_SERVICE" />
            </application>
            """
        ).expectErrorCount(2)
    }

    fun testOtherPermissionsAreClean() {
        check(
            """
            <uses-permission android:name="android.permission.ACCESS_NOTIFICATION_POLICY" />
            <uses-permission android:name="android.permission.PACKAGE_USAGE_STATS" />
            <application>
                <receiver android:name=".R" android:permission="android.permission.BIND_DEVICE_ADMIN" />
            </application>
            """
        ).expectClean()
    }
}

class DirectClockReadTest : LintDetectorTest() {
    override fun getDetector(): Detector = DirectClockReadDetector()
    override fun getIssues(): List<Issue> = listOf(DirectClockReadDetector.ISSUE)

    fun testReadingThePhoneClockIsReported() {
        lint().files(kotlin(
            """
            package com.modosimples.launcher
            import java.time.LocalDate
            import java.time.LocalTime
            import java.util.Date
            class Screen {
                fun millis() = System.currentTimeMillis()
                fun day() = LocalDate.now()
                fun time() = LocalTime.now()
                fun date() = Date()
            }
            """
        ).indented()).run().expectWarningCount(4).expectContains("use Clock")
    }

    fun testClockAndConversionsAreClean() {
        lint().files(kotlin(
            """
            package com.modosimples.launcher
            import java.util.Date
            object Clock {
                fun now() = System.currentTimeMillis()
            }
            class Screen {
                fun millis() = Clock.now()
                fun date(at: Long) = Date(at)
            }
            """
        ).indented()).run().expectClean()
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
