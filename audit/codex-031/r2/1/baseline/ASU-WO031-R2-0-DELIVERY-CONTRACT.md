# Kontrak hasil O1–O4 · rancangan R2

Planner memiliki bukti tugas, koordinator hanya menyerahkan hasil terverifikasi. UNKNOWN tetap tidak pasti. L = (profile, session, sessionGeneration, chainId, taskId, stage, resultKind FULL/PARTIAL). K = (L, resultVersion, channel). Sumber menerbitkan revisi positif sekali lewat transaksi untuk perubahan isi sah atau bukti substantif. Bandingkan vektor sumber kanonik dan isi, deduplikasi pada L. Jangan menaikkan revisi karena rendering, jam, prioritas, ACK, retry, restart, regrant atau nomor lease. deliveryId acak stabil per K, independen dari nomor upaya.

|Status|Prasyarat dan transisi yang dibolehkan|
|---|---|
|PENDING|Bukti utuh dan hak aktif. Hanya pemilik proses dengan lease eksklusif, generasi terkini dan penerima siap boleh CAS ke RESERVED. Noop tidak mengambil.|
|RESERVED|Token acak terikat K, nonce proses dan generasi. Pemegang cocok boleh melepas dengan CAS tanpa biaya sebelum arm. Penerus hanya bila kematian pemilik terbukti dan lease baru eksklusif. Jangan mencuri karena waktu saja.|
|HANDED|CAS durabel sebelum token bisa melintas, tambah jatah terpakai satu dalam transaksi sama. Maksimum satu sel hidup. Token satu kali, thread dan penerima cocok, cek hak, sumber dan waktu saat take. Tutup pada pembatalan atau callback selesai. Bukti atomik tertutup tanpa take mengizinkan PENDING dalam sisa anggaran, selain itu PARKED bila pasti belum diambil.|
|CONSUMED|Bukti kanal terikat deliveryId dan versi dikomit. ACK positif di RAM menghentikan retry segera. Jika crash sebelum receipt durabel, jangan menyimpulkan kepastian.|
|AMBIGUOUS|HANDED yatim tanpa receipt, take lalu ACK negatif, exception pasca paparan, atau hasil tidak pasti. Nol replay otomatis. Cocokkan hanya bukti penerima yang sudah ada.|
|PARKED|Belum diambil namun jatah, waktu atau izin otomatis habis. Tidak ada arm ketiga. Review tidak mengisi ulang jatah.|

Tanpa STORE yang sah gunakan hanya sel volatil dan nyatakan kehilangan setelah mati mungkin terjadi. Jangan mencatat metadata sensitif tanpa dasar. Review lokal membaca sumber sah setelah DISPLAY terbaru, CAS parkir otomatis yang belum mungkin terpapar, tunggu HANDED hidup selesai. Review tidak membuat pesan baru atau membuktikan ACK sebelumnya. Tidak ada TTS, provider, pemilihan ulang tautan, HTTP, planner atau aksi saat pemulihan. Efek eksternal tidak dijamin exactly-once.

## Waktu dan konflik

Pada deteksi pertama ketidakcocokan relevan termasuk validasi tanpa callback, catat minimum elapsedRealtimeNanos sebelum mengembalikan konflik. Satu t0 per (L,versi) lintas kanal. Publikasikan segera di memori dengan CAS, simpan minimum di luar Main sebelum retry. Pada crash dengan t0 mungkin hilang jangan memulai jendela baru. Ikat boot dan deteksi ketidakpastian. Tolak take otomatis jika delta ≥1.500.000.000 ns, periksa setelah setiap suspension dan tepat di titik konsumsi token. Timer pembatalan hanya alat bantu. Hasil take dan ACK terikat sel terpisah dari return coroutine. Timeout tidak mengubah receipt menjadi kegagalan pengambilan. Batas ini tidak mengatur durasi pekerjaan, provider atau retensi.

Maksimal dua arm per K. Siap, baca dan reserve sebelum arm gratis. Persisten melintasi pergantian UI, restart dan regrant. Read set mencakup seluruh tahap sumber, owner, hak, chain dan bukti. Hanya DAO bertipe dengan write set terbukti terpisah boleh mengabaikan konflik. Prioritas B dan C yang tidak menyentuh set A tidak membatalkan A. Perubahan sumber bersama, SQL tidak dikenal dan transaksi gagal memagari secara global sampai finalitas pasti. K08 menguji dua konflik, K09 ruang lingkup satu mutasi. Pertahankan twice dan second 000 persis, tambah suite terpisah yang mengharuskan A tetap diterima satu kali pada konflik independen tanpa arm ketiga. Dua invalidasi relevan menutup auto. Jangan menunggu writer sambil memegang transaksi.

|Kanal|Bukti spesifik dan batas|
|---|---|
|Chat|Penerimaan sinkron model UI dengan ID stabil, ACK positif dan receipt. Ukur daftar dan visibilitas terpisah, tidak menyimpulkan dibaca.|
|History|INSERT unik bersama receipt dalam transaksi Room. Commit ambigu direkonsiliasi per ID, tidak mengandalkan ACK Chat.|
|Audio|Permintaan aktif, engine sah dan enqueue sukses ber-ID, paling banyak satu enqueue otomatis. Tidak membuktikan terdengar. Fragment dan recovery tanpa suara otomatis. Kegagalan suara tidak menghalangi riwayat sah.|

Uji kill sebelum RESERVED, sesudah RESERVED, sesudah HANDED sebelum take, sesudah take sebelum ACK, sesudah ACK sebelum receipt dan sesudah commit. Pada dua titik awal izinkan pengambilan pertama yang sah. Pada tiga titik tengah tanpa bukti persisten, review saja. Sesudah commit gunakan receipt. Ulang full dan partial, lintas dua proses, lalu restart Android dan reboot terpisah. Pada V4 hanya commitSearch/partialOffered dan callback aktual yang menjadi bukti.
