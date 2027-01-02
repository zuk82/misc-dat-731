# Reproduksi WO-030-R2

Gunakan histori lengkap, Linux, Python 3.11+, Temurin 17, SDK 34, build-tools 34.0.0 dan Gradle wrapper 8.7. Dari akar checkout baru pilih sumber CI yang dicatat dalam ci-manifest.json untuk eksekusi atau HEAD penyerahan yang terbukti identik pada seluruh kode dan tes. Pakai direktori keluaran baru untuk setiap percobaan. Jangan menyalin kunci yang sudah ada.

```sh
export RUNNER_TEMP="$(mktemp -d)"
bash audit/codex-030/r2/reproduce.sh baseline
keytool -genkeypair -keystore debug.keystore -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 -storepass android -keypass android -dname 'CN=Android Debug,O=Android,C=US'
bash audit/codex-030/r2/reproduce.sh candidate
```

Baseline menambahkan hanya berkas uji beku ke worktree lepas 6dba516. Dua partisi kasus dev dan reserved dijalankan terpisah. P6 sudah diketahui untuk setiap pengulangan sesudah cdb4d03. Pada baseline, hasil JUnit yang diharapkan mengandung kegagalan dan oracle juga menilai TTS. Pada kandidat, alat CI memeriksa keluaran terhadap oracle luar serta digest seluruh identitas lama. Tidak ada penyesuaian workflow. Gunakan extract-local.py hanya pada salinan kerja untuk membentuk kembali keluaran dari XML regresi. Skrip itu menulis ulang berkas hasil dalam r2. report.py membentuk tabel dari jejak yang tersimpan. Jangan mengganti bukti asli dengan pengukuran ulang.

Pengujian lokal memakai wrapper yang sama, tiga worker maksimum, heap Gradle 5 GiB dan Kotlin dalam proses. Native runtime 1.0.16 disiapkan dengan tools/ci-native-runtime.sh. Mirror awal ditolak HTTP 403 lalu sumber Maven Central lulus SHA-256 terpin. Init script lokal menunjuk ke salinan org.json 20240303 terverifikasi SHA-256 3cf6cd6892e32e2b4c1c39e0f52f5248a2f5b37646fdfbb79a66b46b618414ed dan android-all-instrumented i7 versi 10-5803371, 13-9030017, 14-10818077 dan 15-12650502 terverifikasi dengan SHA-512 Maven Central. Truststore sistem dan proksi Cloud digunakan saat mengisi cache. Regresi lokal offline menggunakan dua perintah identik tools/ci-regression.sh dengan opsi cache lokal, pemisahan tiga suite SQLite dan penggabungan XML tanpa duplikasi. SDK platform-tools lokal tidak tersedia. Bukti perangkat berasal dari emulator hosted CI.

Kompilasi Android dilakukan pada worktree 900e643 dengan kunci debug sementara. APK lokal hanya pemeriksaan. Seluruh hasil tersanitasi menggunakan data sintetis. Bandingkan lint sebagai multiset aturan, tingkat dan berkas, karena nomor baris bergeser. Pemeriksaan lama verify30.py mengharuskan HEAD sama dengan produksi 3fff2f9. Saat dicoba pada R2, pemeriksaan itu menolak perbedaan produksi sesuai kontraknya. Jalankan di d714aac, tempat pemeriksaan lama dan 67 checksum berhasil tanpa menyunting pemeriksa.
