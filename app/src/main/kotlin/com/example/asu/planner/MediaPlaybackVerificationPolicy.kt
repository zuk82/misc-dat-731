package com.example.asu.planner

import com.example.asu.core.ActionResult
import com.example.asu.core.ActionStatus
import com.example.asu.executor.MusicPlaybackTargetPolicy
import com.example.asu.executor.MusicPlayerTargetResolver
import com.example.asu.executor.ToolRegistry
import com.example.asu.observe.MusicPlaybackEvidence
import com.example.asu.policy.ProofKind
import com.example.asu.policy.SingleActionProof
import org.json.JSONObject
import java.security.MessageDigest

/**
 * Hard guard for audio playback goals.
 *
 * Opening a player or clicking a song is only an intermediate action. A plan may
 * complete only after a fresh observeScreen reports a MediaSession of the target
 * player (Musicolet) that is `PlaybackState.STATE_PLAYING` with a matching title,
 * and only when that playback started *during* this action. Audio that was already
 * playing before the action, or audio owned by another app, never proves success.
 *
 * Whether a task needs playback proof comes from [MusicPlaybackIntent] (semantic
 * intent plus plan signals), not from a single verb/noun keyword pair. A compound
 * goal verifies the playback subgoal right after the playback interaction and gates
 * the dependent steps on that evidence.
 */
internal object MediaPlaybackVerificationPolicy {

    // Aksi yang benar-benar berinteraksi dengan UI (sama dengan MusicPlanCompletenessPolicy).
    private val uiInteractionActions = setOf(
        ToolRegistry.CLICK_TEXT,
        ToolRegistry.TAP_AT,
        ToolRegistry.TYPE_TEXT,
        ToolRegistry.SCROLL,
        ToolRegistry.SWIPE
    )

    private const val VERIFY_DESCRIPTION = "Verifikasi MediaSession memutar lagu target"

    /**
     * Pesan blokir untuk konsumen yang tidak dapat digerbang tanpa membentuk siklus.
     * Konsumen seperti itu diisolasi (BLOCKED) agar tidak pernah dijalankan sebelum
     * bukti pemutaran terverifikasi — gagal-tertutup, bukan gagal-terbuka.
     */
    private const val CYCLE_BLOCK_MESSAGE =
        "Diblokir: aksi ini memakai hasil pemutaran tetapi berada sebelum bukti pemutaran " +
            "dalam rantai dependensi, sehingga tidak dapat dijamin berjalan setelah verifikasi. " +
            "aSu tidak menjalankannya sebelum bukti MediaSession tersedia."

    internal fun isMusicVerificationStep(step: PlanStep): Boolean =
        step.action == ToolRegistry.OBSERVE_SCREEN &&
            step.target.equals("musicPlayback", ignoreCase = true)

    /**
     * Kolaps langkah verifikasi musik ganda menjadi SATU. Rencana lama yang rusak
     * dapat memuat lebih dari satu penanda verifikasi; menyisakannya membuat graf
     * ambigu dan gerbang ganda. Langkah pertama dipertahankan (idnya tetap dipakai
     * untuk gerbang), rujukan ke id yang dibuang dialihkan ke langkah yang tersisa.
     * Idempoten: rencana dengan satu verifikasi tidak berubah.
     */
    private fun collapseDuplicateVerificationSteps(steps: MutableList<PlanStep>): MutableList<PlanStep> {
        val verifyIndices = steps.indices.filter { isMusicVerificationStep(steps[it]) }
        if (verifyIndices.size <= 1) return steps
        val keepIndex = verifyIndices.first()
        val keepId = steps[keepIndex].stepId
        val removedIds = verifyIndices.drop(1).map { steps[it].stepId }.toSet()
        // Buang dari belakang agar indeks yang tersisa tidak bergeser.
        for (index in verifyIndices.drop(1).reversed()) steps.removeAt(index)
        for (i in steps.indices) {
            if (steps[i].dependencies.any { it in removedIds }) {
                steps[i] = steps[i].copy(
                    dependencies = steps[i].dependencies.map { if (it in removedIds) keepId else it }.distinct()
                )
            }
        }
        return steps
    }

    /**
     * Apakah tugas menuntut bukti pemutaran MediaSession.
     * [steps] bersifat opsional: bila diberikan, rencana dapat menaikkan perintah
     * yang tidak pasti menjadi perlu-verifikasi ketika ada langkah pemutaran nyata.
     */
    fun requiresPlaybackProof(goal: String, steps: List<PlanStep>? = null): Boolean =
        MusicPlaybackIntent.requiresProof(goal, steps)

    fun requiresPlaybackProofFor(task: PlannerEntity): Boolean =
        requiresPlaybackProof(task.userGoal, task.parseSteps())

    /**
     * Menyisipkan langkah verifikasi MediaSession TEPAT setelah interaksi pemutaran
     * yang sebenarnya (bukan sekadar interaksi UI terakhir), lalu memberi gerbang
     * dependensi pada langkah-langkah berikutnya yang memang bergantung pada subgoal
     * musik. Idempoten: langkah verifikasi ganda tidak pernah ditambahkan, sehingga
     * replan/resume tidak dapat menghapus atau menggandakan gerbang ini.
     */
    fun ensureFinalObservation(task: PlannerEntity): PlannerEntity {
        if (!requiresPlaybackProofFor(task)) return task
        val steps = collapseDuplicateVerificationSteps(task.parseSteps().toMutableList())
        if (steps.isEmpty()) return task

        val verificationDetails =
            "MediaSessionManager harus melaporkan aplikasi pemutar target (package yang di-resolve dari langkah openApp) " +
                "berstatus STATE_PLAYING dengan judul yang cocok, dan pemutaran harus baru (belum diputar sebelum aksi). " +
                "AudioManager.isMusicActive(), aplikasi terbuka, atau judul terlihat bukan bukti."

        // Idempotent: bila verifikasi sudah ada, cukup pastikan gerbang dependensi
        // masih utuh. Replan/resume tidak menambah langkah verifikasi kedua.
        val existingVerify = steps.indexOfFirst { isMusicVerificationStep(it) }
        if (existingVerify >= 0) {
            steps[existingVerify] = steps[existingVerify].copy(
                description = VERIFY_DESCRIPTION,
                details = verificationDetails
            )
            // Anchor = langkah interaksi pemutaran yang andal. Dependensi yang sudah
            // tercatat DIVALIDASI dengan aturan anchor yang sama seperti anchor baru:
            // langkah yang ditunjuk harus benar-benar interaksi pemutaran di dalam
            // segmen aplikasi pemutar audio. Dependensi lama yang menunjuk aksi generik
            // (kirim pesan, typeText, scroll, swipe, kamera) DITOLAK, bukan dipercaya
            // hanya karena id-nya ada. Bila tidak valid, anchor dihitung ulang dari
            // rantai eksekusi; bila tetap tidak ada, pemulihan gagal-tertutup.
            val declaredAnchor = steps[existingVerify].dependencies
                .firstOrNull { it.isNotBlank() && it != steps[existingVerify].stepId }
                ?.takeIf { id -> isValidDeclaredAnchor(steps, id, existingVerify, task.userGoal) }
            val anchorStepId = declaredAnchor
                ?: resolveAnchorStepId(steps, existingVerify, task.userGoal)
            if (anchorStepId == null) {
                // Tidak ada aksi pemutaran yang dapat dipercaya: jangan pernah melekatkan
                // verifikasi musik ke aksi tak berkaitan. Buang langkah verifikasi (beserta
                // rujukannya) agar graf tetap valid dan MultiStepPlanner memblokir rencana
                // karena verifikasi tidak dapat dijamin, sebelum langkah dependen berjalan.
                val removedId = steps[existingVerify].stepId
                steps.removeAt(existingVerify)
                for (i in steps.indices) {
                    if (removedId in steps[i].dependencies) {
                        steps[i] = steps[i].copy(dependencies = steps[i].dependencies.filter { it != removedId })
                    }
                }
                return task.copy(stepsJson = PlannerEntity.serializeSteps(steps))
            }
            // Verifikasi lama bisa berada SETELAH langkah dependen. Mesin eksekusi
            // menjalankan langkah menurut urutan array dan hanya menahan langkah yang
            // dependensinya belum SUCCEEDED, jadi memindahkan verifikasi tepat setelah
            // anchor adalah syarat agar bukti benar-benar berjalan lebih dulu.
            //
            // Sebelum itu, buang dependensi lama yang BUKAN anchor pemutaran yang sah
            // (pola lama yang menempel pada aksi generik: kirim pesan, typeText, scroll,
            // swipe, kamera). Dependensi palsu ini tidak boleh dipertahankan, jika tidak
            // verifikasi tetap bergantung pada aksi yang salah meski anchor sudah
            // dihitung ulang.
            val cleanedDeps = steps[existingVerify].dependencies.filter {
                isValidDeclaredAnchor(steps, it, existingVerify, task.userGoal)
            }
            if (cleanedDeps != steps[existingVerify].dependencies) {
                steps[existingVerify] = steps[existingVerify].copy(dependencies = cleanedDeps)
            }
            // (D-1 §12) Bila anchor yang dipilih kini BERBEDA dari anchor yang terekam
            // pada bukti tersimpan, bukti lama tidak lagi sah untuk anchor baru. Buang
            // pengikatan dan turunkan status agar observasi MediaSession read-only
            // diulang; aksi pemutaran non-idempoten tidak pernah dijalankan ulang.
            // Bila anchor tidak berubah, bukti tetap utuh (idempoten).
            val boundAnchorId = bindingAnchorId(steps[existingVerify].evidenceBinding)
            if (boundAnchorId != null && boundAnchorId != anchorStepId) {
                steps[existingVerify] = steps[existingVerify].copy(
                    status = PlannerStatus.RESULT_UNKNOWN,
                    evidenceBinding = "",
                    result = "Anchor pemutaran berubah; bukti MediaSession lama tidak berlaku lagi " +
                        "untuk anchor baru. Observasi ulang diperlukan sebelum aksi dependen."
                )
            }
            val relocatedVerify = relocateVerifyAfterAnchor(steps, existingVerify, anchorStepId)
            return finalizeVerification(task, steps, relocatedVerify, anchorStepId)
        }

        val anchorIndex = playbackAnchorIndex(steps, task.userGoal)
            ?: return task // tidak ada aksi pemutaran yang dapat diandalkan; jangan menebak
        val anchor = steps[anchorIndex]

        // Rencana yang berakhir dengan observasi murni: tulis ulang observasi akhir
        // itu menjadi verifikasi. Selalu lewat [finalizeVerification] agar gerbang
        // dependensi ikut dipasang dan id tetap unik.
        if (anchorIndex == steps.lastIndex && anchor.action == ToolRegistry.OBSERVE_SCREEN) {
            steps[anchorIndex] = anchor.copy(
                description = VERIFY_DESCRIPTION,
                target = "musicPlayback",
                details = verificationDetails
            )
            return finalizeVerification(task, steps, anchorIndex, anchor.stepId)
        }

        if (steps.size >= PlannerPlanParser.MAX_PLAN_STEPS) {
            // Rencana sudah menyentuh batas langkah. Jangan pernah menyerahkan rencana
            // tanpa verifikasi sebagai rencana yang dapat dieksekusi. Reservasi slot
            // verifikasi dengan menggusur langkah observasi non-kritis (tanpa dependen)
            // setelah anchor. Bila tidak ada yang aman digusur, kembalikan rencana apa
            // adanya; MultiStepPlanner akan memblokirnya sebelum langkah dependen jalan.
            val displaceableIndex = steps.indices.reversed().firstOrNull { index ->
                index > anchorIndex &&
                    steps[index].action == ToolRegistry.OBSERVE_SCREEN &&
                    steps.none { other -> steps[index].stepId in other.dependencies }
            }
            if (displaceableIndex == null) return task
            steps.removeAt(displaceableIndex)
        }
        val stepId = freshVerifyStepId(task.taskId, steps)
        steps.add(
            anchorIndex + 1,
            PlanStep(
                stepId = stepId,
                description = VERIFY_DESCRIPTION,
                action = ToolRegistry.OBSERVE_SCREEN,
                target = "musicPlayback",
                details = verificationDetails,
                dependencies = listOf(anchor.stepId)
            )
        )
        return finalizeVerification(task, steps, anchorIndex + 1, anchor.stepId)
    }

    /**
     * Menyelesaikan transformasi verifikasi: memasang gerbang dependensi pada langkah
     * lanjutan yang bergantung pada pemutaran, lalu mengembalikan rencana ter-serial.
     * SEMUA jalur yang menyisipkan atau mengganti langkah verifikasi harus lewat sini,
     * termasuk jalur [PlannerPlanParser.MAX_PLAN_STEPS], agar tidak ada cabang yang
     * melewati gerbang.
     */
    private fun finalizeVerification(
        task: PlannerEntity,
        steps: MutableList<PlanStep>,
        verifyIndex: Int,
        anchorStepId: String?
    ): PlannerEntity {
        val verifyStep = steps[verifyIndex]
        // Kasus khusus: observasi murni yang ditulis ulang menjadi verifikasi berarti
        // anchor == langkah verifikasi itu sendiri. Jangan membuat self-dependency;
        // pertahankan dependensi aslinya (langkah verifikasi ini ada di akhir rencana,
        // jadi tidak ada langkah dependen yang perlu digerbang).
        if (anchorStepId.isNullOrBlank() || anchorStepId == verifyStep.stepId) {
            return task.copy(stepsJson = PlannerEntity.serializeSteps(steps))
        }
        // Pertahankan dependensi yang sudah ada (mis. dari observasi yang ditulis
        // ulang) dan pastikan dependensi anchor ikut terpasang. Tidak pernah
        // menghapus referensi dependensi yang sah.
        val mergedDependencies = (verifyStep.dependencies + anchorStepId).distinct()
        if (verifyStep.dependencies != mergedDependencies) {
            steps[verifyIndex] = verifyStep.copy(dependencies = mergedDependencies)
        }
        return gateDependents(task, steps, verifyIndex, anchorStepId)
    }

    /**
     * Validasi anchor yang dideklarasikan verifikasi lama. Anchor sah HANYA bila
     * langkah itu benar-benar interaksi pemutaran ([MusicPlaybackIntent.isPlaybackInteractionStep]),
     * berada di dalam segmen aplikasi pemutar audio, DAN cocok dengan anchor tunggal
     * yang dipilih oleh [MusicPlaybackIntent.resolvePlaybackAnchorIndex] untuk rencana
     * DENGAN langkah verifikasi dikecualikan.
     *
     * Ini menolak dependensi lama yang menunjuk aksi generik (kirim pesan, typeText,
     * scroll, swipe, kamera) DAN menolak anchor yang ambigu: rencana dengan lebih dari
     * satu segmen pemutar, interaksi pemutaran yang bukan anchor terpilih, atau rencana
     * tanpa anchor tunggal yang dapat dipastikan. Dengan begitu jalur verifikasi lama
     * tidak dapat melewati perlindungan ambiguitas yang sama seperti anchor baru.
     */
    private fun isValidDeclaredAnchor(
        steps: List<PlanStep>,
        stepId: String,
        verifyIndex: Int,
        goal: String
    ): Boolean {
        if (verifyIndex !in steps.indices) return false
        val index = steps.indexOfFirst { it.stepId == stepId }
        if (index < 0 || index == verifyIndex) return false
        if (!MusicPlaybackIntent.isPlaybackInteractionStep(steps[index])) return false
        if (!MusicPlaybackIntent.isInsidePlayerSegment(steps, index)) return false
        return isResolverSelectedAnchor(steps, verifyIndex, stepId, goal)
    }

    /**
     * True bila [stepId] adalah anchor tunggal yang dipilih resolver ketat untuk
     * rencana TANPA langkah verifikasi pada [verifyIndex]. Rencana tanpa anchor tunggal
     * (mis. lebih dari satu segmen pemutar) -> false (gagal-tertutup).
     */
    private fun isResolverSelectedAnchor(
        steps: List<PlanStep>,
        verifyIndex: Int,
        stepId: String,
        goal: String
    ): Boolean {
        val withoutVerify = steps.filterIndexed { index, _ -> index != verifyIndex }
        if (withoutVerify.isEmpty()) return false
        val anchorIndex = MusicPlaybackIntent.resolvePlaybackAnchorIndex(withoutVerify, goal) ?: return false
        return withoutVerify[anchorIndex].stepId == stepId
    }

    /**
     * (F2/D-1) Anchor tunggal pilihan resolver ketat untuk bukti pada [verifyStep]: anchor
     * yang dirujuk bukti WAJIB sama dengan anchor tunggal yang dipilih resolver ketat untuk
     * rencana DENGAN langkah verifikasi dikecualikan.
     *
     * Menolak (gagal-tertutup): lebih dari satu langkah verifikasi musik (struktur
     * ganda/ambigu), lebih dari satu segmen pemutar, atau anchor yang bukan pilihan
     * resolver. Sejak D-1 ini dipanggil oleh validator kanonik [evidenceBindingMatches],
     * sehingga eksekusi normal dan jalur terminal memakai semantik anchor yang sama.
     */
    private fun isStrictResolverAnchorForBinding(
        steps: List<PlanStep>,
        verifyStep: PlanStep,
        anchorId: String,
        goal: String
    ): Boolean {
        if (steps.count { isMusicVerificationStep(it) } != 1) return false
        val verifyIndex = steps.indexOfFirst { it.stepId == verifyStep.stepId }
        if (verifyIndex < 0) return false
        return isResolverSelectedAnchor(steps, verifyIndex, anchorId, goal)
    }

    /**
     * (F2/D-1) Varian terminal dari [hasVerifiedPlaybackStepFor]: kini HANYA delegasi ke
     * validator kanonik. Sejak D-1, [evidenceBindingMatches] sudah menegakkan strict-anchor
     * selection, sehingga tidak ada lagi definisi bukti kedua yang lebih lemah di jalur
     * terminal. Wrapper ini dipertahankan sebagai nama kompatibilitas dan tidak boleh
     * memperkenalkan semantik validasi yang berbeda.
     */
    fun hasVerifiedPlaybackStepForTerminal(task: PlannerEntity, targetPackage: String?): Boolean =
        hasVerifiedPlaybackStepFor(task, targetPackage)

    /**
     * Memulihkan anchor pemutaran untuk langkah verifikasi lama yang tidak punya
     * dependensi yang dapat dipercaya (mis. dibuat versi kebijakan sebelumnya).
     *
     * Hanya aksi pemutaran yang andal yang diterima. Dilarang jatuh ke "interaksi UI
     * terakhir" secara generik: verifikasi musik tidak boleh dilekatkan ke aksi tak
     * berkaitan (mengirim pesan, kamera, pengaturan, volume). Bila tidak ada aksi
     * pemutaran yang dapat dipastikan, hasilnya null (pemanggil harus gagal-tertutup).
     *
     * Pencarian mencakup seluruh rencana (kecuali langkah verifikasi itu sendiri),
     * sehingga verifikasi lama yang salah tempat — termasuk yang berada SEBELUM aksi
     * pemutaran — masih dapat dipulihkan dan dipindah ke tempat yang benar.
     */
    private fun resolveAnchorStepId(
        steps: MutableList<PlanStep>,
        verifyIndex: Int,
        goal: String
    ): String? {
        if (verifyIndex !in steps.indices) return null
        val candidates = steps.filterIndexed { index, _ -> index != verifyIndex }
        if (candidates.isEmpty()) return null
        val anchorIndex = playbackAnchorIndex(candidates, goal) ?: return null
        return candidates[anchorIndex].stepId
    }

    /**
     * Memindahkan langkah verifikasi [verifyIndex] ke tepat setelah [anchorStepId].
     * Mesin eksekusi menjalankan langkah menurut urutan array, sehingga verifikasi
     * yang tertinggal di belakang langkah dependen tidak akan pernah berjalan lebih
     * dulu. Idempoten: bila sudah tepat setelah anchor, posisi tidak berubah.
     *
     * Indeks anchor DIHITUNG ULANG setelah penghapusan agar tidak memakai posisi
     * basi: bila verifikasi berada sebelum anchor, penghapusan menggeser anchor satu
     * langkah ke kiri, dan memakai indeks lama akan menempatkan verifikasi di posisi
     * yang salah atau melewati batas daftar.
     */
    private fun relocateVerifyAfterAnchor(
        steps: MutableList<PlanStep>,
        verifyIndex: Int,
        anchorStepId: String
    ): Int {
        if (verifyIndex !in steps.indices) return verifyIndex
        val anchorIndex = steps.indexOfFirst { it.stepId == anchorStepId }
        if (anchorIndex < 0) return verifyIndex
        if (verifyIndex == anchorIndex + 1) return verifyIndex
        val verify = steps.removeAt(verifyIndex)
        val newAnchorIndex = steps.indexOfFirst { it.stepId == anchorStepId }
        val insertAt = if (newAnchorIndex < 0) {
            verifyIndex.coerceIn(0, steps.size)
        } else {
            (newAnchorIndex + 1).coerceIn(0, steps.size)
        }
        steps.add(insertAt, verify)
        return insertAt
    }

    /**
     * Indeks interaksi pemutaran sebenarnya, atau null bila tidak ada aksi pemutaran
     * yang dapat diidentifikasi dengan andal.
     *
     * P1 SAFETY: pemilihan anchor didelegasikan ke
     * [MusicPlaybackIntent.resolvePlaybackAnchorIndex], yang membatasi kandidat pada
     * interaksi yang berada DI DALAM segmen aplikasi pemutar audio. Interaksi setelah
     * aplikasi lain dibuka (WhatsApp, kamera, aplikasi lain) tidak pernah menjadi
     * anchor, meskipun deskripsinya menyebut "lagu"/"musik" (mis. "Kirim lagu Bunga
     * ke Ali"). Bila anchor tidak dapat dipastikan, hasilnya null dan pemanggil WAJIB
     * gagal-tertutup.
     *
     * Satu-satunya jalur khusus yang dipertahankan: rencana tanpa interaksi UI sama
     * sekali yang diakhiri observasi murni — observasi akhir itu dapat ditulis ulang
     * menjadi verifikasi (aman karena tidak ada langkah dependen setelahnya).
     */
    private fun playbackAnchorIndex(steps: List<PlanStep>, goal: String): Int? {
        if (steps.isEmpty()) return null
        val anyUiIndices = steps.indices.filter { steps[it].action in uiInteractionActions }
        if (anyUiIndices.isEmpty()) {
            return if (steps.last().action == ToolRegistry.OBSERVE_SCREEN) steps.lastIndex else null
        }
        return MusicPlaybackIntent.resolvePlaybackAnchorIndex(steps, goal)
    }

    private fun freshVerifyStepId(taskId: String, steps: List<PlanStep>): String {
        val baseId = "media_verify_" + taskId.takeLast(12)
        var stepId = baseId
        var suffix = 1
        val ids = steps.mapTo(mutableSetOf()) { it.stepId }
        while (stepId in ids) {
            stepId = baseId + "_" + suffix++
        }
        return stepId
    }

    /**
     * Gerbang dependensi: langkah setelah verifikasi yang secara transitif bergantung
     * pada langkah interaksi pemutaran [anchorStepId], ATAU yang secara eksplisit menjadi
     * KONSUMEN hasil pemutaran (mis. mengirim/membagikan lagu, atau menyebut objek audio),
     * wajib menunggu bukti pemutaran.
     *
     * Aksi MANDIRI yang tidak mengonsumsi hasil pemutaran tidak diganggu, sehingga aksi
     * seperti menekan rana kamera setelah subgoal musik tetap dapat berjalan walau bukti
     * pemutaran GAGAL/TIDAK PASTI. Ini tetap fail-closed untuk aksi yang benar-benar
     * bergantung pada bukti (mis. kirim pesan yang memuat lagu).
     *
     * Bukti pemutaran yang GAGAL/TIDAK PASTI/DIBATALKAN tidak boleh membiarkan aksi
     * konsumen berjalan. Rencana majemuk ("putar lagu lalu kirim pesan") dapat memecah
     * aksi lanjutan ke konteks aplikasi lain (mis. WhatsApp) sehingga dependensi eksplisit
     * ke anchor tidak ada; karena itu langkah konsumen pasca-bukti tetap digerbang pada
     * bukti itu. Pembuka konteks aplikasi baru (openApp/openUri/web/back) dan observasi
     * layar tetap mandiri. Ini menutup resume/replan setelah verifikasi gagal sebelum aksi
     * dependen berjalan.
     */
    private fun gateDependents(
        task: PlannerEntity,
        steps: MutableList<PlanStep>,
        verifyIndex: Int,
        anchorStepId: String?
    ): PlannerEntity {
        if (anchorStepId.isNullOrBlank()) return task
        val verifyId = steps[verifyIndex].stepId
        val expectedTitle = MusicPlaybackEvidence.extractExpectedTitle(task.userGoal)
        val anchorIndex = steps.indexOfFirst { it.stepId == anchorStepId }
        val byId = steps.associateBy { it.stepId }

        fun transitivelyDependsOn(fromId: String, targetId: String): Boolean {
            val seen = mutableSetOf<String>()
            val stack = ArrayDeque<String>()
            stack.addAll(byId[fromId]?.dependencies.orEmpty())
            while (stack.isNotEmpty()) {
                val dep = stack.removeLast()
                if (!seen.add(dep)) continue
                if (dep == targetId) return true
                stack.addAll(byId[dep]?.dependencies.orEmpty())
            }
            return false
        }

        // Periksa SELURUH langkah, bukan hanya yang berada setelah verifikasi. Konsumen
        // pemutaran yang semula diurutkan SEBELUM anchor tidak boleh lolos gerbang hanya
        // karena posisi array-nya. Urutan array BUKAN pengaman: mesin eksekusi berjalan
        // menurut urutan array.
        val gatedConsumerIds = mutableSetOf<String>()
        for (i in steps.indices) {
            val step = steps[i]
            if (step.stepId == verifyId) continue
            if (step.stepId == anchorStepId) continue
            if (verifyId in step.dependencies) continue
            val transitivelyDependent = transitivelyDependsOn(step.stepId, anchorStepId)
            val consumesPlayback =
                classifyPlaybackConsumption(step, expectedTitle, i > verifyIndex) == PlaybackConsumption.CONSUMER
            if (!transitivelyDependent && !consumesPlayback) continue
            // Gerbang yang membentuk siklus TIDAK boleh dilewati diam-diam. Bila anchor
            // sudah (transitif) bergantung pada langkah ini, menambahkan step -> verify
            // menutup lingkaran. Konsumen tidak aman ini diisolasi dengan menandainya
            // BLOCKED, sehingga scheduler tidak pernah menjalankannya sebelum bukti:
            // gagal-tertutup, bukan gagal-terbuka.
            if (transitivelyDependsOn(anchorStepId, step.stepId)) {
                if (step.status != PlannerStatus.SUCCEEDED) {
                    steps[i] = step.copy(
                        status = PlannerStatus.BLOCKED,
                        result = CYCLE_BLOCK_MESSAGE
                    )
                }
                continue
            }
            steps[i] = step.copy(dependencies = step.dependencies + verifyId)
            // Hanya konsumen yang SEMULA berada sebelum anchor yang berpindah ke belakang
            // verifikasi dan perlu memastikan konteks aplikasinya dibuka ulang (P2-B).
            if (consumesPlayback && i < anchorIndex) gatedConsumerIds.add(step.stepId)
        }

        // P2-B: pelihara konteks aplikasi. Konsumen yang dipindah ke belakang verifikasi
        // harus tetap berjalan di aplikasi tujuannya. Bila pembuka segmennya (mis.
        // "Buka WhatsApp") berada sebelum aksi pemutaran, aplikasi itu akan tergantikan
        // oleh pemutar saat "play" berjalan. Gerbang pembuka segmen pada verifikasi agar
        // aplikasi tujuan dibuka ULANG tepat sebelum konsumen, bukan menebak dari label.
        for (consumerId in gatedConsumerIds) {
            val consumerIndex = steps.indexOfFirst { it.stepId == consumerId }
            if (consumerIndex < 0) continue
            val openerIndex = appContextOpenerIndex(steps, consumerIndex)
            if (openerIndex < 0) continue
            val opener = steps[openerIndex]
            if (opener.stepId == verifyId || opener.stepId == anchorStepId) continue
            if (transitivelyDependsOn(opener.stepId, verifyId)) continue
            // Pembuka yang merupakan leluhur anchor berarti konsumen berada di segmen
            // pemutar yang sama; tidak ada pemindahan konteks yang perlu diulang.
            if (transitivelyDependsOn(anchorStepId, opener.stepId)) continue
            steps[openerIndex] = opener.copy(dependencies = opener.dependencies + verifyId)
        }

        // TATA ULANG mengikuti dependensi yang baru. Konsumen yang semula berada sebelum
        // anchor kini menunggu verifikasi, sehingga mesin eksekusi (yang berjalan menurut
        // urutan array) benar-benar menjalankan verifikasi LEBIH DULU. Idempoten pada graf
        // yang sudah valid: topo-sort stabil = identitas, jadi rencana lama tidak berubah.
        val orderedSteps = PlannerPlanParser.orderStepsByDependencies(steps)
        return task.copy(stepsJson = PlannerEntity.serializeSteps(orderedSteps))
    }

    /**
     * Indeks pembuka konteks aplikasi terdekat sebelum [index] (batas segmen aplikasi),
     * atau -1 bila tidak ada. Dipakai untuk memastikan aplikasi tujuan konsumen tetap
     * dibuka setelah verifikasi, bukan ditebak dari label layar.
     */
    private fun appContextOpenerIndex(steps: List<PlanStep>, index: Int): Int {
        for (i in index - 1 downTo 0) {
            if (MusicPlaybackIntent.isAppContextBoundary(steps[i])) return i
        }
        return -1
    }

    /**
     * Hubungan producer-consumer antara aksi pemutaran dan aksi lanjutan.
     * [CONSUMER] hanya untuk aksi yang benar-benar mentransfer/membagikan HASIL
     * pemutaran. [NONE] untuk aksi mandiri atau prasyarat internal pemutar.
     */
    private enum class PlaybackConsumption { NONE, CONSUMER }

    /**
     * Mengklasifikasikan apakah [step] mengonsumsi HASIL pemutaran, memakai hubungan
     * semantik (bukan sekadar kehadiran kata kirim/bagikan/audio).
     *
     * - Hanya aksi transfer ([consumerInteractionActions]) yang dapat menjadi konsumen;
     *   typeText/scroll/swipe/navigasi/openApp adalah PRASYARAT internal, bukan konsumen
     *   (P1-C).
     * - Rujukan artifak yang andal: judul yang diminta, anafora ("it", "that", "hasilnya",
     *   "tersebut"), atau frasa penunjuk + objek audio ("lagu tersebut", "that track").
     *   Ini adalah konsumen walau berada SEBELUM anchor (P1-A).
     * - Rujukan topik ("pesan tentang musik", "artikel tentang podcast") atau muatan
     *   mandiri yang konkret (lokasi/artikel/informasi) BUKAN konsumen; urutan pengguna
     *   dijaga (P2-A). Pesan generik ("kirim pesan (itu) ke Ali") juga mandiri — "itu"
     *   merujuk pada pesan, bukan artifak (R2) — sedangkan pasca-verifikasi pesan seperti
     *   itu tetap digerbang (kontrak lama).
     * - Transfer tanpa muatan yang dapat dipastikan ("kirim itu", "kirim ke Ali") ambigu
     *   -> gagal-tertutup (dianggap konsumen).
     * - Kata kerja pelaporan ("beri tahu", "beritahu", "lapor", "tell", "inform", "report")
     *   dihitung sebagai transfer (R1), sehingga pesan yang melaporkan status pemutaran
     *   ikut menunggu bukti.
     * - Muatan yang MENGKLAIM status pemutaran ("bahwa itu sedang diputar", "saying it's
     *   playing") tetap konsumen walau mengandung kata objek pesan ("pesan"/"text"): kata
     *   objek pesan tidak otomatis membuat aksi menjadi mandiri (R1/R2).
     */
    private fun classifyPlaybackConsumption(
        step: PlanStep,
        expectedTitle: String?,
        isAfterVerification: Boolean
    ): PlaybackConsumption {
        if (step.action !in consumerInteractionActions) return PlaybackConsumption.NONE
        val text = step.description + " " + step.target + " " + step.details
        if (!transferSignal.containsMatchIn(text)) return PlaybackConsumption.NONE
        // Rujukan artifak eksplisit: judul yang diminta atau frasa penunjuk objek audio.
        if (!expectedTitle.isNullOrBlank() && text.contains(expectedTitle, ignoreCase = true)) {
            return PlaybackConsumption.CONSUMER
        }
        if (demonstrativeArtifact.containsMatchIn(text)) return PlaybackConsumption.CONSUMER
        // (R1/R2) Muatan yang MENGKLAIM status pemutaran ("bahwa itu sedang diputar",
        // "saying it's playing") bergantung pada bukti. Kata objek pesan ("pesan"/"text")
        // TIDAK otomatis membuat aksi ini mandiri, jadi klaim status diperiksa lebih dulu.
        if (isPlaybackStatusReport(text)) return PlaybackConsumption.CONSUMER
        // (R4) Bila teks memuat klausa status pemutaran tetapi subjeknya BUKAN artifak
        // pemutaran (mis. "tell Ali that the meeting is currently playing"), ini bukan
        // transfer HASIL pemutaran. Keputusan subjek di atas bersifat otoritatif: jangan
        // jatuh ke anafora global yang akan keliru membaca penghubung klausa "that" sebagai
        // rujukan pemutaran. Kontrak pasca-verifikasi dipertahankan (transfer apa pun
        // menunggu bukti), sedangkan pra-anchor kasus ini mandiri.
        // Bila ada predikat status pemutaran tetapi subjek lokalnya bukan artifak audio,
        // isi pesan itu tidak berubah menjadi klaim musik hanya karena langkahnya muncul
        // setelah verifier. Urutan array bukan bukti dependensi semantik.
        if (playbackStatusPredicate.containsMatchIn(text)) return PlaybackConsumption.NONE
        // Rujukan topik ("tentang musik") atau muatan mandiri konkret bukan konsumen artifak.
        if (topicReference.containsMatchIn(text) && audioObjectNoun.containsMatchIn(text)) {
            return PlaybackConsumption.NONE
        }
        if (independentPayloadNoun.containsMatchIn(text)) return PlaybackConsumption.NONE
        // Bentuk transfer dengan objek eksplisit sebelum penerima (mis. "send the weather
        // forecast to Ali") juga mandiri tanpa perlu daftar kata benda yang terus membesar.
        if (hasExplicitIndependentTransferPayload(text)) return PlaybackConsumption.NONE
        // Transfer setelah verifier yang objeknya kosong/ambigu atau hanya menyebut wadah
        // pesan ("send a message") tetap gagal-tertutup. Urutan posisi bukan bukti
        // dependensi, tetapi payload yang belum menyatakan isi independennya belum aman.
        if (isAfterVerification) return PlaybackConsumption.CONSUMER
        // Pra-anchor, wadah pesan generik boleh diperlakukan sebagai payload mandiri.
        if (messagePayloadNoun.containsMatchIn(text)) return PlaybackConsumption.NONE
        // Anafora hasil pemutaran ("itu", "hasilnya", "it", "that").
        if (artifactAnaphora.containsMatchIn(text)) return PlaybackConsumption.CONSUMER
        // Transfer pra-anchor ambigu ("kirim itu ke Ali") -> gagal-tertutup.
        return PlaybackConsumption.CONSUMER
    }

    /**
     * Mendeteksi payload eksplisit yang ditulis sebelum penanda penerima ("send the report
     * to Ali", "kirim dokumen kepada Ali"). Pronoun atau payload audio tidak dibebaskan:
     * keduanya tetap ambigu/berkaitan dengan hasil pemutaran dan harus gagal-tertutup.
     */
    private fun hasExplicitIndependentTransferPayload(text: String): Boolean {
        // A message container alone is NOT an explicit payload. For example,
        // "send a message to Ali" remains ambiguous and must stay behind the
        // verification gate. Only a substantive object ("weather forecast") or
        // an explicit topic ("a text about the conference") is independent.
        val payload = explicitTransferPayloadBeforeRecipient.find(text)
            ?.groupValues
            ?.getOrNull(1)
            ?.trim()
            .orEmpty()
        if (payload.isNotBlank() &&
            !audioObjectNoun.containsMatchIn(payload) &&
            !messageContainerNoun.containsMatchIn(payload) &&
            !artifactAnaphora.containsMatchIn(payload)
        ) {
            return wordToken.containsMatchIn(payload)
        }

        // Support both natural transfer orders:
        // "send Ali a text about the conference" and
        // "send a text about the conference to Ali".
        // The topic is independent only when it is concrete and does not refer
        // to a playback artifact (audio noun or anaphoric reference).
        val topic = recipientFirstMessageTopic.find(text)?.groupValues?.getOrNull(1)?.trim()
            ?: messageTopicBeforeRecipient.find(text)?.groupValues?.getOrNull(1)?.trim()
            ?: return false
        return topic.isNotBlank() &&
            !audioObjectNoun.containsMatchIn(topic) &&
            !artifactAnaphora.containsMatchIn(topic)
    }

    /**
     * Muatan pesan yang MENGKLAIM/melaporkan status pemutaran, mis. "bahwa itu sedang
     * diputar", "saying it's playing", "that the music is playing". Aksi semacam ini
     * mentransfer KESIMPULAN tentang hasil pemutaran, sehingga harus menunggu bukti —
     * terlepas dari kata objek pesan ("pesan"/"message"/"text") yang dikandungnya.
     *
     * Dua sinyal diperlukan sekaligus agar tidak salah menggerbang pesan generik:
     *  1. predikat status pemutaran (sedang diputar / is playing / already playing), dan
     *  2. SUBJEK dari predikat itu sendiri adalah rujukan pemutaran.
     *
     * (R3) Pemeriksaan rujukan harus LOKAL pada subjek predikat, bukan kecocokan global
     * pada seluruh teks. Contoh salah-gerbang: "Play song Bunga, then send that message to
     * Ali saying the meeting is playing." — di sini "that" merujuk pada PESAN dan subjek
     * predikat "is playing" adalah "the meeting", bukan artifak pemutaran. Kecocokan global
     * (anafora "that" di mana pun + predikat "is playing" di mana pun) akan keliru
     * menggerbang aksi mandiri ini. Karena itu subjek jendela kata tepat sebelum predikat
     * (dan bentuk predikat yang sudah memuat anafora seperti "it's playing") yang diperiksa.
     *
     * (R4) Dalam jendela subjek, "that"/"this" yang diikuti determiner ("that the ...")
     * adalah PENGHUBUNG klausa, bukan anafora artifak: subjek sebenarnya adalah frasa
     * setelahnya ("that the meeting is playing" -> subjek "the meeting"). Penghubung itu
     * dibuang sebelum memeriksa rujukan pemutaran, sehingga "tell Ali that the meeting is
     * currently playing" tetap mandiri, sedangkan "tell Ali that the song is currently
     * playing" tetap digerbang (objek audio) dan "tell Ali that it is currently playing"
     * tetap digerbang (anafora "it" yang benar-benar subjek).
     */
    private fun isPlaybackStatusReport(text: String): Boolean {
        for (match in playbackStatusPredicate.findAll(text)) {
            // Bentuk predikat yang sudah membawa subjek anaforis ("it's playing").
            val startsWithAnaphora = artifactAnaphora.find(match.value)?.range?.first == 0
            if (startsWithAnaphora) return true
            val before = text.substring(0, match.range.first)
            val window = trailingWordTokens(before, PLAYBACK_SUBJECT_WINDOW_TOKENS)
            val subject = clauseConnector.replace(window, " ")
            if (artifactAnaphora.containsMatchIn(subject) || audioObjectNoun.containsMatchIn(subject)) {
                return true
            }
        }
        return false
    }

    /**
     * Penghubung klausa sebelum determiner ("that the") atau subjek bare plural
     * ("that meetings"). Bentuk plural non-audio setelah "that" adalah klausa pelengkap,
     * bukan pronomina artifak. Nama objek audio ("that songs/tracks") dikecualikan agar
     * rujukan musik yang sah tetap digerbang.
     */
    private val clauseConnector = Regex(
        """(?iu)\b(?:that|this)\s+(?:the|a|an)\b|\bthat\s+(?!(?:songs?|tracks?|playlists?|albums?|audios?|podcasts?|music)\b)[\p{L}\p{N}]{3,}s\b"""
    )

    /**
     * Jendela kata (token huruf/angka) tepat sebelum posisi tertentu. Dipakai untuk
     * memeriksa SUBJEK lokal dari predikat status pemutaran, sehingga rujukan pemutaran
     * yang jauh (mis. anafora yang merujuk pesan lain) tidak ikut terhitung.
     */
    private fun trailingWordTokens(text: String, count: Int): String {
        val tokens = wordToken.findAll(text).map { it.value }.toList()
        if (tokens.isEmpty()) return ""
        return tokens.takeLast(count).joinToString(" ")
    }

    /** Token kata Unicode sederhana (huruf/angka, dengan apostrof internal). */
    private val wordToken = Regex("""(?iu)[\p{L}\p{N}]+(?:['\u2019][\p{L}\p{N}]+)*""")

    /** Berapa kata tepat sebelum predikat yang diperiksa sebagai subjeknya. */
    private const val PLAYBACK_SUBJECT_WINDOW_TOKENS = 3

    /** Predikat yang menyatakan pemutaran sedang/sudah berlangsung. */
    private val playbackStatusPredicate = Regex(
        """(?iu)(?:(?:sedang|lagi|masih|sudah|telah|kini|sekarang)\s+di?(?:putar|mainkan|nyalakan|berputar))""" +
            """|(?:(?:is|are|was|were)\s+(?:now\s+|currently\s+)?playing)""" +
            """|(?:it['\u2019]?s?\s+(?:now\s+|currently\s+)?playing)""" +
            """|(?:(?:now|currently|already)\s+playing)""" +
            """|(?:playing\s+now)"""
    )

    /** Aksi yang dapat mentransfer/membagikan sesuatu (kandidat konsumen). */
    private val consumerInteractionActions = setOf(ToolRegistry.CLICK_TEXT, ToolRegistry.TAP_AT)

    private val transferSignal = Regex(
        """(?iu)\b(kirim|kirimkan|mengirim|mengirimkan|send|bagikan|berbagi|share|balas|reply|teruskan|forward|unggah|upload|""" +
            """beri\s+tahu|beritahu|kabari|kasih\s+ta(?:h|u)u|lapor|laporkan|inform|informasikan|report|tell)\b"""
    )

    private val audioObjectNoun = Regex(
        """(?iu)\b(lagu|lagunya|musik|music|song|songs|track|playlist|album|audio|podcast)\b"""
    )

    /** Payload leksikal eksplisit sebelum preposisi penerima; tanpa daftar domain benda. */
    private val explicitTransferPayloadBeforeRecipient = Regex(
        """(?iu)\b(?:kirim|kirimkan|mengirim|mengirimkan|send|bagikan|berbagi|share|teruskan|forward|unggah|upload)\s+(?:(?:the|a|an|some|sebuah|suatu|that|this)\s+)?(?!(?:it|them|those|these|itu|hasilnya|hasil|tersebut)\b)([\p{L}\p{N}][\p{L}\p{N}'’-]*(?:\s+[\p{L}\p{N}][\p{L}\p{N}'’-]*){0,3})\s+\b(?:to|ke|kepada|with)\b"""
    )

    /** Message containers are not content: their presence alone must not release a gate. */
    private val messageContainerNoun = Regex(
        """(?iu)\b(message|messages|text|texts|pesan|teks|note|notes|email|emails|sms|dm)\b"""
    )

    /** Recipient-first: "send Ali a text about the conference". */
    private val recipientFirstMessageTopic = Regex(
        """(?iu)\b(?:send|kirim|kirimkan|mengirim|mengirimkan|share|bagikan|teruskan|forward)\s+(?:to\s+)?(?:[\p{L}\p{N}][\p{L}\p{N}'’-]*\s+){1,3}(?:(?:a|an|the|sebuah|suatu)\s+)?(?:text|message|note|pesan|teks)\s+(?:about|regarding|concerning|on|tentang|mengenai|seputar)\s+((?:(?:the|a|an|some|sebuah|suatu)\s+)?[\p{L}\p{N}][\p{L}\p{N}'’-]*(?:\s+[\p{L}\p{N}][\p{L}\p{N}'’-]*){0,5})"""
    )

    /** Payload-first message topic: "send a text about the conference to Ali". */
    private val messageTopicBeforeRecipient = Regex(
        """(?iu)\b(?:send|kirim|kirimkan|mengirim|mengirimkan|share|bagikan|teruskan|forward)\s+(?:(?:a|an|the|sebuah|suatu)\s+)?(?:text|message|note|pesan|teks)\s+(?:about|regarding|concerning|on|tentang|mengenai|seputar)\s+((?:(?:the|a|an|some|sebuah|suatu)\s+)?[\p{L}\p{N}][\p{L}\p{N}'’-]*(?:\s+[\p{L}\p{N}][\p{L}\p{N}'’-]*){0,5})\s+\b(?:to|ke|kepada)\b"""
    )

    /** Anafora yang merujuk hasil pemutaran ("it", "that", "hasilnya", "itu"). */
    private val artifactAnaphora = Regex(
        """(?iu)\b(it|that|this|them|tersebut|hasilnya|hasil|itu)\b"""
    )

    /** Frasa penunjuk + objek audio ("lagu tersebut", "that track", "the song"). */
    private val demonstrativeArtifact = Regex(
        """(?iu)(\b(that|this|the|tersebut|itu)\s+(lagu|lagunya|musik|music|song|songs|track|playlist|album|audio|podcast)\b)""" +
            """|""" +
            """(\b(lagu|lagunya|musik|music|song|songs|track|playlist|album|audio|podcast)\s+(itu|tersebut|tadi|ini|yang)\b)"""
    )

    /** Rujukan topik, bukan artifak ("pesan tentang musik", "artikel tentang podcast"). */
    private val topicReference = Regex(
        """(?iu)\b(tentang|about|mengenai|seputar|membahas|bahas|ulas)\b"""
    )

    /** Muatan mandiri konkret yang jelas bukan hasil pemutaran. */
    private val independentPayloadNoun = Regex(
        """(?iu)\b(lokasi|location|alamat|address|rapat|meeting|jadwal|schedule|agenda|kalender|calendar|""" +
            """nomor|number|kontak|contact|artikel|article|informasi|information|info|berita|news|""" +
            """rekap|ringkasan|summary)\b"""
    )

    /** Muatan pesan generik yang bersifat mandiri (pra-anchor). */
    private val messagePayloadNoun = Regex(
        """(?iu)\b(pesan|message|teks|text|halo|hai|sapaan|ucapan|salam)\b"""
    )

    /**
     * Jaga agar hasil observasi akhir musik tidak diklaim SUCCEEDED tanpa bukti
     * MediaSession yang valid. [before] adalah keadaan MediaSession sebelum aksi.
     */
    fun verifyObservation(
        goal: String,
        action: String,
        target: String,
        result: ActionResult,
        before: MusicPlaybackEvidence.PlaybackState = MusicPlaybackEvidence.PlaybackState.Unavailable,
        expectedTitle: String? = null,
        expectedPackage: String? = null,
        baselineExpectedPackage: String? = null,
        steps: List<PlanStep>? = null
    ): ActionResult {
        if (!requiresPlaybackProof(goal, steps) ||
            action != ToolRegistry.OBSERVE_SCREEN ||
            !target.equals("musicPlayback", ignoreCase = true) ||
            result.status != ActionStatus.SUCCEEDED
        ) return result

        val after = MusicPlaybackEvidence.parseEvidence(result.message)
        val verdict = MusicPlaybackEvidence.evaluate(
            before = before,
            after = after,
            expectedTitle = expectedTitle,
            expectedPackage = expectedPackage,
            baselineExpectedPackage = baselineExpectedPackage,
            titleExpectation = resolveTitleExpectation(goal, expectedTitle)
        )
        if (verdict == MusicPlaybackEvidence.Verdict.VERIFIED) return result
        return result.copy(status = ActionStatus.RESULT_UNKNOWN, message = verdictMessage(verdict))
    }

    /**
     * Varian berbasis tugas: mengevaluasi bukti untuk langkah verifikasi
     * `musicPlayback`, dengan cakupan rencana (bukan hanya kata kunci tujuan).
     */
    fun verifyObservationFor(
        task: PlannerEntity,
        action: String,
        target: String,
        result: ActionResult,
        before: MusicPlaybackEvidence.PlaybackState = MusicPlaybackEvidence.PlaybackState.Unavailable,
        expectedTitle: String? = null,
        expectedPackage: String? = null,
        baselineExpectedPackage: String? = null
    ): ActionResult {
        if (!requiresPlaybackProofFor(task) ||
            action != ToolRegistry.OBSERVE_SCREEN ||
            !target.equals("musicPlayback", ignoreCase = true) ||
            result.status != ActionStatus.SUCCEEDED
        ) return result

        val after = MusicPlaybackEvidence.parseEvidence(result.message)
        val verdict = MusicPlaybackEvidence.evaluate(
            before = before,
            after = after,
            expectedTitle = expectedTitle,
            expectedPackage = expectedPackage,
            baselineExpectedPackage = baselineExpectedPackage,
            titleExpectation = resolveTitleExpectation(task.userGoal, expectedTitle)
        )
        if (verdict == MusicPlaybackEvidence.Verdict.VERIFIED) return result
        return result.copy(status = ActionStatus.RESULT_UNKNOWN, message = verdictMessage(verdict))
    }

    /**
     * Package pemutar target untuk jalur aksi tunggal, diambil dari bukti yang paling
     * andal dan tidak pernah menebak Musicolet:
     *
     * 1. package yang BENAR-BENAR diluncurkan executor ([ActionResult.packageName]) bila
     *    aksinya `openApp` ke pemutar audio (mis. Spotify -> `com.spotify.music`);
     * 2. pemutar yang disebut eksplisit di dalam tujuan (resolver label pemutar dikenal);
     * 3. `null` bila target tidak dapat dipastikan -> verifikasi gagal-tertutup.
     */
    fun resolveSingleActionTargetPackage(goal: String, action: String, result: ActionResult): String? {
        val executed = result.packageName?.trim().orEmpty()
        if (action == ToolRegistry.OPEN_APP && executed.isNotEmpty() &&
            MusicPlaybackIntent.isLikelyAudioPlayer(executed)
        ) {
            return executed
        }
        return MusicPlayerTargetResolver.resolveMentionedPlayer(goal)
    }

    /**
     * Target VERIFIKASI musik untuk jalur aksi tunggal (N2). Tiga konsep dipisahkan:
     * pemutar yang DIMINTA pengguna, aplikasi yang DILUNCURKAN, dan aplikasi yang
     * DITERIMA sebagai target verifikasi. Urutan prioritas:
     *
     * 1. Pemutar yang disebut EKSPLISIT di tujuan menang mutlak. Bila package peluncuran
     *    berbeda dari pemutar eksplisit, hasilnya package eksplisit itu (bukan package
     *    yang kebetulan diluncurkan) sehingga bukti pemutar yang salah TIDAK PERNAH
     *    memuaskan permintaan. Bila tidak ada pemutar eksplisit yang dapat dipetakan,
     *    hasilnya null -> gagal-tertutup.
     * 2. Tanpa pemutar eksplisit: package peluncuran diterima hanya bila pemutar audio
     *    yang dikenal ([MusicPlaybackIntent.isLikelyAudioPlayer]); package sistem/resolver
     *    selalu ditolak.
     * 3. Permintaan generik ("music"/"musik"): resolusi tepercaya lewat kategori
     *    APP_MUSIC (default tunggal atau satu kandidat; resolver ditolak). Hasil yang
     *    sah diterima walau nama package-nya tidak memuat kata "music"/"audio"/"media".
     *
     * Selain itu null -> verifikasi gagal-tertutup.
     */
    fun resolveMusicVerificationTargetPackage(
        goal: String,
        launchedPackage: String?,
        context: android.content.Context?
    ): String? {
        // 1) Pemutar eksplisit menang; package peluncuran yang berbeda tidak menimpa.
        val mentioned = MusicPlayerTargetResolver.resolveMentionedPlayer(goal)
        if (mentioned != null) return mentioned
        // Pemutar disebut eksplisit tetapi tidak dapat dipetakan ke package pasti:
        // jangan jatuh ke package peluncuran apa pun -> gagal-tertutup.
        if (MusicPlayerTargetResolver.namesAnyPlayer(goal)) return null

        val launched = launchedPackage?.trim()?.takeIf { it.isNotEmpty() }
        // 2) Package peluncuran: hanya pemutar audio dikenal; resolver sistem ditolak.
        if (launched != null &&
            !MusicPlaybackTargetPolicy.isSystemResolverPackage(launched) &&
            MusicPlaybackIntent.isLikelyAudioPlayer(launched)
        ) {
            return launched
        }
        // 3) Permintaan generik: resolusi tepercaya APP_MUSIC.
        if (!MusicPlayerTargetResolver.isGenericMusicRequest(goal)) return null
        val pm = try { context?.packageManager } catch (_: Exception) { null }
        return when (val resolution = MusicPlayerTargetResolver.resolveGenericMusic(pm)) {
            is MusicPlaybackTargetPolicy.Result.Resolved -> resolution.packageName
            else -> null
        }
    }

    /**
     * True bila [goal] menyebut pemutar audio tertentu secara eksplisit (mis. "di
     * Spotify") TETAPI aplikasi yang benar-benar terbuka/teramati [launchedPackage]
     * adalah pemutar LAIN. Kondisi ini berarti aplikasi yang diminta tidak dihormati:
     * bukti dari pemutar yang salah TIDAK BOLEH memverifikasi apa pun (gagal-tertutup,
     * dilaporkan sebagai batas nyata, bukan diganti diam-diam).
     */
    fun requestedPlayerConflictsWithLaunch(goal: String, launchedPackage: String?): Boolean {
        val mentioned = MusicPlayerTargetResolver.resolveMentionedPlayer(goal) ?: return false
        val launched = launchedPackage?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        if (mentioned.equals(launched, ignoreCase = true)) return false
        return MusicPlaybackIntent.isLikelyAudioPlayer(launched)
    }

    fun verifySingleAction(
        goal: String,
        action: String,
        result: ActionResult,
        before: MusicPlaybackEvidence.PlaybackState = MusicPlaybackEvidence.PlaybackState.Unavailable,
        expectedTitle: String? = null,
        expectedPackage: String? = null,
        baselineExpectedPackage: String? = null
    ): ActionResult {
        if (!requiresPlaybackProof(goal) || result.status != ActionStatus.SUCCEEDED) return result
        // Target pemutar eksplisit yang tidak dihormati peluncuran nyata: jangan biarkan
        // bukti pemutar lain memverifikasi -> hasil tidak pasti dengan alasan yang jujur.
        if (requestedPlayerConflictsWithLaunch(goal, result.packageName)) {
            return result.copy(
                status = ActionStatus.RESULT_UNKNOWN,
                message = "Pemutar yang diminta tidak sesuai dengan aplikasi yang terbuka (${result.packageName}); " +
                    "aSu tidak mengklaim musik berhasil diputar di pemutar yang diminta."
            )
        }
        // Tidak ada default Musicolet: package target berasal dari pemanggil (hasil
        // eksekusi/resolusi nyata) atau di-resolve dari bukti; bila tetap tak pasti,
        // [MusicPlaybackEvidence.evaluate] mengembalikan TARGET_UNRESOLVED.
        val targetPackage = expectedPackage?.takeIf { it.isNotBlank() }
            ?: resolveSingleActionTargetPackage(goal, action, result)
        if (action == ToolRegistry.OBSERVE_SCREEN) {
            val after = MusicPlaybackEvidence.parseEvidence(result.message)
            val verdict = MusicPlaybackEvidence.evaluate(
                before = before,
                after = after,
                expectedTitle = expectedTitle,
                expectedPackage = targetPackage,
                baselineExpectedPackage = baselineExpectedPackage,
                titleExpectation = resolveTitleExpectation(goal, expectedTitle)
            )
            if (verdict == MusicPlaybackEvidence.Verdict.VERIFIED) return result
            return result.copy(status = ActionStatus.RESULT_UNKNOWN, message = verdictMessage(verdict))
        }
        return result.copy(
            status = ActionStatus.RESULT_UNKNOWN,
            message = "Aksi tunggal " + action + " selesai, tetapi belum ada bukti MediaSession STATE_PLAYING pada pemutar target. aSu tidak mengklaim musik berhasil diputar."
        )
    }

    /**
     * Harapan judul berasal dari tujuan pengguna (sumber kebenaran). Judul eksplisit
     * yang sudah diekstrak dipakai bila tujuan tidak memberi petunjuk judul; judul
     * yang diminta tetapi tak terurai tetap [MusicPlaybackEvidence.TitleExpectation.Unresolved].
     */
    private fun resolveTitleExpectation(
        goal: String,
        expectedTitle: String?
    ): MusicPlaybackEvidence.TitleExpectation {
        val fromGoal = MusicPlaybackEvidence.titleExpectation(goal)
        if (fromGoal is MusicPlaybackEvidence.TitleExpectation.Generic && !expectedTitle.isNullOrBlank()) {
            return MusicPlaybackEvidence.TitleExpectation.Specific(expectedTitle)
        }
        return fromGoal
    }

    /**
     * Result of a single-action playback check together with the proof it produced.
     * The proof is present only when the MediaSession verdict was VERIFIED, so callers
     * never need to reinterpret the action status as playback evidence.
     */
    data class PlaybackVerification(
        val result: ActionResult,
        val proof: SingleActionProof?
    )

    /**
     * Same rules as [verifySingleAction], but returns the authoritative proof that the
     * goal gate and the attestation authority require instead of a caller-held boolean.
     * The proof names the attempt, action, target and observation time, so a proof from
     * another attempt or another target is rejected downstream.
     */
    fun verifySingleActionWithProof(
        goal: String,
        action: String,
        result: ActionResult,
        attemptId: String,
        operationId: String,
        target: String,
        /** The dispatched action this proof belongs to; observation is only the probe. */
        proofAction: String = action,
        before: MusicPlaybackEvidence.PlaybackState = MusicPlaybackEvidence.PlaybackState.Unavailable,
        expectedTitle: String? = null,
        expectedPackage: String? = null,
        baselineExpectedPackage: String? = null,
        observedAt: Long = System.currentTimeMillis()
    ): PlaybackVerification {
        val verified = verifySingleAction(
            goal = goal,
            action = action,
            result = result,
            before = before,
            expectedTitle = expectedTitle,
            expectedPackage = expectedPackage,
            baselineExpectedPackage = baselineExpectedPackage
        )
        if (verified.status != ActionStatus.SUCCEEDED || !requiresPlaybackProof(goal)) {
            return PlaybackVerification(verified, null)
        }
        // Reaching SUCCEEDED here means verifySingleAction ran the MediaSession
        // evaluation and returned VERIFIED; a non-observation action is always
        // downgraded by that function.
        val proof = SingleActionProof(
            kind = ProofKind.PLAYBACK,
            attemptId = attemptId,
            operationId = operationId,
            action = proofAction,
            target = target,
            targetPackage = expectedPackage ?: verified.packageName,
            detail = expectedTitle.orEmpty(),
            verifiedAt = observedAt
        )
        return PlaybackVerification(verified, proof)
    }

    /**
     * Langkah verifikasi musik hanya sah bila hasilnya memuat bukti MediaSession PLAYING.
     */
    fun hasVerifiedPlaybackStep(steps: List<PlanStep>): Boolean =
        steps.any {
            it.action == ToolRegistry.OBSERVE_SCREEN &&
                it.target.equals("musicPlayback", ignoreCase = true) &&
                it.status == PlannerStatus.SUCCEEDED &&
                MusicPlaybackEvidence.parseEvidence(it.result) is MusicPlaybackEvidence.PlaybackState.Playing
        }

    /**
     * (Workstream B/C) Apakah rencana memuat bukti pemutaran yang SAH untuk KONTEKS
     * saat ini. Tidak cukup langkah verifikasi berstatus SUCCEEDED: bukti tersimpan
     * wajib masih terikat pada pemutar target dan judul yang diminta. Bukti basi
     * (target berubah ke pemutar lain, judul berubah, atau paket salah) DITOLAK.
     */
    fun hasVerifiedPlaybackStepFor(task: PlannerEntity, targetPackage: String?): Boolean {
        val steps = task.parseSteps()
        val verify = steps.firstOrNull { isMusicVerificationStep(it) && it.status == PlannerStatus.SUCCEEDED }
            ?: return false
        val state = MusicPlaybackEvidence.parseEvidence(verify.result)
        val expectedTitle = MusicPlaybackEvidence.extractExpectedTitle(task.userGoal)
        // (F1) Selain konteks package/judul, bukti WAJIB terikat pada generasi rencana
        // dan identitas anchor/aksi yang sedang dijalankan. Bukti legacy tanpa
        // pengikatan, atau bukti dari generasi/anchor lain, DITOLAK (gagal-tertutup).
        if (!evidenceBindingMatches(verify, task, targetPackage, expectedTitle)) return false
        return MusicPlaybackEvidence.playbackEvidenceSatisfiesContext(
            state = state,
            expectedPackage = targetPackage,
            titleExpectation = MusicPlaybackEvidence.contextTitleExpectation(task.userGoal, expectedTitle)
        )
    }

    /**
     * (P2-1) Proyeksi pemulihan untuk tugas yang memerlukan bukti pemutaran. Recovery
     * TIDAK boleh mempromosikan tugas ke SUCCEEDED hanya karena semua langkah berstatus
     * SUCCEEDED: snapshot status saja tidak membuktikan pemutaran.
     *
     * Bila struktur rencana tersimpan rusak, atau bukti pemutaran kanonik tidak sah
     * untuk konteks saat ini, tugas dikembalikan sebagai salinan berstatus RESULT_UNKNOWN
     * (non-sukses). Langkah yang sudah SUCCEEDED DIPERTAHANKAN apa adanya sehingga tidak
     * ada aksi non-idempoten yang dijalankan ulang; hanya observasi MediaSession
     * read-only yang akan diulang saat re-entry. Bila bukti kanonik sah, tugas
     * dikembalikan apa adanya agar jalur terminal normal (yang memvalidasi ulang) yang
     * memutuskan sukses.
     */
    internal fun recoveryProjectionForInterruptedTask(task: PlannerEntity): PlannerEntity {
        val steps = task.parseStepsStrict()
            ?: return task.copy(
                status = PlannerStatus.RESULT_UNKNOWN,
                checkpoint = "Pemulihan: struktur rencana tersimpan tidak valid; sukses tidak diklaim dan data mentah dipertahankan.",
                errorSummary = "Rencana rusak setelah proses aSu terhenti. Tidak ada aksi yang diulang."
            )
        if (!requiresPlaybackProof(task.userGoal, steps)) return task
        // Resolusi package target tanpa Context: pemulihan berjalan tanpa UI. Urutan
        // mencerminkan resolvePlanPlaybackTargetPackage: pemutar yang disebut pengguna,
        // package target yang terekam saat eksekusi, package baseline, lalu target openApp
        // pemutar tunggal. Bila tidak ada yang dapat dipastikan -> null (gagal-tertutup).
        val targetPackage = MusicPlayerTargetResolver.resolveMentionedPlayer(task.userGoal)
            ?: com.example.asu.observe.MusicPlaybackTargetStore.get(task.taskId)
            ?: com.example.asu.observe.MusicPlaybackBaselineStore.get(task.taskId)?.expectedPackage
            ?: MusicPlayerTargetResolver.resolve(
                MusicPlaybackIntent.resolveUniquePlayerTarget(steps) ?: "", null
            )
        if (hasVerifiedPlaybackStepFor(task, targetPackage)) return task
        return task.copy(
            status = PlannerStatus.RESULT_UNKNOWN,
            checkpoint = "Pemulihan: bukti pemutaran belum sah; observasi MediaSession akan diulang tanpa mengulang aksi pemutaran.",
            errorSummary = "Semua langkah tampak selesai, tetapi bukti MediaSession belum terverifikasi. " +
                "Tidak ada aksi non-idempoten yang diulang; observasi read-only dijalankan ulang."
        )
    }

    // ================================================================
    // F1 — Pengikatan bukti pemutaran ke generasi rencana + identitas anchor
    // ================================================================

    private const val EVIDENCE_BINDING_VERSION = 1

    /** Marker generasi ketika tidak ada anchor tunggal yang dapat dipastikan (gagal-tertutup). */
    private const val NO_ANCHOR_GENERATION = "no-unique-anchor"

    /**
     * Digest stabil atas aksi pemutaran yang diverifikasi: langkah [anchorStepId] dan
     * seluruh dependensi transitifnya (mis. langkah `openApp` pemutar). Hanya identitas
     * langkah (stepId/action/target/dependensi) yang dihitung, bukan status/hasil/
     * deskripsi yang berubah saat resume; daftar diurutkan agar tata-ulang topologis
     * idempoten tidak mengubah generasi.
     *
     * Mengganti anchor, aksi pemutaran, aplikasi pemutar yang dibuka, atau dependensinya
     * menghasilkan generasi baru; resume, observasi ulang, atau mutasi langkah MANDIRI
     * yang tak terkait (mis. `openApp` lain yang dialihkan policy saat runtime) TIDAK.
     */
    internal fun planGeneration(task: PlannerEntity, anchorStepId: String): String {
        if (anchorStepId.isBlank()) return NO_ANCHOR_GENERATION
        val byId = task.parseSteps().associateBy { it.stepId }
        if (anchorStepId !in byId) return NO_ANCHOR_GENERATION
        val closure = LinkedHashSet<String>()
        val stack = ArrayDeque<String>()
        stack.addLast(anchorStepId)
        while (stack.isNotEmpty()) {
            val id = stack.removeLast()
            if (!closure.add(id)) continue
            byId[id]?.dependencies?.forEach { dep -> if (dep in byId) stack.addLast(dep) }
        }
        val canonical = closure.mapNotNull { byId[it] }
            .map { step ->
                buildString {
                    append(step.stepId).append('\u0001')
                    append(step.action).append('\u0001')
                    append(step.target).append('\u0001')
                    append(step.dependencies.sorted().joinToString(","))
                }
            }
            .sorted()
            .joinToString("\u0002")
        return sha256Hex(canonical)
    }

    /**
     * Anchor tunggal yang dipilih resolver ketat untuk rencana TANPA langkah verifikasi
     * [verifyStepId], atau null bila tidak ada anchor tunggal yang dapat dipastikan
     * (mis. lebih dari satu segmen pemutar). Dipakai HANYA saat membangun pengikatan,
     * sehingga bukti selalu terikat pada anchor yang lolos pemilihan ketat.
     */
    private fun resolverAnchorStepId(task: PlannerEntity, verifyStepId: String): String? {
        val withoutVerify = task.parseSteps().filter { it.stepId != verifyStepId }
        if (withoutVerify.isEmpty()) return null
        val anchorIndex = playbackAnchorIndex(withoutVerify, task.userGoal) ?: return null
        return withoutVerify.getOrNull(anchorIndex)?.stepId
    }

    /**
     * Anchor yang terekam pada pengikatan bukti [bindingJson], atau null bila pengikatan
     * kosong/tidak dapat di-parse/tidak memuat anchor. Dipakai untuk membandingkan anchor
     * lama dengan anchor yang baru dipilih saat rekonsiliasi (D-1 §12).
     */
    private fun bindingAnchorId(bindingJson: String): String? {
        if (bindingJson.isBlank()) return null
        return try {
            JSONObject(bindingJson).optString("anchorStepId", "").takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Membangun pengikatan bukti untuk langkah verifikasi [verifyStepId]: versi,
     * generasi rencana, identitas anchor + aksi pemutaran yang diverifikasi, serta
     * target package dan ekspektasi judul. Disimpan pada langkah verifikasi.
     * Mengembalikan string kosong bila tidak ada anchor tunggal yang dapat dipastikan
     * (gagal-tertutup: bukti tidak akan pernah dianggap sah).
     */
    internal fun buildEvidenceBinding(
        task: PlannerEntity,
        verifyStepId: String,
        expectedPackage: String?,
        expectedTitle: String?
    ): String {
        val anchorId = resolverAnchorStepId(task, verifyStepId) ?: return ""
        val anchor = task.parseSteps().firstOrNull { it.stepId == anchorId }
        return JSONObject().apply {
            put("v", EVIDENCE_BINDING_VERSION)
            put("generation", planGeneration(task, anchorId))
            put("anchorStepId", anchorId)
            put("anchorAction", anchor?.action.orEmpty())
            put("anchorTarget", anchor?.target.orEmpty())
            put("package", expectedPackage.orEmpty())
            put("title", expectedTitle.orEmpty())
        }.toString()
    }

    /**
     * (D-1) SATU validator kanonik bukti pemutaran. Semua jalur yang menerima bukti
     * tersimpan memakai fungsi ini: eksekusi normal, resume non-terminal, rekonsiliasi
     * bukti basi, dan revalidasi terminal "SUCCEEDED". Tidak ada definisi kedua yang
     * lebih lemah.
     *
     * Properti yang wajib dipenuhi (semuanya gagal-tertutup bila tidak):
     * 1. struktur rencana tersimpan valid (strict graph);
     * 2. tepat SATU langkah verifikasi musik;
     * 3. pengikatan ada dan dapat di-parse; versi didukung;
     * 4. generation ada (bukan marker tanpa anchor);
     * 5. anchor yang dirujuk ada dan identitasnya unik;
     * 6. anchor adalah interaksi pemutaran nyata;
     * 7. anchor berada di dalam segmen aplikasi pemutar;
     * 8. aksi dan target anchor cocok dengan pengikatan;
     * 9. generation rencana cocok dengan klosure dependensi anchor;
     * 10. anchor adalah anchor tunggal pilihan resolver ketat;
     * 11. package target cocok dengan pemutar yang di-resolve;
     * 12. judul yang diharapkan cocok dengan konteks tujuan saat ini.
     */
    internal fun evidenceBindingMatches(
        step: PlanStep,
        task: PlannerEntity,
        targetPackage: String?,
        expectedTitle: String?
    ): Boolean {
        // (1) Struktur rencana tersimpan harus valid untuk keputusan bukti. Rencana
        // rusak (id ganda, dependensi tak dikenal, siklus, JSON tak lengkap) tidak boleh
        // mempertahankan bukti sukses.
        val steps = task.parseStepsStrict() ?: return false
        // (2) Tepat satu langkah verifikasi musik. Struktur verifikasi ganda/ambigu tidak
        // dapat dipastikan; jangan menerima hanya karena satu blok bukti terlihat valid.
        if (steps.count { isMusicVerificationStep(it) } != 1) return false
        if (step.evidenceBinding.isBlank()) return false
        val binding = try {
            JSONObject(step.evidenceBinding)
        } catch (_: Exception) {
            return false
        }
        // (3) Versi pengikatan didukung.
        if (binding.optInt("v", -1) != EVIDENCE_BINDING_VERSION) return false
        val generation = binding.optString("generation", "")
        if (generation.isBlank() || generation == NO_ANCHOR_GENERATION) return false
        val anchorId = binding.optString("anchorStepId", "")
        if (anchorId.isBlank()) return false
        // (5) Anchor ada (identitas tunggal dijamin oleh langkah 10 di bawah).
        val anchorIndex = steps.indexOfFirst { it.stepId == anchorId }
        if (anchorIndex < 0) return false
        val anchor = steps[anchorIndex]
        // (6) Interaksi pemutaran nyata.
        if (!MusicPlaybackIntent.isPlaybackInteractionStep(anchor)) return false
        // (7) Di dalam segmen aplikasi pemutar.
        if (!MusicPlaybackIntent.isInsidePlayerSegment(steps, anchorIndex)) return false
        // (8) Aksi dan target anchor cocok.
        if (binding.optString("anchorAction", "") != anchor.action) return false
        if (binding.optString("anchorTarget", "") != anchor.target) return false
        // (9) Generation cocok (klosure dependensi anchor tidak berubah).
        if (generation != planGeneration(task, anchorId)) return false
        // (10) Anchor tunggal pilihan resolver ketat (gagal-tertutup bila ambigu).
        if (!isStrictResolverAnchorForBinding(steps, step, anchorId, task.userGoal)) return false
        // (11) Package target cocok dengan pemutar yang di-resolve.
        if (!binding.optString("package", "").equals(targetPackage.orEmpty(), ignoreCase = true)) return false
        // (12) Judul yang diharapkan cocok dengan konteks saat ini.
        if (binding.optString("title", "") != expectedTitle.orEmpty()) return false
        return true
    }

    private fun sha256Hex(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    /** True bila rencana memuat langkah verifikasi MediaSession (musicPlayback) apa pun. */
    fun hasPlaybackVerificationStep(steps: List<PlanStep>): Boolean =
        steps.any { isMusicVerificationStep(it) }

    private fun verdictMessage(verdict: MusicPlaybackEvidence.Verdict): String = when (verdict) {
        MusicPlaybackEvidence.Verdict.UNAVAILABLE ->
            "MediaSession tidak dapat dibaca (izin Notification Access belum diberikan atau sesi tidak tersedia). Tujuan musik belum terbukti; aSu tidak mengklaim SUCCEEDED."
        MusicPlaybackEvidence.Verdict.NOT_PLAYING ->
            "Tidak ada MediaSession berstatus STATE_PLAYING. Tujuan musik belum tercapai; aSu tidak mengklaim SUCCEEDED atau mengulang klik secara buta."
        MusicPlaybackEvidence.Verdict.WRONG_APP ->
            "Audio yang diputar berasal dari aplikasi lain, bukan pemutar target. Ini bukan bukti tujuan musik tercapai."
        MusicPlaybackEvidence.Verdict.TARGET_UNRESOLVED ->
            "Aplikasi pemutar target tidak dapat dipastikan, sehingga tidak ada MediaSession yang dapat dijadikan bukti. aSu tidak mengklaim SUCCEEDED; sebutkan aplikasi pemutar dengan jelas."
        MusicPlaybackEvidence.Verdict.ALREADY_PLAYING ->
            "Lagu sudah diputar sebelum aksi ini, jadi pemutaran aktif bukan hasil aksi baru. Status tidak dapat dipastikan; aSu tidak mengklaim SUCCEEDED."
        MusicPlaybackEvidence.Verdict.TITLE_MISMATCH ->
            "Pemutar target memutar judul yang berbeda dari lagu yang diminta. Tujuan musik belum terbukti tercapai."
        MusicPlaybackEvidence.Verdict.TITLE_UNRESOLVED ->
            "Permintaan menyebut judul lagu spesifik, tetapi judul itu tidak dapat dipastikan. aSu tidak menganggap lagu apa pun yang sedang diputar sebagai keberhasilan; sebutkan judul lagu dengan lebih jelas."
        MusicPlaybackEvidence.Verdict.BASELINE_UNVERIFIED ->
            "Baseline MediaSession tidak memuat identitas package pemutar target, sehingga tidak dapat dipastikan terikat pada target yang sama. aSu tidak mengklaim SUCCEEDED."
        MusicPlaybackEvidence.Verdict.BASELINE_TARGET_MISMATCH ->
            "Baseline MediaSession berasal dari pemutar yang berbeda dari target observasi akhir. Baseline dari aplikasi lain tidak membuktikan tujuan musik tercapai; aSu tidak mengklaim SUCCEEDED."
        MusicPlaybackEvidence.Verdict.VERIFIED -> ""
    }
}
