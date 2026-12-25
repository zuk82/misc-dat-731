package com.example.asu.discovery

import android.content.Context
import android.os.SystemClock

enum class Stage(val message:String) {
    UNDERSTANDING("Memahami permintaan"),
    RESOLVING("Mencari aplikasi yang tersedia"),
    SELECTING("Meninjau pilihan aplikasi"),
    CLARIFY("Pilih aplikasi yang dimaksud"),
    AUTHORIZE("Izinkan membuka aplikasi ini?"),
    OPENING("Meminta aplikasi dibuka"),
    VERIFYING("Memeriksa aplikasi yang aktif"),
    PARTIAL("Aplikasi aktif. Tujuan lanjutan belum terverifikasi."),
    VERIFIED("Aplikasi terlihat aktif"),
    UNKNOWN("Hasil belum dapat dipastikan"),
    CANCELLED("Dibatalkan sebelum peluncuran"),
    FAILED("Aplikasi tidak tersedia atau akses berubah")
}

data class UiState(
    val stage:Stage,
    val candidates:List<Handler> = emptyList(),
    val chosen:Handler? = null,
    val dispatch:Dispatch = Dispatch.NONE,
    val evidence:Evidence = Evidence.NONE,
    val message:String = stage.message
)

/** A capability for opening only. No method in this interface can authorize a side effect. */
fun interface LaunchAccess { fun mayOpen(request:Request, app:Handler):Boolean }

class AppSession(
    val request:Request, private val resolver:AppResolver, private val scanner:AndroidCapabilityDiscovery,
    private val port:AndroidPort, private val access:LaunchAccess,
    private val clock:()->Long = SystemClock::elapsedRealtime,
    private val requireApproval:Boolean = request.purpose==Purpose.MESSAGE || request.purpose==Purpose.CAPTURE
) {
    companion object {
        fun android(context:Context, request:Request, access:LaunchAccess,
                    choices:Choices, observer:ForegroundObserver?=null):AppSession =
            AppSession(request,AppResolver(AndroidCatalog(context),choices),AndroidCapabilityDiscovery(context),
                AndroidLaunchPort(context,observer),access)
    }

    @Volatile var state=UiState(Stage.UNDERSTANDING)
        private set
    @Volatile var options:List<Candidate> = emptyList()
        private set
    @Volatile private var active:LaunchPlanner?=null
    @Volatile private var cancelRequested=false
    private var explicit=false
    private var busy=false
    val goal:Goal? @Synchronized get()=active?.goal
    private fun publish(value:UiState):UiState { state=value; return value }

    @Synchronized private fun transition(block:()->UiState):UiState {
        if(busy) return state
        busy=true
        return try { block() } catch (_:RuntimeException) {
            val d=active?.dispatchState ?: Dispatch.NONE
            publish(state.copy(stage=if(d==Dispatch.NONE) Stage.FAILED else Stage.UNKNOWN,
                dispatch=d,message="Tidak dapat memeriksa akses atau hasil"))
        } finally { busy=false }
    }

    // A structured planner can refine an ambiguous name, but cannot redirect
    // a locally understood request or change the operation being authorized.
    private fun agreesWithOriginal(h:Handler):Boolean {
        val local=LocalRequests.parse(request.original) ?: return true
        if(local==request) return true
        if(local.purpose!=request.purpose || local.payload!=request.payload ||
            local.recipient!=request.recipient || local.query!=request.query ||
            local.conflictingSearchTarget!=request.conflictingSearchTarget) return false
        val intended=resolver.resolve(local)
        return if(explicit) intended.candidates.any { it.handler==h }
            else intended.selected?.handler==h
    }

    fun start():UiState=transition {
        if(state.stage!=Stage.UNDERSTANDING) return@transition state
        publish(UiState(Stage.RESOLVING))
        val result=resolver.resolve(request)
        options=java.util.Collections.unmodifiableList(result.candidates.toList())
        val ids=java.util.Collections.unmodifiableList(options.map { it.handler })
        publish(UiState(Stage.SELECTING,ids))
        when {
            request.conflictingSearchTarget!=null -> publish(UiState(Stage.CLARIFY,
                message="Sebutkan satu aplikasi tujuan pencarian."))
            ids.isEmpty() -> publish(UiState(Stage.FAILED,
                message="Aplikasi tidak terlihat atau akses berubah. Sebutkan aplikasi lain."))
            result.selected==null -> {
                val message=when(result.match) {
                    Match.CONFLICT -> "Ada beberapa identitas yang cocok. Pilih aplikasi."
                    Match.STALE -> "Pilihan lama berubah. Pilih aplikasi kembali."
                    Match.SUGGESTION -> "Target belum pasti. Pilih alternatif atau batalkan."
                    else -> Stage.CLARIFY.message
                }
                publish(UiState(Stage.CLARIFY,ids,message=message))
            }
            else -> prepare(result.selected.handler)
        }
    }

    fun choose(handler:Handler):UiState=transition {
        if(state.stage!=Stage.CLARIFY || handler !in state.candidates) return@transition state
        explicit=true
        prepare(handler)
    }

    private fun prepare(h:Handler):UiState {
        if (!agreesWithOriginal(h)) return publish(UiState(Stage.FAILED,state.candidates))
        val pkg=h.component.pkg
        val goal=when(request.purpose) {
            Purpose.OPEN -> Goal.Open(pkg)
            Purpose.MESSAGE -> Goal.Message(pkg,requireNotNull(request.recipient),requireNotNull(request.payload))
            Purpose.PLAY -> Goal.Play(pkg,request.query)
            Purpose.SEARCH -> Goal.Search(pkg,requireNotNull(request.query))
            Purpose.CAPTURE -> Goal.Capture(pkg)
        }
        val planner=LaunchPlanner(goal,scanner,port,{ access.mayOpen(request,h) },clock,requireApproval,h) {
            // Re-evaluate defaults and ambiguity at the dispatch boundary only.
            // The scanner then checks handler identity and live access before issue.
            val live=resolver.resolve(request)
            agreesWithOriginal(h) && (if(explicit) live.candidates.any { it.handler==h }
                else live.selected?.handler==h)
        }
        active=planner
        if(cancelRequested) return publish(UiState(Stage.CANCELLED))
        publish(UiState(Stage.OPENING,state.candidates,h))
        return render(planner,planner.start())
    }

    fun approveOpen():UiState=transition {
        if(state.stage!=Stage.AUTHORIZE) return@transition state
        val planner=checkNotNull(active)
        publish(UiState(Stage.OPENING,state.candidates,state.chosen))
        render(planner,planner.approve())
    }
    fun inspect():UiState=transition {
        if(state.stage!=Stage.VERIFYING && state.stage!=Stage.UNKNOWN) return@transition state
        val planner=checkNotNull(active)
        render(planner,planner.inspect())
    }
    fun cancel():UiState {
        // Signal before waiting on transition, including reentrant clock/access callbacks.
        cancelRequested=true
        active?.requestCancel()
        return transition {
            val planner=active
            if(state.stage in setOf(Stage.FAILED,Stage.VERIFIED,Stage.PARTIAL,Stage.CANCELLED)) state
            else if(planner==null) publish(UiState(Stage.CANCELLED))
            else render(planner,planner.cancel())
        }
    }

    private fun render(p:LaunchPlanner,phase:Phase):UiState {
        val stage=when(phase) {
            Phase.PREPARING -> Stage.SELECTING
            Phase.APPROVAL -> Stage.AUTHORIZE
            Phase.PROCESSING -> Stage.VERIFYING
            Phase.UNAVAILABLE -> Stage.FAILED
            Phase.UNPROVEN -> Stage.UNKNOWN
            Phase.OPENED_ONLY -> Stage.PARTIAL
            Phase.VERIFIED -> Stage.VERIFIED
            Phase.CANCELLED -> Stage.CANCELLED
        }
        val msg=when(p.evidence) {
            Evidence.SYSTEM_CHOOSER -> "Pemilih aplikasi sedang tampil"
            Evidence.PERMISSION_DIALOG -> "Dialog izin sedang tampil"
            Evidence.WRONG_APP -> "Aplikasi lain sedang aktif"
            Evidence.STALE -> "Bukti tidak cukup baru"
            Evidence.UNAVAILABLE -> "Pengamatan aplikasi aktif tidak tersedia"
            Evidence.ACCESS_LOST -> "Akses atau identitas aplikasi berubah"
            else -> stage.message
        }
        return publish(UiState(stage,state.candidates,state.chosen,p.dispatchState,p.evidence,msg))
    }
}
