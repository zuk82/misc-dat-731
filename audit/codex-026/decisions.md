# Batas keputusan WO-026

## Baca dan pelajari

GoalFrame v2 mengenali permintaan ruang internal dengan tata bahasa terbatas. LocalProjection memperlakukannya sebagai pembacaan. Countdown tetap memiliki urutan, dependensi data, otorisasi, bukti dan klaim efek. Perhitungan mandiri tetap dapat berjalan setelah pembacaan gagal. Jalur paralel lama dibatasi pada pasangan daya dan volume yang independen. Pasangan lain tetap berurutan agar tidak berlomba memperbarui satu versi. Pembatasan alat yang belum terpenuhi menahan langkah terkait.

Dua keluarga baca lokal memakai ReadStrategy. Mode, objek, tiket, profil dan kebijakan diperiksa sebelum akses. Hanya dua metode ekuivalen berbiaya relatif 1 dan 2 per keluarga. Tidak ada panggilan berbayar. Batas dua upaya dan jendela dua detik untuk memulai probe berikutnya tidak menjamin panggilan OS yang sedang berjalan akan kembali dalam dua detik. Penolakan izin langsung menghentikan pilihan. Kegagalan sementara, tidak tersedia, nilai tak valid atau galat baca dapat memicu alternatif. Hanya hasil kedua yang terverifikasi setelah primer gagal bisa mengubah urutan berikutnya. Alternatif yang kemudian gagal kehilangan prioritas. Petunjuk tidak memperluas himpunan metode atau menyimpan hasil. Kedua API penyimpanan dapat mengalami gangguan sistem berkas yang sama.

## Masa berlaku

StrategyBook memakai AtomicFile privat di noBackupFilesDir dengan penanda format, revisi naik, sakelar per profil, satu slot saat ini dan satu slot undo. Nama berkas dan pengikat konteks berupa digest. Entri hanya memuat ID metode, kategori kegagalan primer dan dua waktu. Tidak ada isi Chat, pengenal profil mentah, tiket izin, nilai sensor, atau D/E1. Konteks mencakup sesi, generasi, revisi kontrol, revisi preferensi, generasi izin memori, mode dan boot. Bila Android tidak menyediakan identitas boot, penggunaan dibatasi ke proses yang sama. Umur maksimal 60 detik pada jam monoton dan kalender dengan toleransi selisih di bawah lima detik. Kedaluwarsa membuang prioritas saat dibaca. Pembersihan fisik melalui tulis berikutnya atau hapus. Berkas rusak atau terkunci membuat strategi kembali ke dasar. Penulisan gagal tidak mengubah hasil pembacaan yang sudah sah.

Mutex lokal, kunci berkas dan pemeriksaan revisi mencegah penulis usang menimpa pencabutan. Konflik membuang pembelajaran baru tanpa menjalankan pekerjaan lagi. Persetujuan Room dan berkas tidak merupakan satu transaksi. Perubahan generasi menghalangi penggunaan kembali versi lama. Room v18, shell_attempt_v1 dan skema bukti tidak berubah.

## Pemulihan dan bukti

Jurnal Termux tetap memiliki klaim dan lease. Kode hanya mengulang persiapan receiver yang gagal sebelum pembuatan PendingIntent apabila pendaftaran parsial sudah dibersihkan, token sama masih aktif, dan pemeriksaan izin, perintah serta waktu masih lolos. Tanpa pemanggilan layanan hasil pengiriman dapat dilaporkan gagal. Komponen null berarti layanan tak tersedia. Komponen non-null baru menunjukkan dispatch. Exception setelah memasuki startService menghasilkan RESULT_UNKNOWN. Tidak ada pengiriman kedua, perubahan API, kanal baru atau izin tambahan. Token aktif, timeout, kehilangan callback dan hasil tak pasti tidak mengizinkan replay. Pemeriksaan berikutnya menggunakan observasi terpisah. Append Android tetap tidak didukung.

Untuk rute eksternal, gunakan persetujuan dan pemeriksaan layar yang ada. Penerimaan URI, layar sesuai dan tujuan pengguna adalah tiga fakta berbeda. Ralat pada urutan aktif mengganti tujuan bermasalah dengan izin baru. Setelah proses mati, sisa tautan yang hanya tersimpan dalam proses harus diminta kembali. Rute yang mungkin sudah berefek tidak dijalankan ulang. Pemulihan baca bercheckpoint tetap melalui planner dan jurnal yang ada.
