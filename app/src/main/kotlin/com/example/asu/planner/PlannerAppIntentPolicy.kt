package com.example.asu.planner

import com.example.asu.executor.AppResolver
import com.example.asu.executor.ToolRegistry

/**
 * Deterministic guard against an LLM inventing an unrelated app for a generic music task.
 *
 * The target of an `openApp` step is decided by the SEMANTIC ROLE of that individual step
 * inside the plan — which subgoal its application segment actually serves — and NOT by
 * keywords appearing anywhere in the whole user goal. A compound goal such as
 * "Putar lagu Bunga lalu kirim pesan ke Ali" contains the word "lagu", but its
 * "openApp WhatsApp" step belongs to the message subgoal and must stay WhatsApp.
 * Determining the target from the global goal alone hijacked that step to "music".
 *
 * Ownership is structural (see [MusicPlaybackIntent.isAppContextBoundary] and
 * [MusicPlaybackIntent.isPlaybackInteractionStep]): the plan is split into application
 * segments, and the step's own segment decides whether it serves a playback subgoal, a
 * non-playback subgoal, or is unresolved.
 *
 * Rules (in order):
 * 1. Non-openApp actions and blank targets are never touched.
 * 2. An app the user explicitly named anywhere in the goal is preserved.
 * 3. A known audio player target is always a legitimate music target.
 * 4. A step whose own application segment carries a non-playback interaction (send a
 *    message, take a photo, open settings, place a call, ...) keeps its target.
 * 5. A step whose own segment carries a playback interaction is the playback opener: an
 *    unrequested non-player app is redirected to Android's music-app resolver ("music").
 * 6. A segment with no interaction at all falls back to the task-level intent: a pure
 *    playback task redirects its sole (possibly hallucinated) opener to "music"; any
 *    other independent application open is left untouched.
 * 7. When the role cannot be resolved safely, the target is preserved (never silently
 *    hijacked); the playback verification gate still fails closed.
 */
internal object PlannerAppIntentPolicy {

    /** Aksi yang benar-benar berinteraksi dengan UI (sama dengan kebijakan lain). */
    private val uiInteractionActions = setOf(
        ToolRegistry.CLICK_TEXT,
        ToolRegistry.TAP_AT,
        ToolRegistry.TYPE_TEXT,
        ToolRegistry.SCROLL,
        ToolRegistry.SWIPE
    )

    fun resolveTarget(
        userGoal: String,
        step: PlanStep,
        steps: List<PlanStep>,
        index: Int
    ): String {
        val action = step.action
        val target = step.target
        if (action != ToolRegistry.OPEN_APP || target.isBlank()) return target
        // 2. Aplikasi yang disebut pengguna secara eksplisit selalu dipertahankan.
        if (AppResolver.isAppMentioned(userGoal, target)) return target
        // 3. Target pemutar audio yang dikenal selalu target musik yang sah.
        if (MusicPlaybackIntent.isLikelyAudioPlayer(target)) return target
        // 4-7. Kepemilikan subgoal ditentukan secara STRUKTURAL dari segmen aplikasi
        // langkah ini, bukan dari kata kunci di seluruh userGoal.
        return when (subgoalOwnership(steps, index, userGoal)) {
            SubgoalOwnership.PLAYBACK -> "music"
            SubgoalOwnership.NON_PLAYBACK, SubgoalOwnership.UNRESOLVED -> target
        }
    }

    private enum class SubgoalOwnership { PLAYBACK, NON_PLAYBACK, UNRESOLVED }

    private fun subgoalOwnership(steps: List<PlanStep>, index: Int, goal: String): SubgoalOwnership {
        if (index !in steps.indices) return SubgoalOwnership.UNRESOLVED
        val range = segmentRange(steps, index)
        var segmentHasExplicitPlayback = false
        var segmentHasNonPlayback = false
        var segmentHasGenericInteraction = false
        var segmentInteractionCount = 0
        for (i in range) {
            val candidate = steps[i]
            if (candidate.action !in uiInteractionActions) continue
            segmentInteractionCount++
            when {
                MusicPlaybackIntent.isExplicitPlaybackInteractionStep(candidate, goal) ->
                    segmentHasExplicitPlayback = true
                MusicPlaybackIntent.isNonPlaybackInteractionText(candidate.description + " " + candidate.target) ->
                    segmentHasNonPlayback = true
                else -> segmentHasGenericInteraction = true
            }
        }
        val planHasExplicitPlaybackElsewhere = steps.indices.any {
            it !in range && MusicPlaybackIntent.isExplicitPlaybackInteractionStep(steps[it], goal)
        }
        return when {
            // Segmen memuat aksi pemutaran eksplisit DAN aksi non-pemutaran: peran tidak
            // dapat dipastikan -> jangan pernah membajak diam-diam.
            segmentHasExplicitPlayback && segmentHasNonPlayback -> SubgoalOwnership.UNRESOLVED
            // Segmen ini sendiri memuat aksi pemutaran eksplisit -> opener adalah pembuka
            // subgoal playback (termasuk opener ambigu/halusinasi seperti klien video).
            segmentHasExplicitPlayback -> SubgoalOwnership.PLAYBACK
            // Segmen dengan interaksi generik (klik/ketuk tanpa sinyal pemutaran maupun
            // non-pemutaran) dan tidak ada segmen playback eksplisit lain: kemungkinan
            // besar ini segmen playback (mis. rencana musik murni yang mengetuk hasil
            // pertama). Bila ada segmen playback eksplisit lain, ini cabang mandiri.
            segmentHasGenericInteraction && !segmentHasNonPlayback -> {
                if (!planHasExplicitPlaybackElsewhere && MusicPlaybackIntent.requiresProof(goal, steps)) {
                    SubgoalOwnership.PLAYBACK
                } else {
                    SubgoalOwnership.NON_PLAYBACK
                }
            }
            // Segmen hanya berisi langkah pembuka (tanpa interaksi): bila tidak ada aksi
            // pemutaran eksplisit mana pun dan tujuan menuntut bukti pemutaran, opener
            // tunggal ini adalah pembuka playback (mungkin halusinasi).
            segmentInteractionCount == 0 -> {
                if (!planHasExplicitPlaybackElsewhere && MusicPlaybackIntent.requiresProof(goal, steps)) {
                    SubgoalOwnership.PLAYBACK
                } else {
                    SubgoalOwnership.NON_PLAYBACK
                }
            }
            // Selain itu: cabang aplikasi independen (pesan, kamera, pengaturan, telepon,
            // kalender, peta, ...). Target dipertahankan; kata kunci musik di seluruh
            // userGoal TIDAK membajaknya.
            else -> SubgoalOwnership.NON_PLAYBACK
        }
    }

    /** Rentang segmen aplikasi yang memuat [index] (batas = langkah pembuka konteks). */
    private fun segmentRange(steps: List<PlanStep>, index: Int): IntRange {
        var start = 0
        for (i in index downTo 0) {
            if (MusicPlaybackIntent.isAppContextBoundary(steps[i])) {
                start = i
                break
            }
        }
        var end = steps.lastIndex
        for (i in index + 1..steps.lastIndex) {
            if (MusicPlaybackIntent.isAppContextBoundary(steps[i])) {
                end = i - 1
                break
            }
        }
        return start..end
    }
}
