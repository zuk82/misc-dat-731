# WO-ASU-CODEX-030-R4 · Pemulihan hasil saat transaksi bertumpang tindih

**ASU-R4-OUTER-34** · Status READY_FOR_INDEPENDENT_AUDIT_LOCAL · CI R4 **NOT_EXECUTED**

Pada sumber #85, 21 dari 56 kondisi di luar mode penahanan kehilangan hasil sah. Pada R4, seluruh 56 memenuhi kontrak kanal. Pada kedelapan ulangan inti, setiap kanal wajib yang sebelumnya kehilangan hasil kini menerimanya tepat sekali. Empat kondisi penahanan diuji terpisah. Dari 34 kriteria wajib, hasilnya **34 PASS, 0 FAIL, 0 PARTIAL, 0 NOT_VERIFIED**. Seluruh 60 variasi memenuhi kontraknya. Kedua backlog tetap NOT_VERIFIED dan dihitung terpisah. Penerimaan memerlukan audit independen dan keputusan Owner.

Kode verifikasi ditemukan pada awal dan akhir WO. Ketiga lampiran cocok dengan SHA-256 pada byte UTF-8 asli, tanpa normalisasi. R4-01 sampai R4-34 dan BL-01 serta BL-02 unik. Lihat INPUT.sha256 dan FREEZE.md.

## Bukti masalah dan perbaikan

Sebelum perubahan, [ManagedPlan.publish](https://github.com/zuk82/misc-dat-731/blob/ecf371ee47a27104df3fed9cba1087b235de3a39/app/src/main/kotlin/com/example/asu/chat/ManagedPlan.kt#L48) memanggil advanceStage di transaksi Room. INSERT anak diikuti baca CAS lalu UPDATE induk. Setiap SQL membatalkan interval lama, tetapi awaitWriters dapat kembali di sela kedua mutasi. A sudah ditutup. Validasi terakhir dapat mengambil interval terlalu awal dan kehilangan hasil ketika UPDATE induk membatalkannya. Status SUCCEEDED saja tidak dihitung sebagai penerimaan isi. Rollback data B juga tidak menghidupkan interval lama.

Pada commit1, waktu berikut diukur dalam milidetik dari awal masing-masing kasus. Angka ini menunjukkan urutan. Beban proses, pemanasan JVM dan waktu awal berbeda.

| Peristiwa | #85 | R4 |
|---|---:|---:|
| INSERT anak B | 109,140 | 219,813 |
| Take Chat pertama kosong | 117,576 | 227,883 |
| Masuk validasi Chat terakhir | 117,730 | 232,048 |
| UPDATE induk B | 118,011 | 229,544 |
| Akhir fisik transaksi luar | 119,476 | 231,897 |
| Take Chat kedua | 122,933 kosong | 259,909 sah |

Pada contoh R4 ini, validasi terakhir masuk 151 mikrodetik sesudah akhir fisik. Pada contoh #85, validasi sudah masuk 281 mikrodetik sebelum UPDATE. Baca balik menunjukkan anak baru dan induk retired sesudah commit, induk asli dan anak absen sesudah rollback. Pengujian memeriksa snapshot dan sumber A, generasi hak, klaim, isi, pemilik serta sesi. Ada satu penutupan lengkap atau satu klaim parsial pada tahap yang memenuhi syarat. Pemulihan tidak membuka A, melanjutkan eksekusi B atau membuat pencarian baru.

### Perubahan produksi

Hanya tiga berkas berubah di app/src/main/kotlin/com/example/asu. Identitas isi terdapat di FIRST.sha256.

1. **memory/SearchWrites.kt** menyimpan penulis pada helper stabil dan thread transaksi. Pembungkus database dapat dibuat ulang. Mutasi pertama memeriksa inTransaction ketika statement dijalankan dan mendaftar sebelum SQL. Cabang execSQL, insert, update, delete serta tiga execute tetap membatalkan per statement. Autocommit tetap selesai per statement. End anak atau setTransactionSuccessful tidak melepas tanda. Sesudah delegate kembali, inTransaction pada thread itu membedakan akhir luar. Exception menandai kegagalan. Bila induk masih aktif, tanda tetap ada sampai akhir induk.
2. **core/SearchPublication.kt** memperbarui penghitung transaksi, interval statement, generasi hak dan tanda kegagalan dalam satu CAS. Penambahan atau pelepasan transaksi mempertahankan identitas interval yang dilihat MultiStepPlanner. Sinyal kelompok dibuat saat mulai sibuk dan diselesaikan sesudah CAS terakhir. Sinyal ini tidak mempunyai Job induk. Satu penunggu dapat dibatalkan tanpa menghilangkan notifikasi untuk yang lain. Kegagalan tetap terlihat oleh penyerahan lama meski akhir terjadi sebelum await.
3. **chat/SearchHandoff.kt** mempertahankan kesempatan pertama. Hanya konflik yang pasti belum diambil memasuki satu anggaran 1.500 ms. Tunggu secara suspensif lalu ambil interval baru sebelum validasi terakhir. Periksa Job, waktu monoton, hak asli, finalisasi dan kedaluwarsa pada jalur yang sesuai sampai take. Tidak ada polling, kesempatan ketiga, pembacaan pada Main atau kunci pengirim yang dibawa ke callback.

Kebenaran penerimaan masih bergantung pada pembacaan transaksi baru, semua sumber unik, kesamaan bukti dan persetujuan penerima. Terjadinya konflik berikutnya, perubahan pendahulu walaupun baris A identik, rotasi sesi, STOP atau putusnya kewenangan dapat menghentikan pengiriman. Sinyal selesai tidak memulihkan hak lama. Perilaku CAS penutupan, kepemilikan parsial, anti-replay dan RESULT_UNKNOWN tetap diuji.

## Uji berpasangan dan biaya

Angka di bawah berasal dari satu pengukuran lokal berpasangan atas 56 kondisi dengan instrumen identik. Ulangan dan penahanan terpisah. Hitungan kanal mencakup take positif yang pengakuannya ambigu. Pemutaran atau tampilan fisik tidak diukur.

| Ukuran | #85 | R4 | Delta |
|---|---:|---:|---:|
| Kondisi sesuai kontrak | 35 | 56 | +21 |
| Take Chat benar | 15 | 35 | +20 |
| Take TTS benar | 2 | 7 | +5 |
| Hasil persisten sesudah buka ulang | 8 | 28 | +20 |
| SELECT global | 3.096 | 3.142 | +46 |
| SELECT di putaran validasi | 228 | 251 | +23 |
| SELECT penyegaran Room | 1.071 | 1.094 | +23 |
| Tulis aplikasi teramati | 712 | 732 | +20 |
| Tulis planner | 680 | 680 | 0 |
| Tulis tabel pesan | 32 | 52 | +20 |
| Aksi web / pencarian / model | 65 / 65 / 8 | 65 / 65 / 8 | 0 |
| Penutupan penuh / klaim parsial | 47 / 8 | 47 / 8 | 0 |
| Proyeksi persisten / SQL Main | 0 / 0 | 0 / 0 | 0 |

Koordinasi menggunakan memori dan pemeriksaan sesi, tambahan langsung 0 SELECT dan 0 tulis. Tambahan validasi terdiri dari 20 baca riwayat, 4 suara dan berkurang 1 baca Chat. Tulis riwayat yang pulih dan penyegaran Room dihitung terpisah. Tidak ada pemindaian baru. Kueri instrumen dan pekerjaan lain dalam jendela global tetap dihitung. Penulisan housekeeping internal Room tidak masuk hitungan tulis aplikasi. Tidak ada kesimpulan percepatan.

Kontrol quiet sama-sama 47 SELECT dan 11 tulis. Pada neutral, 55/12 menjadi 57/13. Pada overlap, 59/12 menjadi 61/13. Di validasi terakhir overlap kandidat, tiga SELECT global dalam jendela mencakup satu baca sumber di transaksi validasi, satu dari pembaca lain dan satu penyegaran. READS.tsv memisahkan thread, transaksi, sumber dan urutan. Maksimum satu pembacaan per sumber unik per putaran.

### Waktu dan ketidakpastian

Waktu mulai di dalam kode tepat sesudah konflik awal. TIMING.tsv menggunakan take kosong pertama sebagai pendekatan yang sedikit lebih awal. Pada longWriter, kandidat kembali tanpa validasi kedua sekitar 1.501 ms setelah take kosong. Penulis selesai kemudian. Pada lateRead, pembatalan terlihat sekitar 1.501 ms, penghalang callback SQL dilepas sekitar 1.602 ms dan pengirim kembali sekitar 1.625 ms. Pada lateTake, penerima yang tertahan sekitar 1.600 ms tidak memperoleh isi. Hak habis pada 1.500 ms. Tidak ada klaim penghentian paksa operasi native. Penundaan pada callback SQL dan listener dibuat oleh pengujian.

Pada commitUnknown, status commit belum diketahui oleh pengirim. Setelah buka ulang ada satu hasil dan satu pemberitahuan kegagalan umum dari postAi. Pada thrown terdapat satu take, nol entri hasil dan satu pemberitahuan umum. Tidak ada percobaan pengiriman ulang. negative, thrown, cancelled dan speechUnknown membuktikan pengambilan saja. Tampilan dan audio tetap UNKNOWN. Uji listener hilang menyimulasikan pengembalian false tanpa take.

## Validasi dan batas

| Pemeriksaan | Hasil lokal pada c2861fe |
|---|---|
| JUnit terarah | 166/166 dari 13 suite |
| Regresi JUnit | 3.161/3.161 dari 322 suite, 0 gagal, 0 error, 0 skip |
| Partisi | app SQLite terisolasi 10, app lain 2.858, discovery 293 |
| Identitas | 3.102 dari #85 cocok persis, tambahan 56 kondisi reguler dan 3 tes koordinasi |
| Semantik | CH23 60/60, CH28 27/27, CH29 27/27, CH30 18/18, R2 12/12, R3 8/8 |
| Kriteria lama lokal | 23 PASS, 0 FAIL, 0 PARTIAL, 0 NOT_VERIFIED dalam cakupan LEGACY.tsv |
| Kontrol negatif | 8/8 perubahan sintetis ditolak, terpisah dari tes positif |
| Penahanan terisolasi | 4/4 pada JUnitCore dan 4/4 pada Gradle dengan patch yang sama |
| Build | APK debug aplikasi dan testboard, secondboard, thirdboard berhasil. Kotlin release, Kotlin instrumentation dan APK instrumentation berhasil |
| Lint debug | 0 error, 268 peringatan. Indeks aturan, tingkat, berkas dan baris identik dengan R3 lokal |

Perbandingan identitas menggunakan SHA-256 dari daftar terurut modul, kelas dan nama metode. Digest 3.102 metode warisan adalah `3a1d7f319322a69bb28832cf67103e60ba0fd1251b5c93d15570775dd819e862`. tools/ci-summary.py memisahkan tambahan R4 dan mempertahankan seluruh pemeriksaan daftar lama. Tidak ada metode lama yang diganti. Tidak ada perubahan di .github/workflows. Hasil 166 terarah dan 56 kondisi yang disaring dari regresi juga diperiksa dari jejak masing-masing. Keduanya tidak menambah jumlah kasus unik.

CH29 menunjukkan 14 penyelesaian yang layak dan nol sukses keliru pada 13 kondisi lain. Seluruh 52 penanda kontrol lama cocok dengan R3 sesudah mengeluarkan dua nilai durasi penantian yang memang diukur lagi. Enam penanda baru menguji akhir transaksi dan pembatalan. Pada 38 kondisi warisan CH30, R2 dan R3, jumlah tulis, web, hasil web dan model tetap per kondisi. Delta SELECT global masing-masing 0, −1 dan +2. Lihat legacy-cost.tsv untuk angka per kasus. Uji kontrol negatif mengubah isi Chat atau suara, menggandakan riwayat, aksi atau web, serta menambah efek, penutupan atau SQL Main pada salinan jejak.

### APK debug LOCAL

`ASU-WO030-R4-LOCAL-debug.apk` berukuran 33.181.080 byte. SHA-256 `1d4d210bf4c77ed5d4112b716360e0528dc967549eac748a85929060c179c28d`. apksigner memverifikasi satu penanda tangan Android Debug dengan skema v2. zipalign 4, CRC, manifest, DEX dan pemeriksaan nama entri kunci lulus. Identitas debug sementara berada di luar checkout dan dibersihkan sesudah build. APK ini terpisah dari ZIP dan Git. Pemeriksaan host tidak membuktikan pemasangan atau perilaku perangkat. Tidak ada build rilis yang didistribusikan.

Sesudah pemulihan sesi Cloud, bukti dan keluaran tes yang sudah selesai dipakai kembali. Cache offline belum lengkap untuk lint serta AndroidX Test. Build menggunakan repositori dependensi proyek dengan konfigurasi jaringan JVM setempat. Kotlin release selesai pada proses sebelumnya dan tercatat UP-TO-DATE pada build akhir. Lihat attempts/build.txt, build.txt dan apk.txt.

### Batas bukti

Probe awal mencatat 11 pasangan registrasi dan akhir termasuk seed pada dua helper, empat autocommit, kedua mode begin, transaksi anak, cache, kegagalan dan pembatalan. Probe pembacaan balik tambahan pada kandidat menunjukkan satu identitas sinyal selama mutasi bertingkat sampai akhir delegate, lalu hitungan nol. Uji sebelum dan sesudah end, kegagalan pemeriksaan dan kegagalan sebelum await menahan penyerahan lama. Tidak ada dukungan untuk transaksi mentah BEGIN/COMMIT, yield, pemindahan thread tanpa konteks Room atau pembungkus di luar jalur yang diuji. Tidak ditemukan pemakaian jalur itu untuk mutasi planner produksi. Penulis berkepanjangan atau transaksi kedua dapat menahan pengiriman secara aman.

S4 awal tetap NOT_VERIFIED untuk netralitas. Varian pengganti sudah diketahui. Pengukuran D1 awal tetap NOT_VERIFIED untuk biaya. Uji baru mengatribusikan baca per transaksi. Jejak percobaan awal, masalah instrumentasi dan perbaikan ada di attempts/. Penahanan R3 lama memblokir keluaran tetapi tetap menandai klaim parsial sebagai retired. Patch hold R4 terpisah mempertahankan klaim tersebut dan memverifikasi kesamaan checkpoint setelah buka ulang. Patch ini tidak disertakan dalam aplikasi.

Cakupan satu proses, Room berkas lokal, adapter sintetis, tanpa provider berbayar. Tidak ada emulator berjalan, perangkat fisik, pemasangan, restart perangkat, reboot, uji audio atau bukti lintas proses untuk R4. Dua backlog berada di BACKLOG.tsv. Perangkat fisik BL-01 dan multiproses BL-02 tetap NOT_VERIFIED. Hasil CI #85 hanya historis. CI WO-030 sudah 3/3, izin baru nol. Tidak ada merge, rilis, perubahan workflow, skema, migrasi, grammar, provider atau hak platform. ACC-01 dan default instalasi baru OFF, V12 dan F-10 milik Owner, WO-031 HOLD.

## Navigasi bukti

Gunakan audit/codex-030/r4 di GitHub atau ZIP. ACCEPTANCE_MATRIX.tsv memetakan baris ke VARIATIONS.tsv, PLAN.tsv dan jejak per kondisi. LEGACY.tsv merekonsiliasi 23 kriteria terpisah. COST.tsv, READS.tsv, TIMING.tsv, legacy-cost.tsv dan R2-cost-vs83.tsv melaporkan biaya. HANDOFF.md, NEXT_ACTION.md, REPRODUCE.md dan ROLLBACK.md memuat langkah dan batas penggunaan. Verifikasi checksum sebelum meneruskan.

* Dasar historis [run #85](https://github.com/zuk82/misc-dat-731/actions/runs/52772790364) di ecf371ee47a27104df3fed9cba1087b235de3a39. Handoff d03e18062ba0f2b15c903861eef94cb389bf7897 hanya menambah bukti dan dokumentasi R3.
* Fixture eb790a46a0aa5444b501674651edf3c1676772c0, produksi [abecafb7392230fbae632c2e41fb9d91ba1ab376](https://github.com/zuk82/misc-dat-731/commit/abecafb7392230fbae632c2e41fb9d91ba1ab376), pohon app/src/main d6546f2071cad478b4cc4860604f6540dc20a4d1.
* Sumber uji akhir [c2861fe74298dedac8a835b9328d5506ff947ad5](https://github.com/zuk82/misc-dat-731/commit/c2861fe74298dedac8a835b9328d5506ff947ad5). Perubahan sesudahnya terbatas pada audit, alat verifikasi lokal dan dokumentasi. Cabang codex/asu-takeover-001, [PR #1](https://github.com/zuk82/misc-dat-731/pull/1) tetap Draft.
