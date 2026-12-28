# WO-025-R3 · Verifikasi Termux selesai

[CI #72 lulus](https://github.com/zuk82/misc-dat-731/actions/runs/52349563277) · [Handoff R3](r3/HANDOFF.md) · [Audit](r3/AUDIT.md) · [Validasi R3](r3/validation.json) · [Status](r3/NEXT_ACTION.md)

Build, API 29 dan API 33 lulus pada eefd4d7. Termux 0.118.3 berhasil melalui H09 termasuk empat interupsi tanpa replay. Kuota tambahan terpakai 1/1. Tidak ada dispatch tersisa. Dokumen di bawah ini dan validation.json di direktori induk adalah catatan historis R2. Bukti terbaru ada di r3/.

---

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

## R2 · pemisahan bukti proses dan berkas

Pada R1 1a02e5d, BriefOutcomeTest.localOutcomes selesai dengan 110 baris. Kasus positif 26 dan 28 mengenali SHELL tetapi tidak menghasilkan marker hasil pada sesi kosong. Itu berbeda dari kegagalan TTS #70 yang menghentikan metode. Pengujian mengukur kecocokan marker, termasuk penjelasan saat tidak ada pekerjaan. Angka 80/80 tidak menyatakan 80 efek eksternal berhasil.

- **26** · FileGoal.follow menangkap permintaan hasil umum sebagai pemeriksaan berkas. Tanpa catatan, pemeriksaan provider dapat mendahului penjelasan tentang hilangnya target. FileGoal sekarang menandai hanya bentuk permintaan hasil umum yang juga dikenali StatusClauses. FileEffects tetap mengutamakan record berkas dan menahan ambiguitas. Bila record tidak ada, laporkan status proses terikat sesi dan ketiadaan bukti berkas. Untuk pemeriksaan ulang eksplisit, ID, path dan kelanjutan bersyarat, jangan ganti dengan hasil proses. Bila bukti berkas ada, jalur pemeriksaan segar tetap memerlukan otorisasi dan penyedia yang sesuai.
- **28** · BriefPlan mengenali tanggal, namun cabang SHELL selalu mengembalikan jawaban tetap. AsuChatOrchestrator memakai YesterdayWork.period menurut zona lokal dan memeriksa tanggal lagi sesudah baca. TermuxJobManager.latestReport hanya menerima catatan paling baru yang terikat tiket, ID dan token sesi. Waktu pembuatan dan waktu pembaruan harus berurutan dan keduanya berada dalam hari kemarin. Catatan lintas batas, berjalan atau tidak cocok tidak menjadi bukti. Ketidakpastian tetap eksplisit, tidak ada eksekusi. Kode nol hanya membuktikan proses. Tidak ada penelusuran riwayat profil lain. Bila catatan terbaru berasal dari hari ini, hasil lebih lama tetap belum diketahui.
- **Kontrol** · Android25Test.composedChat memeriksa parafrasa, penahanan pemeriksaan ulang, dua batas tanggal, UNKNOWN, hasil proses sintetis, isi privat, jumlah job, suara dan efek. Tidak ada perubahan pada oracle Brief, CH25 atau tes warisan. FileChatTest dan FileHistoryTest tetap memeriksa operasi berkas. Skenario historis di R2 memakai Room sintetis, bukan uji melintasi tengah malam nyata.

## Defect lebih awal

- Frame21Test mendeteksi klaim ID efek sebelum pemilik berhak mengubah timer. Klaim dipindah tepat sebelum penulisan. Entri ulang simpul media setelah UNKNOWN dapat menulis dua kali. Pagar sumber daya kini melekat pada giliran dan dibagi salinan dengan otoritas lebih sempit. Baca baru yang sah tidak diblokir. Lihat first-run.txt dan Contract25Test.
- Tujuh dari sembilan kombinasi tambahan tidak terpenuhi pada pengukuran awal. Penanganan status dan pekerjaan tersisa diperluas. Pemilihan topik pada koreksi fokus kini mempertahankan cakupan sesi. Ketergantungan urutan tidak menggugurkan pembacaan bebas yang tidak bergantung pada hasil. Lihat Mixed25Test, Contract25Test dan Android25Test.

## CI #71 · Termux belum siap pada API 29

Bukti [bootstrap](ci71-bootstrap.txt) dan [hasil job](ci71-api29.txt). Paket Termux 0.118.3 cocok dengan digest yang dipatok. Instalasi dan am start berhasil. Sampel pertama melihat proses tetapi tanpa shell interaktif, fokus bukan jendela utama dan UiAutomation tidak memperoleh root. Pada sampel 2–8 proses tidak terlihat. Setelah pembukaan ulang yang dipicu kegagalan keempat, sampel 5–8 juga mendeteksi dialog. Tidak ada pengetikan, pemberian izin RUN_COMMAND oleh fixture, provider.txt atau eksekusi ProviderDeviceTest pada job ini. Tidak ada bukti cukup untuk menentukan mengapa proses hilang. Log tidak membuktikan crash spesifik ataupun kegagalan aplikasi aSu.

**Koreksi harness 6f2306f sesudah dispatch.** Skrip sebelumnya segera memasang UiAutomation dan membuka ulang Activity setelah empat kegagalan apa pun. Di AVD kosong, skrip baru menunggu satu proses pemilik dan satu shell yang cocok sebelum memeriksa tampilan. Paling banyak satu peluncuran ulang sebelum input, setelah dua sampel proses absen berurutan. Kegagalan fokus atau dialog tidak memicu peluncuran ulang. Batas waktu, pemeriksaan foreground, pemilik, FIFO, layar, satu widget terlihat, pemeriksaan ulang fokus dan semua assertion H09 tetap berlaku. Tidak ada tindakan pada dialog atau retry perintah. Tidak ada perubahan APK.

**VERIFIED_LOCALLY** melalui bash tools/test-terminal-bootstrap.sh (7 skenario proses, 3 simulasi rantai input) dan python3 tools/test-terminal-ready.py (40 kontrol). Dialog menahan seluruh input, host hilang menahan inspeksi tampilan, dan terminal valid menerima satu baris serta satu Enter. [50 hasil](bootstrap-controls.txt). **BLOCKED** untuk pembuktian perbaikan pada AVD karena jatah CI habis dan workspace tidak menyediakan /dev/kvm atau emulator SDK. #70 membuktikan Termux pada versi terdahulu saja.
