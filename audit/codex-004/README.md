# WO-ASU-CODEX-004 · aSu

Cabang `codex/asu-takeover-001` · [Draft PR #1](https://github.com/zuk82/misc-dat-731/pull/1) menuju `development/executor2-stage-e`. Status PARTIAL · REMEDIATION_REQUIRED · NOT_AUTHORIZED. Keputusan akhir milik pemilik proyek.

Awal `23c0f33d32524c219c70068d3694fac046c6de29`. Kandidat `a6cf4d1a973367edd1b0d1340a0cba58cf51a448`. [Validasi](validation.json) · [status](status.tsv) · [register](acceptance.tsv) · [Actions #20](https://github.com/zuk82/misc-dat-731/actions/runs/52039489261). Commit handoff hanya mengubah direktori audit ini dan docs/NEXT_ACTION.md. SHA akhir tersedia dari riwayat cabang dan PR.

## Perubahan dan batas jaminan

**CP-08.** Sebelumnya clear dan advanceStage mengosongkan checkpoint. Antrean, resume, persetujuan dan callback memakai ManagedPlan yang menganggap nilai kosong sebagai tugas mandiri. Sekarang jalur tersebut menyimpan `retired:v1` melalui CAS. Marker tidak ikut pemindaian rantai dan tidak memberi izin berjalan walau D hilang. Bukti sukses tetap tertutup untuk pemeriksaan terminal. Untuk baris kosong pada aplikasi Android, adanya reservasi D berdasarkan taskId saja memblokir eksekusi meski createdAt berbeda. Tidak ada pemindahan pemilik ke profil aktif. Room 18 dan D 7 tetap. Baris lama yang kehilangan kedua bukti tetap tidak dapat dibedakan dari tugas mandiri. Fungsi DAO tingkat rendah clearStageChainState masih tersedia untuk simulasi konflik, jangan gunakan untuk pensiun produksi.

Planner mengambil scope sesi saat masuk dan memeriksa ulang pada batas pengiriman, hasil dan kelanjutan. Pergantian sesi sesudah efek dapat menghasilkan RESULT_UNKNOWN. Belum ada transaksi bersama OS, Room dan D. Audit lanjutan diperlukan untuk pergantian sesi sebelum persetujuan, persis saat pengiriman eksternal dan setelah proses mati.

**CP-09.** ChatFragment dan AsuChatOrchestrator memakai interpretasi lokal yang sama. Draf sementara dibatasi profil, sesi, generasi dan 15 menit sejak interaksi draf terakhir. Label tidak masuk riwayat chat umum. Draf tidak dipulihkan setelah proses mati. Perintah /agenda dan /cek-teks tetap tersedia. Draf menghasilkan permintaan ke TwoBrainRouter dan pemecah lokal yang sudah ada. Prioritas standar 3/5, penting 5/5, bisa nanti 1/5. Semua hasil bersifat saran.

Contoh yang diuji di jalur chat produksi

1. “Bantu susun agenda. Waktu 50 menit, belajar wajib 20 menit dan lari 25 menit.”
2. “Sisa waktu 30 menit” menunda lari.
3. “Jangan buat jadwal, mana yang paling penting?” memberikan peringkat.

DraftConversationTest juga menguji koreksi, penambahan, penghapusan, perbandingan dua tujuan, konflik dan pembatalan. Interpretasi berbasis pola bahasa dan struktur durasi, belum mencakup semua bahasa bebas. Pisahkan tugas dengan koma. Saran teks dengan awalan “Mohon” hanya templat sederhana. Draf eksplisit tidak mengisi konteks revisi alami. Uji lanjutan perlu mencakup negasi bertingkat dan percakapan tanpa konteks.

**CP-10.** Aktivitas menyediakan Jeda dan Stop darurat dengan pesan live region. Kontrol memeriksa akses planner, antrean, pemulihan, konsultasi lokal, mode dan policy ActionExecutor. Jeda menahan langkah yang belum dikirim. Akhiri jeda dengan sesi yang sama, periksa izin lalu lanjutkan tugas yang memenuhi syarat. Stop juga meminta OFF dan menahan baris lama menurut waktu pembuatan. Membuka kembali akses memerlukan tindakan terpisah. Tombol tidak mengulang efek dan tidak menjamin pembatalan efek yang sudah dikirim. Pembatalan spesifik tetap memakai TaskUiActions.

Keterbatasan meliputi perubahan jam perangkat, proses mati saat menyimpan kontrol, persaingan antara pemeriksaan dan efek, task grants serta jalur langsung di luar executor. Jeda dapat menghapus persetujuan yang perlu diminta ulang. Belum ada jaminan universal untuk seluruh adapter, pemanggilan model yang sedang berjalan, antrean anak, atau pemulihan otomatis sesudah perubahan sesi. Uji TalkBack, rotasi, sentuh, tema, latar belakang dan perangkat fisik belum lengkap.

**Planner → D → E1.** BoardPipeline menggolongkan permintaan publikasi dengan GoalCoveragePolicy lalu memasukkan JSON rencana buatan tes ke parser produksi. Adapter uji hanya menerima klik berlabel pada board. Tes JVM memakai keadaan simulasi. BoardDeviceTest memakai Activity debug non-ekspor, tombol performClick dan pembacaan TextView dari thread UI. Tidak ada publikasi jaringan. Jalur ini menguji planner, penilaian hasil, penyimpanan D, Room, pembacaan konteks dan pencabutan. Pembangkitan rencana model, dialog izin OS, injeksi sentuhan dan layanan Accessibility pihak ketiga masih di luar bukti. Enam restart terpisah menguji batas publikasi dan remediasi. Interupsi selama klik board belum diuji.

**CP-11.** Register menautkan 102 kriteria berdasarkan pasangan dokumen dan ID, 20 konflik, 12 kebutuhan verifikasi dan 8 jalur dari R4 `b8558389f1f1722a560e249996ba7b3378e818f6`, berkas 04–07 di audit/master-integration-001. related_suite adalah petunjuk bukti komponen. PARTIAL menandai kesenjangan atau bukti tidak langsung. NOT_EXECUTED berarti penerimaan spesifik belum diuji. Tidak ada persetujuan massal atas keputusan R4.

## Reproduksi

Baca main:AGENTS.md. Gunakan JDK 17, SDK 34, Gradle 8.7 dan kunci debug sementara sesuai workflow. Jalankan dari akar checkout.

```sh
git fetch origin refs/heads/codex/asu-takeover-001
git diff --exit-code a6cf4d1 FETCH_HEAD -- . ':!audit/codex-004' ':!docs/NEXT_ACTION.md'
./gradlew :app:testDebugUnitTest :discovery:testDebugUnitTest
python3 tools/ci-summary.py
./gradlew :app:assembleDebug :app:compileReleaseKotlin :app:assembleDebugAndroidTest :app:lintDebug
```

Pada runner GitHub khusus dengan KVM gunakan tools/hosted-emulator.sh. Jangan jalankan fixture di perangkat pribadi. Jika pemulihan perlu dibatalkan, hentikan distribusi debug, pertahankan marker retired dan pengikatan D, lalu buat commit korektif pada cabang kerja. Hindari pengembalian ke pembaca yang menganggap marker sebagai korupsi.

## Langkah penerus

Uji stop dan pergantian sesi dengan penghalang sinkronisasi di antara persetujuan dan efek nyata. Matikan proses saat hasil board tertunda, lalu pastikan pemulihan tidak mengirim ulang dan tidak memproyeksikan hasil lama. Audit adapter langsung satu per satu. Pemilik perlu memutuskan kebijakan karantina baris lama tanpa kedua bukti, default mode dan prosedur uji fisik.

## Hasil lokal

Kandidat a6cf4d1 lulus 2.396 uji aplikasi dan 293 discovery. Total 2.689 kasus, 232 kelas, tanpa error, gagal atau skip. Baseline WO-003 mencatat 2.671 kasus, 229 kelas. Jumlah kasus setiap kelas lama dipertahankan atau bertambah. Discovery menggunakan cache hasil sukses dalam sesi ini. Pengujian penuh dijalankan ulang setelah dua proses menulis laporan XML pada direktori yang sama. Jalankan pengujian terarah dan penuh secara berurutan.

Kompilasi release, APK instrumentasi dan APK debug lokal lulus. Lint 0 error dan 317 peringatan dibanding 311 sebelumnya. Peringatan baru mencakup teks board, label kontrol dan penyimpanan sinkron yang diperlukan untuk mengecek keberhasilan perubahan status. APK lokal berukuran 32.832.596 byte, diverifikasi apksigner v2. Lihat validation.json untuk SHA-256. APK lokal dan paket XML difasilitasi lewat workspace pemilik. Git menyimpan sumber dan bukti ringkas.

[Job restart](https://github.com/zuk82/misc-dat-731/actions/runs/52039489261/job/160904624266) lulus pada emulator API 33 x86_64. [Cuplikan log](restart.txt) memuat enam PID restart dan satu tes BoardDeviceTest yang menjalankan sepuluh skenario berurutan. Baris OK berulang akibat tee dan grep. Skenario board meliputi sukses, tanpa efek, hasil salah, hasil tertunda, pembatalan, layar tidak tersedia, penolakan adapter, memori nonaktif, penghapusan dan rotasi sesi. Pada jalur sukses, uji menolak callback ganda, memeriksa jumlah klik setelah resume, memeriksa pemanggilan kembali konteks dan menguji pencabutan atau penghapusan.

[Ringkasan CI per kelas](ci-summary.json) cocok byte demi byte dengan hasil lokal. ZIP artefak 17948162160 cocok dengan digest GitHub. Batas retensi tersedia di validation.json. Detail XML lokal disanitasi dengan menghapus nama host, properti, stdout dan stderr.

[Job build](https://github.com/zuk82/misc-dat-731/actions/runs/52039489261/job/160904624609) lulus termasuk lint dan kompilasi release. Satu run digunakan. [Artefak APK CI](https://github.com/zuk82/misc-dat-731/actions/runs/52039489261/artifacts/17948730537) tersedia hingga 30 Desember 2026 01.53 UTC. Digest ZIP cocok. APK di dalamnya lulus apksigner v2, 31.739.052 byte, SHA-256 `91776f2092e159dd0a5ad7b2c1897097986aa1aa2b19807139d152e5ace79b09`. Biner debug lokal dan CI menggunakan kunci berbeda. Gunakan satu varian secara konsisten di emulator terisolasi.
