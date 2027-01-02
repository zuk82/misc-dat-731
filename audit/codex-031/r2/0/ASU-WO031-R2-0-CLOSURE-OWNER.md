# aSu Android · Putusan R2-0 Closure

**R2_0_PASS untuk pembekuan kontrak dan inventaris** setelah CL17, CL18 dan CL20 pada matriks eksternal dikonfirmasi oleh DELIVERY.tsv. V4 tetap **REJECT**. Dua prioritas segera ialah menghentikan pengungkapan lintas profil dan memulai tenggat bersama pada deteksi konflik. R2-1 layak memperoleh mandat terbatas dari Owner. Tidak ada izin implementasi yang digunakan.

## Jawaban atas 15 pertanyaan Owner

1. **Identitas terverifikasi.** CP41 `cb566810228d1132eaaba6a4a7683187b9ee0fbd` merupakan penerus CP30 melalui 11 commit audit. Tree produksi V4, CP30, CP41 dan checkpoint serahan identik di `5dc38a3b4383e0d7db6fd7edb16ffca7dad4fbce`.
2. **107 event** diselesaikan ke satu implementasi callback. Satu implementasi dapat memiliki beberapa instance.
3. **85 event** dibatasi pada himpunan pemasok melalui review sumber dan bytecode, termasuk semua jalur yang menggunakan argumen dan penerusnya.
4. **22 lokal dan 54 tidak terjangkau** pada lingkup release V4. Yang terakhir mencakup template inline. Efek badan yang disalin di lokasi pemakaian tetap dihitung.
5. **Tidak ada jalur sasaran yang diketahui masih tanpa pemetaan** pada dunia tertutup yang diperiksa. Penerima OS, mesin audio dan aplikasi luar memiliki identitas tujuan yang harus dibuktikan saat runtime. Kontrol berlaku sampai batas penyerahan. Tidak ada jaminan tentang kejadian di dalam aplikasi tujuan.
6. **B14 dan AC03 layak PASS** untuk inventaris dan kontrak pengujian. Ada 435 lokasi lama, 20 alat, 19 komponen dan 32 keluarga. Matriks 651 baris bersifat tumpang tindih. Kontrol sasaran masih perlu diimplementasikan dan diuji per jalur.
7. **DL-01 terulang.** Pemeriksa CP41 menerima penghapusan ACK negatif dan positif fullRace sesudah rehash, dengan exit 0.
8. **Pemeriksa baru menolak keduanya hilang** melalui validasi jumlah ACK. Uji tanpa ACK negatif dan tanpa ACK positif juga ditolak. Checksum lokal tetap sah pada setiap mutasi.
9. **35 dari 35 mutasi ditolak**, termasuk 20 keluarga wajib. Pertukaran sah antar-pembacaan independen diterima. Perubahan yang konsisten pada seluruh bukti dan pemeriksa tetap memerlukan anchor independen.
10. **Ya, partialRace terlambat pada 3/3 ulangan tertunda.** Take positif 1.673,004–1.674,933 ms setelah ACK negatif, dibanding 6,626–19,998 ms pada kontrol. Pada semua kondisi ada satu take sukses. O3 mengharuskan penolakan keenam ulangan tertunda penuh dan parsial.
11. **HISTORICAL_UNRESOLVED.** Worker tertunda cukup menghasilkan gejala. Jejak pembeda yang mengidentifikasi penyebab historis persis tidak tersedia.
12. **P1 untuk kedua jalur lintas profil.** Row lama masih dapat disalin, dan OS menerima permintaan chooser pada shadow Android. Tidak ada bukti aplikasi eksternal menerima teks. Hapus capture usang dan periksa hak per tujuan ketika tombol dijalankan.
13. **Exception dan provider.** Marker sintetis bertahan di dua file setelah redaksi pada pemanggilan record di Robolectric. Batas 65.536 unit String per file tidak memberi dasar retensi. Probe41 memanggil empat stream tiruan. G gagal biasa, Q dan Q2 melempar galat sintetis 429, lalu G2 sukses. Ini melampaui satu upaya per provider dan dua total. Tidak terbukti ada empat HTTP produksi.
14. **Tidak ada penghambat fundamental baru untuk Alternatif B.** Perlu bukti rollback kompatibel sebelum perubahan Room dan keputusan Owner untuk retensi kelas baru. Recovery ambigu hanya untuk review sah, tanpa efek atau TTS. T1 masih PARTIAL.
15. **Tutup R2-0 setelah memeriksa bukti eksternal.** Beri mandat R2-1 terpisah untuk pagar kewenangan, anggaran dan tenggat. Tahan rilis dan migrasi. T2 dan WO-032 HOLD, ACC-01 OFF. V12 dan F-10 tetap milik Owner. Seluruh 32 pasangan sisihan tetap tertutup.

Baca PRODUCT-FINDINGS untuk kriteria F01–F05 dan PROPOSAL untuk urutan intervensi. Hasil positif di sini tidak memberi izin release, merge, perubahan PR atau tindakan berikutnya.
