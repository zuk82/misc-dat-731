# Konkurensi dan pemulihan

Bukti berada pada XML StageChainRemediationTest dan kelas tambahan di bawah. Dua executor thread bertemu pada CyclicBarrier sebelum insert, dengan tiket berbeda dan repository terpisah. Batas waktu hanya untuk mendeteksi deadlock. Satu task harus menghasilkan satu row audit dan satu transisi RESOLVED. Untuk dua task, keduanya harus selesai. competingWriterBeforeFinalTransactionWinsWithoutLostUpdate menunggu Future penulis kedua sebelum transaksi, ketika SQLite masih mengizinkan writer lain. concurrentChangeDuringFinalizationKeepsTheBarrier menguji mutasi di dalam transaksi lewat hook, bukan dua penulis SQLite simultan.

|Skenario WO|Bukti yang diuji|
|---|---|
|1, 3|simultaneousSameSnapshot, simultaneousIndependentTasks|
|2|competingWriterBeforeFinalTransactionWinsWithoutLostUpdate dan concurrentChangeDuringFinalizationKeepsTheBarrier|
|4, 5, 6|reopenAcrossIntentPartialRevokedAndResolved menutup Room dan membuka file sama setelah INTENT, REVOKING, REVOKED dan RESOLVED|
|7|partialRevocationKeepsPendingStateAndBarrier dan interupsi pada operasi kedua|
|8, 9|finalizationFailureAfterRevocationKeepsTheCheckpointFenced, lateOperationPreventsCommitAndIsRecoveredOnRetry|
|10|retry sesudah reopen membandingkan seluruh audit, termasuk log|
|11|status SUCCEEDED dan stepsJson dipertahankan, seluruh PlannerEntity kecuali marker dibandingkan|
|12|beforeCommit sesudah dua write dan sessionRotationBeforeCommitRollsBackRoomOnly|
|13|processDeathRetryIsSafeAndIdempotent membuat repository baru, tanpa mematikan proses|
|14|unreadableCheckpointKeepsRemediationBlocked, missingFenceAndMalformedInventoryNeverCountAsProof|
|15|completeRemediationRevokesEveryOperationArchivesEvidenceAndClearsBarrier dan sharedOperationCannotRevokeAnotherTasksAttempt|

Room memakai file sementara di Robolectric. AttestationLedger dibaca melalui helper SQLite baru. Ini tidak menutup paksa semua koneksi proses. Siklus kill/restart OS masih harus diuji secara independen.
