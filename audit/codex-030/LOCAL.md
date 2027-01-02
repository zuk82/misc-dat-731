# Verifikasi lokal R1

Checkout terpisah dari WO lama. Log reg30 dan compile30 dari pelaksana awal tidak tersedia. Sumber awal 35d5717 dan checkpoint d449eb8 serta 5b5a75d mempunyai kode produksi yang sama dengan 364aab1. Pohon terakhir setelah koreksi adalah 3fff2f9b4a4bacca193833ab33044392585e2ac8. Build ulang dilakukan di worktree kedua dengan diff app, discovery, tools dan .github kosong terhadap 3fff2f9.

## Regresi yang ditemukan

[Pengukuran pertama](CH23-repro.txt) menunjukkan bahwa 3.062 tes JUnit dapat lulus meskipun verifikasi semantik eksternal CH23 gagal. Pada nomor 27, tujuan mencari rute bus harus dilaporkan sebagai ditahan, sementara hitungan 36 dan catatan tiket tetap diberikan. Pesan baru dari WO-030 hanya menyatakan pencarian belum dijalankan. Reproduksi terarah memberi hasil yang sama. Pengecekan lama juga memakai seluruh kalimat untuk menentukan label langkah yang tidak dipahami.

[Perbaikan](https://github.com/zuk82/misc-dat-731/commit/3fff2f9b4a4bacca193833ab33044392585e2ac8) hanya menyentuh dua baris Countdown. Periksa kata kerja pada klausa yang sedang ditampilkan dan nyatakan penahanan, alasan serta cara meminta pencarian secara terpisah. Tidak mengubah izin, keberhasilan, efek, pemilihan rute atau syarat terminal. Uji ulang 64 tes meliputi Challenge23Test, Challenge29Test, Guard29Test, Challenge30Test serta Guard30Test. CH23 kembali 60/60. Uji CH30 C6 menyatakan hasil 51 dan menahan pencarian pada langkah 2. Kedua oracle asli tetap berlaku.

## Batas di luar CH30

[Probe JVM](Clause30Test.kt) dan [hasil](clause-probe.txt) memisahkan label dua klausa lain dalam satu permintaan. Awalnya diasumsikan hitungan pasti berhasil bersama “Cari jadwal kapal” dan “susun layang-layang”. Asumsi ini gagal. MethodScope warisan menganggap klausa ketiga sebagai syarat yang belum terpetakan. Probe lanjutan membedakan penahanan itu dari akurasi label. “Cari jadwal kapal” dan “cetak dokumen” memungkinkan hasil 48. Bentuk “Carikan” juga dapat menahan hitungan karena tidak dikenali sebagai objek terpisah. Dari empat variasi, satu hitungan selesai dan tiga tertahan. Tidak ada pemberian kredit tujuan untuk penahanan ini. Perilaku konservatif di luar irisan yang sudah didukung tetap menjadi keterbatasan untuk A012. Tidak ada pelonggaran batas metode.

Kontrol ini bukan bagian dari 3.062 identitas. Untuk mengulang, salin Clause30Test.kt ke app/src/test/kotlin/com/example/asu/chat dalam checkout sementara setelah menjalankan regresi resmi, lalu jalankan tugas :app:testDebugUnitTest dengan --tests '*Clause30Test'. Di workspace R1 kontrol dikompilasi terpisah dengan Kotlin 1.9.24 dan JUnitCore 4.13.2 terhadap kelas debug. Percobaan awal konfigurasi kompilator belum memuat kelas aplikasi, kemudian classpath diperbaiki.

## Lingkungan dan reproduksi

Gunakan JDK 17, SDK 34, Gradle wrapper 8.7 dan [reproduce.sh](reproduce.sh) dari root. Buat debug.keystore sementara seperti tahap penandatanganan workflow sebelum build. Kunci tidak disertakan. Lihat [build awal](local-build-initial.txt) dan [build final](local-build.txt). APK lokal hanya untuk pemeriksaan.

Resolusi langsung Java ke Maven sempat gagal pada DNS untuk lint dan instrumentation. Penggunaan proksi workspace dan truststore sistem memulihkannya. Regresi lokal memakai mode offline, JDK Temurin 17.0.19, tiga worker maksimum dan kompilator Kotlin dalam proses. Init script eksternal menunjuk ke salinan Maven Central org.json 20240303 dengan SHA-256 3cf6cd6892e32e2b4c1c39e0f52f5248a2f5b37646fdfbb79a66b46b618414ed serta direktori android-all-instrumented Robolectric i7 untuk Android 10, 13, 14 dan 15, masing-masing diperiksa terhadap SHA-512 Maven. Native runtime 1.0.16 diperiksa dengan tools/ci-native-runtime.sh. Tidak mengubah resolusi CI.

Percobaan pembungkus shell pertama hanya mencapai partisi terisolasi. Ringkasan menolak modul discovery yang kosong. Skrip lokal kemudian dijalankan dari berkas dengan penggantian perintah Gradle untuk opsi lokal saja, mempertahankan partisi, fork, pemeriksaan tiga XML dan penggabungan tanpa duplikasi. Hasil yang dilaporkan memakai kedua modul dan seluruh pemeriksaan semantik pada revisi terkoreksi.
