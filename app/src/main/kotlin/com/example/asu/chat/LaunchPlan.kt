package com.example.asu.chat

import android.content.Context
import com.example.asu.ExecutionControl
import com.example.asu.executor.ToolRegistry
import com.example.asu.policy.ActionApprovalRequest
import com.example.asu.policy.AttestationAuthority

/** Single, explicit destinations only. No nested instructions, inferred handler or fallback. */
internal data class LaunchPlan(val action: String, val target: String, val pkg: String, val details: String) {
    companion object {
        private const val PKG = "[a-zA-Z][a-zA-Z0-9_]*(?:[.][a-zA-Z][a-zA-Z0-9_]*)+"
        private const val START = "(?i)(?:(?:tolong|coba|mohon) )?(?:buka|bukakan|jalankan) "
        private val app = Regex(START + "(?:aplikasi|app|paket) ($PKG)[.!]?")
        private val link = Regex(START + "(?:(?:tautan|alamat|situs|link) )?(https://[a-z0-9.-]+(?:/[a-z0-9_./~-]*)?) (?:via|lewat|dengan|melalui|pakai) (?:aplikasi )?($PKG)[.!]?")
        fun parse(text: String): LaunchPlan? {
            if (text.length > 512) return null
            val line = text.trim().replace(Regex(" +"), " ")
            app.matchEntire(line)?.let {
                val pkg = it.groupValues[1]
                return LaunchPlan(ToolRegistry.OPEN_APP, pkg, pkg, "")
            }
            val match = link.matchEntire(line) ?: return null
            val pkg = match.groupValues[2]
            return LaunchPlan(ToolRegistry.OPEN_URI, match.groupValues[1], pkg, "preferredApp=$pkg")
        }

        // Resolve only user-named alternatives, before the first attempt. A grant
        // for one package is never transferred to the other, even after a failure.
        private val alternative = Regex(START + """(?:aplikasi|app) ($PKG),? (?:kalau|jika|bila) (?:tidak ada|tidak tersedia|belum terpasang) (?:pakai|gunakan|buka) (?:aplikasi )?($PKG)[.!]?""")
        private val substitute = Regex("""(?i)(.+?),? (?:kalau|jika|bila) (?:tidak tersedia|tidak ada|belum terpasang|tidak terpasang|tidak bisa dibuka|tidak bisa menangani tautan|gagal ditemukan|tak ditemukan|tidak ditemukan|belum tersedia) (?:gunakan|pakai|coba) (?:aplikasi )?($PKG)(?: (?:atau|kemudian coba) ($PKG))?[.!]?""")
        fun alternatives(text: String): List<LaunchPlan>? {
            if (text.length > 512) return null
            val line = text.trim().replace(Regex(" +"), " ")
            substitute.matchEntire(line)?.let { m ->
                val initial = parse(m.groupValues[1]) ?: return null
                if (initial.target.split('/').any { it == ".." || it == "." }) return null
                val choices = listOf(initial.pkg) + m.groupValues.drop(2).filter { it.isNotEmpty() }
                return choices.distinct().map { pkg ->
                    if (initial.action == ToolRegistry.OPEN_URI)
                        initial.copy(pkg = pkg, details = "preferredApp=$pkg")
                    else LaunchPlan(ToolRegistry.OPEN_APP,pkg,pkg,"")
                }
            }
            val match = alternative.matchEntire(line) ?: return null
            return match.groupValues.drop(1).distinct().map { LaunchPlan(ToolRegistry.OPEN_APP, it, it, "") }
        }
        fun available(ctx: Context, candidates: List<LaunchPlan>): LaunchPlan? {
            val pm = ctx.packageManager
            return candidates.firstOrNull { choice ->
                try {
                    if (choice.action == ToolRegistry.OPEN_URI) {
                        val intent = android.content.Intent(android.content.Intent.ACTION_VIEW,
                            android.net.Uri.parse(choice.target)).setPackage(choice.pkg)
                            .addCategory(android.content.Intent.CATEGORY_BROWSABLE)
                        val info = pm.resolveActivity(intent,android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)
                            ?.activityInfo ?: return@firstOrNull false
                        return@firstOrNull info.packageName == choice.pkg && info.enabled &&
                            info.exported && info.applicationInfo.enabled && (info.permission == null ||
                            ctx.checkSelfPermission(info.permission) == android.content.pm.PackageManager.PERMISSION_GRANTED)
                    }
                    val intent = pm.getLaunchIntentForPackage(choice.pkg) ?: return@firstOrNull false
                    val component = intent.component ?: return@firstOrNull false
                    component.packageName == choice.pkg && pm.getActivityInfo(component, 0).let {
                        it.enabled && it.exported && it.applicationInfo.enabled &&
                            (it.permission == null || ctx.checkSelfPermission(it.permission) == android.content.pm.PackageManager.PERMISSION_GRANTED)
                    }
                } catch (_: android.content.pm.PackageManager.NameNotFoundException) {
                    false // removed between launch intent and component inspection
                } catch (_: SecurityException) { false }
            }
        }

        fun approved(request: ActionApprovalRequest): LaunchPlan? {
            val line = when (request.action) {
                ToolRegistry.OPEN_APP -> "Buka aplikasi " + request.target
                ToolRegistry.OPEN_URI -> "Buka " + request.target + " via " + request.packageName
                else -> return null
            }
            return parse(line)?.takeIf { it.pkg == request.packageName && it.target == request.target &&
                it.details == request.details && request.taskId.isBlank() && request.stepId.isBlank() }
        }
    }
}

/** A scoped pointer to D. No URL, raw screen or re-dispatchable payload on disk. */
internal object LaunchHistory {
    private fun store(ctx: Context) = ctx.getSharedPreferences("launch_pointer", 0)
    @Synchronized fun reserve(ctx: Context, ticket: ExecutionControl.Ticket, id: String): Boolean =
        runCatching {
            val prior = store(ctx).all
            val edit = store(ctx).edit()
            if (prior["owner"] != ticket.owner || prior["revision"] != ticket.revision) {
                edit.remove("verifiedId").remove("unresolved")
            } else if (prior["state"] == "unknown" && prior["id"] != id) {
                // Keep a non-executable warning across restarts. No intent, package
                // or URI is retained, and a later success cannot resolve an older send.
                edit.putBoolean("unresolved",true)
            }
            ticket.owner != null && ExecutionControl.valid(ctx, ticket) &&
                edit.putString("id", id).putString("owner", ticket.owner)
                    .putString("revision", ticket.revision).putString("state", "unknown").commit()
        }.getOrDefault(false)

    @Synchronized fun finish(ctx: Context, id: String, state: String): Boolean {
        val prefs = store(ctx)
        if (prefs.getString("id", null) != id) return false
        val edit = prefs.edit().putString("state", state)
        if (state == "verified") edit.putString("verifiedId", id)
        return edit.commit()
    }

    @Synchronized fun read(ctx: Context, revoke: Boolean): String {
        val saved = store(ctx).all
        val ticket = ExecutionControl.ticket(ctx)
        if (ticket.owner == null || saved["owner"] != ticket.owner || saved["revision"] != ticket.revision ||
            !ExecutionControl.valid(ctx, ticket) || saved["id"] !is String)
            return "Belum ada peluncuran yang terkait dengan sesi ini."
        if (revoke) {
            val id = saved["verifiedId"] as? String ?: return "Belum ada bukti terverifikasi untuk dicabut."
            AttestationAuthority.revoke(ctx, id, "user revocation")
            if (AttestationAuthority.isOperationClosed(ctx, id) != true)
                return "Pencabutan belum dapat dikonfirmasi."
            val edit = store(ctx).edit().remove("verifiedId")
            if (saved["id"] == id) edit.putString("state", "revoked")
            if (!edit.commit()) return "Bukti dicabut, tetapi penunjuk lokal belum diperbarui."
            return "Bukti peluncuran dicabut. Aplikasi tujuan tidak diubah."
        }
        val previous = if (saved["unresolved"] == true)
            "Peluncuran terdahulu belum pasti. Periksa sendiri sebelum mengulangi. Status terbaru • " else ""
        return previous + when (saved["state"]) {
            "verified" -> if (AttestationAuthority.isOperationCancelled(ctx, saved.getValue("id") as String))
                "Bukti peluncuran sudah tidak tersedia."
            else "Tujuan terlihat saat pemeriksaan terakhir. Tidak ada tindakan baru."
            "revoked" -> "Bukti peluncuran sudah dicabut."
            "blocked" -> "Peluncuran ditahan. Periksa izin atau aplikasi tujuan."
            else -> "Hasil peluncuran belum pasti. Periksa tujuan. Tidak ada pengiriman ulang."
        }
    }
}
