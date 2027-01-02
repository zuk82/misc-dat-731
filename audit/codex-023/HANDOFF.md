# Handoff WO-023

Draft PR [#1](https://github.com/zuk82/misc-dat-731/pull/1) pada codex/asu-takeover-001. Remote awal bc0b88212649a4141089c626334867194800a8b9 memuat bukti WO-022 untuk e46c19f1a9325f8063e84d251fd199f62a7bb4f9 dan CI #64. Pembekuan 26e1246, eksekusi dfb8bb1, jadwal e9b3394, sumber teruji 876c74a8e06ecb3fbc189f1bb2e84c969d61b16f. Commit handoff menambah bukti dan dokumentasi. Tidak ada merge, release atau perubahan default OFF. V12 tetap keputusan Project Owner.

CI #65 satu dispatch. 2.611 tes app dan 293 discovery lulus. tools/ci-summary.py memeriksa digest 2.891 identitas lama dan 13 kontrol baru. Regresi lokal pertama mengalami UnsatisfiedLinkError SQLiteConnectionNatives.nativeOpen pada ChatProbe22Test API 29, BriefIntegrationTest dan dua TermuxProtocolTest. Penyebab belum terisolasi. Pengulangan penuh tes app dengan sumber sama lulus, discovery memakai cache Gradle yang valid. Ringkasan suite identik byte demi byte dengan CI. CH23-results.tsv menggunakan pengukuran lokal pertama tiap tahap, termasuk pengukuran kandidat akhir dari suite CH23 yang lulus saat empat kegagalan lain muncul.

Build debug lokal, kompilasi Kotlin release dan APK instrumentation berhasil. Lint lokal 0 error dan 267 peringatan, CI 0 dan 278. Selisih 11 GradleDependency. APK distribusi debug berasal dari CI dengan kunci sementara. Jangan mengandalkan kompatibilitas tanda tangan dengan build sebelumnya. SHA-256 dan masa retensi kelima artefak di evidence_manifest.json. Arsip bukti eksternal menyimpan salinan kelimanya.

## Reproduksi
Dari akar gunakan sha256sum -c audit/codex-023/CH23.sha256 lalu periksa SHA256SUMS.txt dari dalam audit/codex-023. Jalankan tugas Gradle :app:testDebugUnitTest :discovery:testDebugUnitTest :app:assembleDebug :app:compileReleaseKotlin :app:assembleDebugAndroidTest :app:lintDebug pada JDK 17 dan SDK 34. Ikuti android-build.yml untuk menyiapkan runtime native. Jalankan python3 tools/semantic17.py dan python3 tools/ci-summary.py. CH23 memakai handleMessage. Untuk pembanding lama gunakan fixture Challenge23Test dan korpus yang sama pada sumber bc0b882 tanpa gate kandidat. Tidak perlu dispatch baseline.

Replay opsional observe.sh memakai KOTLIN_CP untuk compiler Kotlin 1.9.24, APP_CLASSES untuk direktori kelas debug serta TEST_CP absolut untuk kelas app, sumber daya test dan runtime worker Gradle. Script menambahkan pencatatan hanya pada salinan sementara. BEGIN23 sampai CH23 membatasi giliran terukur. Wall23.kt adalah probe terpisah yang dikompilasi dengan friend path kelas debug dan dijalankan melalui JUnitCore dari direktori app. Tidak dihitung dalam 2.904 tes.

Lihat [temuan](findings.tsv), [pembatasan](architecture-decisions.md) dan [prioritas](NEXT_ACTION.md). Seluruh register blueprint historis dipertahankan.
