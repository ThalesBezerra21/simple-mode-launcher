package com.modosimples.lint

import com.android.SdkConstants.ANDROID_URI
import com.android.SdkConstants.ATTR_NAME
import com.android.SdkConstants.ATTR_PERMISSION
import com.android.SdkConstants.TAG_USES_PERMISSION
import com.android.SdkConstants.TAG_USES_PERMISSION_SDK_23
import com.android.tools.lint.detector.api.Category
import com.android.tools.lint.detector.api.Detector
import com.android.tools.lint.detector.api.Implementation
import com.android.tools.lint.detector.api.Issue
import com.android.tools.lint.detector.api.Scope
import com.android.tools.lint.detector.api.Severity
import com.android.tools.lint.detector.api.XmlContext
import com.android.tools.lint.detector.api.XmlScanner
import org.w3c.dom.Attr

/**
 * Permissions that keep people from using the app: Play Protect blocks the install of apps from
 * outside the Play Store that declare them, or banking apps refuse to open while they're in use.
 *
 * Covers both ways of declaring one: `<uses-permission>` and a component protected by it
 * (`<service android:permission="...BIND_ACCESSIBILITY_SERVICE">`).
 */
class BlockedPermissionDetector : Detector(), XmlScanner {

    override fun getApplicableAttributes() = listOf(ATTR_NAME, ATTR_PERMISSION)

    override fun visitAttribute(context: XmlContext, attribute: Attr) {
        if (attribute.namespaceURI != ANDROID_URI) return
        if (attribute.localName == ATTR_NAME && attribute.ownerElement.tagName !in USES_PERMISSION) return
        val reason = BLOCKED[attribute.value] ?: return
        context.report(
            ISSUE, attribute, context.getValueLocation(attribute),
            "`${attribute.value.substringAfterLast('.')}` must not be in the app: $reason",
        )
    }

    companion object {
        private val USES_PERMISSION = setOf(TAG_USES_PERMISSION, TAG_USES_PERMISSION_SDK_23)

        private const val PLAY_PROTECT = "Play Protect blocks the install outside the Play Store"
        private const val BANKING = "banking apps may refuse to open"

        /** Permission → what goes wrong with it. */
        private val BLOCKED = mapOf(
            "android.permission.BIND_ACCESSIBILITY_SERVICE" to "$PLAY_PROTECT, and $BANKING",
            "android.permission.BIND_NOTIFICATION_LISTENER_SERVICE" to PLAY_PROTECT,
            "android.permission.READ_SMS" to PLAY_PROTECT,
            "android.permission.RECEIVE_SMS" to PLAY_PROTECT,
            // Used by scams to draw over other apps and to record the screen.
            "android.permission.SYSTEM_ALERT_WINDOW" to BANKING,
            "android.permission.FOREGROUND_SERVICE_MEDIA_PROJECTION" to BANKING,
        )

        val ISSUE = Issue.create(
            id = "BlockedPermission",
            briefDescription = "Permission that blocks the install or banking apps",
            explanation = """
                Play Protect blocks apps installed from outside the Play Store that declare access to \
                SMS, notifications or accessibility, and banking apps may refuse to open while an \
                unknown app uses accessibility, draws over other apps or records the screen. Look for \
                another way: usage access (`UsageGuardService`) replaced the accessibility service.
                """,
            category = Category.SECURITY,
            priority = 9,
            severity = Severity.FATAL,
            implementation = Implementation(BlockedPermissionDetector::class.java, Scope.MANIFEST_SCOPE),
        )
    }
}
