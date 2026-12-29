# Serah terima WO-028-R1 · READY_FOR_INDEPENDENT_AUDIT

Branch codex/asu-takeover-001, [Draft PR #1](https://github.com/zuk82/misc-dat-731/pull/1). Tunggu audit independen. WO-029 belum dimulai. ACC-01 OFF dan V12 milik Owner.

- Baseline produksi 320b10e252d2b12e2b903644ca8e23ace450519b. Beku 38c69f6 dengan penyesuaian harness sebelum baseline 148e5ea. Pengukuran baseline 4712796.
- Kandidat awal b6618a8dec5e88b739d8a4ab66c462ecc3d2e45e dan checkpoint 1098b536c75cc8ef2019bdaa095317b5beeef91c. #79 gagal API 29. Reproduksi 942f354.
- Implementasi R1 dan sumber teruji ed1ad9ea9a6cd11dfeeb0a347e2bc3e284e9eb34. [CI #80](https://github.com/zuk82/misc-dat-731/actions/runs/52573151418) berhasil. Hanya audit/codex-028 berubah setelahnya. HEAD penyerahan tercatat eksplisit di Draft PR dan DISTRIBUTION.txt dalam ZIP. Pada klon serah terima gunakan git rev-parse HEAD.
- Dua dispatch total, satu tersisa. Jangan pakai tanpa kebutuhan. Bandingkan APK debug dengan apk.txt dan manifest enam artefak GitHub. Kunci penanda tangan tidak disertakan.
- Tinjau khusus CAS sebelum pesan, potensi kehilangan notifikasi saat proses mati dan batas cakupan AC01–AC13. [Reproduksi](README.md), [analisis](ENGINEERING.md) dan [regresi](REGRESSION_SUMMARY.md).

## Catatan historis sebelum R1, sudah digantikan
# WO-028
Branch codex/asu-takeover-001, Draft #1. Check STATUS.md and git log. Verify sha256sum -c audit/codex-028/CH28.sha256 from root. Run Challenge28Test on WO-027 before production edits. Preserve tests and SQLite partitions, fresh OFF and V12 owner. Never merge or release.
Valid baseline 148e5ea after initializing fixture profile, observable dependency and concurrent decisions on the Robolectric event loop. No production edits. Recheck CH28.sha256 before final paired run.

Implementation checkpoint follows 4712796. Inspect git log for the commit bearing this note. Run tools/ci-regression.sh with staged native runtime, tools/semantic17.py and tools/ci-summary.py. Export sanitized counters via python3 tools/ch28.py. Do not edit frozen fixtures. Validate build, lint, API 29/33, Termux and artifacts before delivery.

c5bd6cf passed directed checks. Candidate includes additional controls for stale success, types, conditional local proposals and history. Preserve changes in this commit. Use tools/ch28_metrics.py after exporting CH28_FINAL.tsv. Verify remote HEAD and all tests before dispatch.
4044fa5 failed the inherited package graph test. Keep the planner envelope fix and run the entire partitioned regression after it. The architecture assertion and the CH28 corpus remain unchanged.

Local validation green at b6618a8. CI #79 sent exactly once, https://github.com/zuk82/misc-dat-731/actions/runs/52560064146. Check progress before any further action. Job IDs build 162624650060, API 29 162624650711, API 33 162624650734. Do not rerun an unchanged successful candidate. Next retrieve CI evidence, verify APK and update Draft #1.
