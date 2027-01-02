package com.example.asu.discovery

import asu.sim.Component
import org.junit.Test
import java.util.concurrent.*

class ResolutionTest {
    private val a=Candidate(Handler(Component("demo.reader","Home"),10,2,3,null,1),
        setOf("Peta Kota","Kartenführer"),setOf(Capability.LAUNCH,Capability.BROWSER))
    private val b=a.copy(handler=a.handler.copy(component=Component("other.demo","Other"),uid=20))
    private var list=listOf(a)
    private val resolver=AppResolver(Catalog { list })
    private fun resolve(text:String)=resolver.resolve(requireNotNull(LocalRequests.parse(text)))

    @Test fun offlineLocalizedAndInitials() {
        val abbreviated=resolve("Tolong buka PK")
        check(abbreviated.selected==null && abbreviated.candidates==listOf(a))
        resolver.choices.confirmDefault(LocalRequests.parse("Buka PK")!!,a.handler)
        for(text in listOf("Tolong buka PK","Buka PetaKota","Open Kartenfuhrer","open demo.reader"))
            check(resolve(text).selected==a)
    }
    @Test fun unsupportedActionsNeverBecomeOpen() {
        for(text in listOf("buy tickets","pay Ari","hapus foto","send","kirim a ke b ke c","delete app","  "))
            check(LocalRequests.parse(text)==null)
    }
    @Test fun preserveSpans() {
        val r=LocalRequests.parse("Please send Hallo   Ari! to Budi Santoso via Peta Kota")!!
        check(r.payload=="Hallo   Ari!" && r.recipient=="Budi Santoso" && r.name=="Peta Kota")
        check(r.proof==ProofNeeded.MESSAGE_DELIVERED)
    }
    @Test fun preferenceBoundToInstallAndIntent() {
        val r=LocalRequests.parse("Open my browser")!!
        resolver.choices.confirmDefault(r,a.handler)
        list=listOf(b,a)
        check(resolver.resolve(r).selected==a && resolve("Buka PK").selected==null)
        list=listOf(a.copy(handler=a.handler.copy(firstInstalledAt=123)))
        check(resolver.resolve(r).match==Match.STALE && resolver.resolve(r).selected==null)
        resolver.choices.clearDefault(r)
        check(resolver.resolve(r).selected==list.single())
    }
    @Test fun staleAliasCannotTransfer() {
        resolver.choices.confirmAlias("Favorite",a.handler)
        list=listOf(b.copy(labels=setOf("Favorite")))
        check(resolve("Open Favorite").selected==null)
        resolver.choices.forgetAlias("Favorite")
        check(resolve("Open Favorite").selected==list.single())
    }
    @Test fun spoofedPackageNotLabel() {
        list=listOf(b.copy(labels=setOf("demo.reader")))
        check(resolve("open demo.reader").candidates.isEmpty())
    }
    @Test fun capabilityFilter() {
        list=listOf(b.copy(capabilities=setOf(Capability.LAUNCH)),a)
        check(resolve("open my browser").selected==a && resolve("play music").selected==null)
    }
    @Test fun parallelQueries() {
        resolver.choices.confirmAlias("PK",a.handler)
        val pool=Executors.newFixedThreadPool(4)
        val barrier=CyclicBarrier(4)
        try {
            val tasks=(1..4).map { pool.submit(Callable {
                barrier.await(5,TimeUnit.SECONDS)
                List(20) { resolve("open PK").selected }
            }) }
            check(tasks.flatMap { it.get(10,TimeUnit.SECONDS) }==List(80){a})
        } finally { pool.shutdownNow() }
    }
}
