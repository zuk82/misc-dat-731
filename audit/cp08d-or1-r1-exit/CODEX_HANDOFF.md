# CODEX HANDOFF — dari OpenHands ke Codex Master Integrator

Mandat: `WO-ASU-CP-08D-OR1-R1-EXIT`. Dokumen ini menjawab 12 pertanyaan serah terima.

## 1. Apa yang sudah berhasil diselesaikan?
- F-01 finalisasi atomik dalam satu transaksi Room, dengan verifikasi baca-ulang pasca-commit.
- F-02 otorisasi pemilik runtime: tiket sekali pakai, HMAC, TTL, terikat tugas + digest + profil/sesi.
- F-04 CAS ketat dengan klasifikasi hasil; sukses hanya bila keadaan final terbukti.
- F-05 inventori operasi tahan lama (`operationIds`, `latestIds`, `transitionLog`) + migrasi Room 17→18.
- F-03 verifikasi pencabutan lewat pembacaan ledger D (`operationClosures`), bukan boolean.
- F-07 sebagian: pesan UI jujur dari keadaan durable, blokir kiriman ganda, label "Lanjutkan".
- 184 tes lokal hijau, lint 0 error.

## 2. Apa yang sudah ditulis tetapi belum diuji?
- Uji konkurensi multi-thread nyata (dua coroutine paralel pada DB yang sama) — belum ada.
- Uji tutup/buka database file fisik antar-fase.
- Uji navigasi Activity end-to-end layar Pemulihan.
- Bukti CI: tidak ada untuk source ini.

## 3. Apa yang gagal?
Tidak ada kegagalan tersisa pada suite lokal (run final 184/184). Kegagalan run 1–5 terdokumentasi di
`FAILED_AND_PENDING.md`, termasuk dua perbaikan perilaku produksi yang menguatkan kegagalan-tertutup.

## 4. Penyebab kegagalan yang diketahui?
Helper tiket uji meneruskan `scope = null` sementara `verify()` membandingkan dengan scope aktif
(cacat fixture). Selain itu seam kegagalan arsip/niat menyebar sebagai exception (cacat produksi,
sudah dibungkus).

## 5. Apa yang belum diketahui?
- Perilaku pada perangkat nyata dengan data v17 nyata (migrasi + tiket + UI).
- Apakah Activity sungguhan benar-benar mengirim `scope` aktif pada semua jalur masuk (hanya dibaca dari kode).
- Perilaku `ModeGate.isScreenInteractive` pada perangkat Samsung S9/API29 (hanya diuji Robolectric).

## 6. Bagian yang harus dipertahankan
`OwnerRemediationApproval`, `StageChainRemediationRepository` (terutama `finalize()` dan `casState()`),
`RemediationMessages`, `MIGRATION_17_18`, `GoalAttestation.isOperationClosed()` 3-tabel, DAO
`insertIfAbsent` (jangan dikembalikan ke `@Upsert`), dan seluruh suite tes yang ada.

## 7. Bagian yang membutuhkan perbaikan
1. `RemediationFaults` idealnya dipisah ke `debug`/`test` source set agar tidak ada jalur produksi
   yang bisa menyetelnya.
2. Tambahkan uji konkurensi nyata dan uji tutup/buka DB.
3. Pertimbangkan `insertIfAbsent` mengembalikan status (inserted vs ignored) agar log transisi akurat.
4. `persistBlocked` menurunkan `updatedAt` pada baris BLOCKED berulang — pertimbangkan rate-limit log.

## 8. Konflik arsitektur?
Tidak ada. Semua memakai otoritas yang sudah ada (`ModeGate`, `UserPrefs.currentChatHistoryScope`,
`AttestationAuthority`, `PlannerDao.compareAndSet`). Tidak ada manajer otorisasi, ledger D, atau
scheduler kedua.

## 9. Risiko perubahan yang belum selesai
Lihat `FAILED_AND_PENDING.md` §Risiko: migrasi v17→v18 pada data nyata, perilaku scope null,
dan titik injeksi `RemediationFaults` di source produksi.

## 10. Dari file/fungsi mana Codex sebaiknya melanjutkan?
- `app/src/main/kotlin/com/example/asu/chat/StageChainRemediationRepository.kt` → `finalize()`, `casState()`.
- `app/src/main/kotlin/com/example/asu/chat/OwnerRemediationApproval.kt` → `verify()`.
- `app/src/test/kotlin/com/example/asu/chat/StageChainRemediationTest.kt` → tambah uji F-06 di akhir kelas.
- `app/src/test/kotlin/com/example/asu/memory/RoomMigration16Test.kt` → helper `createV17Database` siap dipakai.

## 11. Pengujian apa yang harus dijalankan lebih dulu?
1. `./gradlew :app:compileDebugKotlin :app:compileDebugUnitTestKotlin`
2. `./gradlew :app:testDebugUnitTest` (harus ≥ 184 tes, 0 gagal)
3. `./gradlew :app:lintDebug`
4. Baru setelah itu CI resmi pada SHA penyelamatan.

## 12. Bagaimana memulihkan pekerjaan dari paket ini?
```
git checkout -b codex/cp08d-or1-r1 ff72f5430b54ae04cef0d6751fea69ad28ed83d6
git apply --3way ASU-CP08D-OR1-R1-OPENHANDS-EXIT/changes.patch
# atau: git cherry-pick <commit branch archive/openhands-cp08d-or1-r1-wip>
```
Verifikasi: `git status` bersih, lalu jalankan langkah §11.

## Rekomendasi
Ambil commit penyelamatan sebagai titik mulai, jalankan CI sekali pada SHA tersebut, lalu tutup F-06
dan F-07. Jangan menggabungkan ke branch pengembangan sebelum CI hijau dan migrasi diuji pada
perangkat dengan data v17 nyata.
