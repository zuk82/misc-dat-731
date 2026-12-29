# Keputusan pemulihan WO-028

## Jalur produksi

1. WebActionExecutor membedakan input kosong, gerbang ekspor, nol hasil, kegagalan sementara bertipe dan exception lain. WebSearchClient mempertahankan fallback mesin pencari yang sudah ada. Dua kegagalan sementara bisa menghasilkan sinyal sementara. Respons 429 tidak menjadi izin melanggar batas layanan. LocalLaunch sudah memberi missingBeforeLaunch saat resolusi gagal sebelum peluncuran. ActionExecutor meneruskan sinyal, termasuk pada cabang tanpa layanan aksesibilitas. Kesalahan bebas tidak membuktikan bahwa pengiriman belum dimulai.
2. MultiStepPlanner dan PlannerAsyncResultCoordinator menyimpan FailureSignal di JSON langkah milik aplikasi. PlannerPlanParser membuang sinyal dari usulan model. RecoveryPolicy.describe memisahkan pengiriman, penyebab, efek dan bukti. OBSERVED mencatat keberhasilan langkah menurut adapter. Hanya gerbang bukti tujuan yang boleh memberikan GOAL_VERIFIED.
3. RecoveryPolicy.collect mengambil langkah dari baris Room yang sama. Riwayat memuat metode, sidik target, referensi asal terikat task, waktu pembuatan, ID langkah, metode dan target, serta jumlah upaya lokal per kejadian. ID teknis membedakan sumber bukti. Keputusan kesetaraan memakai metode dan target dalam mandat yang sama. Untuk kueri digunakan bentuk terbatas yang sudah disensor, dinormalisasi spasi dan huruf kecil. Path tetap peka huruf. UNKNOWN memagari seluruh metode penghasil efek dalam rantai.
4. AsuChatOrchestrator.runStageFollowUp memeriksa pemilik, revisi, tiket, penghentian, snapshot, ketersediaan metode dan anggaran sebelum meminta usulan. Satu compareAndSet PlannerDao atas seluruh baris mendebit REPAIR atau pemeriksaan serta menandai versi itu sudah dipakai. CONTINUE juga memakai penanda supaya dua pemilik tidak meminta usulan yang sama. Provider gagal, cancellation, respons rusak atau rencana ditolak tidak mengembalikan slot. Hanya snapshot penerus yang mendapatkan kembali hak menilai keadaan. Permintaan lokal untuk paket yang telah tersedia juga menghabiskan satu slot REPAIR tanpa memanggil model.
5. Parser, pemeriksaan baca-saja, validasi usulan sebelum dan sesudah refinement, aturan mandat, cakupan tujuan dan ManagedPlan.publish tetap berurutan. advanceStage memperbarui pendahulu dan penerus dalam transaksi, disertai pengikatan otoritas D. MultiStepPlanner menguji lagi target setelah resolusi dan sebelum masuk adapter. Pemeriksaan ini tidak mengeluarkan grant. Jalur lock tetap terbatas. Pemetaan label yang memang tidak terlihat memprioritaskan pemetaan lokal dan mencadangkan anggaran sebelum meminta model.
6. Pemeriksaan anak tidak menutup induk. Setelah anak gagal atau sekadar menghasilkan bacaan, kewajiban tetap OPEN. PlannerCompletionPolicy.pending memagari penyelesaian normal dan validasi ulang. Untuk file hanya pembacaan path yang sama dapat diajukan. UI dibatasi pada pengamatan. Perintah shell bebas tidak diterima untuk merekonsiliasi efek. Pemeriksaan Termux asli tetap berada pada jurnal dan probe terikat yang sudah ada. Tidak ada konversi bukti lintas objek berdasarkan teks sukses.

## Keputusan yang dapat dibedakan

| Bukti saat ini | Pilihan | Alasan |
|---|---|---|
| Paket hilang | Tahan selama handler belum ada | ID, waktu dan instalasi aplikasi lain tidak membuka retry |
| Handler untuk paket yang sama kembali | Rencana lokal untuk permintaan buka tunggal, periksa kembali paket | Seluruh kebijakan peluncuran tetap berlaku |
| Timeout pencarian bertipe | Maksimal satu pengulangan ekuivalen dalam jatah | Pencarian merupakan observasi |
| Hasil kosong | Tolak kueri setara, periksa alternatif eksplisit | Data dapat berubah, nol hasil bukan vonis permanen |
| Kueri atau halaman HTTPS alternatif | Terima hanya opsi yang dinyatakan dan lolos validasi | Tidak menebak URL atau izin ekspor |
| Penolakan, otoritas berubah, sebab umum tanpa alternatif terbukti | Tahan | Tidak menafsirkan exception sebagai izin |
| Pengiriman tak pasti | Inspeksi terbatas, lalu tahan bila belum ada bukti yang cocok | Tidak ada metode kedua yang boleh memberi efek yang sama |

## Persistensi dan privasi

Format v1 menambahkan recovery, recoveryVersion dan recoverySeal pada stage_chain_state. Checksum mendeteksi ketidakutuhan dan ketidakcocokan bidang inti. Ini bukan autentikasi terhadap penulis database jahat. Batas delapan entri dan 3.900 byte untuk isi menyisakan ruang bagi pembungkus dalam 4 KiB. Jika penuh, tidak ada eviksi. Baris dan langkah asli tetap menjadi bukti. State lama tanpa riwayat masih dapat dibaca, tetapi tidak berotoritas untuk dispatch otomatis. Versi tidak dikenal, hilang sebagian atau tidak konsisten ditolak. Cache preferensi hanya membantu UI. TTL tidak menambah jatah. Tidak ada tabel produksi, migrasi, retensi atau isi perintah mentah tambahan di riwayat.

Pengalaman D/E1 dan pilihan StrategyBook tetap terpisah dari riwayat rantai serta izin aktif. F-10 tetap keputusan Owner. Mematikan memori umum menonaktifkan penggunaan efektif strategi. Flag khusus dapat tetap tersimpan dan berlaku kembali saat memori umum diaktifkan. Pengguna yang ingin mencabut strategi secara khusus harus menggunakan kontrol tersebut. Pengalaman lama tidak dapat membuktikan hasil saat ini. Fresh install tetap OFF.

## Bahasa dan kelanjutan

GoalFrame hanya melepaskan batasan tak dikenal untuk satu pasangan pekerjaan fisik berobjek terbatas dan aritmetika literal tanpa urutan wajib, kondisi, larangan, konsumen atau tindakan turunan. Countdown tetap memeriksa sesi, izin dan preview. Chat merangkai setiap hasil termasuk bagian yang ditahan. NoteReference membatasi kandidat pada produsen nilai, tipe, ordinal, operator, versi media dan penunjuk terakhir. Dua kalkulasi dengan hasil berbeda tanpa pembeda ditahan. Bacaan sensor tunggal yang diikuti langsung instruksi berurutan tetap dapat dipilih di samping kalkulasi terpisah. Isi kutipan tetap literal. LocalProjection memeriksa receipt, operasi, versi, sumber, umur dan otorisasi saat konsumsi.

## WO-028-R1 · Publikasi terminal

Permintaan awal memasok requestSequence yang sama pada pendingChain dan firstChain. nextChain mewarisinya. StageChainStore menyimpan long dan memulihkan nilai lama 0. launchChain meneruskan identitas yang dibaca. Rekonstruksi inspeksi tanpa riwayat memakai nilai bawaan pada kedua sisi. Jalur resume-read membuat baris kemarin dan memakai resume produksi, tanpa menyuntikkan sequence baru ke callback. Pertahankan fixture itu untuk kompatibilitas.

Pada terminal-r1 lama checkpoint 0 bertemu argumen 1. Penolakan identitas benar. Fixture baru memakai satu variabel 37 untuk penulisan dan pemanggilan, tanpa mengganti sequence produksi. Assertion file tetap mengukur satu entri mutasi, exit code, empat probe, satu pesan, validasi ulang tanpa jurnal tambahan dan pembacaan terpisah untuk memastikan target tidak ada.

Dua pemanggil yang cocok sebelumnya bisa melampaui pemeriksaan snapshot sebelum salah satunya menutup rantai. Untuk sukses terverifikasi dengan checkpoint, clear sekarang menerima baris persis yang diperiksa. Ia menolak pencabutan tertunda, penutupan terdahulu, korupsi dan snapshot berbeda. CAS atas baris tersebut harus menang sebelum publikasi. Kemudian pengirim masih memeriksa tiket, izin, pemilik dan bukti. Penutupan mempertahankan bukti ledger sesuai aturan lama. Tidak ada grant baru. Crash atau pencabutan sesudah CAS dapat meniadakan pesan UI. Tidak ada jaminan transaksi atomik antara UI dan SQLite.

Untuk openApp yang mengembalikan FAILED dan missingBeforeLaunch, tidak ada layar akibat peluncuran untuk ditunggu. Percobaan pertama dan retry melewati awaitPostActionDigest hanya pada kondisi itu. Seluruh pengamatan setelah peluncuran nyata dan hasil tidak pasti tetap berlangsung.

## Rekonsiliasi AC01 dan AC10 sesudah R1

WebActionExecutor membedakan penolakan di gerbang sebelum pemanggilan, pencabutan saat adapter sudah dimasuki dan pencabutan sesudah respons. Jika adapter terputus, pengiriman tetap UNKNOWN. Bila respons kembali, pengiriman SENT tidak berarti tujuan berhasil. Semua pencabutan membuang data hasil dan rincian exception, tanpa memberi izin ulang. Riwayat format v1 tetap memakai sinyal enum, tanpa kolom baru. Catatan lama tidak dapat membuktikan ulang fase jaringan yang dulu tidak dicatat.

Sebelum meminta REPAIR yang dapat menggantikan langkah PLANNED, orchestrator memeriksa kembali urutan di Room. Untuk timeout bertipe dengan daftar literal eksplisit yang cocok, planner membangun penerus lokal dari langkah gagal dan sisa asli. Paket yang sama melewati debit CAS, parser, pemeriksaan mandat, antrean dan kontrol sebelum masuk adapter. Tidak ada kueri tambahan dari teks bebas. Langkah berikutnya harus berada sesudah hasil sukses yang tidak kosong pada urutan tersebut. Target berbeda, syarat, perubahan metode, penghentian, duplikasi sasaran dan eksekusi sebelumnya tidak memberi hak ini.

PlannerCompletionPolicy.pending memeriksa kembali cakupan kueri literal yang dikenali saat penyelesaian dan validasi ulang. Sumbernya adalah hasil langkah yang telah berhasil atau catatan RECORDED dari riwayat rantai. Kueri yang tidak terpenuhi tidak bisa dipenuhi oleh bukti target lain. Untuk kasus di luar cakupan yang masih mempunyai sisa PLANNED, pemulihan pendek ditahan sebelum usulan. Pagar UNKNOWN dan pemeriksaan terikat tetap mendahului pemulihan tindakan.
