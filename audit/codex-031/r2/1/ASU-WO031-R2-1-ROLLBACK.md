# Pemulihan terisolasi dan penahanan

Promosi ditahan. Jangan pasang kandidat atau kembali otomatis ke V4. Pemulihan penuh menghidupkan kembali temuan P1, termasuk salin dan chooser lintas profil, log mentah, anggaran empat panggilan dan penerimaan terlambat. Tidak ada jalur downgrade yang disetujui.

## Bukti yang dapat diulang

Dari akar checkout dengan riwayat lengkap jalankan

~~~bash
a=audit/codex-031/r2/1
python3 -B "$a/rollback.py" 057a52e9ad8362a0d36e00f17d929a86715736ba | diff -u "$a/rollback.tsv" -
~~~

rollback.py membangun indeks Git temporer dari setiap commit produksi. Ia menerapkan patch biner terbalik terhadap orang tua langsung dan memeriksa tree serta mode, lalu menerapkan kembali dan memeriksa kecocokan penuh. Ulang semua perubahan sekaligus terhadap CP47. Sebelas pasangan dan satu putaran penuh identik, kembali ke tree 5dc38a3b4383e0d7db6fd7edb16ffca7dad4fbce dan maju ke 93e19f6b0a49f2d0dff2afeec3f77595f460d90d. Uji ini membuktikan reversibilitas sumber. Kompatibilitas downgrade binary serta keamanan runtime sesudah revert selektif belum terbukti. I34 PARTIAL.

## Urutan keputusan bila ada insiden

1. Hentikan promosi dan pertahankan build aman yang sudah disetujui bila tersedia. Untuk instalasi pengujian gunakan STOP, nonaktifkan mode dan penalaran daring, jangan membuka ulang chooser, TTS, approval atau receiver dengan tiket lama. Jangan anggap mode OFF memagari seluruh helper. Isolasi build bila pemagaran tak dapat dibuktikan.
2. Di worktree uji pilih perubahan terkecil yang memulihkan fungsi. Mulai dari revisi paling akhir dalam kelompok. Pertahankan pagar di tabel. Hindari revert buta atas commit yang tumpang tindih. Tidak ada migrasi atau pemulihan DB yang diperlukan oleh perubahan sumber ini. Jangan hapus history atau memutar ulang efek.
3. Pertahankan hitungan lokal, draf belum terkirim dan pratinjau jika kontrol lokal lulus. Tahan per kanal saat ada ketidakpastian. Sediakan koreksi maju dan uji sebelum promosi. Jangan mengunggah data atau mengaktifkan fitur.
4. Ulang kontrol positif dan negatif kelompok, transport, regrant, dua profil, byte, ACK dan batas. Satu pelanggaran bagian 24 atau kontrol positif tertahan semua memblokir promosi. Verifikasi lagi Room 18 dan ketiadaan efek UNKNOWN yang berulang.

|Kelompok di rollback.tsv|Pagar yang wajib dipertahankan|Uji sebelum melanjutkan|
|---|---|---|
|1 dan 8, profil dan audio|epoch row, tujuan, voice lokal, recycle|RowAuthorityTest dan recheck.sh|
|2, modalitas|keputusan sebelum shortcut|TurnModalityTest dan R04–08|
|3, 9 dan 10, proyeksi|tanpa history mentah, operand, layar atau ekspor ambigu|ProjectionWireR21Test, bank, P1b, P2b, R14|
|4, diagnostik|dua file dan log berkode|DiagnosticsR21Test dan CrashLoggerTest|
|5 dan 10, transport|anggaran per tujuan, revoke, origin|network.sh, historical.sh dan uji endpoint|
|6 dan 11, mandat|target asli dan aktivasi tunggal, arah dependensi|ProposalAuthorityR21Test, CH24, PackageDependencyArchitectureTest|
|7, penyerahan|t0 bersama, ACK, dua arm, CAS independen|take.sh, schedules.sh, dl02.sh dan replay R3|

Perubahan pemeriksa dan tes dipisahkan dari rollback produksi. Pertahankan arsip CP47 dan kegagalan CI. Jangan memulihkan harapan panggilan keempat untuk membuat CI hijau.
