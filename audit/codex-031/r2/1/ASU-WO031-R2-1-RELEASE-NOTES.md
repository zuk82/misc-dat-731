# Catatan kandidat internal R2-1

**R2_1_PARTIAL · tidak untuk rilis.** Produksi 057a52e, tree 93e19f6. Room 18 dan izin aplikasi tetap. Tidak ada fitur OFF yang dinyalakan.

## Perubahan yang dapat diamati

- Pesan lama yang masih tampil setelah profil berganti tidak lagi dapat disalin atau dibagikan pada uji dua profil. TTS manual memerlukan voice lokal yang teridentifikasi.
- Pratinjau memberi rencana dan kebutuhan izin tanpa menjalankan tugas pada set terarah. Draf tetap lokal. Kalkulasi independen dapat selesai ketika web kosong atau ditahan.
- Topik publik terpilih bisa digunakan kembali selama haknya masih sah. Riwayat lama tanpa label tidak disertakan dalam jalur daring yang diuji.
- Maksimum dua upaya model pada permintaan terukur. Setelah keluaran parsial atau kehilangan hak, fallback dihentikan. Log aplikasi dan laporan crash berisi metadata terbatas.
- Konflik relevan membuka jendela 1.500 ms bersama. Hasil yang sudah melewati batas tidak diambil otomatis. Perubahan prioritas independen dapat langsung melanjutkan tugas sah.

## Keterbatasan

Urutan jawaban untuk “lalu” dapat terbalik. Simpan lokal dan tinjau sesudah restart belum sepenuhnya terverifikasi. Tidak ada jaminan penyerahan persisten. Waktu p95 akhir meningkat pada dua kelompok pengukuran. Callback luar aplikasi dan semua sumber data belum tercakup. V4 berisiko jika digunakan kembali.

3.193 tes JUnit lulus, CI #92 gagal pada pemeriksa R3. Pemeriksa kandidat telah diuji lokal. Build dan tanda tangan debug hanya diverifikasi lokal. Tidak ada APK CI akhir untuk diserahkan. PR #1 tetap Draft. Tidak ada merge, rilis atau instalasi pada perangkat Owner.
