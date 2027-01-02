# Keputusan WO-024-R1

## Batas pengalaman

Kontrak [Dual Memory, R4](../../docs/MASTER_SELECTIVE_INTEGRATION_STRATEGY_R4_v3.0.md) memisahkan fakta pengguna, status pekerjaan dan pengalaman D/E1. [Blueprint V05, H07, H11 dan SI-09](../../docs/MASTER_BLUEPRINT_HANDOFF_ROADMAP_v4.0.md) mensyaratkan bukti yang tepat, resolusi saat digunakan dan pencabutan efektif. DVerifiedActionExperienceEntity hanya menerima proyeksi atestasi D yang dikonsumsi. Pembacaan baterai atau penemuan handler tidak memiliki atestasi itu. Tidak ada penulisan Room, perubahan preferensi, pembelajaran kode atau penyimpanan prompt dari pemilih metode ini.

[ReadStrategy](../../app/src/main/kotlin/com/example/asu/chat/ReadStrategy.kt) hidup bersama satu Countdown pada satu objek Chat. Ruang sementara diikat ke tiket kontrol (profil, sesi, generasi, revisi) dan AuthorizationGeneration. Pergantian ruang menghapus petunjuk ketika dibaca lagi. Bila payload menolak memori, Chat memakai pemilih baru untuk giliran itu. Tidak ada transfer pengalaman ke Chat lain, setelah proses mati atau ke model. Mode OFF atau otorisasi yang berubah menahan pembacaan melalui ReadStrategy. Jalur konsultasi LocalAdvice dibahas di bawah. Scope diperiksa sebelum dan sesudah setiap probe. Mutex Countdown mengurutkan giliran. Cabang baca paralel hanya memanggil pemilih untuk POWER.

## Pemilihan dan pemulihan

GoalFrame dan MethodScope menetapkan operasi, target, larangan dan ketergantungan sebelum adapter aktif. Pemilih hanya menerima metode baca yang setara untuk satu tujuan. Prioritas awal menggunakan perkiraan biaya lokal statis. Properti baterai lebih dahulu daripada kueri broadcast. Untuk setelan Wi-Fi, panel didahulukan sesuai urutan Android sebelumnya. Semua metode tanpa biaya provider. Ini bukan estimasi latensi per perangkat.

Peta keberhasilan menyimpan ID metode dan waktu monotonic. Peta terpisah menandai waktu kegagalan operasional. Hanya keberhasilan terverifikasi dengan kegagalan metode yang lebih murah dalam 60 detik dapat mengubah urutan. Jendela satu menit membatasi waktu sebelum evaluasi ulang tanpa polling. Keberhasilan lanjutan tidak memperpanjang waktu kegagalan. Jika alternatif gagal, metode lain yang masih layak diperiksa sekali pada giliran yang sama. Nilai, intent, nama aplikasi, exception dan teks jawaban tidak disimpan. Pembatalan coroutine diteruskan.

[DeviceEffects](../../app/src/main/kotlin/com/example/asu/chat/DeviceEffects.kt) memisahkan data di luar batas, API tak tersedia, izin ditolak, ketiadaan sementara dan kegagalan runtime. PowerRecovery memeriksa aksi, keberadaan baterai, skala dan rentang sebelum menghitung persentase. Nol sah. Broadcast sticky adalah keadaan terakhir yang dilaporkan Android saat kueri, tanpa jaminan usia sampel fisik. Bila tidak ada angka sah, hasil baca HELD tanpa nilai dan jawaban menyatakan belum diketahui. Hanya VERIFIED membuka dependen. Draf hasil memerlukan nilai dari simpul yang dirujuk, termasuk bentuk “dan catat hasilnya”. Kutipan literal tidak menjadi referensi.

## Batas efek dan replay

Keluarga kedua membuktikan resolusi handler Wi-Fi. Pemeriksaan enabled, exported, izin dan komponen diulang sebelum satu pengiriman yang terikat ke komponen itu. Ketiadaan handler atau perubahan sasaran tidak memberi izin baru. Menemukan handler membuktikan ketersediaan rute saja. Setelah dispatch, hasil tampilan tetap UNKNOWN dan tidak memicu dispatch alternatif. Permintaan baru yang eksplisit berbeda dari retry otomatis. Guard ini tidak menjamin idempotensi lintas proses untuk sembarang intent eksternal.

Timer Chat tetap satu slot dalam proses. Alarm, pengingat persisten dan aplikasi tertentu tidak ekuivalen dengannya. Scheduler F02 menggunakan ledger operasinya sendiri. H09, checkpoint planner, klaim sekali pakai, pencabutan dan sembilan jalur eksekusi lama tetap terpisah dari preferensi baca. Tidak ada perluasan hak atau migrasi basis data.

## Regresi yang ditemukan pada CI #66

Koreksi waktu generik pernah mengambil alih pertanyaan tentang anggaran agenda. Parser sekarang hanya membuka rute perubahan timer dari koreksi tunggal atau timer yang ditunjuk. Pertanyaan baterai sederhana yang dikenali LocalAdvice saat eksekusi OFF tetap memakai konsultasi baca lokal tanpa suara tambahan. Tidak ada akses ke cabang mutasi melalui pengecualian ini.

Empat kegagalan JNI SQLite API 29 juga terlihat pada [run pertama](ci66-failures.txt), sesuai pola lokal WO-023. Akar masalah native belum terisolasi. [Skrip regresi](../../tools/ci-regression.sh) menjalankan tiga kelas terdampak dengan worker terpisah, menjalankan komplemennya lalu menggabungkan XML tanpa menimpa hasil. SDK, metode, assertion dan runtime SQLite tetap sama. Kesalahan partisi mana pun menggagalkan job. Pemeriksaan akhir memverifikasi hitungan XML, duplikasi dan digest identitas warisan.

## Koreksi setelah CI #67

Pada kasus 12 CH17, perintah koreksi tanpa nama objek harus mengikuti rencana fokus aktif. [FocusSession](../../app/src/main/kotlin/com/example/asu/chat/FocusSession.kt) kini memeriksa pemilik, sesi dan umur rencana sebelum memilih objek koreksi tunggal. Giliran timer menghapus rujukan fokus lama. Koreksi timer eksplisit tetap menuju graf timer. CI #68 mencocokkan seluruh 60 kasus CH17, sembilan pemulihan dan 48 kontrak CH24.
