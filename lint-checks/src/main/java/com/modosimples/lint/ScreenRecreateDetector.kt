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
 * A screen must show a change without `recreate()`, which flickers. Only `ThemedActivity` calls it,
 * when coming back to a screen whose theme or font changed in the meantime.
 */
class ScreenRecreateDetector : Detector(), SourceCodeScanner {

    override fun getApplicableMethodNames() = listOf("recreate")

    override fun visitMethodCall(context: JavaContext, node: UCallExpression, method: PsiMethod) {
        if (!context.evaluator.isMemberInSubClassOf(method, "android.app.Activity", false)) return
        var cls = node.getParentOfType<UClass>(UClass::class.java)
        while (cls != null) {
            if (cls.qualifiedName == THEMED_ACTIVITY) return
            cls = cls.getParentOfType<UClass>(UClass::class.java)
        }
        context.report(
            ISSUE, node, context.getLocation(node),
            "Recreates the whole screen, which flickers: use `reapplyTheme()` or `reapplyFont()` and update the views",
        )
    }

    companion object {
        private const val THEMED_ACTIVITY = "com.modosimples.launcher.ThemedActivity"

        val ISSUE = Issue.create(
            id = "ScreenRecreate",
            briefDescription = "Screen recreated to show a change",
            explanation = """
                `recreate()` closes the screen and opens it again, so it flickers under the user's \
                finger. `reapplyTheme()` and `reapplyFont()` of `ThemedActivity` change the theme and the \
                font of the open screen; then only the views that show the change need to be updated.
                """,
            category = Category.USABILITY,
            priority = 6,
            severity = Severity.WARNING,
            implementation = Implementation(ScreenRecreateDetector::class.java, Scope.JAVA_FILE_SCOPE),
        )
    }
}
