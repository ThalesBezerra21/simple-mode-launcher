package com.modosimples.lint

import com.android.tools.lint.detector.api.Category
import com.android.tools.lint.detector.api.Detector
import com.android.tools.lint.detector.api.Implementation
import com.android.tools.lint.detector.api.Issue
import com.android.tools.lint.detector.api.JavaContext
import com.android.tools.lint.detector.api.Scope
import com.android.tools.lint.detector.api.Severity
import com.android.tools.lint.detector.api.SourceCodeScanner
import com.intellij.psi.PsiMethod
import org.jetbrains.uast.UCallExpression
import org.jetbrains.uast.UClass
import org.jetbrains.uast.getParentOfType

/**
 * App icons must go through `Icons.get`: it reads them in parallel and keeps them in memory and
 * on disk. Reading one straight from the app costs ~10 ms per icon on the calling thread.
 */
class DirectIconLoadDetector : Detector(), SourceCodeScanner {

    override fun getApplicableMethodNames() = listOf("icon", "getIcon", "getBadgedIcon")

    override fun visitMethodCall(context: JavaContext, node: UCallExpression, method: PsiMethod) {
        val owner = method.containingClass?.qualifiedName ?: return
        if (owner != APP_ENTRY && owner != LAUNCHER_ACTIVITY_INFO) return
        if (owner == APP_ENTRY && method.name != "icon") return
        // The icon cache itself, and AppEntry.icon(), are where the real read happens.
        var cls = node.getParentOfType<UClass>(UClass::class.java)
        while (cls != null) {
            if (cls.qualifiedName in ALLOWED) return
            cls = cls.getParentOfType<UClass>(UClass::class.java)
        }
        context.report(
            ISSUE, node, context.getLocation(node),
            "Reads the icon on this thread, without the icon cache: use `Icons.get(ctx, apps)`",
        )
    }

    companion object {
        private const val APP_ENTRY = "com.modosimples.launcher.AppEntry"
        private const val LAUNCHER_ACTIVITY_INFO = "android.content.pm.LauncherActivityInfo"
        private val ALLOWED = setOf(
            APP_ENTRY,
            "com.modosimples.launcher.Icons",
            "com.modosimples.launcher.AppCache",
            "com.modosimples.launcher.IconPacks",
        )

        val ISSUE = Issue.create(
            id = "DirectIconLoad",
            briefDescription = "App icon read without the icon cache",
            explanation = """
                Reading an app icon asks the system for that app's resources (~10 ms each), on the \
                calling thread, and nothing keeps the result. `Icons.get(ctx, apps)` reads several \
                icons in parallel, keeps them in the process and on disk, and uses the chosen icon pack.
                """,
            category = Category.PERFORMANCE,
            priority = 6,
            severity = Severity.WARNING,
            implementation = Implementation(DirectIconLoadDetector::class.java, Scope.JAVA_FILE_SCOPE),
        )
    }
}
