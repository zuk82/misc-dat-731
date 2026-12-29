# Regresi WO-028-R1

Sumber ed1ad9ea9a6cd11dfeeb0a347e2bc3e284e9eb34. Uji terarah R1TerminalTest (4), Challenge28Test (27), Recovery28Test (9) dan kompilasi instrumentation lulus. Regresi lokal Gradle offline menggunakan dependensi cache dan partisi SQLite sama dengan CI. ChatProbe22Test, BriefIntegrationTest dan TermuxProtocolTest masing-masing memakai worker terisolasi. Partisi kedua mengecualikan tiga kelas itu. XML digabung tanpa mengganti hasil. APK lokal lolos apksigner, zipalign dan uji ZIP. APK yang diserahkan berasal dari CI.

| Pemeriksaan | Hasil |
|---|---|
| App dan discovery | 2.695 + 293, nol gagal, error atau dilewati |
| Warisan | Semua 2.987 identitas #79 dan 2.951 identitas #78 cocok. Satu tambahan checkpointDelivery |
| CH28 | 27/27 lokal dan CI. Digest 3 berkas beku cocok |
| CH25–27 | 32/32, nol byte terlarang, 11 kontrak CH26, CH27 A–I dan 8 kontrol adapter |
| Build | APK debug, Kotlin release, kompilasi instrumentation dan lint lulus |
| Lint | Lokal 0/268 dan CI 0/279. Selisih multiset tepat 11 GradleDependency pada app/build.gradle.kts, nol hanya lokal |
| API 29 | Termux 0.118.3, terminal-r1, yesterday, T40, lease, rollback dan upgrade ulang, pencabutan, D/E1 dan empat interupsi lulus |
| API 33 | Restart, reboot, penyimpanan, proses eksternal dan strategy26 lulus |

[CI #80](https://github.com/zuk82/misc-dat-731/actions/runs/52573151418) attempt 1. Job build 162670256746, API 29 162670257801 dan API 33 162670257273 lulus. Historical opsional dilewati. Ringkasan suite identik per byte. Periksa ci80-build.txt untuk digest metode dan ci80-api29.txt untuk empat baris H09 start. App death, callback lambat, revokasi dan proses provider menghasilkan RESULT_UNKNOWN tanpa replay. Hasil lifecycle pada jendela ukur adalah nol crash, nol ANR dan satu kill. Tidak ada inferensi stabilitas jangka panjang.
