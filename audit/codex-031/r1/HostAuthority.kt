package com.example.asu.core

import java.io.File
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors

/** Same OS lease and same offer state as the app. A host pipe does not exercise Android Binder. */
fun main(args:Array<String>) {
    val wins=ProcessLease.acquire(File(args[0]))
    println("lease=$wins")
    if (!wins || args[1]=="probe") return
    val turn=DeliveryAuthority.window()!!
    val offer=turn.arm()!!
    println("armed")
    check(readLine()=="revoke")
    DeliveryAuthority.changing {
        check(turn.arm()==null)
        check(DeliveryAuthority.window()==null)
        check(!offer.take())
    }
    check(!offer.take() && turn.arm()==null)
    val fresh=DeliveryAuthority.window()!!
    val a=fresh.arm()!!
    val b=fresh.arm()!!
    check(a.take() && !a.take())
    b.close()
    check(!b.take())
    val pool=Executors.newFixedThreadPool(2)
    var won=0
    try {
        repeat(2000) {
            val window=DeliveryAuthority.window()!!
            val entry=window.arm()!!
            val start=CyclicBarrier(2)
            val take=pool.submit<Boolean> {start.await(); entry.take()}
            val revoke=pool.submit<Unit> {
                start.await()
                DeliveryAuthority.changing {}
                check(!entry.take())
            }
            if(take.get()) won++
            revoke.get()
            check(!entry.take() && window.arm()==null)
        }
    } finally { pool.shutdownNow() }
    println("races=2000 takeFirst=$won revokeFirst=${2000-won} stale=0")
}
