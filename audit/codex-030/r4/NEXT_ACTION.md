# WO-030-R4 · checkpoint
Branch codex/asu-takeover-001, PR #1 Draft. Baseline ecf371ee47a27104df3fed9cba1087b235de3a39, handoff d03e18062ba0f2b15c903861eef94cb389bf7897. CI 3/3, R4 nol, jangan dispatch/rerun.
Cek git ls-remote origin refs/heads/codex/asu-takeover-001 dan git log -1 -- audit/codex-030/r4/NEXT_ACTION.md. Periksa proses via jps -l dan ps -ef | grep Gradle. Manifes relatif ke direktori ini kecuali disebut lain. Verifikasi hash sebelum meneruskan.

## Pembekuan
Remote awal d03e180. Ketiga SHA lampiran cocok, 34+2 unik. Belum ada kandidat. FREEZE.sha256 a1f416fc79e762b4c966b64f59d9cdb5d0fc3b44a5384ca3b25e966e92bf528d.
Tidak ada hasil gagal produk. Warmup kompilasi lokal saja di scratch/r4/warm.log. Berikutnya ukur #85 pada skenario PLAN dengan :app:testDebugUnitTest --tests '*Outer30Test', buktikan jeda antar SQL serta akhir fisik. Jangan melepas tanda saat transaksi anak berakhir.

## Pembanding #85 · 2026-12-30T17:52:11Z
Produksi identik, fixture eb790a46a0aa5444b501674651edf3c1676772c0. GitHub run 52772790364, empat job termasuk historical skipped, enam ID, ukuran, digest dan sumber cocok dengan r3/ci-manifest dan ci-verified. Pencarian run per commit kosong, pemeriksaan run langsung berhasil.
BASE.sha256 820982ed1244d3877a59284e03d522a5aaadce372fc301bbb8aee65e7fdfd557. 56 prasyarat tercapai, 21 kehilangan, 35 sesuai hitungan saluran. 8 ulangan, 8 kehilangan. Tidak ada proses pengukuran aktif. Remote terakhir 7e7556d, CI sisa nol. Berikutnya telaah probe via FILES=audit/codex-030/r4/Probe30.kt bash audit/codex-030/r4/run.sh probe Probe30. Dilarang ubah produksi sebelum probe lolos.

## Probe B · 2026-12-30T17:52:11Z
Pembanding f54879f9c0aff152a7f8a75fd5ed76e925db1b92. PROBE.sha256 16bac84ad2ac58d1e10937feb4b286a69edf89621b05e0f6c9d67fe81b4abd4e. Satu metode diagnostik lulus. Dua helper, 6+5 pasangan termasuk seed, 2+2 autocommit, akhir exception tidak dikonfirmasi. Tidak ada job aktif. Berikutnya tambahkan koordinasi memori pada SearchWrites, SearchPublication serta SearchHandoff dan kunci SHA. Uji ulang dengan bash audit/codex-030/r4/run.sh candidate Outer30Test. Risiko akhir gagal sebelum/sesudah delegate dan kebocoran tanda. CI R4 tetap nol. Push biasa branch kerja saja.

## Kandidat awal terkunci · 2026-12-30T17:53:26Z
Kandidat abecafb7392230fbae632c2e41fb9d91ba1ab376, pohon d6546f2071cad478b4cc4860604f6540dc20a4d1. FIRST.sha256 bb36b9d2d95f16e027eda1646e028642233492b1574f43dcf7dba73674a264d1 dan FIXTURE.sha256 relatif akar repo. Remote sebelumnya f12ce71, CI nol.
Kompilasi dan kandidat aktif pada saat pencatatan, cek scratch/r4/compile.log, candidate.log dan jps -l. Jika terputus jalankan :app:bundleDebugClassesToRuntimeJar dan :app:printD1Classpath dengan init r3/d1-classpath.gradle lalu bash audit/codex-030/r4/run.sh candidate Outer30Test. Belum ada putusan kandidat. Simpan hasil sebelum perbaikan. Berikutnya regresi terpisah, ulangan, pemeriksaan sinyal dan hold di salinan lain.

## 56 jadwal dan ulangan · 2026-12-30T18:01:40Z
Sumber c2861fe74298dedac8a835b9328d5506ff947ad5, produksi abecafb tidak berubah. Remote terakhir cf65ddf. CANDIDATE.sha256 0ccb4d6bce406ac3b5affe0e8d4f3d37b18959aa20f7d184ee49f7945186307a. Hasil kandidat 56/56, 8/8 ulangan inti, 10/10 observasi tambahan. Gunakan kembali bersama BASE.sha256. Tidak perlu mengulang pembanding. Verifikasi lewat score.py --baseline, inspect-check.py dan periksa jejak kandidat.
Probe tambahan WriterFence30Test awal 059431a berpindah thread sesudah cancelAndJoin saat memegang transaksi mentah. Stack tersanitasi di attempts/fence.txt. Probe dikunci ke satu worker di c2861fe. Tiga metode lulus dan twoHelpers diulang. Tidak mengubah aplikasi, fixture pasangan atau hasil yang diharapkan.
Proses Gradle terarah dan hold masih berjalan, cek jps -l dan scratch/r4/{targeted,hold}.log. Uji terarah lama masih memakai bytecode probe awal. Jalankan bash audit/codex-030/r4/local.sh targeted pada c2861fe lalu regression dan build. Uji penahanan hanya di worktree terpisah. Risiko timeout native dan perangkat fisik belum diuji. Tanpa CI R4.

## Penahanan · 2026-12-30T18:06:41Z
Kandidat c2861fe, produksi abecafb. Remote sebelumnya 705e21e. Audit patch lama menemukan cleanup FAILED/retired sesudah penahanan parsial. Pertahankan attempts/r3-hold.*. HOLD.sha256 b1be82ce2d01b4cd82067b591c077ef1ae0349a5f455e1a2941aa36d2300187b, R4 terisolasi 4/4 dengan checkpoint identik sesudah buka ulang. Kegagalan awal resource dan koreksi di attempts/README.md. Bukti diagnostik memakai kelas hold di depan classpath setelah resource lokal dibentuk ulang.
Masih berjalan uji Gradle salinan hold, uji terarah terkoreksi kemudian regresi/bangun. Periksa scratch/r4/progress, holdR4gradle.log, targeted.log, regression.log, build.log dan jps -l. Uji terarah sebelum pinning lulus 166/166 di Gradle. Langkah berikutnya python3 -B audit/codex-030/r4/export.py audit/codex-030/r4 /workspace/scratch/r4/targeted setelah dua partisi. Jangan mengulang pembanding. Anggaran dispatch tetap nol.

## Regresi selesai · 2026-12-30T22:38:14Z
Dasar ecf371ee47a27104df3fed9cba1087b235de3a39, produksi abecafb7392230fbae632c2e41fb9d91ba1ab376, sumber c2861fe74298dedac8a835b9328d5506ff947ad5. Remote dan Draft PR #1 terverifikasi pada 66a9743. CI 3/3, R4 NOT_EXECUTED, izin nol.
REGRESSION.sha256 8a3ad96560a3cd10ea61d80e29466e32d66cf923f8fb1e24fafea599418e487a. Semua 166 terarah dan 3.161 penuh lulus, termasuk 10 terisolasi. Digest 3.102 lama cocok, 59 baru. CH23, CH28, CH29, CH30, R2, R3 dan seluruh kondisi kanal diperiksa. Delapan kontrol negatif ditolak. Penahanan Gradle 4/4. Bukti pembanding, kandidat dan regresi tetap cocok setelah pemulihan Cloud. Jangan mengulangnya.
Build offline terpotong saat proses Cloud berhenti. Setelah pemulihan, build offline dilanjutkan dengan kendala dependensi, penandatanganan debug serta lint. Periksa scratch/r4/{progress,build-resume.log} dan jps -l. Jika belum selesai, pakai bash audit/codex-030/r4/local.sh build dengan cache lengkap atau akses repositori dependensi. Berikutnya periksa APK LOCAL, lint, matriks dan verifikasi paket. Tidak ada tes perangkat. Risiko penundaan native tetap dicatat.
