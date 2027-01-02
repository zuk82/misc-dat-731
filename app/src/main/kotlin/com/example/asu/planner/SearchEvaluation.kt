package com.example.asu.planner

/** Input from the original mandate, independent of the set of successful operations. */
internal data class SearchRequirement(val id:String, val choices:List<String>, val requires:Int)
internal data class SearchReceipt(
    val id:String, val origin:String, val owner:String, val target:String, val stage:Int,
    val position:Int, val text:String, val optional:Boolean=false
)

internal enum class SearchScope { MAPPED, UNRESOLVED, OUTSIDE }

/** No permissions, dispatch, state mutation or new persistent representation. */
internal object SearchEvaluation {
    fun evaluate(required:List<SearchRequirement>, owner:String, observations:List<SearchReceipt>):List<SearchReceipt>? {
        if (required.size !in 1..4 || owner.isBlank() || required.any { it.id.isBlank() || it.choices.isEmpty() } ||
            required.distinctBy { it.id }.size != required.size ||
            observations.distinctBy { it.id }.size != observations.size ||
            observations.distinctBy { it.origin }.size != observations.size) return null
        val found=observations.filterNot { it.optional }
        if (found.any { it.owner!=owner || it.origin.isBlank() || it.text.isBlank() ||
                it.stage<1 || it.position<0 || required.none { r -> r.id==it.id } }) return null
        val result=mutableListOf<SearchReceipt>()
        for ((index,slot) in required.withIndex()) {
            if (slot.requires !in 0 until (1 shl index)) return null
            val item=found.singleOrNull { it.id==slot.id } ?: continue
            if (item.target !in slot.choices) return null
            for (k in 0 until index) if (slot.requires and (1 shl k)!=0) {
                val prior=result.singleOrNull { it.id==required[k].id } ?: return null
                if (prior.stage>item.stage || prior.stage==item.stage && prior.position>=item.position) return null
            }
            result+=item
        }
        return result
    }
}
