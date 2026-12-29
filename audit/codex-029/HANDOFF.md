# WO-029 · Handoff

Branch codex/asu-takeover-001, Draft PR #1. Baca STATUS.md, 00_MANDATE.md, 10_ACCEPTANCE_CRITERIA.tsv, PROTOCOL.md dan riwayat Git. Verifikasi dari akar dengan sha256sum -c audit/codex-029/FROZEN.sha256. Sumber produksi awal abba947 (CI #81, run 52601247415). Hanya audit dan docs berubah hingga HEAD awal e462a9b. Tidak ada dispatch WO-029 sebelumnya.

Gunakan JDK 17, SDK 34 dan runtime native yang dipatok tools/ci-native-runtime.sh. Jalankan ./gradlew -I tools/ci-native-runtime.gradle :app:testDebugUnitTest --tests '*Challenge29Test' lalu python3 tools/ch29.py. Baseline negatif diharapkan menghasilkan assertion gagal. Jangan pernah menyesuaikan oracle dengan produk. Lindungi pekerjaan lain, branch utama, workflow, ACC-01 OFF dan keputusan V12 serta F-10 milik Owner.
