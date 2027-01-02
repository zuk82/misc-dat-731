# WO-029 · Keputusan dan jejak bukti

## Awal mandat

Batasnya rencana terkelola di Room. SearchObligations membaca tujuan asli sebelum aksi pertama. Satu sampai empat kelompok literal unik dapat memakai cari atau carikan. Kata atau memberi pilihan di dalam satu kelompok. Lalu dan kemudian membuat semua kelompok sebelumnya menjadi prasyarat. Penghubung **dan** dan **serta** mengizinkan dua kueri eksplisit dalam satu ruas bebas urut. Penyaringan konservatif menolak kondisi, batas metode, referensi konteks yang dikenali, pengulangan sasaran dan teks yang perlu redaksi. Permintaan majemuk yang dikenali tetapi tak terurai memerlukan klarifikasi. Rute 5–8 kueri berurutan tetap memakai RecoveryPolicy. Langkah persiapan observasi tidak membuat kelompok.

Identitas versi 1 mengikat chainId, requestSequence dan tujuan. Posisi kelompok dalam mandat memberi ID stabil meskipun langkah berganti nama atau urutan. Bit prasyarat mengikuti mandat. Item memuat status PLANNED, OPEN, UNCERTAIN atau VERIFIED, indeks pilihan, tahap, hash sumber percobaan dan hash bukti. Kunci pemilik meliputi profil, sesi dan generasi. Envelope tambahan tidak menyimpan kueri atau keluaran mentah. Hash di sini memeriksa konsistensi data lokal, tanpa jaminan terhadap penyerang yang bisa menulis seluruh basis data.

## Keputusan pengiriman

ManagedPlan memvalidasi pemilik, kesegaran, anggaran, bukti dan status sebelum publikasi dan eksekusi. MultiStepPlanner memeriksa tiket, STOP dan keputusan metode lagi menjelang I/O. Adapter memeriksa izin sebelum pencarian dan sebelum hasil keluar. Bukti positif memerlukan kueri tepat, observasi baru dari panggilan ini, hit positif serta teks yang cocok. Penyimpanan langkah dan status kelompok memakai pembaruan Room bersyarat. Pencabutan sebelum, saat dan sesudah I/O tetap memakai fase CI #81. Hanya jalur prapanggilan yang menerbitkan EXPORT_DENIED. Interupsi tanpa kepastian memakai EXPORT_INTERRUPTED dan hasil tertahan setelah respons memakai EXPORT_REVOKED_AFTER_RESPONSE. Ketiganya tidak membuka retry.

RecoveryPolicy menyimpan upaya secara terpisah. Riwayat tidak menggusur induk ketika penuh. Bukti UNKNOWN global tetap menghalangi tindakan baru. Perubahan ID langkah tidak mengubah kunci deduplikasi metode dan kueri. AsuChatOrchestrator menyimpan pengurangan jatah dan reservasi melalui CAS sebelum membuat penerus. Satu transaksi memensiunkan row sebelumnya dan membuat penerus dengan kewajiban sama, jatah tersisa yang sama dan riwayat yang sudah dibayar. Rencana model melalui parser dan pagar pengiriman yang sama. Penawaran jawaban akhir tidak dapat mengisi kelompok kosong.

Untuk sisa majemuk yang pasti, penerus memakai pilihan tertulis yang belum dicoba atau satu retry sementara yang cocok. Sisa melewati sasaran terverifikasi, mempertahankan urutan dan menolak dependensi tambahan yang tak bisa dibuktikan. Opsi yang sudah gagal tetap tercatat walaupun penggantinya berhasil. Ketika syarat tidak terpenuhi, cakupan meragukan atau kapasitas terlampaui, simpan checkpoint dan tahan kesimpulan penuh. Tidak ada perubahan skema Room, kebijakan shell, pengaturan awal ACC-01, worker paralel atau layanan pengiriman.

## Keputusan akhir

PlannerCompletionPolicy memeriksa semua kewajiban bersama aturan verifikasi lama. Untuk bukti lintas tahap, verifiedFindings membaca kembali hasil dari row asal yang dipensiunkan dan menguji identitas, target, status serta hash hasil. Tanpa sumber yang sesuai, hasil keseluruhan tertahan. Hal ini berlaku saat penutupan, pembacaan ulang dan sebelum publikasi. Ringkasan lintas tahap mengambil temuan sesuai urutan mandat. Izin diperiksa kembali saat merangkum dan memublikasikan.

Room mendahului metrik dan event. Satu pemenang penutupan terminal dapat meneruskan pesan. Checkpoint sukses yang ditutup tetap bisa dibaca pemilik sah melalui validasi terminal tanpa dispatch. CAS tidak menjamin penerima mendapat pesan. Jika interupsi terjadi sesudah CAS, penerimaan tetap tak pasti. Tidak ada pengiriman ulang otomatis. Kehilangan sumber dan sesi baru menahan pengakuan bukti lama.

## Pembacaan jejak

CH29_FROZEN.tsv menentukan ID dan posisi kelompok. SLOTS.tsv memetakan pilihan, panggilan dan hit pengamat. Kolom trace di CH29_BASELINE.tsv serta CH29_FINAL.tsv mencatat tahap, jatah perbaikan, jatah pemeriksaan, jumlah upaya, status kelompok, status tugas dan tanda penutupan dipisahkan titik dua. Tanda > memisahkan perubahan. P, O, U dan V adalah huruf awal empat status. Tanda - berarti tidak ada envelope terbaca. Jejak menggabungkan status berurutan yang identik. room_writes tetap menghitung setiap INSERT dan UPDATE tabel planner. Nama target sintetis hanya dipakai dalam benchmark internal.
