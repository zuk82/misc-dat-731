# WO-ASU-CODEX-002 — pemulihan checkpoint

Cabang kerja `codex/asu-takeover-001` · [Draft PR #1](https://github.com/zuk82/misc-dat-731/pull/1) · awal `21ea70843116e9cb823ce5e05bc868085b1fc785`. Lihat [hasil](results.md), [kelas uji](suites.tsv) dan [register R4](restoration.tsv). Baca AGENTS.md terbaru dari main sebelum melanjutkan. Jangan merge atau rilis.

## Keputusan dan cara memeriksanya

| Risiko | Perubahan dan uji yang relevan |
|---|---|
| Operasi masuk setelah pemeriksaan terakhir | Transaksi SQLite D memeriksa ulang kepemilikan, himpunan operasi dan penutupan lalu menyegel tugas. Penulisan attempt dan claim memeriksa segel di transaksi D. Lihat lateOperationPreventsCommitAndIsRecoveredOnRetry, sharedOperationCannotRevokeAnotherTasksAttempt dan wrongProfileCannotListOrRevokeAndLateDispatchIsDenied. |
| Room batal setelah D sukses | Tidak ada transaksi global. Segel bertahan, audit REVOKED dan checkpoint lama menahan pemulihan. Persetujuan baru untuk digest sama dapat menuntaskan Room. Lihat roomRollbackAfterDurableSealIsRetryable dan reopenAcrossIntentPartialRevokedAndResolved. Penanda tertutup juga menahan snapshot saudara dari rantai sama. |
| Identitas hilang atau berganti | Saat pembuatan rencana, D mengikat ID dan waktu pembuatan ke profil dan rantai. Tahap berikut mewarisi pemilik. recoveryScope membaca identitas tanpa menyalakan riwayat. Profil lain dan baris lama tanpa bukti tetap tersembunyi dan tertahan. Periksa disabledHistoryPreservesBoundOwnerButNeverAdoptsLegacy, OwnerRemediationApprovalTest dan SettingsPageRecoveryTest. |
| Klaim kesehatan terlalu luas | Settings hanya menyebut hasil pemeriksaan. Bukti akhir yang tidak cocok menghasilkan status tidak tersedia. Uji Activity mencakup pergantian profil, rekreasi dan konflik audit. |
| Pertumbuhan audit | Pengamatan berurutan yang identik tidak menambah baris log. repeatedBlockedAttemptsPreserveHistoryWithoutDuplicateLines membandingkan log dan bukti setelah 250 retry dan buka ulang. Riwayat berbeda tetap disimpan. Belum ada tolok ukur memori untuk inventaris besar. |
| Migrasi | Room tetap v18. D v7 menambah recovery_binding dan indeks. upgradeSixRetainsAttemptsWithoutAdoptingLegacyTasks memakai simulasi v6 dari skema sekarang. D di bawah v3 ditolak tanpa penghapusan. RoomMigrationV3ToV4Test dan RoomMigrationV4ToV5Test membuka basis lama lewat jalur produksi. |

## Batas dan langkah penerus

Pembuatan baris Room dan pengikatan pemilik di D tetap dua penulisan. Jika terputus di antaranya, baris bisa kehilangan jalur remediasi. Jangan menebak pemilik dari profil aktif. Audit juga perubahan sesi ketika seal diproses, penggantian basis D, tugas saudara, biaya pemindaian seluruh ledger, serta pemulihan tugas lama. Belum ada jalur klaim manual untuk tugas tanpa bukti.

Jalankan dengan JDK 17 dan Android SDK 34 dari akar checkout baru.

```sh
./gradlew testDebugUnitTest :app:lintDebug :app:assembleDebug :app:compileReleaseKotlin :app:compileDebugAndroidTestKotlin
# Hanya pada emulator kosong sekali pakai dengan satu target terhubung
./gradlew :app:installDebug :app:installDebugAndroidTest
tools/check-seal-restart.sh
```

Skrip menguji dua peluncuran instrumentasi dengan force-stop di antaranya, checkpoint rusak dan segel D dengan inventaris kosong. Ini belum menguji penghentian di tengah instruksi. Berikutnya tambahkan pengendali eksternal untuk mematikan proses sebelum dan sesudah INTENT, sebelum, di antara dan sesudah pencabutan, sebelum dan sesudah commit Room, sebelum hasil UI, saat startup dan saat retry. Pastikan PID berubah, tiket lama ditolak, tugas lain utuh, efek tidak terulang dan UI sesuai bukti. Uji juga kedaluwarsa saat dialog terbuka dan perangkat terkunci. Semua skenario penghentian OS masih NOT_EXECUTED.
