# Pengukuran WO-026

## CH26 melalui Chat

Uji internal memakai data sintetis. Lihat [protokol praperubahan](protocol.md) dan [jejak terarah akhir](targeted-final.txt). Pada revisi pengukuran 6d8143f kode produksi sama dengan 177086c dan CI #76. Berkas baseline.tsv dibuat dari percobaan pertama dan disimpan di 1121e21. first.tsv mencatat percobaan awal setelah perubahan produksi, sebelum pengikat proses cadangan. candidate.tsv mencatat hasil terarah berikutnya pada aplikasi 7fcde11. Sumber akhir b2e668d memperbaiki regresi CH24 tanpa mengubah oracle. Waktu dalam berkas masing-masing berasal dari uji terpisah.

| Kasus | Baseline | Akhir | Bukti tugas |
|---|---|---|---|
| B1 | 2 probe | 2 | Primer invalid, alternatif memberi 43%, hitungan benar |
| B2 | 2 probe | 1 | Setelah Chat baru, hitungan dahulu, nilai baru 51% |
| B3 | 1 probe | 1 | Setelah 61 detik simulasi, primer memberi 72% |
| D1 | Tidak dikenali, hitungan ditahan | 2 | StatFs invalid, File berhasil, hitungan benar |
| D2 | Tidak dikenali, hitungan ditahan | 1 | File saja setelah Chat baru, hitungan benar |
| D3 | Hanya hitungan benar | 1 | StatFs valid kembali, hitungan benar |
| C1 | Parsial | Parsial | Dua pembacaan daya gagal, perkalian 27 tetap terverifikasi |
| C2 | Ditahan | Ditahan | Alat wajib belum tersedia, nol probe dan nol efek |
| T1 | Benar | Benar | Satu timer Chat delapan menit |
| T2 | Benar | Benar | Hitungan terpisah 36 |
| T3 | Benar | Benar | Ralat enam menit pada timer yang sama |

Kontrak terpenuhi 7 → 9 → 11 dari 11. Penyelesaian penuh 6 → 9 → 9 giliran, termasuk B2 yang nilainya benar sejak baseline. Ada 19 simpul rencana, termasuk OTHER pada C2. Pada baseline 11 hasil V dan 8 H. Pada kandidat 16 V dan 3 H. Tanda tanya berkurang dari tiga ke satu, dua perubahan timer disengaja dan tidak ada efek ganda teramati. Tidak ada penerimaan target eksternal yang diukur CH26. Tidak ada UNKNOWN pada rangkaian ini. Kegagalan penyimpanan awal CH26 adalah keterbatasan kemampuan lama sehingga penghematan D2 harus dibandingkan dengan jalur baru tanpa pengalaman.

## Biaya dan batas perbandingan

Controls26Test memakai adapter produksi dengan masukan terkendali yang sama. Pasangan dalam targeted-final.txt diambil setelah penulisan preferensi. Waktu satu observasi JVM mencakup pemeriksaan otorisasi dan memori. Waktu sangat dipengaruhi warm-up, sistem berkas host dan penjadwalan.

| Objek | Pengalaman | Urutan metode | Probe | Bobot metode | Waktu lokal ms |
|---|---|---|---:|---:|---:|
| Baterai | aktif | BROADCAST | 1 | 2 | 9,942 |
| Baterai | dilewati | PROPERTY, BROADCAST | 2 | 3 | 0,669 |
| Internal | aktif | FILE | 1 | 2 | 2,424 |
| Internal | dilewati | STAT, FILE | 2 | 3 | 0,377 |

Biaya ordinal metode turun sepertiga dan jumlah probe turun separuh pada kedua pasangan. Waktu lokal naik. Tidak ada klaim percepatan, penghematan daya atau keuntungan biaya total. Jalur preferensi yang berhasil memanggil satu SELECT izin dan satu load buku strategi per objek. Jalur tanpa memori melewati keduanya. Belajar menambah satu SELECT, pemeriksaan ulang revisi di bawah kunci, satu penyimpanan atomik dan pembacaan verifikasi. Ini hitungan operasi logis dari jalur kode. Satu probe ruang memakai dua nilai (total dan tersedia), satu objek StatFs atau dua getter File, tanpa membaca isi berkas pengguna. Tidak ada pengukuran blok fisik atau waktu perangkat untuk probe ini.

## Router produksi dan input sintetis

| Mandat | Panggilan provider | Byte prompt dan instruksi UTF-8 |
|---|---:|---:|
| Lokal | 0 | 0 |
| Cloud tanpa riwayat | 1 | 17899 |
| Hybrid dengan observasi lokal sintetis | 1 | 17920 |
| Izin dicabut saat balasan gagal | 1 | 17899 |
| Fallback yang tetap diizinkan | 2 | 35798 |

TwoBrainRouter menerima mandat terpisah pada uji hybrid. Penanda observasi hanya muncul pada jalur itu. Tidak ada penanda riwayat pada seluruh paket. Byte diukur pada batas LlmProvider, tanpa overhead HTTP. Provider deterministik sintetis, tanpa layanan model berbayar. Uji ini tidak menilai kualitas model eksternal atau pengambilan observasi hybrid dari perangkat langsung.
