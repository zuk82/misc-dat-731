# Usulan teknis untuk keputusan Owner

Belum ada izin implementasi. Pertahankan Room 18. Selesaikan validasi sink dan perbaikan dalam lingkup R2-1 sebelum meminta mandat terpisah.

1. Tentukan hak STORE untuk metadata pemulihan dan DISPLAY untuk peninjauan manual. Bila tidak diizinkan, lepaskan hasil volatil saat proses mati. Jangan alihkan ke penyimpanan lain.
2. Kebutuhan persistensi terbatas pada kesinambungan sesudah proses mati. Penanda closed atau partialOffered mencegah pengulangan otomatis, namun tidak membedakan take tanpa ACK, ACK sebelum commit dan hasil yang belum diambil. Sel memori, jam dan penghitung hilang. Peninjauan terverifikasi memerlukan identitas hasil berversi, kanal, bukti penerimaan dan keputusan retensi yang dapat dibaca proses berikutnya. Jika tidak ada bukti, tahan publikasi otomatis.
3. Sebelum migrasi apa pun, minta rancangan transaksi, pengujian pemulihan, penghapusan data dan pembatalan. Uji penghentian proses di kedua sisi take, ACK dan commit. Review harus terikat profil dan sesi baru tanpa mengulang alat, web, model atau suara. Perubahan profil, pencabutan izin dan penghapusan riwayat harus memutus otoritas lama.
4. Jangan mengalihkan temuan rekonstruksi dalam proses, pemeriksaan penerima, maupun pengujian fallback ke R2-2. Putusan terpisah tetap diperlukan untuk T1.
