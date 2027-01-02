# Penahanan dan pemulihan

Tahan promosi. Jangan memasang APK lama atau memulihkan V4 pada perangkat pengguna. Pertahankan schema 18, data dan indikator ambigu. Untuk kegagalan transport, hentikan jalur daring terkait dan pertahankan hitungan, pratinjau serta draf lokal. Jangan terbitkan ulang hasil UNKNOWN. Prosedur ini adalah rekomendasi operasi, belum diuji sebagai perubahan konfigurasi.

Dari root jalankan `python3 -B audit/codex-031/r2/1/rollback.py 1a54592`. rollback.tsv memuat 12 kelompok serta gabungan, tiap kali aplikasi patch terbalik dan maju pada indeks sementara. Tidak ada tindakan ke perangkat atau database. Rincian kelompok 1–11 ada di ../ASU-WO031-R2-1-ROLLBACK.md.

Kelompok 12 kembali ke tree 93e19f6 pada CP59. Kompilasi ulang runtime JAR CP59 berhasil. budget.tsv membuktikan kedua proyeksi lama membuka kembali anggaran. open.tsv di CP59 merekam hitungan mendahului status pencarian P1b. V4 juga berhasil dikompilasi dan diuji pada fixture R3 lama, tetapi tidak memiliki perlindungan row dan transport R2-1. Pemulihan penuh tidak layak. Kelompok 1–11 hanya dibuktikan secara struktural satu per satu. Kompilasi dan perilaku semua kombinasi parsial serta preservasi data saat downgrade belum diverifikasi. Jangan memulihkan oracle lama tanpa menyertakan data pembanding.
