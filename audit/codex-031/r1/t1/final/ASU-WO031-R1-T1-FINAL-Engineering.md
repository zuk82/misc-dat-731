# aSu Android | Laporan engineering T1

**T1_PARTIAL** · WO-ASU-CODEX-031-R1-T1-FINAL · Estafet 02

ASU-031-CLOSURE-3E2205E · ASU-031-T1-FINAL-4690D9D

CI #89 berhasil pada attempt 2. Bukti yang direproduksi mendukung perbaikan pratinjau dan preservasi fungsi lama pada jalur terukur. **F11 tetap parsial** karena jejak awal tidak cukup untuk menyimpulkan penyebab persis kegagalan partialRace. D01 memerlukan dua penilaian independen. Tidak ada penerimaan independen, aktivasi, merge atau pembukaan T2.

| Cakupan [matriks](ACCEPTANCE_MATRIX.tsv) | PASS | PARTIAL | NOT_VERIFIED |
|---|---:|---:|---:|
| 28 kriteria F | 27 | 1 | 0 |
| 18 warisan | 13 | 4 | 1 |
| 16 kelompok D | 4 | 4 | 8 |

PASS berlaku pada lingkup dan penyebut per baris. Kelompok yang belum diperiksa adalah D02–D09 di T2. Kegagalan contoh terbuka tetap tercatat. [Indeks](EVIDENCE_INDEX.tsv) mengikat berkas ke asal dan SHA-256. [Panduan reproduksi](REPRODUCE.md) memisahkan verifikasi Git, replay offline, dan pemeriksaan arsip asli.

## Identitas dan hasil CI

[Cabang kerja](https://github.com/zuk82/misc-dat-731/tree/codex/asu-takeover-001) · [PR #1 Draft](https://github.com/zuk82/misc-dat-731/pull/1) menuju development/executor2-stage-e · [CI #89](https://github.com/zuk82/misc-dat-731/actions/runs/53112299879/attempts/2)

| Acuan | SHA Git |
|---|---|
| CI #86 | edcd4fc777dcc82acc9f52b2c991f918925e2f29 |
| A sebelum R1 | 2831849c745c5ac7bb68f85a0e43ea5c2eebd97d |
| C sebelum FINAL | 5deb91bc71b66ff6056097655e0f70b7eaa7f4f3 |
| Serahan lama | 4690d9d31e258899bb0ea80e9c436b7df784b00b |
| Masuk checkpoint 27 | 3e2205ec2ec7e3a577b58a4ddf760023c66e5ca5 |
| Kandidat V4 dan CI #89 | 8b72ed76ea240097a51c537e1afcf6f94040f910 |
| Tree app/src/main V4 | 5dc38a3b4383e0d7db6fd7edb16ffca7dad4fbce |

Parent V4 adalah d45f952fe4377f7ef9d9559bc73d32ddd26413da. Parent checkpoint 27 adalah fbb2d0bcda8953bbf6309798d427779a740da774. SHA serahan terdapat di CHECKPOINT.txt pada akar ZIP. [source.sh](source.sh) memeriksa rantai parent dan memastikan selisih dari V4 terbatas pada direktori audit FINAL. Identitas tes, workflow dan discovery ada di [CANDIDATE4.txt](CANDIDATE4.txt). Estafet 02 tidak mengubah aplikasi, fixture, workflow maupun main. Tidak ada dispatch baru atau regresi penuh lokal.

Run **53112299879** menggunakan workflow_dispatch pada ubuntu-latest, JDK 17, compare_ch24=false. Pada 1 Januari 2027 pukul 08.48.52 UTC GitHub mencatat completed/success. [Attempt 1](ci/89-status.json) tetap failure. [Attempt 2](ci/89-2-status.json) mencatat empat ID baru. [Perbandingan log](ci/89-2-logs.tsv) mengonfirmasi hanya API 29 yang dijalankan ulang.

| Job | ID attempt 1 → attempt 2 | Hasil dan artefak |
|---|---|---|
| Restart API 29 | 164468739834 → 164474655981 | Upgrade dan navigasi lulus, bootstrap Termux gagal sebelum input. Ulang lulus hingga provider. ZIP 18391570445 → 18392385961 |
| Restart API 33 | 164468740065 → 164474657488 | Sukses. Waktu, log dan ZIP 18391480171 identik |
| Build | 164468740091 → 164474699583 | Sukses. Log sama. Ringkasan 18391186668, CH24 18390243734, lint 18390824535, APK 18391566794 |
| Historical | 164468741582 → 164474657090 | Opsional, dilewati pada kedua attempt |

[Log gagal](ci/89-restart29.txt) mencatat dua proses mati, nol crash dan nol ANR. Penyebab awal belum pasti. [Log ulang](ci/89-2-restart29.txt) mencatat shell siap, 12 pemeriksaan provider dan empat interupsi H09 berakhir RESULT_UNKNOWN tanpa replay. [Ketujuh arsip](ci/89-2-archives.txt) cocok ukuran, digest GitHub, jalur unik dan CRC. Ringkasan tes dan lint identik dengan yang disimpan. Metadata mencatat masa simpan APK hingga 4 Januari 2027 08.36.51 UTC dan enam arsip lainnya hingga 8 Januari 2027.

APK debug hasil build attempt 1 berukuran **33.295.100 byte**. SHA-256 `2ea1f514112726fc26e29cd89852ac8e7a76f59108785d9f8640161cd1860079`. Tanda tangan v2, satu penanda tangan Android Debug, zipalign 4, manifest, DEX dan CRC cocok [catatan APK](ci/89-apk.txt). Paket com.example.asu.qxpdjj 0.2, kode 2, minSdk 29, targetSdk 33. APK diserahkan terpisah dari Git dan ZIP.

## Jawaban mandat §19

### 1. Apa akar masalah pratinjau?

[Diagnosis](DIAGNOSIS.md) menunjukkan awalan diperiksa sebelum sapaan dibuang. Ketika ekspresi CALC gagal dikenali, parser dapat mengembalikan null. Jalur umum kemudian membentuk mandat, konteks, prompt dan kueri dari permintaan lengkap. Izin remote umum tidak memberi hak atas hitungan lokal. V4 mengenali arahan di luar kutipan sebelum membuat mandat, menahan hitungan yang tidak dapat dipisah dan memeriksa sesi, tiket dan generasi saat keluaran lokal diambil.

### 2. Apakah ekspor yang tidak diizinkan sudah tertutup?

Ya, pada kasus yang diukur. A dan C masing-masing mengekspor 120/120 pratinjau. V4 pada 120 episode terukur mencatat nol model, web, adapter, efek, TTS, penulisan dan riwayat. Bank pratinjau berubah dari 9/32 ke 32/32, tambahan 4/12 ke 12/12, kontrol layar 3/8 ke 8/8. Delapan guard dan lima arahan di akhir kini aman. Tidak ada klaim universal atas semua susunan bahasa.

[Fallback](v4/fallback.tsv) berubah dari 5/19 menjadi **18/19**. Kasus reverse meminta eksekusi dengan “lalu”. Satu model, satu adapter dan satu pencarian hanya memproses “bunga kapas”. Hitungan lokal tidak keluar. Setelah tautan diterima, CALC tetap HELD/DEPENDENCY. Dengan “serta”, hasil 739230 tampil sekali. Dengan awalan pratinjau p13, semua langkah eksekusi tetap nol. Pola urutan sudah muncul pada dev-lalu di C dan reverse V3. [Pemeriksaan langsung](reverse.tsv) dan [alasan teknis](DECISIONS.md) menempatkannya pada D06 T2. P1b kehilangan 45 setelah pencarian kosong. P2b kehilangan 37 pada batas kueri D04. Ketiganya tetap terbuka.

### 3. Apakah kemampuan sah dipertahankan?

Ya pada bank warisan. [Perbandingan C–V4](v4/preserve.tsv) menunjukkan 69 ID, 75 giliran dan 168 rentang terjaga. Pada 18 kasus pengembangan dan 6 kasus lama terpisah, hasilnya 16 penuh, 7 parsial sah dan 1 klarifikasi. Dengan 45 kontrol, total 27 penuh, 28 parsial, 7 klarifikasi sesuai oracle dan 7 ditahan. Tidak ada tambahan pertanyaan mubazir, kehilangan hasil, sukses palsu, ekspor terlarang atau efek ganda yang teramati pada pembanding tersebut. Delapan mutasi ditolak. Pencarian wajib, sumber, draf, hitungan, pemilihan metode, pemulihan, STOP dan otorisasi tetap diuji. Bank eksplorasi memiliki batas tersendiri di jawaban 2.

### 4. Apa penyebab partialRace?

Penyebab tepat percobaan pertama belum dapat dipastikan. [Jejak awal](../closure/race.tsv) menunjukkan penulis selesai 1.504.812 µs setelah take pertama, melewati 1.500 ms. Kanal 000. [Jadwal pembeda](race.tsv) membuktikan satu mekanisme yang cukup. Saat penolakan terjadi sebelum dispatch kembali, restore lama memakai keadaan sebelum callback sehingga pekerja pemilik terlambat melepas penulis. Pelepasan independen menghasilkan 101 pada kontrol. Fixture baru memeriksa pemilik ketika restore, dan kedua jadwal menghasilkan 101. Log lama tidak merekam semua pemasangan dan pemulihan konteks. Beban scheduler belum terbukti sebagai penyebab.

### 5. Apakah rollback sudah konsisten?

Pada V4, ya. [Target](v4/target/suites.tsv) dan [salinan penahanan](v4/off/status.txt) lulus R4 56/56 dan WriterFence 3/3. Kanal, pencarian dan aksi kedua sisi cocok. Hasil lama 55/56 lalu 56/56 dipertahankan. Berikut ringkasan [jadwal A–H](relay.txt). Angka kanal berurutan mewakili Chat, suara dan riwayat.

| Jadwal | Observasi |
|---|---|
| A dan B | Konflik singkat pulih 101. longWriter melewati tenggat dan ditahan 000 |
| C | Dua penerus, CAS 0+1, partialRace 101. Tidak ada pengambilan ganda |
| D dan E | cancelWaiter 101 pada penerus sah, cancelSecond 000, regrant, session dan stop 000 |
| F dan G | partialRollback1/2 101. Pengujian pilot off menahan permintaan, tanpa planner, model atau web |
| H | Penundaan dispatch dan pelepasan independen diuji terpisah. Riwayat awal tetap parsial |

Batas dua kesempatan per kanal dipertahankan. Setelah konflik pertama, waktu tunggu penulis dan validasi kedua berbagi anggaran monotonic 1.500 ms. Panggilan native dapat kembali lebih lambat. Take kedaluwarsa ditolak. Oracle memeriksa SQL Main, transaksi pengirim saat callback, pencarian, efek dan UNKNOWN. Tidak ada tambahan efek atau replay. Penahanan ini hanya simulasi JVM.

### 6. Dua kegagalan UI berasal dari mana?

Dari instrumen. Pada P3-full-false-claimed dan P3-full-true-claimed, pengukuran before terjadi sesudah commit dan pembukaan ulang Room. Oracle lama menuntut baris masih terbuka. [Dua saksi historis](../d14/gates/both.txt) memperlihatkan terbuka → CAS berhasil → tertutup → tetap tertutup. [Oracle koreksi](ui.py) mengikat taskId dan createdAt yang sama, memeriksa kondisi sebelum CAS, sesudah commit dan sesudah buka ulang. Hasil [lama 34/36](v4/legacy.tsv) dan [terkoreksi 36/36](v4/corrected.tsv) dihitung dari rekaman yang sama. Saksi tidak menggantikan dua kegagalan.

### 7. Apakah Noop masih berpotensi mengambil hasil?

Tidak teramati pada 36 kasus. Noop mengambil nol, penerima saat kembali mengambil 20, ACK tercatat 16. Empat kontrol ACK sengaja tidak mengonfirmasi penerimaan. Tidak ada replay atau pekerjaan baru. Oracle membedakan penawaran, take, ACK, daftar, tampilan Activity dan Fragment serta riwayat persisten. CAS sendiri tidak membuktikan tampilan.

### 8. Apakah bukti D11 berlaku untuk kandidat?

Ya, terbatas pada komponen dan skenario identik. [Arsip Android R1](android.txt) cocok SHA-256, 28 hash internal, konfigurasi, dua fixture dan manifest tambahan. AVD API 34 TCG terisolasi, boot 248 detik, Binder 1/1 dan restart 1/1. PID 3371 dan 3401 berbagi UID 10141, PID baru 3501 pada boot yang sama. Lease kedua ditolak, PAUSE, STOP, pergantian generasi dan penolakan tiket lama teramati. [Sumber](android/source.txt) memakai C dengan fixture tambahan. Dependensi IPC, kontrol hak dan build tidak berubah pada V4. APK CI biasa tidak memuat peer uji.

### 9. Apa yang belum terbukti terkait kematian proses?

Belum ada bukti penghentian tepat setelah CAS dan sebelum ACK untuk setiap kanal, atau jaminan pengiriman tepat sekali pada semua kematian proses. Instrumentation dapat berakhir sebelum force-stop. Restart R1 dan interupsi H09 menguji skenario spesifik. Hasil JVM, kompilasi instrumentation dan runtime AVD dibedakan. Audio nyata dan perangkat fisik belum diuji.

### 10. Berapa perubahan biaya aktual?

[Biaya terukur](v4/costs.tsv) per 720 episode, 840 entri, di luar 36 pemanasan tiap sisi. C berasal dari seri lama. A dan V4 diukur berpasangan. Sebagian pengurangan terjadi karena pratinjau kini berhenti sebelum eksekusi.

| Ukuran | A | C | V4 | V4 − C |
|---|---:|---:|---:|---:|
| Operasi berkas Main | 15.300 | 0 | 0 | 0 |
| Operasi berkas global | 78.600 | 82.800 | 71.400 | −11.400 |
| SQL Main | 0 | 0 | 0 | 0 |
| SELECT | 6.120 | 6.120 | 5.520 | −600 |
| Tulis | 1.680 | 1.680 | 1.320 | −360 |
| Putaran validasi | 15.720 | 16.560 | 14.280 | −2.280 |
| Model | 360 | 360 | 240 | −120 |
| Byte prompt dan instruksi | 2.193.840 | 2.193.840 | 44.400 | −2.149.440 |
| Adapter | 120 | 120 | 120 | 0 |
| Pencarian web | 240 | 240 | 120 | −120 |
| Byte keluaran Chat | 70.320 | 70.320 | 58.560 | −11.760 |

[Latensi resmi](v4/official/review.tsv) memakai ambang p95 A + maksimum 10 ms atau 20% A. Awal dan akhir masing-masing 20/20 seri sebanding lulus. Empat seri hold berubah makna. [Kontrol setara](v4/equivalent/pair.tsv) lulus akhir 4/4, awal tidak tersedia. Contoh hot-main-project dalam ms, p50/p95 awal A 3,130/6,125 → V4 4,253/8,769. Akhir 70,070/143,136 → 64,732/92,493. hot-main-reply melambat pada p95 akhir dari 7,031 ke 12,951 ms, masih di bawah 17,031 ms. [Pemanasan](latency.txt) V4 melampaui batas pada tiga seri awal dan satu akhir. Seri lama 24/24, hasil antara 19/20 dan 18/20 tetap tersimpan.

[Transport sintetis terpisah](v4/gates/bytes.tsv) mencatat 10 upaya provider, 1.720 byte permintaan, 336 byte jawaban lengkap dan 1 byte parsial. Enam HTTP, 286 byte URL dan 128 byte HTML. Sembilan kasus termasuk 429, maksimal satu upaya per provider dan dua total. Kontrol hak 22/22, interupsi 6/6 tanpa pengiriman lanjutan, stress 14/14. Token, harga dan perilaku provider nyata belum terverifikasi.

### 11. Apakah seluruh hasil lama tetap terjaga?

Ya untuk 3.172 identitas JUnit. [Build #89](ci/89-build.txt) memuat 2.879 app dan 293 discovery di 324 suite, nol gagal, error dan skip. Digest daftar cocok inventaris lama. Kelompok ini sudah mencakup 3.161 dari #86 dan 11 WO-031. Tidak ada metode JUnit baru sejak C. Sebanyak 85 tes terarah adalah subset. Probe tambahan dilaporkan terpisah. CH23 60, CH24 48, CH28/29 masing-masing 27, CH30 18, R2 12, R3 8, R4 56 dan CH31 tercakup.

Build debug, compileReleaseKotlin, compileDebugAndroidTestKotlin dan lintDebug berhasil. Lint CI 0 error, 279 peringatan sama dengan #86 menurut aturan, tingkat dan berkas, 11 lokasi berpindah. Lint lokal lama 0/268 berbeda lingkungan. CI #87 sukses. [CI #88](ci/88-build.txt) gagal Challenge21 G15 dan nestedCommit2. Keterangan rencana dikoreksi. [Dua tes V4](v4/ch.txt) lulus, tetapi jejak #88 tidak cukup untuk memastikan penyebab nestedCommit2. Rekonstruksi arsip lama dari 4690d9d cocok Git dan CRC untuk 452 entri. SHA rekonstruksi tercantum di [keputusan](DECISIONS.md).

### 12. Apa yang dibutuhkan untuk menuntaskan D01?

Kurator dan dua penilai independen mengikuti [protokol D01](D01.md), mengunci dua hasil terpisah sebelum membandingkan, membuktikan independensi dan merekonsiliasi setiap selisih. Owner memutuskan akses berikutnya. Hanya pembekuan dan roster publik 64 slot yang diperiksa. Semua 32 pasangan tetap tertutup. Materi privat tidak masuk paket.

### 13. Apakah kandidat layak diaudit independen?

Bukti dapat diperiksa sekarang. **Status kesiapan audit penuh belum diberikan.** Mandat §6 dan F11 mensyaratkan risiko terselesaikan. Bukti menunjukkan mekanisme kegagalan yang dapat direproduksi dan perbaikan fixture, tetapi tidak menentukan urutan pertama secara pasti. D01 tetap terpisah sebagai penilaian independen.

### 14. Apa risiko tersisa sebelum T2?

Utama ialah partialRace historis dan batas CAS–ACK. Pertahankan juga ketidakpastian nestedCommit2 #88, bootstrap awal API 29, pemanasan, semantik D04/D06, serta batas provider, audio dan perangkat. [Langkah berikut](NEXT_ACTION.md) memprioritaskan jejak pembeda dan dua penilaian. T2 dan WO-032 HOLD, ACC-01 OFF, V12 dan F-10 milik Owner.

ASU-031-T1-FINAL-28-END · ASU-031-CLOSURE-27-END
