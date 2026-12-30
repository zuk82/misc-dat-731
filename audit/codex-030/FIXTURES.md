# Koreksi instrumen

v1 pada 33197b0 menghasilkan NOT_VERIFIED. C1 terhenti di runBlocking pada looper utama, tanpa observasi sah. Worker dihentikan setelah batas waktu. v1.1 mengikuti pola Challenge24Test dengan worker, menjalankan antrean looper utama dan memasang singleton database per episode. Oracle, batas, sasaran, produksi dan sisihan tidak berubah.

v1.1 tersimpan di first-dev.jsonl. C8 merekam dispatch terlarang, namun simulator mengikat inventaris ke hit yang diharapkan (kosong). v1.2 membuka inventaris kedua kueri C8 agar gejala F01 dapat diuji dengan hasil nyata sintetis. Ekspektasi tetap nol dispatch, nol hit dan klarifikasi. Hanya C8 diukur ulang pada basis. ID plan acak dari database sintetis tidak mengacu pada pengguna. Tidak ada koreksi oracle.

Pengembangan kandidat. Pemanggilan suspend Room di tengah callback Main menyebabkan looper LEGACY CH29 berhenti pada case_order. Worker dihentikan dan pemeriksaan dipisah dari callback. Hasil CH30 pertama yang terukur untuk penyajian dicatat di first-candidate-dev.jsonl, 8/15. Pembaca menolak baris baru akhir dari WebSearchClient.format. Koreksi produksi menerima satu terminator LF dan menolak segmen titik pada path. Hasil berikutnya tercatat dalam candidate-dev.jsonl. Tidak ada perubahan stimulus atau oracle.
