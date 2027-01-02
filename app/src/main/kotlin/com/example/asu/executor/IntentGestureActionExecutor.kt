package com.example.asu.executor

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.net.Uri
import android.os.Handler
import android.os.SystemClock
import android.os.Looper
import com.example.asu.core.DiagnosticLog as Log
import com.example.asu.accessibility.ASuAccessibilityService
import com.example.asu.policy.Redactor
import com.example.asu.observe.CameraOpaqueUiPolicy
import com.example.asu.observe.CameraCaptureEvidencePolicy
import com.example.asu.observe.CameraMediaStoreEvidence
import com.example.asu.observe.ScreenDigest
import com.example.asu.accessibility.ScreenObservationStore
import com.example.asu.accessibility.ScreenSnapshot

/**
 * Coordinate taps are accepted only when the point is the center of an actionable element
 * in a recent snapshot of the actual foreground package. A gesture coordinate cannot be
 * invented from screen dimensions or copied from a background window.
 */
internal fun isGroundedCoordinateTap(
    snapshot: ScreenSnapshot?,
    foregroundPackage: String,
    x: Int,
    y: Int,
    nowElapsedMs: Long = SystemClock.elapsedRealtime(),
    maxAgeMs: Long = 5_000L
): Boolean {
    if (snapshot == null || foregroundPackage.isBlank()) return false
    val age = nowElapsedMs - snapshot.capturedAtElapsedMs
    if (age !in 0L..maxAgeMs || !snapshot.packageName.equals(foregroundPackage, ignoreCase = true)) {
        return false
    }
    return snapshot.elements.any { element ->
        element.packageName.equals(foregroundPackage, ignoreCase = true) &&
            element.actionable &&
            element.right > element.left &&
            element.bottom > element.top &&
            element.centerX == x &&
            element.centerY == y
    }
}


/**
 * Outcome of asking Android which app should receive an ACTION_VIEW Intent. A chooser is
 * NOT the same as "no handler": it means the user's choice does not exist yet.
 */
internal sealed class UriHandlerResolution {
    /** Android resolved exactly one concrete application. */
    data class Resolved(val packageName: String) : UriHandlerResolution()

    /** Android offers a chooser/resolver, so the receiving app is not determined. */
    object ResolverRequired : UriHandlerResolution()

    /** No installed application can handle this Intent. */
    object NoHandler : UriHandlerResolution()
}

/**
 * Selection order for an implicit URI handler: an explicitly named app wins, then the
 * concrete app Android resolved for this Intent. A [UriHandlerResolution.ResolverRequired]
 * never falls back to the native-app hint, because Android asking the user to choose is
 * not a user preference. The hint is only considered when nothing handles the Intent.
 */
internal fun selectUriHandlerPackage(
    explicitPackage: String?,
    resolution: UriHandlerResolution,
    nativeHintPackage: String?
): String? = when {
    explicitPackage != null -> explicitPackage
    resolution is UriHandlerResolution.Resolved -> resolution.packageName
    resolution is UriHandlerResolution.NoHandler -> nativeHintPackage
    else -> null
}

/** Packages that host Android's chooser/resolver instead of a concrete handler. */
private val resolverPackages = setOf(
    "android",
    "com.android.internal.app",
    "com.android.intentresolver",
    "com.google.android.intentresolver"
)

/**
 * True only for a concrete application activity. A chooser/resolver result is Android
 * asking the user to pick an app, not a user preference, so it must never be pinned.
 */
internal fun isConcreteUriHandler(activityPackage: String?, activityName: String?): Boolean {
    if (activityPackage.isNullOrBlank()) return false
    if (activityPackage in resolverPackages) return false
    val name = activityName.orEmpty()
    return !name.contains("ResolverActivity") && !name.contains("ChooserActivity")
}

/**
 * Asks Android which app would receive [intent] using [PackageManager.MATCH_DEFAULT_ONLY],
 * so only the user's preferred/default handler can be returned. A resolver/chooser result
 * and "no handler at all" are reported separately: the first means the user must choose,
 * the second means no installed app can handle the Intent.
 */
internal fun resolveUriHandler(pm: PackageManager, intent: Intent): UriHandlerResolution {
    val resolved = try {
        pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
    } catch (_: Exception) {
        null
    }
    // A null resolution is ambiguous on its own. Any installed handler means Android
    // could not pick one, which is a chooser situation, not "no handler".
    val anyHandler = resolved != null || try {
        pm.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY).isNotEmpty()
    } catch (_: Exception) {
        true
    }
    return classifyUriResolution(resolved, anyHandler)
}

/**
 * Pure classification of an Android resolution result. Kept separate so the chooser and
 * no-handler cases can be tested without a PackageManager.
 */
internal fun classifyUriResolution(
    resolved: ResolveInfo?,
    anyHandlerInstalled: Boolean
): UriHandlerResolution {
    val info = resolved?.activityInfo
    if (info?.packageName != null && isConcreteUriHandler(info.packageName, info.name)) {
        return UriHandlerResolution.Resolved(info.packageName)
    }
    if (resolved != null) return UriHandlerResolution.ResolverRequired
    return if (anyHandlerInstalled) UriHandlerResolution.ResolverRequired else UriHandlerResolution.NoHandler
}

/** Installation identity captured immediately before URI authorization and dispatch. */
internal data class UriTargetSnapshot(
    val packageName: String,
    val activityName: String,
    val uid: Int,
    val version: Long,
    val firstInstalledAt: Long,
    val updatedAt: Long
)

/**
 * Revalidates the handler selected by Android at the last pre-dispatch boundary.
 * It is a guard, not a second selector: the package and activity remain the ones
 * chosen above, and a changed or disabled target fails closed.
 */
internal object UriTargetGuard {
    private data class LiveTarget(
        val activity: ActivityInfo,
        val application: ApplicationInfo,
        val info: PackageInfo
    )

    private fun live(context: Context, intent: Intent, packageName: String): LiveTarget? {
        val pm = context.packageManager
        val activity = try {
            pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo
        } catch (_: Exception) {
            null
        } ?: return null
        if (activity.packageName != packageName || !activity.enabled || !activity.exported) return null
        val activityName = activity.name?.takeIf { it.isNotBlank() } ?: return null
        if (!isConcreteUriHandler(activity.packageName, activityName)) return null
        val application = activity.applicationInfo ?: try {
            pm.getApplicationInfo(packageName, 0)
        } catch (_: Exception) {
            null
        } ?: return null
        if (application.packageName != packageName || !application.enabled ||
            application.flags and ApplicationInfo.FLAG_SUSPENDED != 0) return null
        val permission = activity.permission
        if (!permission.isNullOrBlank() &&
            context.checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) return null
        val info = try {
            pm.getPackageInfo(packageName, 0)
        } catch (_: Exception) {
            null
        } ?: return null
        if (info.packageName != packageName || info.applicationInfo?.uid != application.uid) return null
        return LiveTarget(activity, application, info)
    }

    fun capture(context: Context, intent: Intent, packageName: String): UriTargetSnapshot? {
        val live = live(context, intent, packageName) ?: return null
        return UriTargetSnapshot(
            packageName = packageName,
            activityName = live.activity.name,
            uid = live.application.uid,
            version = live.info.longVersionCode,
            firstInstalledAt = live.info.firstInstallTime,
            updatedAt = live.info.lastUpdateTime
        )
    }

    fun isCurrent(context: Context, intent: Intent, snapshot: UriTargetSnapshot): Boolean {
        if (snapshot.packageName.isBlank() || snapshot.activityName.isBlank()) return false
        val live = live(context, intent, snapshot.packageName) ?: return false
        return live.activity.name == snapshot.activityName &&
            live.application.uid == snapshot.uid &&
            live.info.longVersionCode == snapshot.version &&
            live.info.firstInstallTime == snapshot.firstInstalledAt &&
            live.info.lastUpdateTime == snapshot.updatedAt
    }
}

/**
 * Executes ACTION_VIEW intents (including explicit browser preference) and Accessibility gestures.
 * ModeGate, lock ownership, and package/task policy remain owned by ActionExecutor
 * and are injected as callbacks; this component owns only action-specific behavior.
 */
internal class IntentGestureActionExecutor(
    private val runGuarded: (String, (ASuAccessibilityService) -> ActionResult) -> ActionResult?,
    private val policyCheck: (
        String, String, String?, Context, String, String, String, String
    ) -> ActionResult?
) {
    private fun runGuardedActionResult(
        action: String,
        block: (ASuAccessibilityService) -> ActionResult
    ): ActionResult? = runGuarded(action, block)

    private fun verifyPolicy(
        action: String,
        target: String,
        packageName: String?,
        context: Context,
        details: String,
        taskId: String,
        stepId: String,
        riskContext: String
    ): ActionResult? = policyCheck(action, target, packageName, context, details, taskId, stepId, riskContext)

    fun executeOpenUri(
        rawUri: String,
        context: Context,
        details: String = "",
        taskId: String = "",
        stepId: String = "",
        riskContext: String = ""
    ): ActionResult {
        val admission = com.example.asu.ExecutionControl.ticket(context)
        val safeUri = IntentUriPolicy.normalize(rawUri)
            ?: return ActionResult(
                ActionStatus.REJECTED,
                "URI ditolak: format kosong, tidak valid, atau skemanya tidak aman.",
                action = ToolRegistry.OPEN_URI,
                target = Redactor.redact(rawUri).take(300)
            )

        return runGuardedActionResult(ToolRegistry.OPEN_URI) { service ->
            val effectiveContext = context.applicationContext ?: context
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(safeUri))
                .addCategory(Intent.CATEGORY_BROWSABLE)

            val explicitApp = UriHandlerPreference.requestedApp(details, riskContext)
            val explicitResolution = explicitApp?.let { AppResolver.resolveAppTarget(it, effectiveContext) }
            when (explicitResolution) {
                is AppResolution.Ambiguous -> {
                    val candidates = explicitResolution.candidates.joinToString("; ") {
                        "${it.label} (${it.packageName})"
                    }
                    return@runGuardedActionResult ActionResult(
                        ActionStatus.FAILED,
                        "Saya menemukan beberapa aplikasi dengan nama yang sama untuk '$explicitApp': $candidates. " +
                            "Aplikasi mana yang ingin digunakan? Sebutkan nama atau paketnya.",
                        action = ToolRegistry.OPEN_URI,
                        target = safeUri
                    )
                }
                is AppResolution.NotFound -> return@runGuardedActionResult ActionResult(
                    ActionStatus.FAILED,
                    "Aplikasi yang diminta ('$explicitApp') tidak ditemukan. aSu tidak mengalihkan URL ke aplikasi lain.",
                    action = ToolRegistry.OPEN_URI,
                    target = safeUri
                )
                else -> Unit
            }
            val explicitPackage = (explicitResolution as? AppResolution.Resolved)?.packageName
            if (explicitPackage != null && !isPackageInstalled(effectiveContext, explicitPackage)) {
                return@runGuardedActionResult ActionResult(
                    ActionStatus.FAILED,
                    "Aplikasi yang diminta ('$explicitApp') tidak ditemukan. aSu tidak mengalihkan URL ke aplikasi lain.",
                    action = ToolRegistry.OPEN_URI,
                    target = safeUri
                )
            }
            val explicitHandler = explicitPackage?.let { packageName ->
                val explicitIntent = Intent(Intent.ACTION_VIEW, Uri.parse(safeUri))
                    .addCategory(Intent.CATEGORY_BROWSABLE)
                    .setPackage(packageName)
                try {
                    effectiveContext.packageManager
                        .queryIntentActivities(explicitIntent, PackageManager.MATCH_DEFAULT_ONLY)
                        .firstOrNull { it.activityInfo?.packageName == packageName }
                } catch (_: Exception) {
                    null
                }
            }
            if (explicitApp != null && explicitHandler == null) {
                return@runGuardedActionResult ActionResult(
                    ActionStatus.FAILED,
                    "Aplikasi '$explicitApp' ditemukan tetapi tidak mendukung URI ini. aSu tidak memakai aplikasi lain sebagai pengganti.",
                    action = ToolRegistry.OPEN_URI,
                    target = safeUri,
                    packageName = explicitPackage
                )
            }
            // An explicitly named browser wins over native-app/default-handler preference.
            val preferredPackage = preferredPackageForUri(safeUri)
            val preferredHandler = preferredPackage?.let { packageName ->
                val explicitIntent = Intent(Intent.ACTION_VIEW, Uri.parse(safeUri))
                    .addCategory(Intent.CATEGORY_BROWSABLE)
                    .setPackage(packageName)
                try {
                    effectiveContext.packageManager
                        .queryIntentActivities(explicitIntent, PackageManager.MATCH_DEFAULT_ONLY)
                        .firstOrNull { it.activityInfo?.packageName == packageName }
                } catch (_: Exception) {
                    null
                }
            }
            // The app Android actually resolves for this Intent is the user's default and
            // outranks the built-in native-app hint. A chooser means no choice exists yet,
            // so it never falls back to the hint or to an arbitrary package.
            val resolution = resolveUriHandler(effectiveContext.packageManager, intent)
            val targetPackage = selectUriHandlerPackage(
                explicitPackage = explicitHandler?.activityInfo?.packageName,
                resolution = resolution,
                nativeHintPackage = preferredHandler?.activityInfo?.packageName
            ) ?: return@runGuardedActionResult ActionResult(
                ActionStatus.FAILED,
                when (resolution) {
                    is UriHandlerResolution.ResolverRequired ->
                        "Android meminta pemilihan aplikasi untuk URI ini. aSu tidak memilih aplikasi secara otomatis; pilih atau tetapkan aplikasi default terlebih dahulu."
                    else ->
                        "Tidak ada aplikasi terpasang yang dapat menangani URI ini."
                },
                action = ToolRegistry.OPEN_URI,
                target = safeUri
            )
            // Pin the selected handler and capture its live identity before the policy
            // decision, then recheck immediately before dispatch. This is not a fallback
            // selector: a changed target fails closed instead of being replaced.
            val targetIntent = Intent(Intent.ACTION_VIEW, Uri.parse(safeUri))
                .addCategory(Intent.CATEGORY_BROWSABLE)
                .setPackage(targetPackage)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val targetSnapshot = UriTargetGuard.capture(effectiveContext, targetIntent, targetPackage)
                ?: return@runGuardedActionResult ActionResult(
                    ActionStatus.FAILED,
                    "Aplikasi tujuan tidak aktif, tidak diekspor, izin OS tidak tersedia, atau identitasnya tidak sah. aSu tidak mengalihkan URL ke aplikasi lain.",
                    action = ToolRegistry.OPEN_URI,
                    target = safeUri,
                    packageName = targetPackage
                )
            val policyResult = verifyPolicy(
                ToolRegistry.OPEN_URI, safeUri, targetPackage, effectiveContext, details, taskId, stepId, riskContext
            )
            if (policyResult != null) {
                return@runGuardedActionResult policyResult.copy(action = ToolRegistry.OPEN_URI, target = safeUri)
            }
            if (!UriTargetGuard.isCurrent(effectiveContext, targetIntent, targetSnapshot) ||
                !com.example.asu.ExecutionControl.valid(effectiveContext, admission)) {
                return@runGuardedActionResult ActionResult(
                    ActionStatus.FAILED,
                    "Identitas atau izin aplikasi tujuan berubah sebelum dikirim. aSu tidak mengirim URL dan tidak memilih pengganti.",
                    action = ToolRegistry.OPEN_URI,
                    target = safeUri,
                    packageName = targetPackage
                )
            }
            try {
                service.startActivity(targetIntent)
                ActionResult(
                    ActionStatus.SUCCEEDED,
                    "URI diserahkan ke aplikasi tujuan. Ini membuktikan aplikasi dibuka, bukan bahwa pesan/formulir telah dikirim.",
                    action = ToolRegistry.OPEN_URI,
                    target = safeUri,
                    packageName = targetPackage
                )
            } catch (e: ActivityNotFoundException) {
                ActionResult(
                    ActionStatus.FAILED,
                    "Aplikasi tujuan tidak lagi tersedia untuk URI ini.",
                    action = ToolRegistry.OPEN_URI,
                    target = safeUri,
                    packageName = targetPackage
                )
            } catch (e: Exception) {
                Log.w(TAG, "URI_ACTIVITY_LAUNCH_FAILED")
                ActionResult(
                    ActionStatus.FAILED,
                    "Gagal membuka URI melalui aplikasi tujuan.",
                    action = ToolRegistry.OPEN_URI,
                    target = safeUri,
                    packageName = targetPackage
                )
            }
        } ?: ActionResult(
            ActionStatus.FAILED,
            "Layanan Aksesibilitas aSu tidak aktif atau mode tidak mengizinkan tindakan.",
            action = ToolRegistry.OPEN_URI,
            target = safeUri
        )
    }

    private fun isPackageInstalled(context: Context, packageName: String): Boolean =
        try {
            context.packageManager.getPackageInfo(packageName, 0)
            true
        } catch (_: Exception) {
            false
        }

    private fun preferredPackageForUri(rawUri: String): String? {
        val host = try { Uri.parse(rawUri).host?.lowercase(java.util.Locale.ROOT) } catch (_: Exception) { null }
        return when (host) {
            "youtube.com", "www.youtube.com", "m.youtube.com", "youtu.be" ->
                "com.google.android.youtube"
            "music.youtube.com" -> "com.google.android.apps.youtube.music"
            else -> null
        }
    }

    fun executeTapAt(
        target: String,
        context: Context,
        taskId: String = "",
        stepId: String = "",
        riskContext: String = "",
        onAsyncResult: ((ActionResult) -> Unit)? = null
    ): ActionResult {
        return runGuardedActionResult(ToolRegistry.TAP_AT) { service ->
            val metrics = service.resources.displayMetrics
            val root = try { service.rootInActiveWindow } catch (_: Exception) { null }
            val activePackageName = try { root?.packageName?.toString()?.takeIf { it.isNotBlank() } }
                catch (_: Exception) { null }
            val cameraShutterTap = target.trim().equals(
                CameraOpaqueUiPolicy.SHUTTER_TARGET, ignoreCase = true
            )
            // Resolve the opaque shutter against the same fresh Accessibility snapshot
            // that identifies the foreground app. rootInActiveWindow can temporarily refer
            // to a different overlay/window than the published foreground observation.
            val cameraObservationToken = if (cameraShutterTap) {
                ScreenObservationStore.requestObservation().also { service.captureScreenNow() }
            } else null
            val cameraBefore = cameraObservationToken?.let {
                ScreenObservationStore.latestAfter(it)
            }
            val packageName = cameraBefore?.packageName
                ?: activePackageName
                ?: ScreenObservationStore.latest()?.packageName
            val cameraDigest = cameraBefore?.let {
                ScreenDigest(it.packageName, it.lines, it.elements)
            } ?: ScreenDigest(packageName.orEmpty(), emptyList())
            val cameraPoint = when {
                cameraShutterTap && cameraBefore == null -> null
                cameraShutterTap -> CameraOpaqueUiPolicy.resolveTap(
                    cameraDigest, target, riskContext, metrics.widthPixels, metrics.heightPixels,
                    supportedPackages = CameraOpaqueUiPolicy.supportedCameraPackages(context)
                )
                else -> CameraOpaqueUiPolicy.resolveTap(
                    cameraDigest, target, riskContext, metrics.widthPixels, metrics.heightPixels
                )
            }
            val gesture = cameraPoint?.let { GestureRequest.Tap(it.x.toFloat(), it.y.toFloat()) }
                ?: if (target.trim().equals(CameraOpaqueUiPolicy.SHUTTER_TARGET, ignoreCase = true)) null
                else GestureRequestParser.parseTap(target, metrics.widthPixels, metrics.heightPixels)
            if (gesture == null) {
                return@runGuardedActionResult ActionResult(
                    ActionStatus.REJECTED,
                    "Target tap tidak valid. Preview kamera tanpa teks hanya menerima target cameraShutter pada paket kamera yang dikenal dan permintaan foto eksplisit.",
                    action = ToolRegistry.TAP_AT, target = target, packageName = packageName
                )
            }
            if (!cameraShutterTap) {
                val tap = gesture as? GestureRequest.Tap
                if (tap != null && ScreenObservationStore.isInsideUncertainCoordinateTap(
                        foregroundPackage = activePackageName.orEmpty(),
                        x = tap.x.toInt(),
                        y = tap.y.toInt()
                    )
                ) {
                    return@runGuardedActionResult ActionResult(
                        ActionStatus.REJECTED,
                        "Tap ditolak: elemen pada area ini memiliki aksi sebelumnya dengan hasil belum pasti. aSu harus INSPECT dan merekonsiliasi keadaan layar sebelum mengetuk area yang sama.",
                        action = ToolRegistry.TAP_AT,
                        target = target,
                        packageName = packageName
                    )
                }
                val snapshot = ScreenObservationStore.latest()
                val grounded = tap != null && isGroundedCoordinateTap(
                    snapshot = snapshot,
                    foregroundPackage = activePackageName.orEmpty(),
                    x = tap.x.toInt(),
                    y = tap.y.toInt()
                )
                if (!grounded) {
                    return@runGuardedActionResult ActionResult(
                        ActionStatus.REJECTED,
                        "Koordinat tap tidak cocok dengan pusat elemen interaktif pada observasi foreground terbaru. aSu tidak menjalankan tap berdasarkan tebakan; amati layar lagi.",
                        action = ToolRegistry.TAP_AT,
                        target = target,
                        packageName = packageName
                    )
                }
            }
            val policyResult = verifyPolicy(
                ToolRegistry.TAP_AT, target, packageName, context, "", taskId, stepId, riskContext
            )
            if (policyResult != null) return@runGuardedActionResult policyResult.copy(action = ToolRegistry.TAP_AT, target = target)

            val cameraBeforePackage = cameraBefore?.packageName
            val cameraBeforeLines = cameraBefore?.lines.orEmpty()
            // Baseline MediaStore sebelum rana ditekan: bukti foto tersimpan tidak
            // bergantung pada node teks baru yang sering absen di preview kamera opaque.
            val mediaEvidenceContext = context.applicationContext ?: context
            val shutterEpochMs = System.currentTimeMillis()
            // Bukti terkuat bila ada: URI output yang aSu sediakan untuk intent kamera
            // (EXTRA_OUTPUT). Pada alur tap rana saat ini nilainya null; korelasi
            // kemudian jatuh ke metadata waktu + kepemilikan yang dapat dipercaya.
            val expectedOutputId: Long? = null
            val mediaBaseline: CameraMediaStoreEvidence.ImageBaseline? = if (cameraShutterTap) {
                CameraMediaStoreEvidence.captureBaseline(mediaEvidenceContext)
            } else null

            val accepted = service.dispatchTapGesture(gesture.x, gesture.y) { completed ->
                if (!completed) {
                    onAsyncResult?.invoke(
                        ActionResult(
                            ActionStatus.FAILED,
                            "Android membatalkan gesture tap sebelum selesai.",
                            action = ToolRegistry.TAP_AT,
                            target = target,
                            packageName = packageName
                        )
                    )
                } else if (cameraShutterTap) {
                    // Wait for the camera's post-shutter UI event, then demand a new
                    // MediaStore row. A preview/review/"foto terakhir" label only
                    // schedules the follow-up observation; it never proves a new file,
                    // because it can describe an older photo. Gesture completion alone
                    // is not proof that a photo was captured or stored.
                    Handler(Looper.getMainLooper()).postDelayed({
                        val afterToken = ScreenObservationStore.requestObservation()
                        service.captureScreenNow()
                        val after = ScreenObservationStore.latestAfter(afterToken)
                        val followUpScheduled = CameraCaptureEvidencePolicy.hasFollowUpCaptureSignal(
                            beforePackage = cameraBeforePackage,
                            beforeLines = cameraBeforeLines,
                            afterPackage = after?.packageName,
                            afterLines = after?.lines.orEmpty()
                        )
                        if (followUpScheduled) {
                            Log.i(TAG, "CAMERA_PREVIEW_TEXT_ONLY_SCHEDULES_FOLLOW_UP_OBSERVATION")
                        }
                        // Provider error / denied read permission: never treat as an
                        // empty gallery. Report RESULT_UNKNOWN instead of success.
                        if (mediaBaseline == null || mediaBaseline is CameraMediaStoreEvidence.ImageBaseline.Unavailable) {
                            val permissionHint =
                                if (!CameraMediaStoreEvidence.hasReadImagesPermission(mediaEvidenceContext)) {
                                    " Berikan izin baca galeri (foto & gambar) pada aSu agar hasil tombol rana dapat dibuktikan dari MediaStore."
                                } else {
                                    " Provider MediaStore tidak dapat dibaca saat ini, sehingga hasil rana tidak dapat dipastikan."
                                }
                            onAsyncResult?.invoke(
                                ActionResult(
                                    ActionStatus.RESULT_UNKNOWN,
                                    "Gesture rana selesai, tetapi baseline MediaStore tidak tersedia (izin ditolak atau provider gagal). Status RESULT_UNKNOWN; aSu tidak menganggap galeri kosong dan tidak mengklaim foto tersimpan." + permissionHint,
                                    action = ToolRegistry.TAP_AT,
                                    target = target,
                                    packageName = after?.packageName ?: packageName
                                )
                            )
                            return@postDelayed
                        }
                        // Preview kamera opaque sering tidak mengekspos node teks baru
                        // setelah bidikan; MediaStore adalah bukti menentukan yang tidak
                        // bergantung OEM. Polling berjalan di thread latar dan tidak
                        // pernah mengklaim sukses tanpa baris gambar baru yang benar-benar
                        // dapat dikorelasikan dengan waktu aksi (bukan sekadar _ID lebih besar).
                        CameraMediaStoreEvidence.evidenceExecutor.execute {
                            val correlation = CameraMediaStoreEvidence.pollForCapture(
                                baseline = mediaBaseline,
                                actionEpochMs = shutterEpochMs,
                                expectedOutputId = expectedOutputId,
                                probe = CameraMediaStoreEvidence.CandidateProbe { baseline, _, _ ->
                                    // Exception provider dibiarkan naik; pollForCapture
                                    // memetakannya ke Unavailable (bukan galeri kosong).
                                    CameraMediaStoreEvidence.queryCandidates(mediaEvidenceContext, baseline)
                                }
                            )
                            Handler(Looper.getMainLooper()).post {
                                when (correlation) {
                                    is CameraMediaStoreEvidence.CaptureCorrelation.Correlated -> {
                                        val candidate = correlation.candidate
                                        val observedAt = System.currentTimeMillis()
                                        val typedEvidence = CameraMediaStoreEvidence.toActionEvidence(
                                            taskId = taskId,
                                            stepId = stepId,
                                            actionAt = shutterEpochMs,
                                            observedAt = observedAt,
                                            correlation = correlation
                                        )
                                        onAsyncResult?.invoke(
                                            ActionResult(
                                                ActionStatus.SUCCEEDED,
                                                "MediaStore mencatat gambar baru (id " + candidate.id + ") yang dikorelasikan dengan waktu rana; foto terbukti tersimpan di galeri.",
                                                action = ToolRegistry.TAP_AT,
                                                target = target,
                                                packageName = after?.packageName ?: packageName,
                                                evidence = typedEvidence
                                            )
                                        )
                                    }
                                    CameraMediaStoreEvidence.CaptureCorrelation.Ambiguous -> {
                                        onAsyncResult?.invoke(
                                            ActionResult(
                                                ActionStatus.RESULT_UNKNOWN,
                                                "Gesture rana selesai, tetapi ada lebih dari satu kandidat foto baru di MediaStore dalam rentang waktu aksi, sehingga atribusi tidak dapat dipastikan. Status RESULT_UNKNOWN; aSu tidak mengklaim sukses atau menekan rana ulang.",
                                                action = ToolRegistry.TAP_AT,
                                                target = target,
                                                packageName = after?.packageName ?: packageName
                                            )
                                        )
                                    }
                                    CameraMediaStoreEvidence.CaptureCorrelation.Unavailable -> {
                                        onAsyncResult?.invoke(
                                            ActionResult(
                                                ActionStatus.RESULT_UNKNOWN,
                                                "Gesture rana selesai, tetapi kandidat foto di MediaStore tidak dapat dibaca (provider gagal). Status RESULT_UNKNOWN; aSu tidak menganggap galeri kosong dan tidak mengklaim foto tersimpan.",
                                                action = ToolRegistry.TAP_AT,
                                                target = target,
                                                packageName = after?.packageName ?: packageName
                                            )
                                        )
                                    }
                                    CameraMediaStoreEvidence.CaptureCorrelation.NotCorrelated -> {
                                        val permissionHint =
                                            if (!CameraMediaStoreEvidence.hasReadImagesPermission(mediaEvidenceContext)) {
                                                " Berikan izin baca galeri (foto & gambar) pada aSu agar hasil tombol rana dapat dibuktikan dari MediaStore."
                                            } else ""
                                        onAsyncResult?.invoke(
                                            ActionResult(
                                                ActionStatus.RESULT_UNKNOWN,
                                                "Gesture rana selesai, tetapi tidak ditemukan gambar baru di MediaStore yang dapat dikorelasikan dengan aksi bahwa foto berhasil diambil atau disimpan. Teks pratinjau/review bukan bukti file baru. Status RESULT_UNKNOWN; aSu tidak akan mengklaim sukses atau menekan rana ulang." + permissionHint,
                                                action = ToolRegistry.TAP_AT,
                                                target = target,
                                                packageName = after?.packageName ?: packageName
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    }, 700L)
                } else {
                    onAsyncResult?.invoke(
                        ActionResult(
                            ActionStatus.SUCCEEDED,
                            "Android Accessibility melaporkan gesture tap selesai; perubahan aplikasi tetap perlu diverifikasi.",
                            action = ToolRegistry.TAP_AT,
                            target = target,
                            packageName = packageName
                        )
                    )
                }
            }
            if (!accepted) {
                ActionResult(
                    ActionStatus.FAILED,
                    "Android tidak menerima gesture tap.",
                    action = ToolRegistry.TAP_AT,
                    target = target,
                    packageName = packageName
                )
            } else {
                ActionResult(
                    ActionStatus.DISPATCHED,
                    "Gesture tap diterima Android; menunggu callback penyelesaian dan verifikasi layar.",
                    action = ToolRegistry.TAP_AT,
                    target = target,
                    packageName = packageName
                )
            }
        } ?: ActionResult(ActionStatus.FAILED, "Layanan Aksesibilitas aSu tidak aktif.", action = ToolRegistry.TAP_AT, target = target)
    }

    fun executeSwipe(
        target: String,
        details: String,
        context: Context,
        taskId: String = "",
        stepId: String = "",
        riskContext: String = "",
        onAsyncResult: ((ActionResult) -> Unit)? = null
    ): ActionResult {
        return runGuardedActionResult(ToolRegistry.SWIPE) { service ->
            val metrics = service.resources.displayMetrics
            val gesture = GestureRequestParser.parseSwipe(target, details, metrics.widthPixels, metrics.heightPixels)
                ?: return@runGuardedActionResult ActionResult(
                    ActionStatus.REJECTED,
                    "Arah/koordinat swipe atau durasi gesture tidak valid.",
                    action = ToolRegistry.SWIPE,
                    target = target
                )
            val root = try { service.rootInActiveWindow } catch (_: Exception) { null }
            val packageName = try { root?.packageName?.toString() } catch (_: Exception) { null }
            val policyResult = verifyPolicy(
                ToolRegistry.SWIPE, target, packageName, context, details, taskId, stepId, riskContext
            )
            if (policyResult != null) return@runGuardedActionResult policyResult.copy(action = ToolRegistry.SWIPE, target = target)

            val accepted = service.dispatchSwipeGesture(
                gesture.startX,
                gesture.startY,
                gesture.endX,
                gesture.endY,
                gesture.durationMs
            ) { completed ->
                onAsyncResult?.invoke(
                    ActionResult(
                        if (completed) ActionStatus.SUCCEEDED else ActionStatus.FAILED,
                        if (completed) "Android Accessibility melaporkan swipe selesai; tampilan hasil harus tetap diamati."
                        else "Android membatalkan gesture swipe sebelum selesai.",
                        action = ToolRegistry.SWIPE,
                        target = target,
                        packageName = packageName
                    )
                )
            }
            if (!accepted) {
                ActionResult(
                    ActionStatus.FAILED,
                    "Android tidak menerima gesture swipe.",
                    action = ToolRegistry.SWIPE,
                    target = target,
                    packageName = packageName
                )
            } else {
                ActionResult(
                    ActionStatus.DISPATCHED,
                    "Gesture swipe diterima Android; menunggu callback penyelesaian dan observasi layar.",
                    action = ToolRegistry.SWIPE,
                    target = target,
                    packageName = packageName
                )
            }
        } ?: ActionResult(ActionStatus.FAILED, "Layanan Aksesibilitas aSu tidak aktif.", action = ToolRegistry.SWIPE, target = target)
    }

    companion object {
        private const val TAG = "IntentGestureExecutor"
    }
}
