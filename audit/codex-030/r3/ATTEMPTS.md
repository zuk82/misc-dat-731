# Catatan pengukuran

1. Percobaan pertama dev pada 347f262, produksi #84. Gradle 6 tes, tiga assertion jumlah isi gagal pada A1, B1, C0. XML diekstrak dengan oracle eksternal ke base-dev.jsonl, tanpa koreksi. A0 dan B0 diterima sesuai isi persis. A1 memiliki prioritas tersimpan 47 dan baris A identik. B1 memiliki hash berbeda saat transaksi lalu identik sesudah rollback. C0 positif juga hilang. C1 menahan dengan benar. Listener mengambil null sesudah gangguan. D belum dijalankan.
