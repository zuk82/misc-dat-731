# Usulan R2-2 · belum mendapat mandat

**Jangan mulai implementasi.** Tinjau sesudah temuan R2-1 diaudit. Tuntaskan keputusan delta R3 dan izin CI, urutan temporal, status callback, isolasi sumber, cakupan anggaran lintas permintaan dan batas downgrade. Lingkup berikut memerlukan keputusan Owner baru.

## Sasaran yang dapat diuji

1. Tentukan identitas L dari pemilik profil, sesi, generasi, rantai, tugas, tahap dan jenis hasil. Ikat K pada L, versi semantik dan kanal. Perubahan prioritas, tampilan, regrant atau restart tidak membuat versi baru. Satu identitas penyerahan stabil per K.
2. Rancang PENDING, RESERVED, HANDED, CONSUMED, AMBIGUOUS dan PARKED dengan transisi CAS dan lease pemilik. Catat arm secara atomik sebelum token dapat keluar. Pisahkan bukti take, ACK, return dan settlement. Hanya bukti positif belum terpapar yang dapat membuka kesempatan kedua.
3. Simpan minimum t0 lintas kanal, identitas boot dan sisa kesempatan hanya jika STORE sah. Jika waktu atau pemilik tidak dapat dibuktikan, tahan otomatis. History OFF tidak menciptakan izin baru. Tetapkan batas kehilangan state volatil tanpa membuat TTL baru.
4. Tinjauan memerlukan DISPLAY terkini dan tidak mengulang TTS, planner, HTTP, model atau efek. Rekonsiliasi memakai bukti penerima yang sudah tersedia. UNKNOWN tetap ambigu tanpa replay.
5. Sebelum menyentuh schema, demonstrasikan upgrade dan rollback kompatibel pada salinan sintetis v18, termasuk proses terhenti, WAL, kegagalan transaksi, penyimpanan penuh, versi aplikasi lama dan pemilik berbeda. Keputusan migrasi harus terpisah. Jangan mengakali schema melalui berkas samping.

## Usulan gerbang keluar

Gunakan barrier untuk crash sebelum dan sesudah reserve, arm, take, ACK dan receipt. Uji dua penerus, reboot, lag kedua dispatcher, rotasi, revoke/regrant, clear, voice serta perubahan sumber. Pertahankan batas ns dan dua arm pada versi yang sama lintas restart. Verifikasi nol ekspor tanpa hak, nol replay, nol SQL dan I/O berkas blocking di Main, penyerahan sah positif, rollback tanpa kehilangan data atau reaktivasi P1. Tunjukkan dampak biaya dibanding pekerjaan setara.

Tidak ada komitmen implementasi, migrasi atau dispatch baru. T2 dan WO-032 HOLD. ACC-01 OFF. V12 dan F-10 milik Owner. Seluruh pasangan privat tetap tertutup.
