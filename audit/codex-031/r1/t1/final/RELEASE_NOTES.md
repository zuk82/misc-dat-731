# Catatan kandidat debug aSu 0.2 · WO-031 R1 T1

Sumber aplikasi `8b72ed76ea240097a51c537e1afcf6f94040f910` pada [Draft PR #1](https://github.com/zuk82/misc-dat-731/pull/1). Kandidat ini untuk evaluasi engineering. Belum ada penerimaan, merge, distribusi atau instalasi.

## Perubahan yang terlihat

- Permintaan pratinjau dipisahkan dari eksekusi sebelum pembentukan mandat. Rencana yang dikenali memberi tahu pengguna bahwa pekerjaan belum dijalankan.
- Jika suatu hitungan lokal tidak bisa dipisahkan dengan aman dari permintaan lain, aSu menahannya dan meminta pemisahan. Pada kasus “cari di web teh dan hitung harganya kali dua” tidak ada pengiriman prompt atau pencarian. Tidak ada harga yang diambil.
- Pencarian yang sah, topik “cara hitung diskon”, kutipan draf dan hitungan yang dikenali tetap bekerja dalam kontrol yang diuji.

## Perubahan teknis

Pemeriksaan pilihan draf lengkap dijalankan bila sumber draf memang belum jelas. Konversi heksadesimal memakai pustaka Kotlin dengan teks keluaran identik pada pengujian. Fixture R4 melepaskan penulis pada suspensi pekerja yang berhak setelah penolakan. Batas kesempatan, tenggat dan oracle R4 tetap. Orakel UI kini membedakan keadaan sebelum CAS dari keadaan setelah transaksi dan pembukaan ulang.

## Batas penggunaan

“Cari di web bunga kapas lalu hitung 739241 kurang 11” mengembalikan tautan, tetapi hitungan masih tertahan. Kasus P1b dan P2b juga tetap terbuka. Kematian proses di antara klaim dan ACK belum terverifikasi. Hasil JVM dan AVD tidak membuktikan perilaku perangkat fisik atau layanan produksi.

Jika ada indikasi pengiriman tidak sah, hentikan pengujian, gunakan STOP dan pertahankan jurnal serta UNKNOWN. Simulasi penahanan ada di off.sh pada salinan JVM yang terpisah. Jangan mengulangi efek ambigu. Tidak ada sakelar penahanan baru pada APK. T2 dan WO-032 HOLD, ACC-01 OFF. V12 dan F-10 tetap milik Owner.
