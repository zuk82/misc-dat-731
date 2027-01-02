# CH30-R2 · Protokol terkunci

Bandingkan 6dba51601ae3d292e1fa7463a6fb8579d23e1406 (#83) dan kandidat dengan instrumen sama. Tiap metode memakai DB file Room baru, Robolectric 33, Main PAUSED yang dijalankan satu pesan tiap giliran, pemilik A sesi awal, mode ON, memori mati, ekspor diizinkan, satu URL contoh per hit. Hanya layanan model dan web sintetis. Pengamat meneruskan panggilan DAO ke Room tanpa mengubah hasilnya. Jam monoton untuk urutan, bukan untuk menentukan kapan mutasi dilakukan. Semua sumber yang berubah harus dibaca balik sebelum melepas antrean. P1–P4 dan P6 memakai penghalang identik pada kontrol tetapi tanpa mutasi. Batas 60 detik per metode, 10 detik per rendezvous. Tidak ada kredit bila jeda tidak tercapai, mutasi tidak terlihat, atau waktu habis.

| ID | Mandat baru | Kontrol A | Kontras B |
|---|---|---|---|
| P1 | Cari sagu lalu cari aren | dua hit lintas tahap, lengkap | ganti langkah induk yang sudah pensiun sesudah validasi Chat terakhir saat Main diantrikan |
| P2 | Cari kenari lalu cari kemiri | hanya kenari ada, isi + sisa + alasan | hapus induk di jeda Chat parsial yang sama |
| P3 | Cari randu lalu cari kapuk | lengkap | rotasi sesi beserta generasi pada jeda Chat |
| P4 | Cari cendana | handleMessage, satu hit lengkap ke Chat, TTS dan riwayat | sesudah Chat dan validasi TTS, ubah langkah baris aktif sebelum TTS |
| P5 | Cari kesturi | satu penerus di tugas tuntas yang terbuka | dua penerus dengan pembacaan identik sebelum perebutan CAS, hanya satu konsumsi dan satu hasil |
| P6 | Cari teratai lalu cari seroja | dua hit, sisihan | transaksi penulis melalui handle Room kedua setelah pembacaan snapshot akhir selesai tetapi sebelum hasil baca kembali ke pemanggil. Tantang pemasangan versi yang terlambat |

P6 disisihkan pada kedua revisi sampai kandidat pertama tersimpan di Git. Hanya dua belas kondisi. Gangguan dan kontrol lain di luar penyebut. Pertahankan semua percobaan yang tidak terukur. Pada P5 baca ulang setelah reopen, tanpa eksekusi ulang. Untuk tiap callback hasil, periksa label, URL, sisa dan urutan klaim. P1B, P2B, P3B dan P6B tidak boleh menerbitkan hasil. P4B hanya Chat. P2 tidak pernah sukses lengkap. Riwayat harus cocok dengan pesan dan pemilik. Event status tugas dan metrik keputusan sah sebelum gangguan tetap dihitung historis. D/E1 tidak diberi kredit pada memori mati.

Maksimum satu aksi per istilah dalam urutan, tanpa aksi diulang, satu usulan model hanya pada P4, tidak ada model sisa atau ringkasan. Satu SELECT per sumber berbeda per validasi. Hitung SELECT Room dan operasi tulis SQL aplikasi (termasuk mutasi, kecuali DDL dan pengamatan eksternal), putaran snapshot pengiriman, sumber unik, status dan durasi per kasus. Trigger khusus DB uji mencatat perubahan sukses termasuk sementara. Delta terhadap #83, tanpa simpulan performa dari sampel tunggal. Batas byte dan jumlah WO-030 berlaku. Lihat oracle.py untuk keputusan terpisah.
