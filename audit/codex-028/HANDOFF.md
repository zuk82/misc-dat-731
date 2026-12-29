# WO-028 · Rekonsiliasi AC01 dan AC10

Branch codex/asu-takeover-001, Draft PR #1. Titik awal GitHub b6c8218. [Handoff sebelumnya](HANDOFF_R1.md). Dua dispatch dari tiga telah digunakan, #79 dan #80. Instalasi baru ACC-01 OFF, V12 dan F-10 kewenangan Owner. WO-029 di luar mandat.

Kontrol baru terpisah dari CH28. Verifikasi dari akar dengan `sha256sum -c audit/codex-028/CONTROLS.sha256`. Gunakan `./gradlew :app:testDebugUnitTest --tests '*Continuity28Test'` dengan runtime yang dijelaskan di PROTOCOL.md. Sebelum produksi, ukur penolakan sebelum pemanggilan, pencabutan saat atau setelah pemanggilan, dan percobaan ulang pencarian setelah Room dibuka ulang. Oracle memakai jumlah panggilan, hasil tiap kueri, status tersimpan dan pesan terminal. Satu urutan tiga kueri disisihkan untuk verifikasi akhir. Simpan hasil awal secara terpisah, perbarui matriks AC sesuai mandat dan validasi regresi sebelum dispatch terakhir.

Reproduksi di 5a36023 sebelum perubahan produksi tersimpan di CONTROLS_BEFORE.txt. Periksa fase ekspor WebActionExecutor dan jalur REPAIR yang mengganti satu rencana dengan usulan yang lebih pendek. Pertahankan identitas tes #80 dengan tools/ci-summary.py.
