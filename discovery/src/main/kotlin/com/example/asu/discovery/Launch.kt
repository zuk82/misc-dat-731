package com.example.asu.discovery

import android.content.ComponentName
import android.content.Intent
import asu.sim.*
import asu.sim.Target

sealed class Goal(val pkg:String) {
    class Open(pkg:String):Goal(pkg)
    class Message(pkg:String,val recipient:String,val draft:String):Goal(pkg)
    class Play(pkg:String,val query:String?=null):Goal(pkg)
    class Search(pkg:String,val query:String):Goal(pkg)
    class Capture(pkg:String):Goal(pkg)
}
enum class Phase { PREPARING, UNAVAILABLE, APPROVAL, PROCESSING, UNPROVEN, OPENED_ONLY, VERIFIED, CANCELLED }
enum class WindowKind { APPLICATION, CHOOSER, PERMISSION_DIALOG, UNKNOWN }
enum class Dispatch { NONE, REQUESTED, DISPATCHED, UNCERTAIN }
enum class Evidence {
    NONE, TARGET_VISIBLE, WRONG_APP, SYSTEM_CHOOSER, PERMISSION_DIALOG, UNAVAILABLE, STALE,
    WRONG_ATTEMPT, INVALID_IDENTITY, ACCESS_LOST, UNCERTAIN
}
class Focus(val attempt:Receipt,val pkg:String,val uid:Int,val sampledAt:Long,val focused:Boolean,
            val kind:WindowKind=WindowKind.APPLICATION)

interface AndroidPort {
    fun launch(intent:Intent)
    fun foreground(attempt:Receipt):Focus?
}

/** One serialized launch attempt. All observations and now() use elapsedRealtime millis. */
class LaunchPlanner(val goal:Goal, private val scanner:AndroidCapabilityDiscovery,
                    private val port:AndroidPort, private val granted:()->Boolean,
                    private val now:()->Long, private val requireApproval:Boolean=true,
                    private val bound:Handler?=null,
                    private val beforeIssue:()->Boolean={true},
                    private val stillSelected:()->Boolean={true}) {
    private val target=Target(Task.OPEN_APP,"launcher")
    private lateinit var flow:Workflow
    private lateinit var selection:SimulationSelection
    private lateinit var ticket:Work
    private var pending:Receipt?=null
    private var issuedAt=0L
    private var stopObserving=false
    @Volatile private var cancelRequested=false
    internal fun requestCancel() { cancelRequested=true }
    private var busy=false
    @Volatile var phase=Phase.PREPARING
        private set
    @Volatile var dispatchState=Dispatch.NONE
        private set
    @Volatile var evidence=Evidence.NONE
        private set

    private fun move(next:Phase):Phase { phase=next; return next }
    private fun uncertain(reason:Evidence):Phase {
        evidence=reason
        return move(Phase.UNPROVEN)
    }
    @Synchronized private fun change(action:()->Phase):Phase {
        if(busy) return phase
        busy=true
        return try { action() } catch (_:RuntimeException) {
            if(pending==null) move(Phase.UNAVAILABLE) else uncertain(Evidence.UNAVAILABLE)
        } finally { busy=false }
    }

    private fun inventory(t:Target):Inventory {
        val raw=scanner.inventory(t,{granted()},selection)
        return Inventory(t,raw.api,raw.accessible,raw.entries.map {
            it.copy(proof=Outcome.APP_ACTIVE,policyApproval=requireApproval)
        },raw.validation,raw.confirmLive)
    }

    fun start():Phase = change {
        if(phase !in listOf(Phase.PREPARING,Phase.UNAVAILABLE)) return@change phase
        val snapshot=scanner.scan(target)
        val h=snapshot.handlers.singleOrNull { it.component.pkg==goal.pkg &&
            (bound==null || it.sameInstallation(bound)) }
            ?:return@change move(Phase.UNAVAILABLE)
        selection=SimulationSelection(snapshot,h)
        flow=Workflow(listOf(Step("open",target,explicit=h.component)))
        ticket=flow.plan("open",::inventory) ?:return@change move(Phase.UNAVAILABLE)
        when(ticket.route.gate) {
            Gate.APPROVAL -> move(Phase.APPROVAL)
            Gate.READY -> dispatch()
            else -> move(Phase.UNAVAILABLE)
        }
    }
    fun approve():Phase = change {
        if(phase!=Phase.APPROVAL) return@change phase
        if(flow.approve(ticket)) dispatch() else move(Phase.UNAVAILABLE)
    }
    private fun dispatch():Phase {
        if (!stillSelected()) return move(Phase.UNAVAILABLE)
        val receipt=flow.simulate(ticket,::inventory) ?:return move(Phase.UNAVAILABLE)
        val id=receipt.offer.id
        // Read the clock before final selection and revalidate the installed handler.
        issuedAt=now()
        // Pin the receipt to the exact component that was selected and authorized.
        if (id!=selection.handler.component || id.pkg!=goal.pkg ||
            (bound!=null && !bound.sameInstallation(selection.handler)) || !stillSelected() ||
            scanner.scan(target).handlers.none { it.sameInstallation(selection.handler) })
            return move(Phase.UNAVAILABLE)
        val intent=Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            .setComponent(ComponentName(id.pkg,id.activity)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        // Selection and clock callbacks may outlive an earlier grant. No callback before launch.
        if (!granted() || !beforeIssue()) {
            evidence=Evidence.ACCESS_LOST
            return move(Phase.UNAVAILABLE)
        }
        if(cancelRequested) return move(Phase.CANCELLED)
        pending=receipt
        dispatchState=Dispatch.REQUESTED
        move(Phase.PROCESSING)
        try {
            port.launch(intent)
            dispatchState=Dispatch.DISPATCHED
        } catch(_:RuntimeException) {
            dispatchState=Dispatch.UNCERTAIN
            return uncertain(Evidence.UNCERTAIN)
        }
        return phase
    }

    fun inspect():Phase = change {
        val r=pending ?:return@change phase
        if(stopObserving) return@change phase
        if(!granted()) return@change uncertain(Evidence.ACCESS_LOST)
        val f=port.foreground(r) ?:return@change uncertain(Evidence.UNAVAILABLE)
        if(f.attempt!==r) return@change uncertain(Evidence.WRONG_ATTEMPT)
        if(!f.focused) return@change uncertain(Evidence.UNCERTAIN)
        if(inventory(target).confirmLive?.invoke()!=true) return@change uncertain(Evidence.ACCESS_LOST)
        val time=now()
        if(time-issuedAt>30_000 || f.sampledAt<=issuedAt || f.sampledAt>time || time-f.sampledAt>2000)
            return@change uncertain(Evidence.STALE)
        when(f.kind) {
            WindowKind.CHOOSER -> return@change uncertain(Evidence.SYSTEM_CHOOSER)
            WindowKind.PERMISSION_DIALOG -> return@change uncertain(Evidence.PERMISSION_DIALOG)
            WindowKind.UNKNOWN -> return@change uncertain(Evidence.UNCERTAIN)
            WindowKind.APPLICATION -> Unit
        }
        if(r.offer.id!=selection.handler.component || f.pkg!=r.offer.id.pkg || f.pkg!=goal.pkg) return@change uncertain(Evidence.WRONG_APP)
        if(f.uid!=selection.handler.uid) return@change uncertain(Evidence.INVALID_IDENTITY)
        if(!flow.observe(Observation(r,target,r.offer.id,Outcome.APP_ACTIVE)) || !flow.complete())
            return@change uncertain(Evidence.UNCERTAIN)
        pending=null
        evidence=Evidence.TARGET_VISIBLE
        move(if(goal is Goal.Open) Phase.VERIFIED else Phase.OPENED_ONLY)
    }
    fun cancel():Phase {
        requestCancel()
        return finishCancellation()
    }
    private fun finishCancellation():Phase = change {
        if(pending!=null) {
            stopObserving=true
            return@change uncertain(Evidence.UNCERTAIN)
        }
        if(phase==Phase.APPROVAL) flow.cancel()
        if(phase in listOf(Phase.PREPARING,Phase.APPROVAL,Phase.UNAVAILABLE))
            move(Phase.CANCELLED) else phase
    }
}
