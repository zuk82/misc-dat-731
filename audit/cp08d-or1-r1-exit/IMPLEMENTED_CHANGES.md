# IMPLEMENTED CHANGES — CP-08D-OR1-R1

## File produksi

### BARU `app/src/main/kotlin/com/example/asu/chat/OwnerRemediationApproval.kt` (172 baris)
Tiket persetujuan pemilik sekali pakai: HMAC-SHA256 dengan kunci acak per-proses, TTL 120 detik,
terikat `taskId` + digest bukti + `ChatHistoryScope`, wajib Activity RESUMED + perangkat tidak
terkunci + konfirmasi ketik persis. `actorFor()` menghasilkan label pseudonim (digest profil).
Menutup F-02.

### BARU `app/src/main/kotlin/com/example/asu/chat/RemediationMessages.kt` (43 baris)
Pemetaan keadaan durable (`INTENT/REVOKING/REVOKED/RESOLVED/BLOCKED`) dan hasil
(`RESOLVED/PARTIAL/BLOCKED/REJECTED/NOT_APPLICABLE/FAILED/UNKNOWN`) ke teks Indonesia yang jujur.
Menutup sebagian F-07.

### DIREWRITE `app/src/main/kotlin/com/example/asu/chat/StageChainRemediationRepository.kt` (613 baris)
- `RemediationTransaction` + `RoomRemediationTransaction` (`withTransaction`).
- `RemediationFaults`: 12 titik injeksi kegagalan (no-op di produksi).
- `Cas` enum dan `casState()` untuk konsistensi compare-and-set yang ketat.
- `finalize()`: satu transaksi Room untuk CAS planner + CAS audit `RESOLVED`; rollback total bila gagal;
  verifikasi baca-ulang pasca-commit; `UNKNOWN` bila tak terbukti.
- `discover()` memakai `AttestationAuthority.operationIdsForTask`; himpunan target = gabungan
  `operationIds` + `latestIds` + pembacaan segar (inventori operasi tahan lama).
- Verifikasi pencabutan lewat `AttestationAuthority.operationClosures` (otoritatif), bukan boolean.
- Revalidasi sebelum finalisasi: operasi baru → kembali `REVOKING`, hasil `PARTIAL`.
- Kegagalan arsip/niat gagal-tertutup (tidak ada pencabutan tanpa niat durable).
- Idempoten: retry pada baris yang sudah diremediasi → `RESOLVED` tanpa aksi kedua.

### DIUBAH `app/src/main/kotlin/com/example/asu/memory/AppDatabase.kt`
`version = 18`; `MIGRATION_17_18` (kolom `latestIds`, `transitionLog`); terdaftar di
`ALL_MIGRATIONS`; indeks `index_stage_chain_remediations_taskId`.

### DIUBAH `app/src/main/kotlin/com/example/asu/planner/StageChainRemediationEntity.kt`
Entity: `latestIds`, `transitionLog`, `blockedReason` default, indeks `taskId`. DAO:
`@Upsert` → `@Insert(onConflict = ABORT)` + `insertIfAbsent`; `compareAndSetState` menerima
`latestIds` dan `transitionLog`.

### DIUBAH `app/src/main/kotlin/com/example/asu/policy/GoalAttestation.kt`
`isOperationClosed()` menjadi bukti penutupan tingkat otoritas yang memeriksa ketiga tabel
(`attempts`, `attestations`, `operation_claims`), bukan satu sumber.

### DIUBAH `app/src/main/kotlin/com/example/asu/SettingsPageActivity.kt`
Layar Pemulihan: membuat tiket lewat `OwnerRemediationApproval.request` (lifecycle + scope aktif),
menolak bila layar tidak RESUMED, memblokir kiriman ganda (`remediationInFlight`), menampilkan
progres durable per kandidat dan label "Lanjutkan pemulihan" saat `REVOKING`, serta pesan dari
`RemediationMessages`.

## File tes

### BARU `app/src/test/kotlin/com/example/asu/chat/OwnerRemediationApprovalTest.kt` (13 tes)
Tiket sah; latar belakang ditolak; perangkat terkunci/non-interaktif ditolak; konfirmasi salah
ditolak; spasi tepi diterima; tanpa tiket ditolak; sekali pakai; kedaluwarsa; terikat tugas+bukti;
tiket dipalsukan ditolak; ganti profil membatalkan; kunci perangkat membatalkan; aktor pseudonim stabil.

### DIHAPUS `app/src/test/kotlin/com/example/asu/chat/OwnerRemediationAuthorityTest.kt`
Digantikan `OwnerRemediationApprovalTest` (otoritas boolean lama sudah tidak ada di produksi).

### DIUBAH `app/src/test/kotlin/com/example/asu/chat/StageChainRemediationTest.kt`
Semua pemanggilan dimigrasikan ke `Request` + tiket; uji otorisasi diperluas (tanpa tiket,
konfirmasi salah, latar belakang); seam dipindah ke `repository.faults.*`; ekspektasi
disesuaikan dengan perilaku gagal-tertutup yang sebenarnya.

### DIUBAH `app/src/test/kotlin/com/example/asu/memory/RoomMigration16Test.kt`
Asersi versi 17 → 18; `upsert` → `insertIfAbsent`; helper `createV17Database`; tes baru
`path17To18KeepsExistingRemediationEvidenceAndAddsInventory`.

## Sengaja TIDAK diubah
`StageChainCheckpointRepository`, `StageChainStore`, `AttestationAuthority`, `PlannerDao`,
`GoalOutcomeGate`, `RecoveryTextPolicy`, memori profil/sesi, dan seluruh pekerjaan OR1 yang sudah
lulus. Tidak ada manajer otorisasi kedua, ledger D kedua, atau jalur alternatif.
