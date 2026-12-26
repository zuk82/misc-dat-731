package com.example.asu.executor

import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.asu.accessibility.ASuAccessibilityService
import com.example.asu.policy.Policy
import com.example.asu.policy.Redactor
import java.util.Locale

/**
 * Resolves and launches user-requested applications.
 *
 * Mode gating and the global execution lock remain owned by ActionExecutor and are
 * supplied through runGuardedActionResult. Package policy checks remain fail-closed.
 */
internal class AppLaunchActionExecutor(
    private val serviceProvider: () -> ASuAccessibilityService?,
    private val runGuardedActionResult: (String, (ASuAccessibilityService) -> ActionResult) -> ActionResult?,
    private val verifyPolicy: (String, String, String?, Context, String, String, String) -> ActionResult?
) {
    fun executeOpenApp(
        appName: String,
        details: String = "",
        context: Context? = null,
        taskId: String = "",
        stepId: String = "",
        policyPrechecked: Boolean = false,
        preResolvedPackage: String? = null
    ): ActionResult {
        if (appName.isBlank()) {
            return ActionResult(ActionStatus.FAILED, "Nama aplikasi tidak boleh kosong.", action = "openApp", target = appName)
        }

        val query = appName.trim().lowercase(Locale.ROOT)
        val aliasTarget = AppResolver.appAliases[query] ?: query
        val directPackage = preResolvedPackage?.takeIf { Policy.isValidPackageName(it) }
            ?: if (Policy.isValidPackageName(appName)) appName.trim()
            else if (Policy.isValidPackageName(aliasTarget)) aliasTarget else null

        // Periksa policy secara dini jika nama target sudah merupakan nama paket valid
        if (directPackage != null && !policyPrechecked) {
            val evalContext = context ?: try { serviceProvider()?.applicationContext ?: serviceProvider() } catch (_: Exception) { null }
            if (evalContext != null) {
                val earlyPolicyCheck = verifyPolicy("openApp", appName, directPackage, evalContext, details, taskId, stepId)
                if (earlyPolicyCheck != null) {
                    return earlyPolicyCheck.copy(action = "openApp", target = appName, packageName = directPackage)
                }
            } else if (Policy.isCoreHardBlocked(directPackage)) {
                val safePkg = Redactor.redact(directPackage)
                return ActionResult(
                    status = ActionStatus.REJECTED,
                    message = "Ditolak: Package $safePkg diblokir permanen oleh sistem keamanan (HardBlock).",
                    action = "openApp",
                    target = appName,
                    packageName = directPackage
                )
            }
        }

        return runGuardedActionResult(ToolRegistry.OPEN_APP) { service ->
            val pm = try {
                service.packageManager ?: context?.packageManager
            } catch (e: Exception) {
                Log.w(TAG, "PackageManager tidak dapat diakses", e)
                null
            } ?: return@runGuardedActionResult ActionResult(ActionStatus.FAILED, "PackageManager tidak tersedia.", action = "openApp", target = appName)
            val effectiveContext = context ?: service.applicationContext ?: service

            val targetPackage = directPackage ?: run {
                when (val resolution = MusicPlayerTargetResolver.resolveLaunchTarget(appName, pm)) {
                    is MusicPlayerTargetResolver.AppLaunchResolution.Resolved -> {
                        val policyViolation = verifyPolicy(
                            "openApp", appName, resolution.packageName, effectiveContext, details, taskId, stepId
                        )
                        if (policyViolation != null) {
                            return@runGuardedActionResult policyViolation.copy(
                                action = "openApp", target = appName, packageName = resolution.packageName
                            )
                        }
                        resolution.packageName
                    }
                    is MusicPlayerTargetResolver.AppLaunchResolution.Failed ->
                        return@runGuardedActionResult ActionResult(
                            ActionStatus.FAILED, resolution.message, action = "openApp", target = appName
                        )
                }
            }

            val launchIntent = pm.getLaunchIntentForPackage(targetPackage)
            if (launchIntent != null) {
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
                try {
                    service.startActivity(launchIntent)
                    ActionResult(ActionStatus.RESULT_UNKNOWN, "Aku belum bisa memastikan aplikasi sudah terbuka.", action = "openApp", target = appName, packageName = targetPackage)
                } catch (e: Exception) {
                    Log.e(TAG, "Gagal startActivity untuk $targetPackage", e)
                    ActionResult(ActionStatus.FAILED, "Gagal membuka aplikasi $appName: ${e.message}", action = "openApp", target = appName, packageName = targetPackage)
                }
            } else {
                ActionResult(ActionStatus.FAILED, "Tidak dapat membuat launch intent untuk $targetPackage", action = "openApp", target = appName, packageName = targetPackage)
            }
        } ?: ActionResult(ActionStatus.FAILED, "Service aksesibilitas tidak aktif atau mode bukan ON.", action = "openApp", target = appName)
    }

    companion object {
        private const val TAG = "ActionExecutor"
    }
}
