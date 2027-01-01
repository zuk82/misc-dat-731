# B14 dan AC03 · CP38

Lanjut dari 251e2f40e7169bb07228a9c7bae786a3ef86ad5a. Basis V4, hanya direktori audit/codex-031/r2/0. AC03 memeriksa kelengkapan peta dan kontrol, bukan keberhasilan kebijakan target. Hasil V4 yang menyalahi kontrak wajib dipertahankan. O1–O6 berlaku.

## Batas dan cara hitung

Unit sumber mencakup app main dan release, discovery main dan release, termasuk Java, manifest, serta keluaran DAO Room. Modul board adalah fixture, debug hanya untuk observasi. Periksa batas proses saat API mengalihkan kuasa ke OS, aplikasi, jaringan, mesin audio, atau kode proyek lain. Penerima yang dipilih saat runtime merupakan kelas tujuan berparameter dengan kunci identitas wajib. Jangan menebak daftar instalasi, handler, voice, endpoint milik aplikasi luar atau izin di perangkat. Komponen library dan efek internal di luar aplikasi sesudah batas tidak boleh dihitung sebagai izin aplikasi.

Census menangkap semua kelas sebelum shrinking, nama dan descriptor metode, target invoke biasa, handle, bootstrap dinamis, tulis field. Tidak ada literal, badan fungsi atau nilai konstanta. K=kelas, M=deklarasi, P=permitted subclass, C=invoke, H=handle, D=bootstrap, W=tulis field. edges.tsv.gz berisi urutan event. Untuk C/H/D/W, kolom adalah jenis, kelas, berkas, simbol, descriptor caller, baris, ordinal, kelas penerima, simbol dan descriptor tujuan. Baris menggunakan KotlinDebug saat tersedia, 0 berarti sintetis. outside.tsv.gz menyimpan seluruh referensi tanpa implementasi metode lokal langsung, termasuk warisan Android, penulisan field eksternal dan bootstrap. Nama lengkap dan ordinal membedakan overload. Jumlah statis tidak sama dengan frekuensi runtime. Ekspansi callback dan batas antar-fungsi diperiksa terpisah. ARM otomatis tidak ditambah.

## Uji yang dibekukan

1. Rekonsiliasi seluruh signature dengan klasifikasi, seluruh komponen aplikasi dan registry dengan rute, seluruh sink dengan sumber, pemilik, provenance, hak, tujuan, gerbang terakhir atau ketiadaannya, risiko dan kontrol. Periksa setiap lokasi CP37, termasuk duplikat.
2. Kontrol sintetik tanpa jaringan produksi. UI pada profil sama dan berganti, salin/bagikan ke chooser inert, log exception sintetis, suara Fragment otomatis vs manual, revoke sebelum pengiriman atau fallback, provider/alat uji, IPC PAUSE sah vs ACTIVE ditolak. Periksa nol pengiriman sesudah penolakan di jalur terlindungi. Catat temuan V4 yang berlawanan. Jangan perlakukan pengamatan statis sebagai bukti perangkat.
3. Uji penghilangan satu jalur model, UI, log, draf, web dan perwakilan keluarga lain, termasuk sesudah hash lokal dihitung ulang. Hentikan klaim bila ada anggota terlewat atau kontrol tanpa sasaran.
4. Ulangi dari checkout bersih dan arsip. Verifikasi diff di luar audit kosong dan semua hash. Tidak ada dispatch CI baru untuk harness di luar workflow.

## Percobaan awal
ASM bawaan JDK 17 pertama menolak atribut permitted subclass. Visitor eksplisit hanya mencatat nama turunan. Resource R tanpa atribut SourceFile dan inline Comparisons membutuhkan pemetaan AGP/kelas pembungkus. Kelas tanpa metode tidak memiliki call site. Validasi berlanjut setelah koreksi ekstraktor. Build release offline tanpa APK berhasil, 35 tugas.
