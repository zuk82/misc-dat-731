# Handoff aSu • WO-010

## Reproduksi

Gunakan cabang `codex/asu-takeover-001`, JDK 17 dan Android SDK 34. Periksa sumber uji pada [validation.json](validation.json). Catatan awal WO-009 ada di [sini](wo009-closure.md). Siapkan kunci debug lokal sesuai workflow bila belum ada. Jangan simpan kunci di Git. Perintah dari akar checkout bersih berikut mempertahankan seluruh suite.

```sh
./gradlew :app:testDebugUnitTest :discovery:testDebugUnitTest
python3 tools/ci-summary.py
./gradlew :app:assembleDebug :app:compileReleaseKotlin :app:lintDebug :app:assembleDebugAndroidTest :testboard:assembleDebug :secondboard:assembleDebug
python3 tools/lint-index.py
```

Gunakan workflow Android debug build untuk AVD sekali pakai. Skrip khusus runner memasang fixture, mengatur konektivitas dan menguji reboot. Jangan jalankan pada ponsel pribadi. API 29 memasang Termux GitHub x86_64 v0.118.3 dengan SHA-256 terkunci di tools/check-provider.sh. Ini varian debug. Jangan gunakan kunci debug publiknya untuk membuktikan asal instalasi pengguna. Jangan gunakan profil produksi.

## Uji Android 10 oleh pemilik

1. Pakai perangkat uji kosong, Android 10 atau lebih baru, profil khusus dan tidak ada akun pribadi. Cocokkan SHA-256 APK dan sertifikat. Jika sertifikat lama berbeda, gunakan profil perangkat uji terpisah dengan instalasi yang kompatibel. Jangan menghapus data pengguna.
2. Pastikan mode awal OFF. Buka Beranda → Chat lewat sentuhan dan TalkBack, lalu kembali. Uji orientasi, tema dan font 130%. Catat fokus, keterangan tombol, teks tertutup dan kondisi setelah dibuka ulang.
3. Buat draf dengan “Bantu susun agenda. Waktu 90 menit, belajar wajib 20 menit dan lari 25 menit.” Lanjutkan “Cek baterai dan tugas pending, susun prioritas 30 menit.” Pastikan saran menunda lari dan kalender tetap. Uji “Bagaimana dengan yang gagal tadi?” sesudah ganti profil. Hasil profil lama tidak boleh muncul.
4. Hanya bila diizinkan, siapkan Termux dari kanal tepercaya pada profil kosong. Pastikan RUN_COMMAND, izin aplikasi dan allow-external-apps diketahui pemilik. Mode Aman tetap aktif. Buat sendiri berkas uji ~/asu-proof.txt. Dengan mode ON, ketik “Periksa berkas ~/asu-proof.txt di Termux”. Cocokkan hasil dengan pemeriksaan terpisah. Ulangi dengan berkas tidak ada. Periksa status Termux terakhir. Jangan menganggap kode keluar sebagai bukti perubahan pada target.
5. Uji Jeda, Lanjut dan Stop darurat. Putus izin di tengah pemeriksaan. Pastikan hasil terlambat tidak dipakai oleh sesi baru dan tidak ada pengulangan spontan. Cabut RUN_COMMAND, nonaktifkan allow-external-apps, kembalikan OFF. Penghentian pemantauan tidak menjamin proses eksternal berhenti.
6. Rekam hanya versi, model, status, hitungan efek dan waktu tanpa data pribadi. Hentikan pengujian jika muncul aksi tak sah, kehilangan data atau klaim sukses tanpa bukti.

## Pengembalian

Kembalikan perubahan melalui PR koreksi berbasis cabang kerja, tanpa mengubah riwayat. Database Room tetap v18. Uji downgrade hanya untuk debug yang kompatibel dan ditandatangani kunci sama. Jangan menurunkan versi data bila skema berbeda. Periksa status tak pasti dan bukti aplikasi tujuan sebelum mengambil keputusan untuk mencoba lagi.
