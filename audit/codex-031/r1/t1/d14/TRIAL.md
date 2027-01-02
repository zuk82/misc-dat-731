# Pembaca stempel • uji terisolasi sebelum perubahan produksi

Kiri 993f517, kanan cd1dfb1 dengan app identik + overlay revision.py. Identitas aplikasi, jadwal dan hash runtime ada di trial/*.source. Hash sumber ExecutionControl yang sudah diubah tanpa pengamat ada di trial/stamp.txt. Hanya probe Stamp31 terpisah gagal kompilasi awal karena parameter tipe getApplication (lihat stamp-compile1). Setelah sintaks probe dikoreksi, enam gangguan dan rotasi lulus pada salinan. Tidak mengganti episode bank.

Pada 720 pasangan di luar pemanasan, kedua sisi mengamati 16.560 pembacaan dan 82.800 operasi, nol di Main, nol selisih keluaran, biaya panggilan atau riwayat. Alokasi dari awal validasi sampai baca turun 467.390.128 ke 61.132.992 byte (−86,9%), CPU thread 666.494 ke 566.142 µs (−15,1%), dinding 725.189 ke 581.221 µs. Termasuk biaya pengamat. Jumlah durasi masuk Main naik 1.892.679 ke 1.992.549 µs. Episode dengan GC 29 ke 22, durasi total GC 234 ke 293 ms. Lihat resources.tsv. Statistik gabungan tidak dinilai untuk penerimaan.

Batas ilustratif terhadap B sendiri dilampaui pada akhir cold-worker-project (79,647 ke 108,844 ms) dan hot-worker-hold (27,888 ke 41,858 ms). Pada peringkat 29, baca keseluruhan 2,725 dan 0,703 ms. Lokal 20/20 di bawah batas, hold 4 NA. Ini mengonfirmasi penurunan alokasi, belum membuktikan perbaikan ekor latensi. Lihat trial/review.tsv dan trial/episodes.tsv.

Pakai perubahan ini saja. Status WIP hingga penilaian resmi terhadap 2831849. Pertahankan semua batas IO, pembatalan, marker, pembacaan ulang sesudah tulis dan sebelum pengambilan. Probe resmi memberi nama operasi file.readText() pada kedua pembaca agar kategori dan batas durasi sama. adapt.py hanya mengenali ekspresi pengganti pada salinan observer dan mewajibkan tepat dua titik di sumber.
