# Validasi WO-029

Produksi dan [CI #82](https://github.com/zuk82/misc-dat-731/actions/runs/52649008149) pada 006826857f286576187b38fe7f84c0b9ac867965. Satu dispatch, attempt 1. Tiga dari tiga job wajib berhasil. Job opsional historical untuk pembandingan sebelum WO-024 dilewati dengan compare_ch24=false. CH24 kandidat tetap 48/48. Tidak ada perubahan workflow.

| Pemeriksaan | Hasil |
|---|---|
| Pengembangan | 74/74 Gradle termasuk CH29 dev 23/23, delapan kontrol tambahan JUnitCore |
| Terarah final | 87/87 Gradle, rincian di DIRECTED.txt |
| Regresi lokal dan CI | 2.740 tes app dalam 298 suite, 293 tes discovery dalam 14 suite. Total 3.033/3.033 pada masing-masing lingkungan, 0 gagal, 0 error, 0 skip |
| Identitas | 2.997/2.997 warisan, CH29 27/27 dan Guard29Test 9/9, setiap identitas tepat satu kali |
| Warisan terarah | CH28 27/27, Recovery28 9/9, Continuity28 6/6, RetryGuard28 3/3, R1Terminal 4/4 dan batas arsitektur 2/2 |
| Build | Debug, Kotlin release dan kompilasi instrumentation lulus. APK instrumentation dirakit lokal serta oleh job emulator. Tidak ada rilis |
| API 29 | T40 upgrade dan reupgrade 19 tugas dan 19 jurnal, tujuh baris campuran, dua pemulihan aktif tanpa redispatch. Lease, yesterday, terminal-r1, pencabutan dan H09 lulus |
| API 33 | Navigasi, vision, restart, penyimpanan, board, penghentian pemanggil, rute eksternal, reboot dan strategi CH26 lulus |

## Identitas dan kontrol

Partisi SQLite mengikuti tools/ci-regression.sh. ChatProbe22Test, BriefIntegrationTest dan TermuxProtocolTest memakai partisi terisolasi, lalu dikecualikan dari partisi lainnya. Tiga XML dipadukan tanpa menimpa hasil. Ringkasan suite lokal dan CI identik per byte. Digest SHA-256 token modul, kelas dan metode yang diurutkan tercatat di local-tests.txt serta ci-build.txt.

- Seluruh 3.033 identitas menghasilkan 800706dd4f28223ee20fb2e0202ff6d1187a9d16b456c3105be063a0a61c4f48.
- Setelah menyisihkan tepat 36 identitas WO-029, 2.997 sisanya menghasilkan 9819308eaa69178c9330e5492b8d8961e9f26f114bbc650097f51dd786c90688 sesuai CI #81.
- [Kontrol T02](CONTROLS_AFTER.txt) menunjukkan nol pengiriman bila izin dicabut sebelum I/O, satu pengiriman dengan hasil tidak diketahui saat interupsi dan satu pengiriman dengan respons yang ditahan setelah pencabutan. Tidak ada pengulangan otomatis. Tidak ada perubahan klasifikasi fase. Kontrol ulang 2 dan 3 kueri tetap menyelesaikan sisa sah dan menahan hasil kosong.

## Lint

Lokal offline 0 error dan 268 peringatan. Perbedaan terhadap CI #81 hanya 11 GradleDependency di app/build.gradle.kts. CI #82 menghasilkan 0 error dan 279 peringatan. Indeks aturan, tingkat, file dan baris CI #81 serta #82 identik per byte dengan SHA-256 d03297968cf7dad28ba9504e87162ffb666d21f6bfc28dea0ce2cc4e752e107f. Tidak ada perbaikan atau penambahan peringatan yang diklaim. Tabel delta CI hanya memuat header.

## Pemeriksaan emulator

[Build](https://github.com/zuk82/misc-dat-731/actions/runs/52649008149/job/162929368623) · [API 29](https://github.com/zuk82/misc-dat-731/actions/runs/52649008149/job/162929369012) · [API 33](https://github.com/zuk82/misc-dat-731/actions/runs/52649008149/job/162929369086)

Termux 0.118.3 berjalan dalam pengujian emulator API 29. H09 memeriksa buat, ubah, salin, bandingkan, hapus, prasyarat, empat hasil D/E1, dua restart, pemeriksaan ulang, pencabutan dan tiga hasil bertahan setelah reboot. Kontrol provider meliputi keluar tanpa respons, file hilang, digest cocok dan berbeda serta penolakan pekerjaan baru setelah izin dicabut. Empat dari empat interupsi, yaitu proses aplikasi mati, callback terlambat, pencabutan dan proses provider, berakhir RESULT_UNKNOWN saat restart tanpa replay. Baris tersebut cocok dengan h09-interrupt.txt dalam ZIP bukti perangkat. Tidak ada crash atau ANR pada sampel lifecycle H09. API 33 mencakup pemanggil mati dengan satu penyelesaian independen dan status pemulihan tidak pasti.

## Integritas artefak

Enam dari enam ZIP Actions cocok ukuran, SHA-256 dan uji CRC. Lihat [manifest](evidence-manifest.json), [identitas APK](ci-apk.json) dan [checksum APK](apk.txt). APK debug dipilih dari job CI. Hash APK dan sertifikat cocok dengan log build. Pemeriksaan mandiri menggunakan aapt, apksigner v2, zipalign -c 4 dan uji ZIP. Kunci debug lokal serta kunci CI bersifat terpisah. Keduanya tidak disertakan. Bukti disaring ke baris status dan agregat, tanpa log mentah atau tangkapan layar.
