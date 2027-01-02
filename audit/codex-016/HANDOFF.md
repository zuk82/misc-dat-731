# Reproduksi WO-016

Gunakan `codex/asu-takeover-001` di zuk82/misc-dat-731. Target Draft PR #1 tetap `development/executor2-stage-e`. Sumber awal 45b3a67ba0027a6b97a7e290fd930c5af4dc8c24, hasil CI sebelumnya di 69d86ae41ebec390472cba5af2615ecf504c1db2. Lihat validation.json untuk sumber yang diukur dan evidence-manifest.json untuk identitas job, artefak, masa simpan dan digest arsip. Simpan salinan sebelum kedaluwarsa.

## Pengujian bersih

Gunakan JDK 17 dan Android SDK 34. Sediakan debug.keystore lokal sesuai debugConfig tanpa menambahkannya ke Git. Ikuti alur .github/workflows/android-build.yml untuk dependensi native. Jalankan perintah dari root repositori.

```sh
./gradlew :app:testDebugUnitTest :discovery:testDebugUnitTest :app:assembleDebug :app:compileReleaseKotlin :app:assembleDebugAndroidTest :testboard:assembleDebug :secondboard:assembleDebug :thirdboard:assembleDebug :app:lintDebug
python3 tools/ci-summary.py
(cd audit/codex-016 && sha256sum -c SHA256SUMS.txt)
```

Untuk CH16 awal, gunakan worktree terpisah di 83b3933. Jalankan `./gradlew :app:testDebugUnitTest --tests '*Challenge16Test'`. Periksa system-out JUnit untuk 60 baris CH16. Bandingkan urutan identik dengan kandidat. Setiap rekaman memuat ID, kecocokan, integritas, durasi parser tanpa konteks dan milidetik. Kolom standalone_focus bisa kosong pada koreksi karena parser terpisah tidak menyimpan giliran sebelumnya. Hasil Chat yang dinilai berasal dari orchestrator dengan sesi aktif. Simpan hanya angka dan status terpilih. Jangan unggah log mentah.

## Skenario untuk perangkat Android 10 terisolasi

1. Periksa hash unduhan dan `apksigner verify --verbose --print-certs`. Paket com.example.asu.qxpdjj, versi 0.2 kode 2, minSdk 29, target 33. Untuk instalasi baru jalankan `adb install aSu-WO-016-debug.apk`. Jika aplikasi telah terpasang, dapatkan base.apk dengan `adb shell pm path com.example.asu.qxpdjj` dan adb pull lalu cocokkan sertifikat. Pakai -r hanya bila identitas dan versi cocok. Jika berbeda gunakan perangkat uji terpisah tanpa instalasi lama atau bangun dengan kunci debug asli yang sah. Jangan hapus data, memaksa downgrade atau mengganti kunci rilis. CI menghasilkan kunci sementara per job. Uji rollback memasangkan kedua versi dengan kunci sama di emulator.
2. Periksa OFF saat instalasi baru. Coba input suara satu kali, batalkan, lalu kirim satu perintah. Ulangi dengan izin mikrofon ditolak. Periksa TalkBack asli, urutan fokus, font 130% dan 200%, rotasi, mode gelap dan papan ketik. Gunakan agenda contoh di README. Ubah zona waktu dan periksa rentang lintas tengah malam.
3. Pilih dokumen uji lokal, uji satu baris panjang dan PDF padat gambar lebih dari sepuluh halaman. Bandingkan PSS lewat `adb shell dumpsys meminfo com.example.asu.qxpdjj` sebelum, saat, dan sesudah. Pindah latar belakang, ganti sesi dan batalkan selama pembacaan. Periksa bahwa konten tidak muncul pada sesi baru. Uji pendaftaran sensor gagal dan start/stop berulang. Pustaka PDF atau provider yang memblokir I/O dapat menunda pembatalan. Batas input tidak menjamin batas puncak RAM.
4. Minta pengingat saat koneksi kembali. Matikan koneksi, tutup Chat sebentar, buka kembali dan sambungkan. Harapkan satu pemberitahuan singkat saat Chat terlihat. Uji pembatalan, pergantian sesi dan kedaluwarsa. Pengingat sengaja hilang jika proses mati.
5. Gunakan Termux yang dipercaya pada perangkat uji, izin RUN_COMMAND eksplisit, mode ON dan Safe Mode untuk pembacaan. Buat tiga berkas teks buatan penguji. Bandingkan dua yang sama kemudian yang ketiga. Ulangi saat dua awal berbeda. Periksa jurnal, efek dan hitungan di penerima. Hentikan proses, cabut izin, dan bedakan tidak ada bukti dari bukti hasil negatif. Jangan ulangi mutasi yang belum jelas. Pulihkan izin dan mode awal setelah pengujian.
6. Uji dengan tujuan HTTPS nonpribadi dan aplikasi sandbox yang dipasang terpisah. Periksa URL yang sama pada persetujuan alternatif. Tolak izin dan pastikan tidak ada penerimaan. Periksa juga pembatalan dan penghentian darurat di tengah rangkaian. Skrip hosted-emulator hanya untuk AVD sementara, jangan menjalankannya di perangkat pribadi.

Catat vendor, build, waktu, mode, versi aplikasi, keadaan awal, hasil aktual dan bukti tersensor per langkah. Bukti fisik, keputusan ACC-01 dan V12 tetap memerlukan pemilik. Jangan menaikkan status CP hanya dari kompilasi.

## Versi yang diuji

Ada dua kandidat berbeda. Build CI #49 berasal dari 60af51e. Kandidat lokal 01f5395 menambah pembatasan koreksi agenda dan memperbaiki “besok” di belakang rentang maju. Lihat `git diff 60af51e 01f5395 -- app`. Jalankan satu invokasi Gradle per direktori hasil. Saat uji terarah terakhir bersamaan dengan regresi penuh, tujuh laporan XML terarah tidak bisa ditulis. Angka regresi berasal dari hasil penuh yang diverifikasi terpisah. Kelas uji eksplorasi tambahan menggunakan awalan ID tersendiri dan dijalankan sendiri untuk menghindari benturan dengan ledger persisten.

Untuk membandingkan eksperimen dengan kedua versi, buat worktree terpisah per versi. Ambil kode uji dari ZIP bukti di probe/Additional16ProbeTest.kt. Sumber permanen ekuivalen dapat dibuat dari Challenge16Test dengan mengganti nama kelas dan basis data, awalan ID tugas, sumber data dengan input supplemental.tsv kolom kedua serta ketiga, dan jumlah baris menjadi 16. Gunakan aturan penilaian yang sama. Jangan gabungkan angka ke CH16. Berkas sumber tambahan tidak diperlukan untuk membangun aplikasi.

## Identitas distribusi debug

Kedua sertifikat menggunakan DN CN=Android Debug, O=Android, C=US, RSA 2048 dan skema APK v2. Identitas dibedakan dengan sidik jari SHA-256.

| Berkas dan sumber | SHA-256 APK | SHA-256 sertifikat |
| --- | --- | --- |
| aSu-WO-016-debug.apk · 01f5395 | 2307cd78cf79b895376463c9cbd4454da1b354f1cf99e6bfa755b4ca831909a9 | 100f6482d4f6b7df415247b2233286faa798b9933a846b4457f516fa65717960 |
| ci-52140869379.apk · 60af51e | 901bd0a1b0bb7088d7fa61a269e559d2909ea4f66df71739dc04088e1ae7e3a8 | 3a4b79df00d6a567bd6aec980ffaae76d8f65266da0a65c1820539ce59a33a5b |

Nama APK CI memakai nomor run untuk membedakan unduhan. Perangkat Android memeriksa kunci aplikasi untuk semua profil pada perangkat yang sama. Untuk membandingkan dua penanda tangan gunakan emulator atau perangkat terpisah.
