package com.example.asu.planner

import com.example.asu.core.ActionEvidence
import com.example.asu.core.TermuxProbeSnapshot
import com.example.asu.executor.ToolRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Outcome evidence must be new, specific, task-correlated and tied to the action.
 * These tests pin the negative cases that previously produced false positives.
 */
class OutcomeEvidencePolicyTest {
    private val taskId = "task_evidence"
    private val sendGoal = "Kirim pesan test ke self dari wa"
    private val now = 10_000_000L
    private val actionAt = now - 1_000L
    private val beforeSend = listOf(
        "[com.whatsapp] Self",
        "[com.whatsapp] test",
        "[com.whatsapp] Kirim"
    )
    private val afterSend = listOf(
        "[com.whatsapp] Self",
        "[com.whatsapp] Self: test — Pesan terkirim"
    )

    private fun cameraEvidence(
        task: String = taskId,
        step: String = "shutter",
        rowId: Long = 42L,
        actionTime: Long = actionAt,
        observedTime: Long = now
    ) = ActionEvidence.CameraCapture(
        taskId = task,
        stepId = step,
        mediaStoreRowId = rowId,
        actionAt = actionTime,
        observedAt = observedTime,
        ownerPackage = "com.android.camera2",
        displayName = "IMG_0042.jpg"
    )

    private fun sendStep(
        verifyText: String = "Pesan terkirim",
        target: String = "Kirim",
        description: String = "Kirim pesan"
    ) = PlanStep(
        stepId = "send",
        description = description,
        action = ToolRegistry.CLICK_TEXT,
        target = target,
        verifyText = verifyText
    )

    private fun priorSendSteps() = listOf(
        PlanStep("conversation", "Pilih chat", ToolRegistry.CLICK_TEXT, "Self"),
        PlanStep("body", "Ketik pesan", ToolRegistry.TYPE_TEXT, "test")
    )

    private fun assessSend(
        verifyText: String = "Pesan terkirim",
        prior: List<PlanStep> = priorSendSteps(),
        pre: List<String> = beforeSend,
        post: List<String> = afterSend,
        message: String = "Klik telah dikirim",
        actionPackage: String? = null
    ): OutcomeEvidence = OutcomeEvidencePolicy.assess(
        taskId = taskId,
        goal = sendGoal,
        step = sendStep(verifyText),
        priorSteps = prior,
        preActionLines = pre,
        postActionLines = post,
        actionMessage = message,
        actionStartedAt = actionAt,
        observedAt = now,
        actionPackage = actionPackage
    )!!

    private fun verified(step: PlanStep, evidence: OutcomeEvidence): PlanStep =
        step.copy(
            status = PlannerStatus.SUCCEEDED,
            result = "aksi selesai (${OutcomeEvidencePolicy.VERIFIED_MARKER})",
            outcomeEvidence = evidence.toJson().toString()
        )

    @Test
    fun controlLabelIsNotOutcomeEvidence() {
        val evidence = assessSend("Kirim")
        assertFalse(evidence.valid)
        assertTrue(evidence.reason, evidence.reason.contains("label kontrol"))
    }

    @Test
    fun checkmarkAloneIsNotSendEvidence() {
        val evidence = assessSend("✓")
        assertFalse(evidence.valid)
        assertTrue(evidence.reason, evidence.reason.contains("status pengiriman"))
    }

    @Test
    fun heavyCheckmarkAloneIsNotSendEvidence() {
        val evidence = assessSend("✔")
        assertFalse(evidence.valid)
        assertTrue(evidence.reason, evidence.reason.contains("status pengiriman"))
    }

    @Test
    fun statusWithoutMessageOrContactCorrelationIsRejected() {
        val evidence = assessSend(
            verifyText = "Terkirim",
            prior = emptyList(),
            post = listOf("[com.whatsapp] Terkirim")
        )
        assertFalse(evidence.valid)
        assertTrue(evidence.reason, evidence.reason.contains("tidak mengikat"))
    }

    @Test
    fun validSentStatusCorrelatedWithTypedMessageIsAccepted() {
        val evidence = assessSend()
        assertTrue(evidence.reason, evidence.valid)
        assertEquals(OutcomeEvidencePolicy.SOURCE_UI_STATUS, evidence.source)
        assertTrue(evidence.detail, evidence.detail.contains("message=test"))
        assertTrue(evidence.detail, evidence.detail.contains("recipient=self"))
        assertTrue(
            OutcomeEvidencePolicy.hasVerifiedEvidence(
                sendGoal,
                verified(sendStep(), evidence),
                taskId,
                now + 1_000L
            )
        )
    }

    @Test
    fun statusFromAnotherPackageIsRejectedWhenActionPackageIsKnown() {
        val evidence = assessSend(
            post = listOf("[com.android.systemui] Self: test — Pesan terkirim"),
            actionPackage = "com.whatsapp"
        )
        assertFalse(evidence.valid)
        assertTrue(
            evidence.reason,
            evidence.reason.contains("tidak terlihat") || evidence.reason.contains("tidak mengikat")
        )
    }

    @Test
    fun statusFromTheActionPackageIsAcceptedWhenPackageIsKnown() {
        val evidence = assessSend(actionPackage = "com.whatsapp")
        assertTrue(evidence.reason, evidence.valid)
    }

    @Test
    fun sentStatusForAnotherMessageIsRejected() {
        val evidence = assessSend(
            post = listOf(
                "[com.whatsapp] Self",
                "[com.whatsapp] Self: pesan lain — Pesan terkirim",
                "[com.whatsapp] test"
            )
        )
        assertFalse(evidence.valid)
        assertTrue(evidence.reason, evidence.reason.contains("tidak mengikat"))
    }

    @Test
    fun sentStatusFromAnotherConversationIsRejected() {
        val evidence = assessSend(
            post = listOf(
                "[com.whatsapp] Other",
                "[com.whatsapp] Other: test — Pesan terkirim"
            )
        )
        assertFalse(evidence.valid)
        assertTrue(evidence.reason, evidence.reason.contains("tidak mengikat"))
    }

    @Test
    fun plannedStatusDoesNotSubstituteForPostActionObservation() {
        val evidence = assessSend(
            post = listOf("[com.whatsapp] Self: test")
        )
        assertFalse(evidence.valid)
        assertTrue(evidence.reason, evidence.reason.contains("observasi pascaaksi"))
    }

    @Test
    fun deliveredStatusIsNotTreatedAsSent() {
        val evidence = assessSend(
            verifyText = "Pesan terkirim",
            post = listOf("[com.whatsapp] Self: test — Pesan delivered")
        )
        assertFalse(evidence.valid)
        assertTrue(evidence.reason, evidence.reason.contains("berbeda"))
    }

    @Test
    fun readStatusIsNotTreatedAsSent() {
        val evidence = assessSend(
            verifyText = "Pesan terkirim",
            post = listOf("[com.whatsapp] Self: test — Pesan dibaca")
        )
        assertFalse(evidence.valid)
        assertTrue(evidence.reason, evidence.reason.contains("berbeda"))
    }

    @Test
    fun negativeSentStatusIsNotEvidence() {
        val evidence = assessSend(
            post = listOf("[com.whatsapp] Self: test — Belum terkirim")
        )
        assertFalse(evidence.valid)
        assertTrue(evidence.reason, evidence.reason.contains("tidak muncul"))
    }

    @Test
    fun failedSentStatusIsNotEvidence() {
        val evidence = assessSend(
            post = listOf("[com.whatsapp] Self: test — Gagal terkirim")
        )
        assertFalse(evidence.valid)
        assertTrue(evidence.reason, evidence.reason.contains("tidak muncul"))
    }

    @Test
    fun pendingOrSendingStatusIsNotEvidence() {
        listOf(
            "[com.whatsapp] Self: test — Sedang mengirim",
            "[com.whatsapp] Self: test — Pending",
            "[com.whatsapp] Self: test — Queued",
            "[com.whatsapp] Self: test — Sending"
        ).forEach { line ->
            val evidence = assessSend(post = listOf(line))
            assertFalse(line, evidence.valid)
            assertTrue(line, evidence.reason.contains("tidak muncul"))
        }
    }

    @Test
    fun englishNotSentStatusIsNotEvidence() {
        val evidence = assessSend(
            post = listOf("[com.whatsapp] Self: test — Not sent")
        )
        assertFalse(evidence.valid)
        assertTrue(evidence.reason, evidence.reason.contains("tidak muncul"))
    }

    @Test
    fun negatedDeliveredStatusDoesNotProveDelivery() {
        val evidence = assessSend(
            verifyText = "Pesan delivered",
            post = listOf("[com.whatsapp] Self: test — Belum delivered")
        )
        assertFalse(evidence.valid)
        assertTrue(evidence.reason, evidence.reason.contains("tidak muncul"))
    }

    @Test
    fun unreadStatusDoesNotInvalidateAValidSentStatus() {
        val evidence = assessSend(
            post = listOf("[com.whatsapp] Self: test — Pesan terkirim, belum dibaca")
        )
        assertTrue(evidence.reason, evidence.valid)
        assertTrue(evidence.detail, evidence.detail.contains("status=SENT"))
    }

    @Test
    fun negativeRowDoesNotHideASeparatePositiveRowForTheSameMessage() {
        val evidence = assessSend(
            post = listOf(
                "[com.whatsapp] Self: test — Belum terkirim",
                "[com.whatsapp] Self: test — Pesan terkirim"
            )
        )
        assertTrue(evidence.reason, evidence.valid)
        assertTrue(evidence.detail, evidence.detail.contains("status=SENT"))
    }

    @Test
    fun statusAlreadyVisibleBeforeActionIsRejected() {
        val evidence = assessSend(
            pre = beforeSend + "[com.whatsapp] Self: test — Pesan terkirim",
            post = afterSend
        )
        assertFalse(evidence.valid)
        assertTrue(evidence.reason, evidence.reason.contains("sudah terlihat"))
    }

    @Test
    fun galleryLabelAloneIsNotPhotoEvidence() {
        val step = PlanStep("shutter", "Ambil foto", ToolRegistry.TAP_AT, "cameraShutter", verifyText = "Galeri")
        val evidence = OutcomeEvidencePolicy.assess(
            taskId = taskId,
            goal = "Ambil foto",
            step = step,
            preActionLines = listOf("[camera] Rana"),
            postActionLines = listOf("[camera] Galeri"),
            actionMessage = "Klik telah dikirim",
            actionStartedAt = actionAt,
            observedAt = now
        )!!
        assertFalse(evidence.valid)
        assertTrue(evidence.reason, evidence.reason.contains("MediaStore"))
    }

    @Test
    fun oldPhotoFileIsNotCurrentTaskEvidence() {
        val step = PlanStep("shutter", "Ambil foto", ToolRegistry.TAP_AT, "cameraShutter")
        val evidence = OutcomeEvidencePolicy.assess(
            taskId = taskId,
            goal = "Ambil foto",
            step = step,
            preActionLines = listOf("[camera] Rana"),
            actionMessage = "MediaStore menemukan file lama id 123 di galeri",
            actionStartedAt = actionAt,
            observedAt = now
        )!!
        assertFalse(evidence.valid)
        assertTrue(evidence.reason, evidence.reason.contains("MediaStore"))
    }

    @Test
    fun fakeMediaStoreTextWithoutTypedEvidenceIsRejected() {
        val step = PlanStep("shutter", "Ambil foto", ToolRegistry.TAP_AT, "cameraShutter")
        val evidence = OutcomeEvidencePolicy.assess(
            taskId = taskId,
            goal = "Ambil foto",
            step = step,
            preActionLines = listOf("[camera] Rana"),
            actionMessage = "MediaStore mencatat gambar baru (id 42) yang dikorelasikan dengan waktu rana; foto terbukti tersimpan di galeri.",
            actionStartedAt = actionAt,
            observedAt = now
        )!!
        assertFalse(evidence.valid)
        assertTrue(evidence.reason, evidence.reason.contains("objek evidence"))
    }

    @Test
    fun newCorrelatedMediaStorePhotoIsAccepted() {
        val step = PlanStep("shutter", "Ambil foto", ToolRegistry.TAP_AT, "cameraShutter")
        val evidence = OutcomeEvidencePolicy.assess(
            taskId = taskId,
            goal = "Ambil foto",
            step = step,
            preActionLines = listOf("[camera] Rana"),
            actionEvidence = cameraEvidence(),
            actionStartedAt = actionAt,
            observedAt = now
        )!!
        assertTrue(evidence.reason, evidence.valid)
        assertEquals(OutcomeEvidencePolicy.SOURCE_MEDIASTORE, evidence.source)
        assertTrue(evidence.detail, evidence.detail.contains("mediaId=42"))
        assertTrue(
            OutcomeEvidencePolicy.hasVerifiedEvidence(
                "Ambil foto",
                verified(step, evidence),
                taskId,
                now + 1_000L
            )
        )
    }

    @Test
    fun cameraEvidenceFromAnotherTaskOrStepIsRejected() {
        val step = PlanStep("shutter", "Ambil foto", ToolRegistry.TAP_AT, "cameraShutter")
        val otherTask = OutcomeEvidencePolicy.assess(
            taskId = taskId,
            goal = "Ambil foto",
            step = step,
            actionEvidence = cameraEvidence(task = "other-task"),
            actionStartedAt = actionAt,
            observedAt = now
        )!!
        assertFalse(otherTask.valid)
        assertTrue(otherTask.reason, otherTask.reason.contains("task lain"))

        val otherStep = OutcomeEvidencePolicy.assess(
            taskId = taskId,
            goal = "Ambil foto",
            step = step,
            actionEvidence = cameraEvidence(step = "other-step"),
            actionStartedAt = actionAt,
            observedAt = now
        )!!
        assertFalse(otherStep.valid)
        assertTrue(otherStep.reason, otherStep.reason.contains("step lain"))
    }

    @Test
    fun cameraEvidenceDoesNotRequireScreenText() {
        val step = PlanStep("shutter", "Ambil foto", ToolRegistry.TAP_AT, "cameraShutter")
        val evidence = OutcomeEvidencePolicy.assess(
            taskId = taskId,
            goal = "Ambil foto",
            step = step,
            preActionLines = emptyList(),
            actionEvidence = cameraEvidence(),
            actionStartedAt = actionAt,
            observedAt = now
        )!!
        assertTrue(evidence.reason, evidence.valid)
    }

    @Test
    fun cameraEvidenceWithMissingRowOrTimesIsRejected() {
        val step = PlanStep("shutter", "Ambil foto", ToolRegistry.TAP_AT, "cameraShutter")
        val missingRow = OutcomeEvidencePolicy.assess(
            taskId = taskId,
            goal = "Ambil foto",
            step = step,
            actionEvidence = cameraEvidence(rowId = 0L),
            actionStartedAt = actionAt,
            observedAt = now
        )!!
        assertFalse(missingRow.valid)

        val futureObservation = OutcomeEvidencePolicy.assess(
            taskId = taskId,
            goal = "Ambil foto",
            step = step,
            actionEvidence = cameraEvidence(observedTime = actionAt - 1L),
            actionStartedAt = actionAt,
            observedAt = now
        )!!
        assertFalse(futureObservation.valid)
    }

    @Test
    fun genericNewTextAfterDeleteIsNotCommitEvidence() {
        val goal = "Hapus akun"
        val step = PlanStep("commit", "Hapus akun", ToolRegistry.CLICK_TEXT, "Hapus", verifyText = "Berhasil")
        val evidence = OutcomeEvidencePolicy.assess(
            taskId = taskId,
            goal = goal,
            step = step,
            preActionLines = listOf("[app] Akun"),
            postActionLines = listOf("[app] Berhasil"),
            actionMessage = "Klik telah dikirim",
            actionStartedAt = actionAt,
            observedAt = now
        )!!
        assertFalse(evidence.valid)
        assertTrue(evidence.reason, evidence.reason.contains("konfirmasi penghapusan"))
    }

    @Test
    fun deleteConfirmationWithTargetIsAccepted() {
        val goal = "Hapus akun"
        val step = PlanStep("commit", "Hapus akun", ToolRegistry.CLICK_TEXT, "Hapus", verifyText = "Akun berhasil dihapus")
        val evidence = OutcomeEvidencePolicy.assess(
            taskId = taskId,
            goal = goal,
            step = step,
            preActionLines = listOf("[app] Akun"),
            postActionLines = listOf("[app] Akun berhasil dihapus"),
            actionMessage = "Klik telah dikirim",
            actionStartedAt = actionAt,
            observedAt = now
        )!!
        assertTrue(evidence.reason, evidence.valid)
        assertTrue(evidence.detail, evidence.detail.contains("kind=DELETE"))
        assertTrue(OutcomeEvidencePolicy.hasVerifiedEvidence(goal, verified(step, evidence), taskId, now + 1_000L))
    }

    @Test
    fun unrelatedTransactionConfirmationIsRejected() {
        val goal = "Beli tiket bioskop"
        val step = PlanStep("commit", "Bayar", ToolRegistry.CLICK_TEXT, "Bayar", verifyText = "Pembayaran berhasil")
        val evidence = OutcomeEvidencePolicy.assess(
            taskId = taskId,
            goal = goal,
            step = step,
            preActionLines = listOf("[app] Checkout"),
            postActionLines = listOf("[app] Pembayaran berhasil"),
            actionMessage = "Klik telah dikirim",
            actionStartedAt = actionAt,
            observedAt = now
        )!!
        assertFalse(evidence.valid)
        assertTrue(evidence.reason, evidence.reason.contains("tidak terkait target"))
    }

    @Test
    fun paymentConfirmationWithTargetIsAccepted() {
        val goal = "Beli tiket bioskop"
        val step = PlanStep("commit", "Bayar", ToolRegistry.CLICK_TEXT, "Bayar", verifyText = "Pembayaran berhasil")
        val evidence = OutcomeEvidencePolicy.assess(
            taskId = taskId,
            goal = goal,
            step = step,
            preActionLines = listOf("[app] Checkout"),
            postActionLines = listOf("[app] Pembayaran berhasil", "[app] Tiket bioskop"),
            actionMessage = "Klik telah dikirim",
            actionStartedAt = actionAt,
            observedAt = now
        )!!
        assertTrue(evidence.reason, evidence.valid)
        assertTrue(evidence.detail, evidence.detail.contains("kind=PAYMENT"))
    }

    private fun persistenceRead(
        task: String = taskId,
        step: String = "commit",
        targetIdentity: String = "profil:nama",
        recordId: String = "profile-123",
        version: String = "v2",
        previousVersion: String = "v1",
        value: String = "Budi",
        previousValue: String = "Ani",
        authoritative: Boolean = true,
        observedTime: Long = now
    ) = ActionEvidence.PersistenceRead(
        taskId = task,
        stepId = step,
        targetIdentity = targetIdentity,
        recordId = recordId,
        version = version,
        previousVersion = previousVersion,
        value = value,
        previousValue = previousValue,
        authoritative = authoritative,
        observedAt = observedTime
    )

    private fun dataChangeStep() =
        PlanStep("commit", "Simpan profil", ToolRegistry.CLICK_TEXT, "Simpan", verifyText = "Data berhasil disimpan")

    private fun dataChangeEvidence(
        evidence: ActionEvidence? = null,
        pre: List<String> = listOf("[app] Profil: Nama: Ani"),
        post: List<String> = listOf("[app] Data berhasil disimpan"),
        goal: String = "Ubah nama profil menjadi Budi"
    ): OutcomeEvidence {
        val step = dataChangeStep()
        return OutcomeEvidencePolicy.assess(
            taskId = taskId,
            goal = goal,
            step = step,
            priorSteps = listOf(PlanStep("type", "Ketik nama", ToolRegistry.TYPE_TEXT, "Budi")),
            preActionLines = pre,
            postActionLines = post,
            actionMessage = "Klik telah dikirim",
            actionEvidence = evidence,
            actionStartedAt = actionAt,
            observedAt = now
        )!!
    }

    @Test
    fun authoritativePersistenceReadIsAccepted() {
        val evidence = dataChangeEvidence(persistenceRead())
        assertTrue(evidence.reason, evidence.valid)
        assertEquals(OutcomeEvidencePolicy.SOURCE_PERSISTENCE_PROVIDER, evidence.source)
        assertTrue(evidence.detail, evidence.detail.contains("kind=DATA_CHANGE"))
        assertTrue(evidence.detail, evidence.detail.contains("recordId=profile-123"))
        assertTrue(evidence.detail, evidence.detail.contains("fresh=true"))
    }

    @Test
    fun dirtyFormValueVisibleBeforeAndAfterSaveIsRejected() {
        val evidence = dataChangeEvidence(
            evidence = null,
            pre = listOf("[app] Profil: Nama: Budi"),
            post = listOf("[app] Profil: Nama: Budi")
        )
        assertFalse(evidence.valid)
        assertTrue(evidence.reason, evidence.reason.contains("otoritatif"))
    }

    @Test
    fun optimisticUiUpdateWhileBackendUnchangedIsRejected() {
        val evidence = dataChangeEvidence(
            persistenceRead(version = "v1", previousVersion = "v1", value = "Ani", previousValue = "Ani")
        )
        assertFalse(evidence.valid)
        assertTrue(evidence.reason, evidence.reason.contains("tidak memuat nilai") || evidence.reason.contains("sudah ada"))
    }

    @Test
    fun genericSaveToastPlusChangedFormFieldIsRejected() {
        val evidence = dataChangeEvidence(
            evidence = null,
            pre = listOf("[app] Profil: Nama: Ani"),
            post = listOf("[app] Profil: Nama: Budi", "[app] Data berhasil disimpan")
        )
        assertFalse(evidence.valid)
        assertTrue(evidence.reason, evidence.reason.contains("otoritatif"))
    }

    @Test
    fun crossRecordObservationDoesNotProvePersistence() {
        val evidence = dataChangeEvidence(persistenceRead(targetIdentity = "akun:lain", recordId = "other-9"))
        assertFalse(evidence.valid)
        assertTrue(evidence.reason, evidence.reason.contains("tidak terikat"))
    }

    @Test
    fun staleRecordVersionIsRejected() {
        val evidence = dataChangeEvidence(persistenceRead(version = "v1", previousVersion = "v1"))
        assertFalse(evidence.valid)
        assertTrue(evidence.reason, evidence.reason.contains("versi record"))
    }

    @Test
    fun mismatchedRecordIdentityIsRejected() {
        val evidence = dataChangeEvidence(persistenceRead(targetIdentity = "pengaturan:lain"))
        assertFalse(evidence.valid)
        assertTrue(evidence.reason, evidence.reason.contains("tidak terikat"))
    }

    @Test
    fun providerUnavailableFailsClosed() {
        val evidence = dataChangeEvidence(evidence = null)
        assertFalse(evidence.valid)
        assertTrue(evidence.reason, evidence.reason.contains("otoritatif"))
    }

    @Test
    fun nonAuthoritativePersistenceReadIsRejected() {
        val evidence = dataChangeEvidence(persistenceRead(authoritative = false))
        assertFalse(evidence.valid)
        assertTrue(evidence.reason, evidence.reason.contains("bukan otoritatif"))
    }

    @Test
    fun dataChangeConfirmationAloneIsRejectedEvenWhenValueWasTypedBefore() {
        val evidence = dataChangeEvidence(
            evidence = null,
            pre = listOf("[app] Nama: Ani", "[app] Nama: Budi"),
            post = listOf("[app] Data berhasil disimpan")
        )
        assertFalse(evidence.valid)
        assertTrue(evidence.reason, evidence.reason.contains("otoritatif"))
    }

    @Test
    fun dataChangeWithoutNewValueIsRejected() {
        val step = dataChangeStep()
        val evidence = OutcomeEvidencePolicy.assess(
            taskId = taskId,
            goal = "Simpan profil",
            step = step,
            actionEvidence = persistenceRead(),
            actionStartedAt = actionAt,
            observedAt = now
        )!!
        assertFalse(evidence.valid)
        assertTrue(evidence.reason, evidence.reason.contains("Budi") || evidence.reason.contains("tidak dapat ditentukan"))
    }

    @Test fun termuxCaseSensitiveTarget() {
        val step = termuxStep()
        val state = termuxState(step, snap(true, 0), snap(false, 1))
        assertFalse(termuxEvidence(step, state.copy(targetIdentity = state.targetIdentity.uppercase())).valid)
    }

    @Test fun termuxExpiredPrecondition() {
        val step = termuxStep()
        assertFalse(termuxEvidence(step, termuxState(step, snap(true, 0, at = actionAt - 121000L), snap(false, 1))).valid)
    }

    @Test fun termuxUnchangedHashIsNotANewEffect() {
        val step = PlanStep("write", "Tulis file catatan", ToolRegistry.WRITE_FILE,
            "~/asu-workspace/proj/a.txt", details = "hello")
        val same = snap(true, 0, "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824")
        val state = termuxState(step, same, same, kind = TermuxOutcomeObservationPolicy.Kind.WRITE_FILE)
        assertFalse(termuxEvidence(step, state, "Tulis file hello ke a.txt").valid)
    }

    private fun termuxStep(
        command: String = "rm /storage/emulated/0/big.bin",
        verify: String = "big.bin terhapus"
    ) = PlanStep(
        stepId = "termux",
        description = "Hapus file besar",
        action = ToolRegistry.RUN_TERMUX,
        target = command,
        verifyText = verify
    )

    private fun snap(exists: Boolean, exit: Int, value: String = "", at: Long = now - 200L) =
        TermuxProbeSnapshot(exists = exists, value = value, exitCode = exit, observedAt = at)

    private fun termuxState(
        step: PlanStep,
        before: TermuxProbeSnapshot?,
        after: TermuxProbeSnapshot?,
        task: String = taskId,
        stepId: String = step.stepId,
        targetIdentity: String = TermuxOutcomeObservationPolicy.planFor("Hapus file besar", step)?.targetIdentity ?: step.target,
        kind: TermuxOutcomeObservationPolicy.Kind = TermuxOutcomeObservationPolicy.Kind.DELETE_FILE
    ) = ActionEvidence.TermuxTargetState(
        taskId = task,
        stepId = stepId,
        targetIdentity = targetIdentity,
        probeKind = kind.name,
        before = before,
        after = after,
        actionAt = actionAt,
        observedAt = after?.observedAt ?: 0L
    )

    private fun termuxEvidence(
        step: PlanStep,
        evidence: ActionEvidence?,
        goal: String = "Hapus file besar"
    ): OutcomeEvidence = OutcomeEvidencePolicy.assess(
        taskId = taskId,
        goal = goal,
        step = step,
        actionEvidence = evidence,
        actionStartedAt = actionAt,
        observedAt = now
    )!!

    @Test
    fun termuxExitCodeAloneIsNotOutcomeEvidence() {
        val step = termuxStep(verify = "")
        val evidence = termuxEvidence(step, null)
        assertFalse(evidence.valid)
        assertTrue(evidence.reason, evidence.reason.contains("observasi target Termux independen"))
    }

    @Test
    fun oneTermuxStepCannotProveMultipleOutcomes() {
        val goal = "Hapus file lalu kirim pesan ke Ali"
        val step = PlanStep(
            "termux-all",
            "Hapus file dan kirim pesan ke Ali",
            ToolRegistry.RUN_TERMUX,
            "rm /storage/emulated/0/big.bin; send message Ali",
            verifyText = "selesai",
            details = "hapus file lalu kirim pesan"
        )
        val evidence = termuxEvidence(step, null, goal)
        assertFalse(evidence.valid)
        assertTrue(evidence.reason, evidence.reason.contains("hanya dapat membuktikan satu outcome"))
    }

    @Test
    fun actualDeletionConfirmedByIndependentFilesystemObserverIsAccepted() {
        val step = termuxStep()
        val state = termuxState(step, snap(true, 0, step.target), snap(false, 1))
        val evidence = termuxEvidence(step, state)
        assertTrue(evidence.reason, evidence.valid)
        assertEquals(OutcomeEvidencePolicy.SOURCE_TERMUX_INDEPENDENT, evidence.source)
        assertTrue(evidence.detail, evidence.detail.contains("kind=DELETE_FILE"))
        val completed = step.copy(
            status = PlannerStatus.SUCCEEDED,
            result = "Termux selesai",
            outcomeEvidence = evidence.toJson().toString()
        )
        assertTrue(
            OutcomeEvidencePolicy.hasVerifiedEvidence("Hapus file besar", completed, taskId, now + 1_000L)
        )
    }

    @Test
    fun echoWrapperThatOnlyPrintsSuccessIsRejected() {
        val step = termuxStep(command = "echo big.bin terhapus", verify = "big.bin terhapus")
        val evidence = termuxEvidence(step, null)
        assertFalse(evidence.valid)
        assertTrue(evidence.reason, evidence.reason.contains("independent observer"))
    }

    @Test
    fun unchangedTargetStateAfterCommandIsRejected() {
        val step = termuxStep()
        val state = termuxState(step, snap(true, 0, step.target), snap(true, 0, step.target))
        val evidence = termuxEvidence(step, state)
        assertFalse(evidence.valid)
        assertTrue(evidence.reason, evidence.reason.contains("masih ada"))
    }

    @Test
    fun actualWriteConfirmedByReopenedHashIsAccepted() {
        val step = PlanStep(
            stepId = "write",
            description = "Tulis file catatan",
            action = ToolRegistry.WRITE_FILE,
            target = "~/asu-workspace/proj/a.txt",
            details = "hello"
        )
        val hash = "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824"
        val state = termuxState(
            step,
            before = snap(false, 1),
            after = snap(true, 0, hash),
            kind = TermuxOutcomeObservationPolicy.Kind.WRITE_FILE
        )
        val evidence = termuxEvidence(step, state, goal = "Tulis file hello ke a.txt")
        assertTrue(evidence.reason, evidence.valid)
        assertTrue(evidence.detail, evidence.detail.contains("kind=WRITE_FILE"))
    }

    @Test
    fun wrongWriteHashIsRejected() {
        val step = PlanStep(
            stepId = "write",
            description = "Tulis file catatan",
            action = ToolRegistry.WRITE_FILE,
            target = "~/asu-workspace/proj/a.txt",
            details = "hello"
        )
        val state = termuxState(
            step,
            before = snap(false, 1),
            after = snap(true, 0, "f".repeat(64)),
            kind = TermuxOutcomeObservationPolicy.Kind.WRITE_FILE
        )
        val evidence = termuxEvidence(step, state, goal = "Tulis file hello ke a.txt")
        assertFalse(evidence.valid)
        assertTrue(evidence.reason, evidence.reason.contains("tidak cocok"))
    }

    @Test
    fun termuxCrossTaskStepOrTargetEvidenceIsRejected() {
        val step = termuxStep()
        val wrongTask = termuxState(step, snap(true, 0), snap(false, 1), task = "other-task")
        assertFalse(termuxEvidence(step, wrongTask).valid)

        val wrongStep = termuxState(step, snap(true, 0), snap(false, 1), stepId = "other-step")
        assertFalse(termuxEvidence(step, wrongStep).valid)

        val wrongTarget = termuxState(step, snap(true, 0), snap(false, 1), targetIdentity = "/storage/emulated/0/other.bin")
        assertFalse(termuxEvidence(step, wrongTarget).valid)
    }

    @Test
    fun missingIndependentObserverFailsClosed() {
        val step = termuxStep()
        val evidence = termuxEvidence(step, null)
        assertFalse(evidence.valid)
        val completed = step.copy(
            status = PlannerStatus.SUCCEEDED,
            result = "done",
            outcomeEvidence = evidence.toJson().toString()
        )
        assertFalse(
            OutcomeEvidencePolicy.hasVerifiedEvidence("Hapus file besar", completed, taskId, now + 1_000L)
        )
    }

    @Test
    fun termuxEvidenceFromAnotherStepIsRejected() {
        val step = termuxStep()
        val state = termuxState(step, snap(true, 0), snap(false, 1), stepId = "other-step")
        val evidence = termuxEvidence(step, state)
        val completed = step.copy(
            stepId = "other-step",
            status = PlannerStatus.SUCCEEDED,
            outcomeEvidence = evidence.toJson().toString()
        )
        assertFalse(
            OutcomeEvidencePolicy.hasVerifiedEvidence("Hapus file besar", completed, taskId, now + 1_000L)
        )
    }

    @Test
    fun termuxOutputPhraseAloneIsRejected() {
        val step = termuxStep(verify = "big.bin terhapus")
        val evidence = termuxEvidence(step, null)
        assertFalse(evidence.valid)
        assertTrue(evidence.reason, evidence.reason.contains("stdout/stderr") || evidence.reason.contains("bukan bukti"))
    }

    @Test
    fun gitCommitConfirmedByIndependentChangedHeadIsAccepted() {
        val step = PlanStep(
            stepId = "git",
            description = "Commit perubahan repo",
            action = ToolRegistry.GIT,
            target = "~/projects/repo",
            details = "confirm: commit test"
        )
        val before = snap(true, 0, "a".repeat(40))
        val after = snap(true, 0, "b".repeat(40))
        val state = termuxState(
            step,
            before,
            after,
            kind = TermuxOutcomeObservationPolicy.Kind.GIT_COMMIT
        )
        val evidence = termuxEvidence(step, state, goal = "Commit perubahan repo")
        assertTrue(evidence.reason, evidence.valid)
        assertTrue(evidence.detail, evidence.detail.contains("kind=GIT_COMMIT"))
    }

    @Test
    fun gitCommitWithUnchangedHeadIsRejected() {
        val step = PlanStep(
            stepId = "git",
            description = "Commit perubahan repo",
            action = ToolRegistry.GIT,
            target = "~/projects/repo",
            details = "confirm: commit test"
        )
        val same = "a".repeat(40)
        val state = termuxState(
            step,
            snap(true, 0, same),
            snap(true, 0, same),
            kind = TermuxOutcomeObservationPolicy.Kind.GIT_COMMIT
        )
        val evidence = termuxEvidence(step, state, goal = "Commit perubahan repo")
        assertFalse(evidence.valid)
        assertTrue(evidence.reason, evidence.reason.contains("HEAD repository"))
    }

    @Test
    fun termuxNonZeroProbeExitIsRejected() {
        val step = termuxStep()
        val state = termuxState(step, snap(true, 0), snap(false, 2))
        val evidence = termuxEvidence(step, state)
        assertFalse(evidence.valid)
        assertTrue(evidence.reason, evidence.reason.contains("masih ada"))
    }

    @Test
    fun expiredEvidenceIsRejected() {
        val evidence = assessSend()
        val step = verified(sendStep(), evidence)
        assertFalse(
            OutcomeEvidencePolicy.hasVerifiedEvidence(
                sendGoal,
                step,
                taskId,
                now + OutcomeEvidencePolicy.MAX_EVIDENCE_AGE_MS + 1L
            )
        )
    }

    @Test
    fun evidenceFromAnotherTaskIsRejected() {
        val evidence = assessSend()
        val step = verified(sendStep(), evidence)
        assertFalse(OutcomeEvidencePolicy.hasVerifiedEvidence(sendGoal, step, "other-task", now + 1_000L))
    }

    @Test
    fun evidenceForChangedActionFingerprintIsRejected() {
        val evidence = assessSend()
        val step = verified(sendStep(), evidence).copy(target = "Send")
        assertFalse(OutcomeEvidencePolicy.hasVerifiedEvidence(sendGoal, step, taskId, now + 1_000L))
    }

    @Test
    fun legacyMarkerWithoutStructuredEvidenceIsRejected() {
        val step = sendStep().copy(
            status = PlannerStatus.SUCCEEDED,
            result = "Klik dikirim (${OutcomeEvidencePolicy.VERIFIED_MARKER})"
        )
        assertFalse(OutcomeEvidencePolicy.hasVerifiedEvidence(sendGoal, step, taskId, now))
    }

    @Test
    fun nonOutcomeGoalNeedsNoEvidence() {
        val step = PlanStep("open", "Buka WhatsApp", ToolRegistry.OPEN_APP, "WhatsApp")
        assertNull(
            OutcomeEvidencePolicy.assess(
                taskId = taskId,
                goal = "Buka WhatsApp",
                step = step,
                actionStartedAt = actionAt,
                observedAt = now
            )
        )
    }

    @Test
    fun malformedEvidenceJsonIsRejected() {
        val step = sendStep().copy(status = PlannerStatus.SUCCEEDED, outcomeEvidence = "{not-json")
        assertFalse(OutcomeEvidencePolicy.hasVerifiedEvidence(sendGoal, step, taskId, now))
    }

    @Test
    fun evidenceRoundTripKeepsRejectionReason() {
        val evidence = assessSend("✓")
        val restored = OutcomeEvidence.fromJson(evidence.toJson().toString())
        assertNotNull(restored)
        assertFalse(restored!!.valid)
        assertTrue(restored.reason, restored.reason.contains("status pengiriman"))
    }

    @Test
    fun termuxObservationPlanParsesDeleteWriteAndGitTargets() {
        val delete = TermuxOutcomeObservationPolicy.planFor("Hapus file besar", termuxStep())
        assertNotNull(delete)
        assertEquals(TermuxOutcomeObservationPolicy.Kind.DELETE_FILE, delete!!.kind)
        assertEquals("/storage/emulated/0/big.bin", delete.targetIdentity)
        assertEquals("test -e /storage/emulated/0/big.bin", delete.probeCommand)
        assertEquals(
            listOf("test -d /storage/emulated/0", "test -x /storage/emulated/0"),
            delete.absenceGuardCommands
        )
        assertTrue(TermuxOutcomeObservationPolicy.isAllowedProbeCommand(delete.probeCommand, delete))
        assertTrue(
            TermuxOutcomeObservationPolicy.isAllowedAbsenceGuardCommand(
                "test -d /storage/emulated/0", delete
            )
        )
        assertFalse(TermuxOutcomeObservationPolicy.isAllowedProbeCommand("test -e /", delete))

        val writeStep = PlanStep(
            "write", "Tulis file catatan", ToolRegistry.WRITE_FILE,
            "~/asu-workspace/proj/a.txt", details = "hello"
        )
        val write = TermuxOutcomeObservationPolicy.planFor("Tulis file hello ke a.txt", writeStep)!!
        assertEquals(TermuxOutcomeObservationPolicy.Kind.WRITE_FILE, write.kind)
        assertEquals("2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824", write.expectedHash)

        val gitStep = PlanStep(
            "git", "Commit perubahan repo", ToolRegistry.GIT,
            "~/projects/repo", details = "confirm: commit test"
        )
        val git = TermuxOutcomeObservationPolicy.planFor("Commit perubahan repo", gitStep)!!
        assertEquals(TermuxOutcomeObservationPolicy.Kind.GIT_COMMIT, git.kind)
        assertEquals("git -C ~/projects/repo rev-parse HEAD", git.probeCommand)
    }

    @Test
    fun termuxObservationPlanRejectsEchoWrapperAndUnsupportedAppend() {
        assertNull(
            TermuxOutcomeObservationPolicy.planFor(
                "Hapus file besar",
                termuxStep(command = "echo big.bin terhapus")
            )
        )
        val append = PlanStep(
            "append", "Tambah isi file", ToolRegistry.APPEND_FILE,
            "~/asu-workspace/proj/a.txt", details = "more"
        )
        assertNull(TermuxOutcomeObservationPolicy.planFor("Tambah isi file", append))
    }


    @Test
    fun legacyUiDataChangeEvidenceIsNotPromotedToSuccess() {
        val step = dataChangeStep()
        val legacy = dataChangeEvidence(persistenceRead()).copy(source = OutcomeEvidencePolicy.SOURCE_UI_STATUS)
        val completed = step.copy(
            status = PlannerStatus.SUCCEEDED,
            outcomeEvidence = legacy.toJson().toString()
        )
        assertFalse(
            OutcomeEvidencePolicy.hasVerifiedEvidence(
                "Ubah nama profil menjadi Budi", completed, taskId, now + 1_000L
            )
        )
    }


    @Test
    fun newRecordWithAuthoritativeVersionIsAccepted() {
        val evidence = dataChangeEvidence(
            persistenceRead(previousVersion = "", previousValue = "", version = "v1")
        )
        assertTrue(evidence.reason, evidence.valid)
        assertTrue(evidence.detail, evidence.detail.contains("recordId=profile-123"))
    }

}
