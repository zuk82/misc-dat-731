# Validasi WO-028 · CI #81

Sumber abba947f9369e9699afb62a9cae85e1771df66f1. [Run 52601247415](https://github.com/zuk82/misc-dat-731/actions/runs/52601247415) lulus tiga job wajib. Pekerjaan opsional historical untuk pengukuran ulang CH24 tidak diminta. Tiga dispatch WO-028 telah terpakai. CI #79 gagal pada terminal-r1. R1 memperbaiki fixture dan publikasi bersaing. CI #80 berhasil. [Riwayat R1](REGRESSION_R1.md).

| Pemeriksaan | Hasil |
|---|---|
| Terarah lokal | 51/51 termasuk 27 CH28, 9 Recovery28, 4 R1Terminal, 6 Continuity28, 3 RetryGuard28 dan 2 arsitektur |
| Regresi lokal dan CI | 2.704 app dan 293 discovery. 2.997 lulus, nol gagal, error atau dilewati |
| Identitas | Digest 2.997 identik di kedua lingkungan. Seluruh 2.988 identitas #80, 2.987 #79 dan 2.951 #78 cocok. Sembilan uji baru terdaftar satu kali |
| SQLite | ChatProbe22Test, BriefIntegrationTest dan TermuxProtocolTest dijalankan terisolasi. Partisi kedua memuat sisanya. XML kedua partisi digabung tanpa menimpa hasil |
| Perlindungan lama | CH25 32/32 dan nol byte terlarang, CH26 11 kontrak, CH27 A–I dan 8 kontrol adapter, Consent27Test serta 40 sampel |
| CH28 | 27/27 lokal dan CI. 8 entri membutuhkan tambahan 1.682 B. Kontrol sesudah R1 terpisah |
| Build | APK debug, kompilasi Kotlin release, kompilasi dan build instrumentation lulus |
| Lint | 0 error dan 279 peringatan CI, identik dengan #80. Lokal offline 0 dan 268. Selisih 11 GradleDependency pada app/build.gradle.kts, tanpa peringatan khusus lokal |

## Bukti emulator

- [API 29](ci81-api29.txt), job 162767442590. Termux 0.118.3, terminal-r1, yesterday, T40, lease, upgrade ulang, pencabutan, D/E1 dan H09 lulus. Empat interupsi meliputi proses aplikasi mati, hasil terlambat, pencabutan dan proses provider. Keempatnya kembali sebagai RESULT_UNKNOWN tanpa replay. Selama pengamatan tercatat nol crash, nol ANR dan satu kill.
- [API 33](ci81-api33.txt), job 162767442749. Restart pada beberapa titik penyimpanan, reboot, rute aplikasi eksternal, penyimpanan dan strategy26 lulus.
- [Build](ci81-build.txt), job 162767442263. Digest tes, jumlah uji dan sertifikat cocok. [Manifest ZIP](evidence-manifest.json) menyimpan enam digest yang diperiksa ulang setelah unduh. [APK](apk.txt) diekstrak dari artefak CI. APK lokal memiliki kunci debug tersendiri.

## Tingkat bukti

| Tingkat | Cakupan |
|---|---|
| IMPLEMENTED | Kebijakan, checkpoint, kuota, perlindungan UNKNOWN, pemulihan urutan dan kelanjutan lokal |
| VERIFIED_COMPONENT | Gerbang metode, pembatasan riwayat, referensi, fase pencabutan dan validasi ulang |
| VERIFIED_INTEGRATION | Room dan orchestrator dengan adapter sintetis pada Robolectric. Jalur AC10 sesudah buka ulang diuji di sini |
| VERIFIED_EMULATOR | Hanya jalur yang dicatat untuk API 29 dan API 33 di atas |
| VERIFIED_REAL_DEVICE | NOT_VERIFIED |
| VERIFIED_REAL_24H | NOT_VERIFIED |
| NOT_VERIFIED | Biaya provider nyata, pemulihan berbantuan dan generalisasi independen |
