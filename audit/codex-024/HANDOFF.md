# Handoff WO-ASU-CODEX-024-R1

Repositori zuk82/misc-dat-731, cabang codex/asu-takeover-001, [Draft PR #1](https://github.com/zuk82/misc-dat-731/pull/1). Instalasi baru OFF, tanpa merge atau release. V12 tetap pada Project Owner.

## Silsilah

- WO-023 diuji pada 876c74a8e06ecb3fbc189f1bb2e84c969d61b16f, [bukti CI #65](../codex-023/HANDOFF.md) pada 36214f12eaf05719a154bbea070333ba91ace941. Itu bukti historis.
- f95ef18 membekukan CH24, 8fec0a9 menambahkan observasi, 70be386 membatasi ekspor, 0f8c0c0 mengikat alat dan persistensi, 7bd4b999b32500a66a81e0ed6b396dcae3d1814d mengikat hasil, koreksi dan zona. HEAD cabang serta PR saat mulai cocok. Tidak ada perubahan lokal sebelumnya atau stash untuk dipulihkan.
- A006-EXECUTOR.zip sesuai SHA-256 4f6a28024d8624aeffadb585a9f3fac88b7300c11970a6003cfaa4b20819e49e dan ketiga digest internal cocok. [Pemetaan temuan](findings.tsv) mengikuti arti asli F01–F08 dan N01–N03.
- 8548947 menambahkan perbandingan historis opsional. c59c0816a336975bd0a312d7229622b76923b511 menambahkan pemilihan metode, hasil segar, pemeriksaan handler dan gate. [CI #66](https://github.com/zuk82/misc-dat-731/actions/runs/52302503734) gagal pada 8 dari 2.625 tes app. Discovery tidak berjalan. Kedua replay historis, 14 metode baru termasuk CH24, emulator 29 dan 33 berhasil. Empat kesalahan terkait rute Chat dan empat terkait native SQLite. [Rincian](ci66-failures.txt).
- f23c6753a4fe9b805d5584ba61d60de04a0df11d memperbaiki rute, menambah uji koreksi agenda dan memisahkan worker SQLite. Lihat [alasan desain](architecture-decisions.md).
- [CI #67](https://github.com/zuk82/misc-dat-731/actions/runs/52304951913) meluluskan 2.919 tes JUnit, 48/48 CH24 dan kedua emulator. Job build gagal pada pemeriksaan semantik CH17 kasus 12. Koreksi eliptis setelah rencana fokus dianggap perubahan timer.
- f214cf43c80e5d04717dc36b4c4dc7d4681fcb46 memeriksa referensi fokus pemilik yang masih berlaku untuk koreksi tunggal tanpa nama. Interaksi timer mengakhiri referensi fokus lama. Timer eksplisit, pratinjau dan batasan tidak berubah menjadi perintah fokus. Kontrol umur lima menit dan penggantian sesi berada di ReadStrategyTest.

## Putusan

[CI #68](https://github.com/zuk82/misc-dat-731/actions/runs/52307383435) lulus pada f214cf43c80e5d04717dc36b4c4dc7d4681fcb46. Ketiga dispatch gabungan telah digunakan. Perbandingan historis memakai dua artefak #66 tanpa pengulangan pada #67 atau #68. Hanya dokumentasi dan bukti menyusul sumber teruji.

- JUnit 2.626 app + 293 discovery = 2.919 lulus. Tidak ada error, kegagalan atau skip. Digest 2.904 identitas warisan cocok. Tambahan 15 mencakup dua metode CH24.
- CH24 18 → 44 → 48 dari 48. Empat recovery lulus. Kompleks lokal 4 → 8 → 8 dari 8. Otoritas dan ambang bukti dijabarkan di README.
- Lint 0 errors, 278 warnings. Build debug, kompilasi release dan instrumentation, emulator API 29/33 serta Termux asli 0.118.3 lulus. Empat skenario interupsi kembali UNKNOWN tanpa replay.
- SHA-256 APK CI `519436b565c99d8fa7b5f7a0fb5b6ff19b3cbbe3924c32557b24b7a890facb73`.

## Reproduksi dan batas

Lihat [perintah dan tabel perbandingan](README.md), [hasil per skenario](CH24-results.tsv), [kontrol tambahan](adaptive-recovery.tsv) dan [manifest](evidence_manifest.json). JDK 17, SDK 34. Gradle lokal menghasilkan APK debug bertanda tangan v2, kompilasi Kotlin release dan 11 tes terarah tanpa kegagalan. Satu probe enam giliran menggunakan JUnitCore terpisah. Cache lokal tidak memuat org.json, SDK Robolectric, runner instrumentation dan lint-gradle. Versi org.json yang sama dibangun dari tag resmi untuk tes lokal. Dua percobaan classpath manual sempat gagal pada kelas Java dan stub Android sebelum memakai kelas hasil build dan mockable jar AGP. Bukti regresi penuh dan emulator berasal dari Actions.

CH24 adalah kontrak internal. Tidak ada akses benchmark privat, pengujian provider produksi, pembuktian S9 fisik atau soak 24 jam. Akses handler Wi-Fi hanya membuktikan resolusi. Jangan menarik kesimpulan penyelesaian lintas aplikasi dari 8/8 tugas kompleks lokal. APK CI bertanda tangan debug sementara dan kompatibilitas pembaruan dengan APK sebelumnya tidak dijamin. ZIP distribusi menyertakan arsip CI asli, patch dari 7bd4b99, hasil terukur dan checksum. Tidak ada APK atau log mentah di Git.

Untuk rollback kode R1 pada cabang pemulihan terpisah, buat revert berurutan f214cf4, f23c675, c59c081 dan 8548947. Tidak ada perubahan skema atau migrasi data. Hasilnya memulihkan kode checkpoint beserta empat miss H15–H18 dan regresi rute yang sudah diketahui. Jangan menimpa cabang bersama. [Tindakan berikut](NEXT_ACTION.md).
