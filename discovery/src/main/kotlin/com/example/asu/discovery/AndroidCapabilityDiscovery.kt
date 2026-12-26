package com.example.asu.discovery

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.net.Uri
import android.os.Build
import android.provider.Settings
import asu.sim.Boundary
import asu.sim.Component
import asu.sim.Inventory
import asu.sim.InstallationStamp
import asu.sim.Offer
import asu.sim.Outcome
import asu.sim.Target
import asu.sim.Task
import asu.sim.Validation
import java.security.MessageDigest

/** A visible handler for a probe. Matching is not a statement of trust or successful execution. */
data class Handler internal constructor(
    val component: Component,
    val uid: Int,
    val version: Long,
    val updatedAt: Long,
    val requiredPermission: String?,
    val firstInstalledAt: Long,
    val signingSha256: String? = null
)

/** Stable installation identity for an approved selection. A version or update-time change is a
 * new executable target, so it must be re-authorized before dispatch. */
fun Handler.sameInstallation(other: Handler?): Boolean =
    other != null && component == other.component && uid == other.uid &&
        version == other.version && updatedAt == other.updatedAt &&
        firstInstalledAt == other.firstInstalledAt &&
        requiredPermission == other.requiredPermission &&
        signingSha256 == other.signingSha256

/** Re-read the installed identity at the last authorization point. This is a live PackageManager
 * check, not a cached catalog read. */
fun Handler.isCurrentInstallation(context: Context): Boolean {
    val app = context.applicationContext ?: context
    val pm = app.packageManager
    return try {
        val info = pm.getPackageInfo(component.pkg, 0)
        val a = info.applicationInfo ?: return false
        val installedVersion = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
        if (info.packageName != component.pkg || a.packageName != component.pkg ||
            a.uid != uid || installedVersion != version || info.lastUpdateTime != updatedAt ||
            !a.enabled || a.flags and ApplicationInfo.FLAG_SUSPENDED != 0 ||
            info.firstInstallTime != firstInstalledAt ||
            signingSha256(info) != signingSha256) return false
        val activity = pm.getActivityInfo(ComponentName(component.pkg, component.activity), 0)
        val owner = activity.applicationInfo ?: return false
        val permission = activity.permission
        activity.name == component.activity && activity.packageName == component.pkg &&
            activity.enabled && activity.exported &&
            owner.packageName == component.pkg && owner.uid == uid && owner.enabled &&
            owner.flags and ApplicationInfo.FLAG_SUSPENDED == 0 &&
            requiredPermission == permission &&
            (permission.isNullOrEmpty() ||
                app.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED)
    } catch (_: Exception) {
        false
    }
}

@Suppress("DEPRECATION")
private fun legacySignatures(info: PackageInfo) = info.signatures

private fun digest(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

internal fun signingSha256(info: PackageInfo): String? = try {
    val signers = info.signingInfo?.apkContentsSigners
        ?.takeIf { it.isNotEmpty() }
        ?: legacySignatures(info)
    signers?.map { digest(it.toByteArray()) }?.distinct()?.sorted()?.joinToString(",")
        ?.takeIf { it.isNotBlank() }
} catch (_: Exception) {
    null
}

/** A fixed simulator contract. Never use this for permissions that can expire or be revoked. */
enum class StaticAccess { ALLOWED, DENIED }

enum class Visibility { MATCHES, NO_VISIBLE_MATCH, UNSUPPORTED, QUERY_FAILED }

/** A snapshot is local to one target object. Re-query on every planning and preparation pass. */
class Snapshot internal constructor(
    val target: Target,
    val status: Visibility,
    handlers: List<Handler>
) {
    val handlers: List<Handler> = java.util.Collections.unmodifiableList(handlers.toList())
}

/**
 * A caller supplies this only after its own policy check. Not an Android permission,
 * signature check, or durable token. Recreate only after fresh approval, never on restart.
 */
class SimulationSelection(snapshot: Snapshot, val handler: Handler) {
    internal val target = snapshot.target
    // A cached static inventory can outlive its registry. Once a caller marks
    // this selection revocable, even that earlier inventory must fail closed.
    @Volatile internal var requiresGrant = false
        private set
    internal fun requireGrant() { requiresGrant = true }
    init { require(handler in snapshot.handlers) }
}

/** Read-only. Calls are synchronous; invoke from a worker thread. No user payload enters a query. */
class AndroidCapabilityDiscovery(context: Context) {
    private val app = context.applicationContext ?: context
    private val pm = app.packageManager

    fun scan(target: Target): Snapshot {
        val probe = probeFor(target) ?: return Snapshot(target, Visibility.UNSUPPORTED, emptyList())
        return try {
            val candidates = query(probe).mapNotNull { result ->
                val info = result.activityInfo ?: return@mapNotNull null
                val pkg = info.packageName?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val name = info.name?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                if (pkg == app.packageName || !info.exported || !info.enabled) return@mapNotNull null
                val live = try {
                    lookup(ComponentName(pkg, name), target.task)
                } catch (_: PackageManager.NameNotFoundException) {
                    null // A removed or invisible package is not a candidate.
                }
                live?.takeIf { it.requiredPermission == info.permission &&
                    it.uid == info.applicationInfo?.uid }
            }.distinct().sortedWith(compareBy({ it.component.pkg }, { it.component.activity }))
            // A concurrent update must not turn conflicting identities into an automatic choice.
            val unique = candidates.groupBy { it.component }.values.mapNotNull { it.singleOrNull() }
            Snapshot(target, if (unique.isEmpty()) Visibility.NO_VISIBLE_MATCH else Visibility.MATCHES, unique)
        } catch (_: RuntimeException) {
            Snapshot(target, Visibility.QUERY_FAILED, emptyList())
        }
    }

    /** UCB-009 bridge. Each call rechecks the exact target, component, package stamp and access.
     * Never run this eagerly for held targets. Pass it to DurableSession as its inventory callback.
     */
    @Deprecated("Only for immutable grants. Use StaticAccess or a live mayAccess predicate.")
    fun inventory(target: Target, accessible: Boolean, selection: SimulationSelection?): Inventory =
        inventory(target, if (accessible) StaticAccess.ALLOWED else StaticAccess.DENIED, selection)

    fun inventory(target: Target, access: StaticAccess, selection: SimulationSelection?): Inventory =
        inventory(target, selection, Validation.HANDLER) {
            access == StaticAccess.ALLOWED && selection?.requiresGrant == false
        }

    /** Supply a live access predicate for revocable grants. Checked again even on cache reuse. */
    fun inventory(target: Target, mayAccess: (Target) -> Boolean, selection: SimulationSelection?): Inventory {
        if (selection?.target === target) selection.requireGrant()
        return inventory(target, selection, Validation.BOTH, mayAccess)
    }

    private fun inventory(target: Target, selection: SimulationSelection?, checks: Validation,
                          mayAccess: (Target) -> Boolean): Inventory {
        val api = Build.VERSION.SDK_INT
        fun denied() = Inventory(target, api, false, emptyList(), checks, null)
        if (selection == null || selection.target !== target || !mayAccess(target)) return denied()
        val live = scan(target)
        if (live.status != Visibility.MATCHES ||
            live.handlers.none { it.sameInstallation(selection.handler) }) return denied()
        val exposure = when (target.task) {
            Task.SEARCH_WEB, Task.OPEN_WEB, Task.SHOW_MAP -> Boundary.NETWORK
            Task.SHOW_SETTINGS -> Boundary.LOCAL
            else -> Boundary.OTHER_APP
        }
        // The OS supplies no completion evidence. Never synthesize the target's expected outcome.
        val h = selection.handler
        val offer = Offer(h.component, target.task, target.format, exposure,
            proof = Outcome.SENT_ONLY, policyApproval = true,
            installation = InstallationStamp(h.uid, h.version, h.updatedAt, h.requiredPermission, h.firstInstalledAt))
        // A cached inventory cannot stand in for the package state at issuance.
        return Inventory(target, api, true, listOf(offer), checks) {
            mayAccess(target) && scan(target).let { current ->
                current.status == Visibility.MATCHES &&
                    current.handlers.any { it.sameInstallation(h) }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun query(intent: Intent): List<ResolveInfo> {
        val flags = if (intent.action == Intent.ACTION_MAIN) 0 else PackageManager.MATCH_DEFAULT_ONLY
        return if (Build.VERSION.SDK_INT >= 33)
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(flags.toLong()))
        else pm.queryIntentActivities(intent, flags)
    }

    @Suppress("DEPRECATION")
    private fun lookup(id: ComponentName, task: Task): Handler? {
        val a: ActivityInfo = pm.getActivityInfo(id, 0)
        val info = a.applicationInfo ?: return null
        if (a.packageName != id.packageName || a.name != id.className ||
            info.packageName != id.packageName || !a.exported || !a.enabled || !info.enabled ||
            info.flags and ApplicationInfo.FLAG_SUSPENDED != 0) return null
        if (task == Task.SHOW_SETTINGS &&
            info.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0) return null
        val perm = a.permission
        if (!perm.isNullOrEmpty() && app.checkSelfPermission(perm) != PackageManager.PERMISSION_GRANTED) return null
        val stamp = pm.getPackageInfo(id.packageName, 0)
        if (stamp.packageName != id.packageName || stamp.applicationInfo?.uid != info.uid) return null
        return Handler(Component(id.packageName, id.className), info.uid, stamp.longVersionCode,
            stamp.lastUpdateTime, perm, stamp.firstInstallTime, signingSha256(stamp))
    }

    internal fun probeFor(t: Target): Intent? = when (t.task) {
        Task.VIEW_PDF, Task.PLAY_AUDIO, Task.PLAY_VIDEO -> {
            // Reject parameterized, wildcard and malformed media formats.
            if (!Regex("(application/pdf|(?:audio|video)/[a-z0-9][a-z0-9.+-]{0,126})").matches(t.format)) null
            else Intent(Intent.ACTION_VIEW).setDataAndType(
                Uri.parse("content://invalid.example.ucb/probe"), t.format)
        }
        Task.SHOW_MAP -> Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0"))
        Task.OPEN_WEB -> Intent(Intent.ACTION_VIEW, Uri.parse("https://example.invalid/"))
            .addCategory(Intent.CATEGORY_BROWSABLE)
        Task.DRAFT_MESSAGE -> Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:"))
        Task.SEARCH_WEB -> Intent(Intent.ACTION_WEB_SEARCH)
        Task.OPEN_APP -> Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        Task.SHOW_SETTINGS -> Intent(Settings.ACTION_SETTINGS)
    }
}
