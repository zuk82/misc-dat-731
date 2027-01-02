package com.example.asu.executor

import android.content.Context
import android.os.SystemClock
import com.example.asu.accessibility.ASuAccessibilityService
import com.example.asu.discovery.*
import com.example.asu.discovery.AppResolver as DynamicResolver
import java.util.concurrent.atomic.AtomicBoolean

/** One local attempt. No persisted grant, automatic fallback or replay after an uncertain send. */
internal class LocalLaunch(
    private val context: Context,
    private val service: ASuAccessibilityService?,
    private val choices: Choices,
    private val recheck: (String) -> Boolean = { true },
    private val claim: (Handler) -> Boolean = { _ -> true },
    private val finalAuthorization: (String, Handler?) -> Boolean = { _, _ -> true }
) {
    var boundHandler: Handler? = null
        private set
    @Volatile var dispatchState: Dispatch = Dispatch.NONE
        private set
    private val claimed = AtomicBoolean()

    fun run(text: String, target: String, live: () -> Boolean, authorize: (String) -> ActionResult?): ActionResult {
        var pkg: String? = null
        fun result(status: ActionStatus, message: String) =
            ActionResult(status, message, ToolRegistry.OPEN_APP, target, pkg)
        fun stopped() = result(ActionStatus.REJECTED, "Permintaan dibatalkan atau izin sudah berubah.")
        fun unknown() = result(ActionStatus.RESULT_UNKNOWN, "Aku belum bisa memastikan aplikasinya sudah terbuka.")
        if (!claimed.compareAndSet(false, true)) return stopped()
        var planner: LaunchPlanner? = null
        try {
            if (!live()) return stopped()
            if (LocalRequests.clarification(text) != null) return stopped()
            val request = LocalRequests.parse(text) ?: LocalRequests.parse("Buka $target")
            if (request == null || request.purpose != Purpose.OPEN) {
                return result(ActionStatus.FAILED, "Sebutkan satu aplikasi yang ingin dibuka.")
            }
            val catalog = AndroidCatalog(context)
            fun resolve(): Resolution {
                val rows = catalog.visible()
                val resolver = DynamicResolver(Catalog { rows }, choices)
                val raw = resolver.resolve(request)
                // Preserve literal identities and conflicts before considering a host shorthand.
                if (request.quoted || request.name == null || raw.selected != null ||
                    raw.match !in setOf(Match.MISSING, Match.ABBREVIATION, Match.SUGGESTION)) return raw
                val alias = AppResolver.appAliases[request.name.orEmpty().lowercase()] ?: return raw
                val named = resolver.resolve(Request(text, Purpose.OPEN, Capability.LAUNCH, alias))
                return if (named.selected != null && raw.candidates.all { it == named.selected }) named else raw
            }
            val resolution = resolve()
            val selected = resolution.selected?.handler ?: return when {
                resolution.match == Match.MISSING ->
                    result(ActionStatus.FAILED, "Aplikasi tujuan belum terlihat. Periksa nama dan aksesnya.").copy(missingBeforeLaunch = true)
                else -> result(ActionStatus.FAILED, "Tujuan belum pasti. Sebutkan nama paket aplikasi yang dimaksud.")
            }
            val id = selected.component.pkg
            boundHandler = selected
            pkg = id
            if (!live()) return stopped()
            authorize(id)?.let { return it }
            if (!live()) return stopped()
            val observer = service?.let { AccessibilityForegroundObserver(it, live) }
            val finalGuard: () -> Boolean = {
                finalAuthorization(id, selected) && selected.isCurrentInstallation(context) &&
                    resolve().selected?.handler?.sameInstallation(selected) == true
            }
            val launch = LaunchPlanner(
                Goal.Open(id), AndroidCapabilityDiscovery(context),
                AndroidLaunchPort(context, observer) { LaunchBoundary.reached("launch"); finalGuard() },
                live, SystemClock::elapsedRealtime, requireApproval = false, bound = selected,
                beforeIssue = { recheck(id) && resolve().selected?.handler?.sameInstallation(selected) == true && live() &&
                    claim(selected) && selected.isCurrentInstallation(context) && finalGuard() },
                stillSelected = { live() && resolve().selected?.handler?.sameInstallation(selected) == true }
            )
            planner = launch
            launch.start()
            dispatchState = launch.dispatchState
            if (dispatchState == Dispatch.DISPATCHED) LaunchBoundary.reached("afterDispatch")
            if (launch.dispatchState == Dispatch.NONE) {
                return if (!live()) stopped() else result(ActionStatus.FAILED, "Tujuan atau akses berubah. Aplikasi tidak dibuka.")
            }
            if (service == null || launch.dispatchState != Dispatch.DISPATCHED) return unknown()
            // Worker thread only. A fresh observation may follow a slow Android transition.
            // A cold launch can outlive the first window transition. Inspect the same
            // receipt only, without another startActivity or an extra grant.
            val deadline = SystemClock.elapsedRealtime() + 3000L
            repeat(20) { poll ->
                if (SystemClock.elapsedRealtime() >= deadline) return unknown()
                if (!live()) return unknown()
                Thread.sleep(if (poll < 3) 80L else 160L)
                if (launch.inspect() == Phase.VERIFIED && launch.evidence == Evidence.TARGET_VISIBLE && resolve().selected?.handler?.sameInstallation(selected) == true && live()) {
                    return result(ActionStatus.SUCCEEDED, "Aplikasi tujuan terlihat aktif.")
                }
            }
            return unknown()
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return if (planner?.dispatchState == Dispatch.NONE || planner == null) stopped() else unknown()
        } catch (_: Exception) {
            return if (planner == null || planner.dispatchState == Dispatch.NONE)
                result(ActionStatus.FAILED, "Aku belum bisa memeriksa aplikasi tujuan.") else unknown()
        } finally {
            planner?.let { dispatchState = it.dispatchState }
        }
    }
}
