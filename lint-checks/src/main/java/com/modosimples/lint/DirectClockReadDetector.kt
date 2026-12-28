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
 * The current time must come from the app's `Clock`, which the tests can set.
 *
 * `Calendar.getInstance()` isn't reported: it's also the way to convert a time the code already has.
 */
class DirectClockReadDetector : Detector(), SourceCodeScanner {

    override fun getApplicableMethodNames() = listOf("currentTimeMillis", "now")

    override fun visitMethodCall(context: JavaContext, node: UCallExpression, method: PsiMethod) {
        val owner = method.containingClass?.qualifiedName ?: return
        val readsClock = if (method.name == "now") owner.startsWith("java.time.") else owner == "java.lang.System"
        if (readsClock) report(context, node)
    }

    override fun getApplicableConstructorTypes() = listOf("java.util.Date")

    override fun visitConstructor(context: JavaContext, node: UCallExpression, constructor: PsiMethod) {
        if (node.valueArgumentCount == 0) report(context, node)
    }

    private fun report(context: JavaContext, node: UCallExpression) {
        if (node.getParentOfType<UClass>(UClass::class.java)?.qualifiedName == CLOCK) return
        context.report(
            ISSUE, node, context.getLocation(node),
            "Reads the phone's clock, which the tests can't set: use `Clock` (`now()`, `today()`, `time()`, `calendar()`)",
        )
    }

    companion object {
        private const val CLOCK = "com.modosimples.launcher.Clock"

        val ISSUE = Issue.create(
            id = "DirectClockRead",
            briefDescription = "Current time read without `Clock`",
            explanation = """
                The tests put the app at the time they need (a schedule that starts, midnight) by \
                setting `Clock`. Code that reads the phone's clock by itself ignores that, and can only \
                be tested by waiting.
                """,
            category = Category.CORRECTNESS,
            priority = 6,
            severity = Severity.WARNING,
            implementation = Implementation(DirectClockReadDetector::class.java, Scope.JAVA_FILE_SCOPE),
        )
    }
}
