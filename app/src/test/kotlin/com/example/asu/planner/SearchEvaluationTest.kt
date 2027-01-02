package com.example.asu.planner

import org.junit.Test

class SearchEvaluationTest {
    @Test fun independentCardinality() {
        val one=SearchRequirement("A",listOf("merah","nila"),0)
        val two=SearchRequirement("B",listOf("biru"),1)
        val a=SearchReceipt("A","op1","session","nila",1,0,"first")
        val b=SearchReceipt("B","op2","session","biru",1,1,"second")
        val extra=SearchReceipt("C","op3","session","lain",1,2,"extra",optional=true)
        fun verify(reason:String,want:Int?,spec:List<SearchRequirement>,vararg results:SearchReceipt) {
            val actual=SearchEvaluation.evaluate(spec,"session",results.toList())
            check(actual?.size==want) { reason }
            println("SLOTS30|$reason|required=${spec.map { it.id }}|received=${results.map { it.origin }}|matched=${actual?.map { it.id } ?: "invalid"}")
        }
        val both=listOf(one,two)
        verify("empty",null,emptyList())
        verify("duplicate id",null,listOf(one,one),a)
        verify("duplicate observation",null,both,a,a)
        verify("operation reused",null,both,a,b.copy(origin="op1"))
        verify("wrong target",null,both,a,b.copy(target="nila"))
        verify("unauthorized option",null,both,a.copy(target="kuning"),b)
        verify("second option",null,both,a,a.copy(target="merah",origin="other"),b)
        verify("owner",null,both,a.copy(owner="old"),b)
        verify("prerequisite",null,both,b)
        verify("order",null,both,a,b.copy(position=0))
        verify("optional only",0,both,extra)
        verify("partial",1,both,a,extra)
        verify("complete",2,both,b,a,extra)
    }
}
