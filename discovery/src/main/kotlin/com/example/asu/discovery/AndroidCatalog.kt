package com.example.asu.discovery

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.provider.MediaStore
import asu.sim.Target
import asu.sim.Task

/**
 * Synchronous current-profile queries. An absent entry may be hidden by Android.
 * Intent filters are discovery hints only. No intent is sent and no payload is read.
 */
@Suppress("DEPRECATION")
class AndroidCatalog(context: Context) : Catalog {
    private val app = context.applicationContext ?: context
    private val pm = app.packageManager
    private val scanner = AndroidCapabilityDiscovery(app)

    private fun Handler.matches(other: Handler) =
        component.pkg == other.component.pkg && uid == other.uid &&
            version == other.version && updatedAt == other.updatedAt &&
            firstInstalledAt == other.firstInstalledAt

    // Read the current locale's labels. App-controlled formatting must not hide
    // a second line or reorder the package identity displayed by the caller.
    private fun label(value: CharSequence?): String? {
        val raw = value?.toString() ?: return null
        if (raw.length > 160 || raw.any {
                it.isISOControl() || it == '\u2028' || it == '\u2029' ||
                    Character.getType(it) == Character.FORMAT.toInt()
            }) return null
        return raw.trim().takeIf { it.isNotEmpty() }
    }

    private fun current(h: Handler): Boolean {
        val info = pm.getPackageInfo(h.component.pkg, 0)
        val a = info.applicationInfo ?: return false
        return info.packageName == h.component.pkg && a.packageName == h.component.pkg &&
            a.uid == h.uid && a.enabled && a.flags and ApplicationInfo.FLAG_SUSPENDED == 0 &&
            info.firstInstallTime == h.firstInstalledAt && info.lastUpdateTime == h.updatedAt &&
            info.longVersionCode == h.version && signingSha256(info) == h.signingSha256
    }

    private fun eligible(pkg: String, activity: String, uid: Int): ActivityInfo? {
        val a = pm.getActivityInfo(ComponentName(pkg, activity), 0)
        val owner = a.applicationInfo ?: return null
        val perm = a.permission
        return if (a.name == activity && a.packageName == pkg && a.enabled && a.exported &&
            owner.packageName == pkg && owner.uid == uid && owner.enabled &&
            owner.flags and ApplicationInfo.FLAG_SUSPENDED == 0 &&
            (perm.isNullOrEmpty() || app.checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED)) a else null
    }

    private fun additionalHandlers(probe: Intent): Set<Pair<String, Int>> = try {
        val flags = if (probe.action == Intent.ACTION_MAIN) 0 else PackageManager.MATCH_DEFAULT_ONLY
        pm.queryIntentActivities(probe, flags).mapNotNull { result ->
            val a = result.activityInfo ?: return@mapNotNull null
            val pkg = a.packageName ?: return@mapNotNull null
            val name = a.name ?: return@mapNotNull null
            val uid = a.applicationInfo?.uid ?: return@mapNotNull null
            try {
                val live = eligible(pkg, name, uid) ?: return@mapNotNull null
                if (a.exported && a.enabled && a.permission == live.permission) pkg to uid else null
            } catch (_: PackageManager.NameNotFoundException) {
                null
            }
        }.toSet()
    } catch (_: RuntimeException) {
        emptySet()
    }

    override fun visible(): List<Candidate> {
        val launchers = scanner.scan(Target(Task.OPEN_APP, "launcher")).handlers
        if (launchers.isEmpty()) return emptyList()
        val audio = scanner.scan(Target(Task.PLAY_AUDIO, "audio/mpeg")).handlers
        val web = scanner.scan(Target(Task.OPEN_WEB, "https")).handlers
        // Cross-check the same live package against an unrelated host. Never navigate to either.
        val secondHost = additionalHandlers(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://probe.example.org/"))
            .addCategory(Intent.CATEGORY_BROWSABLE))
        val messages = scanner.scan(Target(Task.DRAFT_MESSAGE, "draft")).handlers
        val music = additionalHandlers(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MUSIC))
        val camera = additionalHandlers(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
        return launchers.mapNotNull { h ->
            val pkg = h.component.pkg
            val name = h.component.activity
            try {
                val a = eligible(pkg, name, h.uid) ?: return@mapNotNull null
                val owner = a.applicationInfo ?: return@mapNotNull null
                val labels = setOfNotNull(label(pm.getApplicationLabel(owner)), label(a.loadLabel(pm))) -
                    setOf(pkg, name)
                val caps = buildSet {
                    add(Capability.LAUNCH)
                    if (audio.any { h.matches(it) } || (pkg to h.uid) in music) add(Capability.MUSIC)
                    if (web.any { h.matches(it) } && (pkg to h.uid) in secondHost) add(Capability.BROWSER)
                    if (messages.any { h.matches(it) }) add(Capability.MESSAGING)
                    if ((pkg to h.uid) in camera) add(Capability.CAMERA)
                }
                if (a.permission == h.requiredPermission && current(h)) Candidate(h, labels, caps) else null
            } catch (_: PackageManager.NameNotFoundException) {
                null
            } catch (_: RuntimeException) {
                null
            }
        }
    }
}
