# WO-030-R4 · checkpoint
Branch codex/asu-takeover-001, PR #1 Draft. Baseline ecf371ee47a27104df3fed9cba1087b235de3a39, handoff d03e18062ba0f2b15c903861eef94cb389bf7897. CI 3/3, R4 nol, jangan dispatch/rerun.
Cek git ls-remote origin refs/heads/codex/asu-takeover-001 dan git log -1 -- audit/codex-030/r4/NEXT_ACTION.md. Periksa proses via jps -l dan ps -ef | grep Gradle. Manifes relatif ke direktori ini kecuali disebut lain. Verifikasi hash sebelum meneruskan.

## Pembekuan
Remote awal d03e180. Ketiga SHA lampiran cocok, 34+2 unik. Belum ada kandidat. FREEZE.sha256 a1f416fc79e762b4c966b64f59d9cdb5d0fc3b44a5384ca3b25e966e92bf528d.
Tidak ada hasil gagal produk. Warmup kompilasi lokal saja di scratch/r4/warm.log. Berikutnya ukur #85 pada skenario PLAN dengan :app:testDebugUnitTest --tests '*Outer30Test', buktikan jeda antar SQL serta akhir fisik. Jangan melepas tanda saat transaksi anak berakhir.

## Pembanding #85 · 2026-12-30T17:52:11Z
Produksi identik, fixture eb790a46a0aa5444b501674651edf3c1676772c0. GitHub run 52772790364, empat job termasuk historical skipped, enam ID, ukuran, digest dan sumber cocok dengan r3/ci-manifest dan ci-verified. Pencarian run per commit kosong, pemeriksaan run langsung berhasil.
BASE.sha256 820982ed1244d3877a59284e03d522a5aaadce372fc301bbb8aee65e7fdfd557. 56 prasyarat tercapai, 21 kehilangan, 35 sesuai hitungan saluran. 8 ulangan, 8 kehilangan. Tidak ada proses pengukuran aktif. Remote terakhir 7e7556d, CI sisa nol. Berikutnya telaah probe via FILES=audit/codex-030/r4/Probe30.kt bash audit/codex-030/r4/run.sh probe Probe30. Dilarang ubah produksi sebelum probe lolos.
