# Serah terima WO-012

## Meninjau perubahan

Buka Draft [#1](https://github.com/zuk82/misc-dat-731/pull/1) di cabang `codex/asu-takeover-001`. SHA sumber, run dan identitas artefak ada di [validation.json](validation.json). Bandingkan commit terbaru dengan sumber itu. Delta setelah pengujian yang hanya berisi audit tidak mengubah APK. Gunakan `sha256sum -c SHA256SUMS.txt` dari direktori audit.

Jalankan di checkout bersih dengan JDK 17, Android SDK 34 dan Gradle wrapper proyek. Jalankan pemeriksaan ringkasan setelah kedua modul selesai. Jangan menjalankannya setelah filter tes.

```sh
bash gradlew :app:testDebugUnitTest :discovery:testDebugUnitTest
python3 tools/ci-summary.py
bash gradlew :app:assembleDebug :app:compileReleaseKotlin :app:assembleDebugAndroidTest :app:lintDebug
bash gradlew :testboard:assembleDebug :secondboard:assembleDebug :thirdboard:assembleDebug
apksigner verify --verbose --print-certs app/build/outputs/apk/debug/app-debug.apk
```

Gunakan workflow Android debug build untuk AVD sekali pakai. Skrip host mengubah izin, mematikan proses dan melakukan reboot. Jangan jalankan pada perangkat pengguna. Ringkasan JUnit memeriksa setiap testcase dan mencocokkan jumlah setiap suite. Output mentah tidak perlu diterbitkan.

## Pemasangan dan tanda tangan

Paket `com.example.asu.qxpdjj` versi 0.2, kode 2, minimum Android 10, target 33. Periksa SHA-256 APK dan sertifikat secara terpisah. Gunakan pembaruan `adb install -r` hanya jika sertifikat dan paket sama serta versi kompatibel. Jika berbeda, pilih perangkat uji kosong atau bangun dengan kunci debug awal yang sah. Jangan hapus data atau mencopot aplikasi lama untuk memaksa pemasangan. Ponsel berbeda profil masih dapat mensyaratkan identitas paket yang sama.

Tanpa konfigurasi eksternal, build memakai debug.keystore di root yang diabaikan Git. CI membuat kunci sementara untuk setiap runner. Untuk kontinuitas, sediakan keystore **khusus debug** di luar checkout melalui pengelola rahasia, batasi izin file ke pemilik, simpan cadangan terenkripsi dan cocokkan sidik sertifikat. Pasok variabel lingkungan berikut hanya pada proses build tepercaya.

| Variabel | Nilai |
|---|---|
| ASU_DEBUG_KEYSTORE | Jalur absolut ke file privat di luar checkout |
| ASU_DEBUG_ALIAS | Alias kunci debug |
| ASU_DEBUG_STORE_PASSWORD | Rahasia keystore |
| ASU_DEBUG_KEY_PASSWORD | Rahasia kunci |

Konfigurasi eksternal yang tidak lengkap menyebabkan build berhenti. Jangan memasukkan nilai rahasia ke perintah, log, repositori atau PR. Pekerjaan CI ini tidak memasang secret, mengunggah kunci atau mengubah penandatanganan release. Dua pemanggilan signingReport pada lingkungan lokal menggunakan identitas sementara yang sama untuk empat modul. Tidak ada kunci tersebut di paket bukti.

## Skenario pengguna

- Di Chat, coba “Tampilkan tugas yang menunggu izin dan cek baterai”, lalu “Yang belum jelas tadi?”. Detail harus sesuai dengan pekerjaan yang diminta. Keterangan sesi berlaku lima menit dan tidak menjadi izin eksekusi.
- Di Termux yang sudah diizinkan pada perangkat uji, sediakan tiga berkas milik sendiri. Aktifkan mode ON dan pertahankan Safe Mode. Coba “Pilih cadangan yang cocok untuk ~/asli.txt antara ~/satu.txt dan ~/dua.txt di Termux”. Jika pilihan pertama sama, alternatif tidak dibaca. Hasil yang berubah atau tidak lengkap menghentikan pemeriksaan. Tidak ada perintah salin. “Status Termux terakhir” menunjukkan status proses dan batas bukti.
- Untuk rangkaian dua atau tiga URI HTTPS, sebutkan aplikasi pada setiap langkah. Tinjau tujuan sebelum memberi izin. Gunakan “status rangkaian tautan”, “lanjutkan tautan”, “ganti tautan berikutnya https://second.invalid/merak via dev.asu.sandboxsecond” pada fixture, atau “batalkan rangkaian tautan”. Tujuan pengganti memerlukan persetujuan baru. Proses mati atau sesi berubah mengakhiri rencana dalam RAM.
- Untuk Vision, gunakan informasi Android bila tersedia. Pilih secara manual potongan satu batang dari menu lampiran hanya jika perlu. Hindari layar privat. Persentase piksel bergantung arah pengisian. Hasil ini tidak membuka langkah atau menjadi bukti penyelesaian.
- Jika hasil eksternal belum pasti, periksa target dan jurnal sebelum meminta pekerjaan baru. Hentikan pemantauan hanya menghentikan pemantau lokal. Jangan menandai keberhasilan dari exit code, tanda terkirim atau penerimaan HTTP.

## Pekerjaan penerus

1. Lanjutkan CP-08 dengan target tulis dan hapus milik penguji. Cocokkan keadaan sebelum dan sesudah melalui observer independen, ikat bukti ke task, langkah, tujuan, pemilik, izin dan waktu. Uji cabut serta hapus E1 setelah reboot. Jangan mengangkat pembacaan checksum menjadi bukti penulisan.
2. Uji pending IPC pada perangkat fisik yang disetujui, putus daya selama commit Room dan ledger, pembatasan latar OEM dan sesi berganti saat dialog masih terlihat. Periksa ulang notifikasi, TalkBack, fokus, STT/TTS dan pemakaian energi jangka panjang.
3. Untuk F04, jalankan adapter provider yang benar-benar tersedia terhadap layanan staging terisolasi. Pastikan satu efek melalui log penerima setelah respons hilang. Pertahankan UNKNOWN jika bukti tidak memadai.
4. Pertahankan ketergantungan CP-08 sampai CP-19. Validasi independen, perangkat fisik, persetujuan sistem V12 dan promosi rilis masih terpisah. ACC-01 tetap OFF sampai keputusan pemilik.
