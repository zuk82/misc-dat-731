package com.example.asu.chat

/**
 * How a durable remediation state is described to the owner.
 *
 * The wording is derived only from the durable record, never from optimism in the caller: a
 * remediation is announced as complete only when the stored state is RESOLVED, which itself can
 * only be written after the finalization transaction committed.
 */
internal object RemediationMessages {

    /** Short label for the durable state of one remediation record. */
    fun stateLabel(state: String): String = when (state) {
        StageChainRemediationRepository.State.INTENT.name -> "Permintaan pemulihan tersimpan"
        StageChainRemediationRepository.State.REVOKING.name -> "Pencabutan operasi sedang berlangsung"
        StageChainRemediationRepository.State.REVOKED.name -> "Pencabutan selesai, finalisasi menunggu"
        StageChainRemediationRepository.State.RESOLVED.name -> "Pemulihan selesai dan terverifikasi"
        StageChainRemediationRepository.State.BLOCKED.name -> "Pemulihan ditahan"
        else -> "Status belum dapat dipastikan"
    }

    /** Result of the call the owner just made. */
    fun forResult(result: StageChainRemediationRepository.Result): String = when (result.outcome) {
        StageChainRemediationRepository.Outcome.RESOLVED ->
            "Pemulihan selesai dan terverifikasi. ${countLabel(result.revoked)}"
        StageChainRemediationRepository.Outcome.PARTIAL ->
            "Pemulihan belum lengkap: ${result.remaining} operasi masih menunggu. Checkpoint tetap ditahan."
        StageChainRemediationRepository.Outcome.BLOCKED -> "Pemulihan ditahan: ${result.detail}"
        StageChainRemediationRepository.Outcome.REJECTED -> "Ditolak: ${result.detail}"
        StageChainRemediationRepository.Outcome.NOT_APPLICABLE -> result.detail
        StageChainRemediationRepository.Outcome.FAILED -> "Pemulihan gagal: ${result.detail}"
        StageChainRemediationRepository.Outcome.UNKNOWN ->
            "Status belum dapat dipastikan. Muat ulang untuk melihat keadaan terakhir."
    }

    /** Progress line for a candidate, honest about what is and is not confirmed. */
    fun progress(state: String, revoked: Int, remaining: Int): String =
        "${stateLabel(state)} • ${countLabel(revoked)}${if (remaining > 0) " • $remaining belum terkonfirmasi" else ""}"

    private fun countLabel(revoked: Int): String =
        if (revoked == 1) "1 operasi tercabut dan terverifikasi"
        else "$revoked operasi tercabut dan terverifikasi"
}
