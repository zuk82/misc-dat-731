# WO-025-R1 · Ringkasan privat masuk ke TTS

## Reproduksi

Pada 7568cdc78f248a71494f173dd20ed963c8660e6b, [CI #70](https://github.com/zuk82/misc-dat-731/actions/runs/52326571691/job/161834529070) mencatat satu kegagalan pada partisi kedua. Workflow mengunggah jumlah suite, tanpa XML mentah. XML JUnit lokal dari kelas tunggal pada SHA yang sama memperlihatkan sepuluh baris HELD lengkap sebelum kegagalan. HELD di sini nama rekaman fixture. Baris 11 di brief-held-id.tsv adalah “Tampilkan tugas aktif.”.

1. GoalFrame mengenali WORK. Perluasan status pada 837bea7 mengalihkan giliran dari laporan baca WorkReview ke Countdown. Laporan lama menampilkan teks tanpa meminta suara.
2. AsuChatOrchestrator.handleMessage mengirim balasan gabungan ke onAiMessageAdded, kemudian tanpa syarat ke onSpeechRequested pada baris 1795. Listener BriefOutcomeTest baris 32 melempar IllegalStateException dengan pesan Unexpected speech. Baris 86 memompa looper utama. Future.get pada baris 89 meneruskan kegagalan.
3. Pengulangan pada 2c4aa5f gagal di tempat yang sama. Variasi “Tolong periksa pekerjaan berjalan” menghasilkan teks yang benar lalu gagal pada pemeriksaan daftar suara kosong. Ini cacat produksi yang dapat direproduksi tanpa suite lain. Tidak ada bukti mesin TTS benar-benar memutar audio.

## Koreksi dan kontrol

Batasi keluaran gabungan yang memuat status profil atau Termux ke Chat. Jangan membaca sebagian jawaban yang mungkin berisi turunan data privat. Pertahankan callback suara tunggal untuk aritmetika. Ringkasan baterai dengan pengalaman lokal yang dikenali perlu memakai jalur laporan yang memiliki kedua topik. Pertahankan pilihan alat wajib serta klausa asing pada koordinator. Pertahankan pengujian awal, termasuk larangan history, pembuatan tugas dan permintaan persetujuan. Tidak ada izin atau ekspor memori baru.

## Kegagalan terpisah

[CI #69](https://github.com/zuk82/misc-dat-731/actions/runs/52323792984) mendeteksi siklus paket dan konflik saat fixture provider H09 diterbitkan ketika pemulihan startup masih berlangsung. 4c29811 menjaga tipe observasi di awareness dan memetakan status di ReadStrategy. 7568cdc menunggu pemindaian sebelum menerbitkan READY tanpa melemahkan pemeriksaan hasil. Log penuh #70 mengonfirmasi provider serta empat interupsi tanpa replay pada API 29. Bukti historis terdapat di ci69-*.txt dan ci70-*.txt.
