# aSu Android · Putusan R2-1 untuk Project Owner

**R2_1_PARTIAL. Tahan promosi dan penutupan.** Ada perbaikan terukur pada profil, privasi, biaya provider dan penyerahan. CI terakhir masih merah. Urutan jawaban, cakupan callback dan pemulihan lintas proses masih memerlukan bukti.

|Acuan|Hasil|
|---|---|
|Produksi|057a52e9ad8362a0d36e00f17d929a86715736ba|
|Tree app/src/main|93e19f6b0a49f2d0dff2afeec3f77595f460d90d|
|Sumber CI terakhir|CP57 c8c8a63a9b3315a65fdbc7fcdeecfacdf1a7a44b|
|Estafet|codex/asu-takeover-001, 12 checkpoint CP48–CP59. SHA remote CP59 dicatat di DELIVERY.txt sesudah push|
|Gerbang|AC04 PASS pada set berlabel. AC05, AC06, AC07, AC08 dan AC09 PARTIAL|
|Temuan|R2-F01, F02, F03 dan F04 PASS pada reproduksi masing-masing. F05 PARTIAL|
|Kriteria|25 PASS, 9 PARTIAL dan 1 FAIL. Rincian per kriteria di [matriks penerimaan](ASU-WO031-R2-1-ACCEPTANCE.tsv)|
|CI|3 dispatch, 0 rerun, 0 tersisa. [Run terakhir](https://github.com/zuk82/misc-dat-731/actions/runs/53218476331) gagal pada CH30-R3|

### 1. Apa yang berubah di produksi?

Tombol pesan dan pembacaan suara memeriksa tiket lama. Pratinjau diputuskan sebelum tindakan. Jalur daring memisahkan operand dan draf lokal, membatasi konteks dan upaya provider. Tindakan diperiksa terhadap permintaan asli. Penyerahan hasil memeriksa sumber, hak dan waktu saat diambil.

### 2. Berapa berkas berubah?

Ada 62 berkas produksi (+798/−404 baris) dan 15 berkas tes (+447/−23). Delapan berkas tes baru. Perubahan pemeriksa ringkasan CI, alat audit dan dokumentasi dihitung terpisah.

### 3. Apakah Alternatif B dipertahankan?

Ya. Parsing lokal memisahkan tugas, batasan, dependensi dan kueri. Tidak ada model interpretasi tambahan. Tata bahasa T1 terbatas. Tidak ada migrasi Room.

### 4. Bagaimana dengan salin dan bagikan lintas profil?

V4 masih menyalin dan membuka chooser sesudah profil berpindah. Pada kandidat, kedua operasi tertahan untuk baris usang dan tetap berfungsi untuk pemilik aktif. Enam kontrol baris lulus. Pengamatan mencakup intent di Robolectric, belum mencakup aplikasi yang dipilih pada perangkat.

### 5. Bisakah audio dan callback lama meminjam hak profil baru?

Pada kontrol terukur, tidak. TTS manual bekerja dengan voice lokal dan profil aktif. Pergantian profil atau voice jaringan menahannya. Tiket IPC lama ditolak. Validasi seluruh receiver OS, suara otomatis di perangkat serta efek tertunda belum terbukti. F05 tetap parsial.

### 6. Apakah pratinjau dan simulasi bebas efek?

Ya pada set berlabel. R04–R07 lewat Activity dan Fragment menghasilkan nol model, web, tugas, efek, TTS dan baris history terukur. Keputusan lokal mendahului penyimpanan aturan. N3, N4 dan bank turut menguji ini. Tidak ada klaim untuk semua cara bertutur.

### 7. Apakah pratinjau tetap informatif?

Ya. Rencana menyebut objek, langkah yang relevan, kebutuhan informasi atau izin dan status belum dijalankan. R08 tetap memberi hitungan 71 dan draf saat pengguna meminta eksekusi sah.

### 8. Apakah informasi lokal masih mencapai provider?

Tidak ada marker privat pada 36 POST sintetis sebanyak 263.220 byte dan 14 URL. Topik publik, termasuk Pixel 9 dan tahun 2024, sengaja diteruskan pada kontrol sah. Masukan yang terlihat seperti pertanyaan publik masih bergantung pada klasifikasi lokal. Cakupan semua header dinamis dan semua jenis data belum terbukti.

### 9. Apakah history lintas giliran aman?

Riwayat tak berlabel ditahan dari jalur daring yang diuji. Topik publik sebelumnya berada di RAM dan hanya dapat dirujuk dengan profil, sesi, revisi serta tujuan yang cocok. Uji simpan lokal mencatat satu baris pengguna yang tidak layak untuk prompt. Pembuatan catatan tersendiri belum terbukti.

### 10. Apakah fallback mematuhi seluruh batas?

Kontrol terukur menghentikan fallback sesudah output parsial, STOP, pembatalan, revoke, regrant atau pergantian profil. Tujuan kedua perlu izin tersendiri. Identitas bersama lintas permintaan yang dibuat ulang dari awal serta seluruh kombinasi sumber belum terbukti.

### 11. Berapa pengurangan pada reproduksi empat panggilan?

Empat menjadi dua upaya provider tiruan, turun 50%. G gagal biasa, Q membalas 429, lalu berhenti. Tidak ada Q2 atau G2. Keberhasilan yang dulu diperoleh lewat panggilan keempat tidak sah. Ini mengurangi pengulangan dan juga kehilangan jawaban pada kondisi itu.

### 12. Apakah 429 dan revoke lulus?

Ya pada kontrol ini. Kegagalan biasa dan 429 tetap dibedakan. Penarikan sebelum koneksi menghasilkan nol open, penarikan sebelum penulisan menghasilkan nol payload untuk kedua tujuan. Timeout sebelum keluaran tetap memungkinkan Q menjawab bila sah.

### 13. Apakah log dan crash report bebas marker?

Pada pengujian langsung, salinan dengan marker turun dari dua menjadi nol. Log aplikasi memakai kode, kategori dan lokasi teknis terbatas. Berkas lama diganti ketika ditulis ulang. Pembersihan semua instalasi lama, handler Android dan logger pihak ketiga belum diuji.

### 14. Apakah tugas mandiri tetap selesai bila bagian lain gagal?

Ya untuk hitungan terarah. P1b menghasilkan 45 sekali walau web kosong. P2b menghasilkan 37 sekali tanpa mengekspor kueri yang tertahan. Harga yang bergantung hasil web tetap menunggu bukti. P1b masih menampilkan hitungan sebelum hasil web walau pengguna mengatakan “lalu”.

### 15. Adakah regresi kecerdasan atau kemandirian?

Ada perbaikan dan kekurangan. Dari 28 episode dengan 34 sasaran tetap, 32 terbukti dan dua parsial, yaitu simpan lokal dan tinjau ulang setelah restart. Kontrol chat yang menerima usulan web tak sah menolaknya. Jawaban sah dibuktikan terpisah dengan pertanyaan sama. Urutan terbalik belum sepenuhnya dipertahankan. Tidak ada simpulan untuk 32 pasangan privat.

### 16. Apakah klarifikasi mubazir meningkat?

Tidak teramati pada kontrol jelas. Ada satu pertanyaan izin untuk dependensi dan masing-masing satu pertanyaan topik untuk dua kontrol kueri tertahan. P2b meminta topik walau kata-katanya dapat dipahami manusia. Pembanding V4 tidak cukup untuk mengukur kenaikan global.

### 17. Apakah 1.500 ms dipenuhi?

Ya pada jadwal terukur. Uji chat dan suara menerima 6/6 tepat satu ns sebelum batas. Semua 12 percobaan pada batas atau satu ns sesudahnya ditolak. Dalam DL02 enam kondisi normal diterima dalam 12,556–29,732 ms dari konflik. Enam kondisi tertunda 1.665 ms tidak menghasilkan pengambilan positif.

### 18. Bagaimana H1 dan H2?

H1 mempertahankan tiga ACK positif meski dispatcher terlambat. H2 mempertahankan satu hasil sah setelah dua perubahan prioritas independen. Perubahan sumber dan SQL tanpa bukti independensi tetap memagari hasil. Penyebab tepat partialRace historis tetap HISTORICAL_UNRESOLVED.

### 19. Bagaimana bila HP mengalami lag?

Ketika batas tercapai, jalur otomatis yang diuji berhenti. Akibatnya hasil bisa belum tampil. Bukti penerimaan, jatah dan jam saat ini bersifat volatil. Tidak ada jaminan melewati kematian proses, reboot, deep sleep atau semua kondisi perangkat fisik.

### 20. Apa dampak biaya dan waktu?

Pada 30 hitungan setara, p95 akhir naik dari 8,596 ke 11,132 ms. Pada 30 pekerjaan campuran p95 naik dari 167,724 ke 182,300 ms. Hitungan memakai 900 panggilan berkas dan nol SQL per kelompok. Campuran memakai 11.100 panggilan berkas, 1.620 SQL, 30 input model dan 30 pencarian per kelompok. Kedua versi sama, dengan nol SQL dan operasi berkas Main yang terinstrumentasi. Sembilan transport historis tetap 10 upaya model dan 6 HTTP tiruan.

Median CPU proses JVM untuk 62 episode naik dari 36,000 ke 37,209 detik dan median puncak RSS dari 464.912 ke 514.748 KiB. Tiga sampel meliputi startup dan framework. Tidak cukup untuk menyimpulkan perubahan CPU atau RAM ponsel. Token, tarif, baterai dan alokasi heap belum diukur.

### 21. Apakah semua keberhasilan historis terpelihara?

Seluruh 3.172 identitas lama dan 21 tambahan lulus JUnit, tanpa skip. Transport 9/9, kontrol izin 22/22, CH24 48/48 dan kedua job emulator lulus. CI #92 tetap gagal. Empat dari delapan replay R3 lokal berbeda dari pemeriksa lama karena tugas independen kini tidak menyebabkan penolakan pertama. Pemeriksa kandidat mewajibkan hasil baru secara tepat dan lulus 8/8 lokal. Belum ada verifikasi CI untuk perubahan pemeriksa itu. P1b masih gagal urutan.

### 22. Apakah rollback aman dan dapat diulang?

Sebelas kelompok dan satu pemulihan penuh menghasilkan tree identik saat dibalik dan diterapkan kembali di indeks terisolasi. V4 membawa kembali risiko P1. Tahan promosi, isolasi build bermasalah dan pertahankan pagar privasi serta pekerjaan lokal yang lulus. Detail ada di [panduan pemulihan](ASU-WO031-R2-1-ROLLBACK.md).

### 23. Apa yang menunggu R2-2?

Identitas dan anggaran persisten per versi dan kanal, bukti penerimaan durabel, rekonsiliasi setelah mati di antara take dan ACK, review tanpa replay, serta pembuktian migrasi dan rollback kompatibel. Room tetap 18.

### 24. Adakah masalah fundamental baru?

Tidak ada bukti baru yang mengharuskan penggantian arsitektur. Batas bukti paling penting ialah jaminan lintas proses, klasifikasi fragmen yang belum universal dan jalur callback eksternal. Siklus dependensi paket pada #91 sudah diperbaiki. Perubahan ekspektasi R3 masih perlu ditinjau.

### 25. Apakah R2-1 dapat ditutup dan R2-2 memperoleh mandat?

Belum. Prioritaskan audit delta R3, verifikasi CI baru hanya jika diotorisasi, urutan P1b, callback serta kontrol data lintas jalur. [Proposal R2-2](ASU-WO031-R2-2-PROPOSAL.md) layak ditinjau sesudah itu. Implementasi R2-2 memerlukan mandat tersendiri.

**Batas keputusan** V4 REJECT, T1 PARTIAL, PR #1 tetap Draft, T2 dan WO-032 HOLD, ACC-01 OFF, V12 serta F-10 milik Owner. Tidak ada pemasangan pada perangkat Owner, merge atau rilis.
