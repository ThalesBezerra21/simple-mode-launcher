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
import org.jetbrains.uast.UElement
import org.jetbrains.uast.ULambdaExpression
import org.jetbrains.uast.UMethod

/**
 * Functions marked `@BackgroundThread` (slow: system calls, disk, network) must not be called
 * straight from a callback that runs on the main thread (onCreate, onResume, onDraw, getView...).
 *
 * Lambdas: one given to a function that runs it right away (apply, let, forEach, Perf.section...)
 * belongs to the callback around it; one given to a listener setter, post or runOnUiThread runs
 * on the main thread later; any other (thread, execute...) is assumed to run in the background.
 *
 * Limit: only direct calls are seen (a helper called from onResume that calls the slow function
 * isn't followed).
 */
class BackgroundThreadDetector : Detector(), SourceCodeScanner {

    override fun getApplicableUastTypes() = listOf(UCallExpression::class.java)

    override fun createUastHandler(context: JavaContext) = object : com.android.tools.lint.client.api.UElementHandler() {
        override fun visitCallExpression(node: UCallExpression) {
            val method = node.resolve() ?: return
            if (!isBackgroundOnly(method)) return
            val callback = mainThreadCallback(context, node) ?: return
            context.report(
                ISSUE, node, context.getLocation(node),
                "`${method.name}` is slow (`@BackgroundThread`) and `$callback` runs on the main thread: " +
                    "call it from a background thread",
            )
        }
    }

    private fun isBackgroundOnly(method: PsiMethod) =
        method.annotations.any { it.qualifiedName == ANNOTATION } ||
            // Kotlin functions of an object: the annotation may sit on the static/instance copy.
            method.modifierList.annotations.any { it.qualifiedName == ANNOTATION }

    /** Name of the main-thread callback that runs [node], or null when it may run elsewhere. */
    private fun mainThreadCallback(context: JavaContext, node: UCallExpression): String? {
        var e: UElement? = node.uastParent
        while (e != null) {
            when (e) {
                is ULambdaExpression -> {
                    val name = (e.uastParent as? UCallExpression)?.methodName ?: return null
                    if (name in MAIN_THREAD_LATER) return name
                    if (name !in SAME_THREAD) return null
                }
                is UMethod -> return e.name.takeIf { isMainThreadCallback(context, e) }
            }
            e = e.uastParent
        }
        return null
    }

    private fun isMainThreadCallback(context: JavaContext, method: UMethod): Boolean {
        val names = CALLBACKS.filterValues { method.name in it }.keys
        if (names.isEmpty()) return false
        val cls = method.containingClass ?: return false
        return names.any { context.evaluator.extendsClass(cls, it, false) || context.evaluator.implementsInterface(cls, it, false) }
    }

    companion object {
        const val ANNOTATION = "com.modosimples.launcher.BackgroundThread"

        /** Main-thread callbacks, by the class or interface that declares them. */
        private val CALLBACKS = mapOf(
            "android.app.Activity" to setOf(
                "onCreate", "onStart", "onRestart", "onResume", "onPostCreate", "onPostResume",
                "onNewIntent", "onActivityResult", "onWindowFocusChanged", "onConfigurationChanged",
            ),
            "android.app.Service" to setOf("onCreate", "onStartCommand", "onBind"),
            "android.content.BroadcastReceiver" to setOf("onReceive"),
            "android.view.View" to setOf(
                "onDraw", "onMeasure", "onLayout", "onSizeChanged", "onAttachedToWindow",
                "onWindowVisibilityChanged", "dispatchDraw",
            ),
            "android.widget.Adapter" to setOf("getView", "getCount", "getItem"),
            "android.view.View.OnClickListener" to setOf("onClick"),
            "android.view.View.OnLongClickListener" to setOf("onLongClick"),
        )

        /** Functions whose lambda runs later, on the main thread. */
        private val MAIN_THREAD_LATER = setOf(
            "setOnClickListener", "setOnLongClickListener", "setOnCheckedChangeListener",
            "setOnDismissListener", "setOnCancelListener", "setOnItemClickListener",
            "post", "postDelayed", "postOnAnimation", "runOnUiThread", "addUpdateListener",
        )

        /** Functions that run the lambda they get right away, on the same thread. */
        private val SAME_THREAD = setOf(
            "apply", "also", "let", "run", "with", "takeIf", "takeUnless", "use", "repeat",
            "forEach", "forEachIndexed", "map", "mapIndexed", "mapNotNull", "flatMap", "filter",
            "filterNot", "any", "all", "none", "first", "firstOrNull", "count", "sumOf",
            "associate", "associateBy", "associateWith", "groupBy", "sortedBy", "sortedWith",
            "getOrPut", "getOrElse", "ifEmpty", "synchronized", "runCatching", "buildList", "section",
        )

        val ISSUE = Issue.create(
            id = "SlowCallOnMainThread",
            briefDescription = "Slow function called on the main thread",
            explanation = """
                Functions marked `@BackgroundThread` make system calls, read files or use the \
                network, and freeze the screen when called on the main thread. Call them from a \
                background thread (`thread { }`, `Icons.pool`) and bring the result back with \
                `runOnUiThread` or a `Handler`.
                """,
            category = Category.PERFORMANCE,
            priority = 7,
            severity = Severity.WARNING,
            implementation = Implementation(BackgroundThreadDetector::class.java, Scope.JAVA_FILE_SCOPE),
        )
    }
}
