# WO-ASU-CODEX-030-R4-CI-FINAL

**READY_FOR_OWNER_CLOSURE** · ASU-R4-CI-2MAX · [CI #86](https://github.com/zuk82/misc-dat-731/actions/runs/52872711105) **SUCCESS** · Bukti inti lengkap

**Rekomendasi untuk Owner** — Tutup WO-030 berdasarkan ACCEPT_LOCAL dan hasil CI ini. Run 52872711105 attempt 1 menguji [edcd4fc777dcc82acc9f52b2c991f918925e2f29](https://github.com/zuk82/misc-dat-731/commit/edcd4fc777dcc82acc9f52b2c991f918925e2f29). Tidak ada rerun. Alokasi R4 terpakai **1/2**. Cadangan bersyarat tidak boleh digunakan sesudah sukses. Alokasi lama #83–#85 tetap 3/3. Pekerjaan WO-031 tetap HOLD.

| Job GitHub | Hasil | Cakupan |
|---|---|---|
| [build](https://github.com/zuk82/misc-dat-731/actions/runs/52872711105/job/163681861756) | SUCCESS | Regresi, semantik, APK debug, Kotlin release, kompilasi tes Android dan lint |
| [restart (29)](https://github.com/zuk82/misc-dat-731/actions/runs/52872711105/job/163681862175) | SUCCESS | Startup, upgrade, Termux dan H09 |
| [restart (33)](https://github.com/zuk82/misc-dat-731/actions/runs/52872711105/job/163681862162) | SUCCESS | Startup, restart, reboot, kematian proses, storage dan rute eksternal |
| historical · 163681863372 | SKIPPED | Sesuai input compare_ch24=false |

Run dimulai 31 Desember 2026 pukul 00:42:57 UTC dan selesai pukul 00:58:55 UTC. Semua job dan artefak berasal dari satu attempt dan SHA yang sama.

## Batas setiap bukti

| Sumber | Temuan | Batas |
|---|---|---|
| Lokal, c2861fe | 34/34 wajib PASS, 56 variasi reguler, 4 penahanan terisolasi, 8 ulangan inti, 23 kriteria lama. Hasil sah yang hilang pada 21/56 jadwal #85 pulih menjadi 0/56 kehilangan. | Jejak berpasangan, waktu transaksi dan kontrol negatif berasal dari pengukuran lokal yang sudah dibekukan. |
| Independen, A012-A-R4 | Owner melaporkan ACCEPT_LOCAL, 0/6 kehilangan pada kasus utama, 0/16 pada observasi wajib riwayat dan 34/34 PASS. | Angka disalin dari mandat Owner. Stimulus auditor tidak diminta dan audit tidak diulang. |
| CI, #86 | 3.161 tes termasuk 56 metode Outer30Test dan 3 WriterFence30Test. | CI menjalankan fixture reguler dan pengujian koordinasi pada sumber terkunci. Patch penahanan hanya pada salinan lokal. CI tidak mengulang seluruh audit 34 baris atau menyediakan jejak mentah semua pengambilan kanal. |

**IND-01.** Desain B tetap membatalkan interval per mutasi. Sesudah konflik, kesempatan terakhir menunggu akhir transaksi penulis terluar lalu membaca ulang sumber. Hak asli dan batas waktu tetap berlaku sampai pengambilan. Maksimum dua kesempatan per kanal dalam satu anggaran pemulihan 1.500 ms. Commit atau rollback yang netral tidak mengizinkan replay. Hasil lokal tetap menjadi bukti urutan transaksi dan isi aktual.

## Identitas dan kendali eksekusi

- Repositori [zuk82/misc-dat-731](https://github.com/zuk82/misc-dat-731), branch codex/asu-takeover-001, [PR #1](https://github.com/zuk82/misc-dat-731/pull/1) Draft. Versi produksi abecafb7392230fbae632c2e41fb9d91ba1ab376 sama dengan kandidat lokal c2861fe74298dedac8a835b9328d5506ff947ad5 dan SHA CI untuk seluruh app/src/main. Setelah kandidat lokal hanya ada perubahan audit dan dokumentasi.
- Workflow Android debug build, ID 468106219, berkas .github/workflows/android-build.yml. Satu dispatch pada 2026-12-31 00:42:57 UTC dengan compare_ch24=false. Pemeriksaan seluruh 85 run sebelumnya menunjukkan nol run aktif dan nol pada SHA target. Run #85 berakhir sukses pada ecf371ee47a27104df3fed9cba1087b235de3a39.
- Verifikasi manifest 96 berkas dan pemeriksa lokal pada SHA target lulus. Bukti sebelumnya dipakai kembali. Tidak ada perubahan aplikasi, tes, konfigurasi, workflow atau main, serta tidak ada merge, rilis atau pemasangan di perangkat pengguna.

## Regresi dan semantik CI

| Modul | Suite | Tes | Gagal | Error | Skip |
|---|---:|---:|---:|---:|---:|
| app | 308 | 2.868 | 0 | 0 | 0 |
| discovery | 14 | 293 | 0 | 0 | 0 |
| Total | 322 | 3.161 | 0 | 0 | 0 |

Penghitungan ulang test-summary.json mempertahankan 320 suite #85 dengan jumlah tes per suite yang sama. Dua suite baru menambah 59 tes. Kedua partisi SQLite lulus tanpa penggantian hasil. Log build menyatakan digest identitas terurut seluruh metode dan himpunan #85. Penghitungan ulang dari daftar lokal cocok untuk keduanya. GitHub tidak mengunggah daftar nama metode mentah atau XML JUnit. Verifikasi identitas berdasarkan digest yang dihitung oleh CI, jumlah per suite dan pemeriksaan setiap metode tambahan dalam tools/ci-summary.py.

| Himpunan | SHA-256 daftar metode |
|---|---|
| Seluruh 3.161 | `7ec28a54074c26e0f52e832594915ab01376d1f1c0cfdba73cf61cbde79e43de` |
| Warisan 3.102 | `3a1d7f319322a69bb28832cf67103e60ba0fd1251b5c93d15570775dd819e862` |

Log mencatat CH23 60/60 termasuk 12 pemulihan parsial, CH28 27/27, CH29 27/27, CH30 18/18, R2 12/12 dengan tujuh kontrol tambahan dan R3 8/8 dengan 13 kontrol tambahan. CH24 mencakup 48 ID unik lulus dan 44 baris adaptif terpisah. R4 tercatat di test-summary.json dengan 56/56 dan 3/3, termasuk kontrol notifikasi, pembatalan dan kegagalan finalisasi. CI tidak menjalankan pemeriksa jejak lokal untuk mode penahanan. Jangan menjumlahkan suite, variasi, kontrol dan kriteria sebagai kasus baru.

Tahap build mengonfirmasi :app:assembleDebug, :app:compileReleaseKotlin, :app:compileDebugAndroidTestKotlin dan :app:lintDebug. Kedua job emulator juga membangun APK instrumentation serta testboard, secondboard dan thirdboard. Tidak ada APK rilis.

**Lint.** Nol error dan 279 peringatan. lint-index.tsv identik hingga nomor baris dengan artefak CI #85 yang diambil kembali dan dicocokkan dengan indeks Git. Kedua run memakai citra ubuntu-26.04 versi 20261214.36.1. Lokal R4 memiliki 268 peringatan. Satu-satunya selisih adalah 11 GradleDependency pada app/build.gradle.kts yang ada pada kedua run CI. Tidak ada peringatan baru relatif terhadap #85. Perbedaan kondisi resolusi dependensi lokal dan CI tidak diuji secara terpisah.

## Bukti runtime emulator

**API 29.** Job 163681862175 menggunakan versi lama 0ac68c3e8b0e4a162fb151c4a0d9033c1332f79a dan kandidat, ditandatangani memakai kunci sementara yang sama dalam job tersebut. Ada 15 peluncuran dengan status OK pada MainActivity, termasuk baseline, upgrade, rollback, reupgrade, pemulihan aktif, delapan siklus kembali, kandidat dan kembali. Pembukaan kandidat 1.316 ms dan kembali 455 ms. Di seri terpisah pada data yang sama, empat sampel dingin per versi memiliki median 1.225,5 ms untuk versi lama dan 1.379 ms untuk kandidat. Selisih +153,5 ms ini layak dipantau. Sampel kecil di emulator tidak membuktikan perubahan kinerja perangkat fisik. Versi lama pengujian upgrade berbeda dari sumber CI #85.

T40 mengonfirmasi 19 tugas dan 19 jurnal shell pada upgrade dan reupgrade. Tujuh baris campuran dengan tujuh bukti terkait dan dua pemulihan aktif tidak melakukan dispatch ulang. Lihat api29.txt, startup-29.tsv, balanced.tsv dan navigation.tsv.

**Termux dan H09 pada API 29.** Termux 0.118.3 berjalan di emulator terisolasi. Skenario mencakup keluaran kosong, berkas hilang, digest cocok dan berbeda, pembandingan empat langkah, salinan adaptif, pembuatan, pembaruan, penyalinan, perbandingan dan penghapusan. Pemeriksaan juga mencakup konflik prasyarat, kondisi yang sudah terpenuhi, empat hasil D/E1, dua restart, pemeriksaan ulang dan pencabutan. Setelah boot ID berubah, tiga hasil tetap tersimpan. E1 disembunyikan tanpa RUN_COMMAND dan identitas diperiksa setelah izin kembali.

Pada masing-masing dari empat interupsi, proses anak sudah teramati sebelum gangguan. Restart mempertahankan RESULT_UNKNOWN tanpa mengulang efek. Skenario meliputi penghentian aplikasi (appdeath), hasil terlambat (late), pencabutan izin (revoke) dan penghentian Termux (provider). Keempat baris api29.txt cocok dengan h09-interrupt.txt dari arsip perangkat.

**API 33.** Job 163681862162 mencatat pembukaan dingin 2.160 ms dan kembali 201 ms. Navigasi, vision, board dan rute eksternal lulus. Restart diuji pada bound, before, intent, between, sealed dan committed. Uji storage terpisah. Reboot saat pencabutan menunjukkan perubahan identitas boot. Saat pemanggil mati dengan URI tertunda, penerima menyelesaikan pekerjaan. Penghentian penerima setelah penerimaan URI juga diuji. Kasus crash mencatat satu penyelesaian independen dan pemulihan sebagai tidak pasti. CH26 mempertahankan dua petunjuk metode setelah proses mati. Lihat api33.txt dan startup-33.tsv.

Uji runtime memakai build khusus tiap job. SHA sumber sama, tetapi tidak ada pembuktian bahwa berkas APK yang berjalan pada emulator identik byte demi byte dengan APK distribusi dari job build.

## APK dan artefak

**asu-wo030-r4-ci-debug.apk** berasal dari app-debug.apk dalam artefak 18292695701. APK disalin tanpa perubahan. Hash, ukuran dan sertifikat cocok dengan log build. Identitas paket com.example.asu.qxpdjj, versi 0.2, versionCode 2, minSdk 29, targetSdk 33, compileSdk 34.

| Objek | Ukuran byte | SHA-256 |
|---|---:|---|
| ZIP GitHub | 16.783.146 | `56c34b0935282452ffdc7cca98092c916daf3a57fed84462a1b15095a82cd517` |
| APK | 33.181.088 | `1a7eaa3f036220f5cbd4e040e623c1ea807a33e12cc383a02fbe00c1c4750536` |
| Sertifikat Android Debug | — | `ca8ef88d7cc368138dda3f1989328f276c078f785010f1037ee4c2e3e52c3716` |

apksigner memverifikasi satu penanda tangan dengan skema v2. Skema v1, v3, v3.1 dan v4 tidak terverifikasi sebagai aktif. zipalign 4, pemeriksaan CRC ZIP APK, manifest dan DEX lulus. Sertifikat debug sementara berbeda dari #85 dan dapat berbeda dari instalasi lama. Android dapat menolak pembaruan langsung. Tidak ada instalasi pada perangkat pengguna atau pemeriksaan kompatibilitas terhadap kunci pengguna.

Keenam ZIP diambil langsung melalui integrasi GitHub. ID dan digest unggahan pada log job cocok dengan API. Ukuran dan SHA-256 dihitung ulang dari byte ZIP. CRC seluruh 43 entri lulus. Struktur 19 PNG diperiksa tanpa menyertakan tangkapan layar di paket. Rincian lengkap berada di inventory.tsv, artifacts.json dan files.tsv. Kegagalan awal pengalihan unduhan lint #85 dari gh teratasi melalui integrasi GitHub.

| Artefak | ID | Byte ZIP | Entri | Kedaluwarsa UTC |
|---|---:|---:|---:|---|
| ch24-candidate | 18292052012 | 1396 | 2 | 2027-01-07T00:55:30Z |
| device-proof-29 | 18292810986 | 1090187 | 26 | 2027-01-07T00:57:49Z |
| device-proof-33 | 18290679642 | 590842 | 12 | 2027-01-07T00:50:57Z |
| lint-index | 18292550952 | 2162 | 1 | 2027-01-07T00:58:45Z |
| misc-dat-731-debug-apk | 18292695701 | 16783146 | 1 | 2027-01-03T00:58:46Z |
| test-summary | 18292196629 | 3953 | 1 | 2027-01-07T00:55:28Z |

## Estafet dan keputusan

Baca NEXT_ACTION.md serta REPRODUCE.md di dalam ZIP bukti. Periksa checksum distribusi sebelum ekstraksi. Retensi GitHub terpendek berlaku pada arsip APK. Simpan salinan distribusi dan checksum bersama. Setelah kedaluwarsa, unduhan ZIP asli tidak dijamin.

Perangkat fisik, pemutaran audio aktual, koordinasi multiproses dan ketahanan 24 jam tetap NOT_VERIFIED. BL-01 dan BL-02 tetap backlog. Status historis netralitas S4 dan biaya D1 tidak berubah. ACC-01 dan default instalasi baru tetap OFF. V12 dan F-10 tetap milik Owner. Keputusan penutupan WO-030 serta izin terpisah untuk WO-031 berada pada Owner.
