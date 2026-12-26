package com.example.asu.discovery

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.view.accessibility.AccessibilityWindowInfo
import asu.sim.Receipt

/** Return evidence for this inspection only. A dispatch acknowledgement is never evidence. */
fun interface ForegroundObserver {
    fun sample(attempt: Receipt): Focus?
}

/** Supply the foreground Activity context when the platform requires a user-initiated launch. */
class AndroidLaunchPort(
    private val context: Context,
    private val observer: ForegroundObserver? = null,
    private val authorized: () -> Boolean = { true }
) : AndroidPort {
    override fun launch(intent: Intent) {
        val component = requireNotNull(intent.component)
        require(intent.action == Intent.ACTION_MAIN && intent.categories == setOf(Intent.CATEGORY_LAUNCHER))
        require(intent.data == null && intent.type == null && intent.clipData == null &&
            intent.extras == null && intent.selector == null && intent.`package` == null)
        if (!authorized()) throw IllegalStateException("Authorization changed before dispatch")
        // Rebuild the envelope so callers cannot add grants, task manipulation or other effects.
        context.startActivity(Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setComponent(component)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    override fun foreground(attempt: Receipt): Focus? = observer?.sample(attempt)
}

/**
 * Optional adapter for an already authorized service with interactive window access.
 * The host must confirm the current profile and mandate in authorized. Classify a system
 * interstitial only from trusted current evidence for this window ID and package. The
 * classifier can veto completion but cannot upgrade an unknown window to an application.
 * No event cache, screen text, node traversal, gestures, or permission requests.
 * Pair with a planner clock using SystemClock.elapsedRealtime().
 */
class AccessibilityForegroundObserver internal constructor(
    private val pm: PackageManager,
    private val windowsNow: () -> List<AccessibilityWindowInfo>?,
    private val authorized: () -> Boolean,
    private val classifySystemWindow: (Int, String) -> WindowKind? = { _, _ -> null }
) : ForegroundObserver {
    constructor(
        service: AccessibilityService,
        authorized: () -> Boolean,
        classifySystemWindow: (Int, String) -> WindowKind? = { _, _ -> null }
    ) : this(service.packageManager, { service.windows }, authorized, classifySystemWindow)

    @Suppress("DEPRECATION")
    override fun sample(attempt: Receipt): Focus? {
        try {
            if (!authorized()) return null
            // Timestamp the start of the query. A slow lookup cannot make the sample newer.
            val sampledAt = SystemClock.elapsedRealtime()
            val windows = windowsNow() ?: return null
            try {
                val active = windows.singleOrNull { it.isActive } ?: return null
                if (windows.singleOrNull { it.isFocused } !== active || active.isInPictureInPictureMode)
                    return null
                val root = active.root ?: return null
                try {
                    if (!root.refresh() || root.windowId != active.id || !root.isVisibleToUser) return null
                    val pkg = root.packageName?.toString()?.takeIf { it.isNotBlank() } ?: return null
                    val kind = when (classifySystemWindow(active.id, pkg)) {
                        WindowKind.CHOOSER -> WindowKind.CHOOSER
                        WindowKind.PERMISSION_DIALOG -> WindowKind.PERMISSION_DIALOG
                        WindowKind.UNKNOWN -> WindowKind.UNKNOWN
                        else -> if (active.type == AccessibilityWindowInfo.TYPE_APPLICATION)
                            WindowKind.APPLICATION else WindowKind.UNKNOWN
                    }
                    val uid = pm.getPackageUid(pkg, 0)
                    if (!authorized()) return null
                    return Focus(attempt, pkg, uid, sampledAt, true, kind)
                } finally {
                    if (Build.VERSION.SDK_INT < 33) root.recycle()
                }
            } finally {
                if (Build.VERSION.SDK_INT < 33) windows.forEach { it.recycle() }
            }
        } catch (_: PackageManager.NameNotFoundException) {
            return null
        } catch (_: RuntimeException) {
            // A disconnected service, revoked grant or failed platform call leaves no evidence.
            return null
        }
    }
}
