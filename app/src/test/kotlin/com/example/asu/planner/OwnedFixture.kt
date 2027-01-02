package com.example.asu.planner

import android.content.Context
import com.example.asu.policy.AttestationAuthority
import com.example.asu.prefs.UserPrefs
import org.json.JSONObject

internal fun PlannerEntity.ownedFixture(context: Context): PlannerEntity {
    val owner = requireNotNull(UserPrefs(context).currentChatHistoryScope())
    val chain = JSONObject(stageChainState).getString("chainId")
    check(AttestationAuthority.bindNewTask(context, this, owner.profileId, chain))
    return this
}
