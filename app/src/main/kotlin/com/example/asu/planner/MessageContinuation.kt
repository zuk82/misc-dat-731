package com.example.asu.planner

import android.content.Context
import com.example.asu.executor.AppResolver
import com.example.asu.executor.ToolRegistry
import com.example.asu.llm.RequestIntentClassifier
import com.example.asu.llm.SemanticMessageParser
import com.example.asu.observe.ScreenDigest

/** Check the foreground editor at the final dispatch boundary, including after approval. */
internal object MessageContinuation {
    private val header = Regex("""(?i)(?:^|[/_.-])(?:recipient|conversation|contact|chat|thread|toolbar|header|title|username)(?:$|[_./-])""")
    private val composer = Regex("""(?i)(?:^|[/_.-])(?:composer|message|entry|compose|draft|input)(?:$|[_./-])""")
    fun required(goal: String, step: PlanStep): Boolean =
        step.action in setOf(ToolRegistry.CLICK_TEXT, ToolRegistry.TAP_AT) &&
            GoalCoveragePolicy.RequiredOutcome.MESSAGE_SEND in GoalCoveragePolicy.outcomesAchievedBy(goal, step)

    /** A vague step description cannot hide a tap on an observed send control. */
    fun required(goal: String, step: PlanStep, screen: ScreenDigest?): Boolean {
        if (required(goal, step)) return true
        if (step.action != ToolRegistry.TAP_AT || screen == null) return false
        val parts = step.target.split(',').map { it.trim().toIntOrNull() }
        if (parts.size != 2) return false
        return screen.elements.any { node ->
            node.actionable && node.packageName == screen.packageName &&
                node.centerX == parts[0] && node.centerY == parts[1] &&
                listOf(node.text, node.contentDescription).any { label ->
                    GoalCoveragePolicy.isSendControl(label)
                }
        }
    }

    fun application(task: PlannerEntity): String {
        val declared = RequestIntentClassifier.classify(task.userGoal).targetApplication
        val opened = task.parseSteps().take(task.currentStepIndex).lastOrNull {
            it.action == ToolRegistry.OPEN_APP && it.status == PlannerStatus.SUCCEEDED
        }?.target.orEmpty()
        return declared.ifBlank { opened }.ifBlank {
            val outer = runCatching { org.json.JSONObject(task.stageChainState) }.getOrNull()
            outer?.takeIf { it.optString("taskId") == task.taskId && it.optString("goal") == task.userGoal &&
                it.optString("chainId").isNotBlank() }?.optString("application").orEmpty()
        }
    }

    fun matches(task: PlannerEntity, context: Context, screen: ScreenDigest?): Boolean {
        val app = application(task)
        if (app.isBlank()) return false
        val expected = AppResolver.resolveAppPackage(app, context) ?: return false
        val prior = task.parseSteps().take(task.currentStepIndex)
        val lastOpen = prior.lastOrNull { it.action == ToolRegistry.OPEN_APP && it.status == PlannerStatus.SUCCEEDED }
        if (lastOpen != null && AppResolver.resolveAppPackage(lastOpen.target, context) != expected) return false
        val ledger = MandateEvidence.ledger(task, context)
        if (ledger.current?.attachmentHash?.isNotEmpty() == true) return false
        if (!ledger.draftProven && !GoalCoveragePolicy.hasSuccessfulMessageDraft(task.userGoal, prior)) return false
        val message = SemanticMessageParser.parse(task.userGoal)
        if (message.draft) return false
        return matches(expected, message.address ?: return false, message.payload, screen)
    }

    /** A display label alone cannot distinguish two contacts with the same name. */
    fun matches(expectedPackage: String, recipient: String, payload: String, screen: ScreenDigest?): Boolean {
        if (screen == null || expectedPackage.isBlank() || expectedPackage != screen.packageName ||
            payload.isBlank()) return false
        val nodes = screen.elements.filter { it.visible && it.packageName == expectedPackage }
        val proof = ConversationProof(recipient)
        for (node in nodes) {
            if (!node.editable && header.containsMatchIn(node.resourceId)) {
                proof.header(node.text, node.contentDescription, node.enabled && node.contentComplete)
            }
        }
        val editor = nodes.singleOrNull { it.editable } ?: return false
        return editor.enabled && composer.containsMatchIn(editor.resourceId) &&
            proof.matches(payload, editor.text, editor.contentComplete)
    }
}
