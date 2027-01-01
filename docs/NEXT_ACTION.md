# NEXT_ACTION — aSu INT005A public snapshot
[WO-031 R2-1 · estafet](../audit/codex-031/r2/1/NEXT_ACTION.md)

[WO-031-R1-T1-FINAL · Estafet aktif](../audit/codex-031/r1/t1/final/NEXT_ACTION.md) · CI manual sesuai mandat FINAL · PR #1 Draft · T2 dan WO-032 HOLD · ACC-01 OFF

[WO-031-R1 · Riwayat sebelum FINAL](../audit/codex-031/r1/NEXT_ACTION.md) · CI HOLD · Draft #1

[WO-031 · Titik lanjut](../audit/codex-031/NEXT_ACTION.md) · [Laporan dan 18 kriteria](../audit/codex-031/ASU-WO031-Engineering.md) · READY_FOR_INDEPENDENT_AUDIT_LOCAL · CI NOT_EXECUTED

[WO-030-R4 · Estafet IND-01](../audit/codex-030/r4/HANDOFF.md) · [WO-030-R4 · Checkpoint IND-01](../audit/codex-030/r4/NEXT_ACTION.md)

[WO-030-R3 · Status dan langkah berikut](../audit/codex-030/r3/NEXT_ACTION.md)

## WO-030-R1 · Pencarian terkelola

[Handoff](../audit/codex-030/HANDOFF.md) · [Matriks](../audit/codex-030/ACCEPTANCE_MATRIX.tsv) · [Laporan](../audit/codex-030/ENGINEERING.md) · [CI #83](https://github.com/zuk82/misc-dat-731/actions/runs/52692683718)

READY_FOR_INDEPENDENT_AUDIT dalam pilot. Produksi 3fff2f9, sumber teruji 6dba516. Satu dari tiga dispatch terpakai. Tindak lanjut A012 pada Owner. ACC-01 OFF. V12 dan F-10 milik Owner.

## WO-029 · Kewajiban tujuan dan bukti penyelesaian

[Status](../audit/codex-029/STATUS.md) · [Handoff](../audit/codex-029/HANDOFF.md) · [Matriks W29 dan T02](../audit/codex-029/ACCEPTANCE_MATRIX.tsv) · [CI #82](https://github.com/zuk82/misc-dat-731/actions/runs/52649008149)

READY_FOR_INDEPENDENT_AUDIT pada pilot. Produksi 0068268, bukti CI 015197d, dispatch 1/3. Audit independen berikutnya. ACC-01 awal OFF. V12 dan F-10 tetap milik Owner.

## WO-028 · Pemulihan dan kontinuitas eksekusi

[Status terbaru](../audit/codex-028/STATUS.md) · [Handoff](../audit/codex-028/HANDOFF.md) · [AC01–AC13](../audit/codex-028/ACCEPTANCE_MATRIX.tsv) · [CI #81](https://github.com/zuk82/misc-dat-731/actions/runs/52601247415)

Sumber abba947. Dispatch terpakai 3/3. ACC-01 awal OFF, V12 dan F-10 tetap milik Owner.

## WO-027 · READY_FOR_INDEPENDENT_AUDIT

[Handoff](../audit/codex-027/HANDOFF.md) · [Validasi](../audit/codex-027/validation.json) · [Tindak lanjut](../audit/codex-027/NEXT_ACTION.md) · [CI #78](https://github.com/zuk82/misc-dat-731/actions/runs/52511850156)

Sumber teruji 320b10e. F01, F02 dan F10 lulus dalam cakupan terukur. 2951 tes lulus, API 29 dengan H09 dan API 33 lulus. Dua status awal Termux tetap UNKNOWN. Satu dispatch dipakai. Tunggu audit dan penerimaan Owner. ACC-01 OFF dan V12 milik Owner.

## WO-026 · PARTIAL · menunggu audit independen Owner

[Handoff](../audit/codex-026/HANDOFF.md) · [Validasi](../audit/codex-026/validation.json) · [CI #77](https://github.com/zuk82/misc-dat-731/actions/runs/52439440423)

Tiga job wajib lulus di 9b65650. Lokal dan CI masing-masing 2.944 uji lulus. Empat interupsi tanpa replay. Start dingin dan force-stop Termux masih RESULT_UNKNOWN. Satu dispatch digunakan, sisa satu khusus koreksi berbukti. A008 belum dimulai. V12 tetap milik Owner.

H09-R1 disetujui dalam cakupan teruji. Instruksi menunggu di arsip lama telah diganti.

## Arsip WO-025-H09-R1 · Diterima dalam cakupan teruji

[Handoff](../audit/codex-025-h09-r1/HANDOFF.md) · [Bukti](../audit/codex-025-h09-r1/validation.json) · [CI #76](https://github.com/zuk82/misc-dat-731/actions/runs/52421168314)

Kandidat 4b4840a lulus tiga job wajib, 2.938 uji dan empat interupsi tanpa replay. Kuota 2/2 habis. Append Android tidak didukung. Tinjau kontensi Room dan penundaan pemulihan tugas aktif. Pertahankan V12 milik Owner. Jangan mulai WO-026.


## WO-025-H09 · PARTIAL · [Handoff](../audit/codex-025-h09/HANDOFF.md) · [Validasi](../audit/codex-025-h09/validation.json) · [Bukti](../audit/codex-025-h09/README.md)

CI #74 lulus 3/3 job wajib di 1e2fa9c. 2.935 uji dan empat interupsi tanpa replay pada API 29. Koreksi setelah CI hanya teardown uji Phase4 serta dokumentasi dan bukti. Dua dispatch terpakai, tanpa sisa. Tunggu audit independen F1 dan F3/F4. Protokol 24 jam fisik belum dijalankan. V12 milik Owner. Jangan mulai WO-026.

## Riwayat WO-025-R3 · Verifikasi Termux selesai · [Handoff](../audit/codex-025/r3/HANDOFF.md) · [Validasi](../audit/codex-025/r3/validation.json)

CI #72 lulus 3/3 job wajib, H09 Termux 0.118.3 dan 4/4 interupsi tanpa replay. Kuota tambahan habis. Instalasi baru OFF dan V12 milik pemilik. Tidak ada pekerjaan lanjutan yang dimulai.

## Riwayat WO-025-R2 · PARTIAL · [Handoff](../audit/codex-025/HANDOFF.md) · [Validasi](../audit/codex-025/validation.json) · [Prioritas](../audit/codex-025/NEXT_ACTION.md)

CI #71 lulus build dan API 33. API 29 terhenti saat persiapan Termux. Harness sesudah CI baru diuji lokal. Kuota WO-025 habis.

## WO-024-R1 · [Handoff](../audit/codex-024/HANDOFF.md) · [Bukti](../audit/codex-024/README.md) · [Prioritas](../audit/codex-024/NEXT_ACTION.md)

## WO-023 · PARTIAL · [Handoff](../audit/codex-023/HANDOFF.md) · [Bukti CI #65](../audit/codex-023/README.md) · [Prioritas](../audit/codex-023/NEXT_ACTION.md)

## WO-022 · [Handoff](../audit/codex-022/HANDOFF.md) · [Bukti](../audit/codex-022/README.md) · [Langkah berikut](../audit/codex-022/NEXT_ACTION.md)


## WO-020 · PARTIAL · CI #60 lulus

[Sumber c518bc9](https://github.com/zuk82/misc-dat-731/commit/c518bc98f58ee76e089fba3d3f25e0fed4393104) · [CI #60](https://github.com/zuk82/misc-dat-731/actions/runs/52238728858) · [Handoff](../audit/codex-020/HANDOFF.md) · [Tindakan berikut](../audit/codex-020/NEXT_ACTION.md)

2.870 tes, CH20 60/60 keputusan, 9/10 efek terverifikasi pada korpus pengganti, H09 Termux 0.118.3 lulus. Belum ada soak 24 jam nyata. Anggaran 3/3 dispatch terpakai. PR #1 draft. OFF dan V12 tetap.

## WO-019 · PARTIAL

[Sumber 28c2c21](https://github.com/zuk82/misc-dat-731/commit/28c2c21389c0afbc02102381e3de2b0b7f4d1426) · [CI #57](https://github.com/zuk82/misc-dat-731/actions/runs/52229967294) · [Handoff](../audit/codex-019/HANDOFF.md) · [Langkah berikut](../audit/codex-019/NEXT_ACTION.md)

2866 tes lulus, 2860 identitas terjaga, API 33 lulus. API 29 berhenti sebelum H09 karena status Activity Termux belum terkonfirmasi. Tiga dispatch terpakai. Bukti baru diperlukan sebelum menutup H09. OFF dan V12 tetap.

## WO-018 · PARTIAL · CI #54 lulus

[Sumber uji ccf982f](https://github.com/zuk82/misc-dat-731/commit/ccf982f7febd5ada143c3e7c711f3897ad142a74) · [CI #54](https://github.com/zuk82/misc-dat-731/actions/runs/52214513438) · [CI #53](https://github.com/zuk82/misc-dat-731/actions/runs/52212498352) · [Handoff](../audit/codex-018/HANDOFF.md) · [Validasi](../audit/codex-018/validation.json)

SHA uji ccf982f7febd5ada143c3e7c711f3897ad142a74. HEAD remote sebelum pencatatan akhir 311bcaa5d4b46fc96cfc3e76b0e628ca052ca122. Perubahan setelah kandidat hanya bukti dan dokumentasi. Dua dispatch WO-018 terpakai, satu tersisa. Jangan menjalankan ulang sumber identik.

CI #53 lulus build dan API 33. API 29 berhenti setelah delapan kegagalan pemeriksaan fokus. CI #54 memakai laporan jendela lengkap dan pemeriksaan token. Build, API 33 dan API 29 termasuk Termux 0.118.3 lulus. Lokal dan CI lulus 2860 tes, 276 suite, nol gagal, error dan skip. Lint lokal 0/266, CI 0/277, sama dengan jumlah peringatan CI #52.

Prioritas berikutnya ialah memperoleh arsip audit 002 secara privat, menjalankan oracle asli tanpa perubahan, lalu memeriksa pembatasan data pada seluruh jalur eksternal dan proyeksi bukti pada semua kanal. Lanjutkan uji 24 jam fisik dengan izin pemilik. Pertahankan Draft PR #1, fresh install OFF dan V12 khusus pemilik.

## WO-017-R1 · PARTIAL · kuota CI habis

[Handoff](../audit/codex-017/HANDOFF.md) · [Audit](../audit/codex-017/README.md) · [CI #52](https://github.com/zuk82/misc-dat-731/actions/runs/52196002227)

Sumber uji 291e32e071baeee7c6e74430197fce61d0d9716d. Build dan API 33 lulus. API 29 gagal pada persiapan Termux. Jangan mengirim ulang CI untuk WO-017. Pada mandat berikutnya gunakan AVD 29 sekali pakai. Rekam status foreground dan keberadaan widget tanpa isi terminal pada setiap percobaan ready di tools/check-provider.sh. Jangan mengetik jika aktivitas dan widget belum terverifikasi. Uji ulang H09 termasuk usulan tanpa nama penyedia, persetujuan tunggal dan pencabutan izin.

Pertahankan 6/9 pemulihan asli. Ukur G41 dan G49 terpisah dengan pengamatan foreground nyata, G45 dengan durasi eksplisit. Jangan menimpa oracle asli. Uji fisik dan 24 jam nyata masih terbuka. Fresh install OFF, V12 khusus pemilik.

## Riwayat sebelumnya

## WO-ASU-CODEX-016

[Laporan dan bukti](../audit/codex-016/README.md) · [Langkah berikutnya](../audit/codex-016/NEXT_ACTION.md)

## WO-ASU-CODEX-015

[Status dan tindakan berikutnya](../audit/codex-015/NEXT_ACTION.md). Catatan sebelumnya dipertahankan.

## WO-ASU-CODEX-014

[Serah terima dan bukti](../audit/codex-014/HANDOFF.md) · [Tindakan berikutnya](../audit/codex-014/NEXT_ACTION.md). Catatan terdahulu dipertahankan.

## WO-ASU-CODEX-010

[Handoff dan tindakan terbaru](../audit/codex-010/NEXT_ACTION.md) · [Penutupan WO-009](../audit/codex-010/wo009-closure.md). Entri di bawah tetap sebagai riwayat.

## WO-ASU-CODEX-007

[Mulai dari handoff WO-007](../audit/codex-007/README.md). Sumber a71e2d4, [CI #27](https://github.com/zuk82/misc-dat-731/actions/runs/52054692917) lulus, APK debug kandidat. Uji penerima kedua dan matikan proses saat pemuatan URI. Pastikan efek hanya sekali dan hasil yang belum pasti tidak masuk E1. Jalankan checklist H09 pada perangkat terisolasi dengan Termux yang diizinkan. Tiga dispatch WO-007 sudah dipakai. Bagian berikut adalah riwayat.

## WO-ASU-CODEX-006

[Lanjutkan pekerjaan dan verifikasi dari sini](../audit/codex-006/README.md). Sumber 938f1d7, [validasi #24](https://github.com/zuk82/misc-dat-731/actions/runs/52048902689). Uji berikutnya mengikat Intent dan URI ke bukti D serta E1 sesudah proses terhenti.

## WO-ASU-CODEX-004

Mulai dari [handoff, batas bukti dan langkah berikutnya](../audit/codex-004/README.md) pada `codex/asu-takeover-001`. Draft PR #1 tetap terbuka. Audit terlebih dahulu perubahan sesi saat persetujuan dan kematian proses selama efek board. Entri sebelumnya adalah riwayat.

## WO-ASU-CODEX-003

Mulai dari [laporan produksi dan langkah penerus](../audit/codex-003/README.md) di `codex/asu-takeover-001`. Draft PR #1 tetap terbuka. Entri sebelumnya adalah riwayat.

## WO-ASU-CODEX-002

Lanjutkan dari [status, hasil uji dan langkah emulator](../audit/codex-002/README.md) di cabang `codex/asu-takeover-001`. Pertahankan Draft PR #1. Bagian di bawah adalah riwayat.

## WO-ASU-CODEX-TAKEOVER-001 · CP-08D-OR1-R1

Mulai dari [handoff kandidat](../audit/codex-takeover-001/20_CODEX_HANDOFF.md) pada `codex/asu-takeover-001`. Baca [arahan pemilik di main](https://github.com/zuk82/misc-dat-731/blob/main/AGENTS.md) dan periksa [run kandidat](https://github.com/zuk82/misc-dat-731/actions/workflows/android-build.yml?query=branch%3Acodex%2Fasu-takeover-001). Bagian berikutnya merupakan riwayat sebelum rescue.


**Repository:** `zuk82/misc-dat-731` (public)
**Working branch:** `development/executor2-stage-e`
**Protected `main`:** `6e002ff7252c6eb34ae775894c332a3ed2bac3cb` (unchanged)
**Last executor checkpoint:** CP-08D-OR1 — COMPLETE (source + tests + CI)

## Next priority

**Owner remediation for corrupt stage-chain checkpoints — implementation done, awaiting
independent audit.** The next engineering priority is to *harden what now exists*: exercise the
workflow on a physical device with a real corrupt checkpoint, and decide the remaining open
policy questions listed under "Remaining limitations". No new mandate is started here.

## Identities (do not conflate)

| Identity | Value |
|---|---|
| Starting HEAD for this mandate | `7dd6b0cc50eb4a8fb14c9bf8de78fbef57c3bb64` |
| Source/test SHA (CI-tested) | `8b2f53673b78be60675c819a76597bb8f7e12efe` |
| CI checkout SHA | `8b2f53673b78be60675c819a76597bb8f7e12efe` (run #14) |
| Branch HEAD (docs commit) | the docs commit that follows `8b2f536` on this branch |
| CI run | [#14](https://github.com/zuk82/misc-dat-731/actions/runs/51906682448) — **SUCCESS** |
| Tests (CI + local) | 177 tests / 17 classes / 0 failures / 0 errors / 0 skipped |
| Debug APK | artifact `17895677154`, ZIP 16,108,710 bytes, digest `sha256:94a570701c044512a3d1a403d3c21b1fcf18ad0e4f9945e54418417f2bd38b8a`; `app-debug.apk` 31,552,008 bytes, SHA-256 `e3ea41d6bb7164a7bb83ed564a2256149aa5c072a52db755ed5cf59cd1d33e0c` |
| Schema version | 17 (additive `16 -> 17`: `stage_chain_remediations`) |
| Physical device | NOT_RUN |

## CP-08D-OR1 — design as implemented

| Concern | Authority used | Failure mode when unavailable |
|---|---|---|
| Which operations exist | D's ledger: `attempts`, `attestations`, `operation_claims` for the trusted Room `taskId` | BLOCKED, barrier intact, nothing revoked |
| Is this checkpoint's identity proven | checkpoint JSON may only confirm the row's `taskId` | unreadable → unproven; foreign id → ambiguous; both BLOCKED |
| Who may remediate | foreground Activity + unlocked device (`ModeGate.isScreenInteractive`) + exact task ID typed | REJECTED before any write |
| Concurrency | compare-and-set on the exact `PlannerEntity` snapshot and on the audit row state | PARTIAL, row stays fenced |

States: `INTENT` (evidence + digest archived verbatim) → `REVOKING` → `REVOKED` → `RESOLVED`
(planner row CAS'd into a closed `remediated:` marker), or `BLOCKED`.

## Files changed

- `chat/StageChainRemediationRepository.kt` (new): scan, discovery, authority, state machine.
- `planner/StageChainRemediationEntity.kt` (new): Room entity + DAO with CAS on state.
- `memory/AppDatabase.kt`: version 17, `MIGRATION_16_17`, DAO accessor.
- `policy/GoalAttestation.kt`: `operationIdsForTask`, `isOperationClosed` (read-only ledger APIs).
- `SettingsPageActivity.kt` + `SettingsActivity.kt` + `activity_settings.xml`: owner surface
  "Pemulihan Checkpoint".
- Tests: `StageChainRemediationTest` (16), `OwnerRemediationAuthorityTest` (7),
  `SettingsPageRecoveryTest` (2), `RoomMigration16Test` (+1, version assertions to 17).

## Defect-restoration evidence

Each re-introduced defect failed only its own tests, then the file was restored and verified
bit-identical by SHA-256: authority check removed → `unauthorizedOwnerCannotRemediate`; identity
taken from checkpoint JSON → the two BLOCKED cases; partial revocation accepted → partial and
retry cases; snapshot binding removed → stale-digest case.

## Remaining limitations (honest)

1. A corrupt checkpoint whose JSON is not readable *at all* stays BLOCKED permanently. That is
   deliberate — identity cannot be proven — but it means such a row needs a future
   evidence-preserving manual procedure, not a guess.
2. Remediation requires a matching `taskId` in the JSON. Corruption that mangles the `taskId`
   itself is indistinguishable from ambiguity and is therefore blocked.
3. The resolved marker is a synthetic closed chain (`remediated:<digest prefix>`). It is our own
   identity, clearly labelled, and never claims to be the original chain — but it is a new id.
4. Operation identity is scoped to one `taskId`; operations recorded under a foreign task id are
   never revoked by this workflow (they are reported as ambiguous instead).
5. `SettingsActivity` hub has no direct Activity test for the new row; navigation is covered by
   the page-level Robolectric tests only.
6. Consent generation remains global; legacy NULL-owned facts remain quarantined.
7. Physical device, independent acceptance and release remain NOT_RUN / HOLD.

## Next actions (each needs separate authorization)

1. Independent audit of CP-08D-OR1 state machine and its failure paths.
2. Physical-device exercise: create a real corrupt checkpoint on the S9/API29 target, remediate,
   confirm the barrier lifts and no chain auto-resumes.
3. Decide the policy for permanently blocked rows (unreadable identity) — requires an
   owner-approved evidence-preserving procedure.
4. CP-09 / CP-10 remain blocked pending authorization; CP-11 / CP-12 stay in reconciliation.

## Discipline reminders

- Do not dispatch the manual workflow for documentation-only commits.
- Bind every test result and APK to the exact SHA that produced it.
- `main` stays unchanged; no force-push, reset, merge or release.
- Never commit secrets to this public repository.
- CI success is not independent acceptance. Release remains HOLD.
