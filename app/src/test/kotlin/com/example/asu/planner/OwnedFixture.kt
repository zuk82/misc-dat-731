package com.example.asu.planner

import android.content.Context
import com.example.asu.chat.StageChainStore
import com.example.asu.policy.AttestationAuthority
import com.example.asu.prefs.UserPrefs
import org.json.JSONObject

internal fun PlannerEntity.ownedFixture(context: Context): PlannerEntity {
    val owner = requireNotNull(UserPrefs(context).currentChatHistoryScope())
    val chain = StageChainStore.fromJson(JSONObject(stageChainState))
    check(AttestationAuthority.bindNewTask(context, this, owner.profileId, chain.chainId))
    return this
}
