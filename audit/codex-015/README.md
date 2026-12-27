# aSu · WO-015

Status produk **PARTIAL**. Rilis **HOLD**. ACC-01 tetap OFF dan V12 milik pemilik proyek. [Langkah berikut](NEXT_ACTION.md) · [reproduksi dan risiko](HANDOFF.md) · [penutupan WO-014](wo014-closure.md) · [defek](defects.tsv) · [validasi](validation.json).

## Perubahan yang dapat dicoba

- Tanyakan “Apakah bank sudah buka?” Chat memisahkan pertanyaan dari instruksi peluncuran. Jam tanpa sumber tetap belum terverifikasi. Jam yang diberikan dapat melintasi tengah malam. “Buka WhatsApp” tetap memiliki target aplikasi.
- Minta bantuan menyusun satu jam kerja dengan baterai 20%, lalu ralat menjadi 25 dan 15 menit. Draf menggabungkan prioritas wajib, waktu, antrean dan baterai yang teramati. Dalam uji, belajar 20 menit dan lari 25 menit awalnya muat. Lari kemudian ditunda. Pada 15 menit, draf menunjukkan kekurangan 5 menit. Koreksi terikat sesi selama lima menit. Tidak ada acara kalender atau tugas yang otomatis ditandai selesai.
- “Lanjutkan pekerjaan kemarin, tetapi jangan ulangi bagian yang sudah berhasil.” Chat menyaring waktu pembaruan lokal sebelum batas 50, mengabaikan yang selesai, memisahkan kegagalan dan ketidakpastian. Tinjauan umum bersifat baca saja. Kelanjutan yang diizinkan pada berkas dapat memeriksa keadaan nyata. Belum ada pelanjut universal.
- Minta pemeriksaan hasil Termux dan cadangannya tanpa membuat ulang. Jalur pemeriksaan mengikat riwayat operasi dan sasaran. Perubahan sumber menghentikan cabang cadangan. Proses ini tidak menulis salinan baru. Digest sementara hanya diterima dengan format dan perintah yang cocok. Bukti tersimpan tetap disensor.
- Batalkan hanya pengiriman yang masih menunggu. Pembatalan transaksional mempertahankan draf dan pekerjaan lain serta menolak izin lama. Pekerjaan lain tetap tersedia. Belum diuji terhadap pesan sungguhan yang sudah terkirim.

## Cara membaca skor

[Input beku](../../app/src/test/resources/ch15.tsv) di 39684ca mendahului perubahan produksi. [Hasil tiap kasus](behavioral-evaluation.tsv) membandingkan basis lokal dan kandidat. CH15 meningkat dari 3/15 menjadi 15/15. Ini korpus internal terbuka selama pengembangan. Setiap kasus dihitung sekali. Enam pertanyaan, satu hipotesis dan dua perintah benar di classifier dan parser (3 → 9). Enam pertanyaan juga melewati Chat. Alias kamera dinilai setara Camera. Peluncuran eksternal untuk dua perintah itu tidak diukur.

Enam tujuan lainnya naik dari 0 menjadi 6. Tiga giliran rencana dan satu tinjauan kemarin melalui Chat dan Room, satu pembatalan melalui transaksi Room, satu cadangan melalui pembaca uji dengan verifikasi tambahan pada Termux asli. Koreksi 2/2, tinjauan 1/1, pembatalan 1/1 dan pemeriksaan bersyarat 1/1. Uji memeriksa respons bersama baris tugas, izin, intent, jumlah pembacaan atau jurnal sesuai kasus. Tidak ditemukan klaim selesai palsu, efek tanpa izin atau efek ganda pada jalur yang diobservasi. Dua perintah sah dikenali tanpa penolakan. Tidak diperlukan klarifikasi tambahan pada empat giliran Chat yang dinilai. Keberhasilan substitusi antarpenyedia belum diukur oleh CH15. Tidak ada nilai yang digeneralisasi ke semua dialog.

## Cakupan

[Acceptance](acceptance.tsv) mempertahankan 142 identitas. UAC-06 dan UAC-15 mendapat bukti sebagian dari ProgressVision pada gambar progres yang dipilih pengguna. [Blueprint](blueprint-crosswalk.tsv) menjaga 147 entri tambahan. [Rute](route-matrix.tsv) memisahkan sembilan jalur. [H09](H09.tsv) menyimpan 22 skenario lama dan enam tambahan. Kolom berakhiran 010 dan uraian historis merekam keadaan lama. Kolom 015 menyatakan perubahan dengan batas dan sumber. Tanda minus berarti tanpa penilaian baru. Dependensi CP-08 sampai CP-19 tetap berlaku. Untuk status job dan hash gunakan [validasi](validation.json) dan [manifest](evidence-manifest.json).
