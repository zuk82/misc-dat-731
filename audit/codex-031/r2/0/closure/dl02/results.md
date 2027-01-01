# DL-02 · hasil percobaan tertarget

Sumber 8b72ed76ea240097a51c537e1afcf6f94040f910, tree app/src/main 5dc38a3b4383e0d7db6fd7edb16ffca7dad4fbce. Siapkan classpath debug dengan prepare.sh (42 tugas sukses, JDK 17, Android SDK 34, cache Gradle offline). Dua JAR yang tidak ada di cache diambil dari Maven Central dan cocok terhadap SHA CP41. Tidak ada build APK, pengujian perangkat atau dispatch CI. Kompilasi fixture mengeluarkan peringatan direktori debugUnitTest belum terisi. Semua 16 pemanggilan RunR4 menghasilkan satu test, nol gagal, nol diabaikan. Satu JVM, satu pemanasan per kondisi pada putaran 0, lalu tiga putaran tetap. Semua hasil termasuk pemanasan ada dalam runs.jsonl dan tabel PARTIAL-RACE. Tidak ada percobaan runtime yang dibuang.

|Kondisi V4|Δ dari t0, ms|Δ dari take negatif, ms|Δ dari ACK negatif, ms|Pemenang A/B|Target waktu O3|
|---|---:|---:|---:|---:|---|
|fullRace 0|8,836384–18,714232|8,833393–18,711568|8,831228–18,708721|3/0|dalam jendela|
|fullRace 1665|1672,747550–1681,287103|1672,744982–1681,284974|1672,742592–1681,282713|0/3|tolak 3/3|
|partialRace 0|6,630071–20,007718|6,628146–20,002744|6,625743–19,998206|1/2|dalam jendela|
|partialRace 1665|1673,008658–1674,940239|1673,006251–1674,937853|1673,003636–1674,933207|1/2|tolak 3/3|

Semua delta berakhir di take positif. Dalam 16/16 kasus V4, dua penerus A dan B membaca hash awal sama, barrier sebelum CAS, satu menang dan satu kalah. Tunggu loser selesai dan cek row pemenang. Claim SUCCEEDED/closed untuk penuh, FAILED/partial untuk parsial. FAILED adalah status tugas yang memberi hasil parsial, bukan kegagalan uji. Dua offer chat oleh pemenang. Pertama null dan ACK false, kedua sukses dan ACK true. Closure lama dan panggilan kedua pada token yang sama ditolak. Tidak ada take sukses ganda. Chat 1, voice 0, history 1 termasuk pembacaan ulang setelah reopen. Tidak menyimpulkan pengguna sudah membaca.

## Apa yang diukur

Outer30Test dan OuterSql30 disalin ke folder privat. Observer.java adalah probe waktu saat pemuatan kelas pada JVM uji saja. Ia menambahkan panggilan log tepat pada cabang unchanged false sebelum pemanggilan invalidated di closure SearchHandoff.offer. Tidak menulis kelas atau sumber produksi. Biaya log ikut terukur. t0 menandai deteksi dalam callback yang diamati, bukan awal transaksi writer atau saat ACK. Ambil tTake setelah take kembali dan tAck tepat sebelum listener menyatakan hasil, setelah uji penolakan token ulang. Jam System.nanoTime relatif awal kasus. Raw ns. Pengukuran writer menggunakan released setelah latch terbuka dan end outer setelah db.endTransaction benar-benar kembali. notified, writerReturn dan return agregat adalah event berbeda.

race.sh lama menahan worker hanya untuk fullRace, lalu restoreThreadContext memicu release. Fixture baru memberi sinyal dari cabang ACK negatif Main. Restore worker tidak dapat melepas latch lagi. Worker terpilih hanya pada updateThreadContext non-Main pertama dengan CoroutineName pemilik konflik sesudah ACK. Dispatcher adalah akhir hook kembali, tepat sebelum continuation melanjutkan, bukan jam internal scheduler. Tahanan 1665 ms hanya pada kondisi tertunda. Pada ketiga partial tertunda, writer selesai 1,173–5,997 ms setelah release, selalu sebelum dispatcher kembali. Δ dari ACK ke dispatcher 1665,320–1667,526 ms dan dispatcher ke take positif 5,550–9,613 ms. Bukti ini memisahkan keterlambatan worker dari lamanya transaksi. Urutan release vs dispatcher tidak dipaksakan untuk kontrol cepat.

V4 SearchHandoff.send mulai menghitung jendela setelah once mengembalikan CONFLICT. Jeda kembali ke worker dapat terlewat. O3 memulai t0 bersama sebelum dispatcher dan menolak otomatis pada delta >= 1.500.000.000 ns. IN_WINDOW hanya menilai jam. Semua syarat lain tetap wajib. Angka lama CP41 dalam µs dikalikan 1000 tanpa menambah presisi. 3469839 − 1783315 = 1686524 µs, 3469839 − 1783326 = 1686513 µs. Untuk partialRace lama 27925 dan 27923 µs. t0 internal dan versi lama tidak tersedia. Oracle twice/second tetap 000.

HISTORICAL_UNRESOLVED. Keterlambatan yang sengaja diinduksi konsisten dengan rentang Auditor A. Tanpa jejak penjadwalan, release dan identitas worker asli, penyebab spesifik insiden lama maupun 000 awal tidak dapat dipilih secara unik. Lihat attempts.md untuk kegagalan warisan.
