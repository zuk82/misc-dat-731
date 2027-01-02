# WO-ASU-CODEX-031-R2-1 · Rekonsiliasi engineering

**R2_1_PARTIAL** · Kandidat tetap ditahan. Jalankan [reproduksi](REPRODUCE.md) dan baca [matriks](ASU-WO031-R2-1-ACCEPTANCE.tsv) sebelum memakai ringkasan. Bukti historis dan hasil kandidat dipisah. Seluruh pengukuran jaringan di sini memakai data sintetis dan tujuan tiruan.

## Identitas dan ruang perubahan

|Objek|Git SHA|
|---|---|
|Produksi V4 dan CI #89 attempt 2|8b72ed76ea240097a51c537e1afcf6f94040f910|
|Tree V4|5dc38a3b4383e0d7db6fd7edb16ffca7dad4fbce|
|CP30|526883c0a3ce4442e86a57b46a0292055b7c8d53|
|CP41|cb566810228d1132eaaba6a4a7683187b9ee0fbd|
|CP47|a5a945de8c9d88d0a9bc6b06c655b85309128d1a|
|Produksi terakhir|057a52e9ad8362a0d36e00f17d929a86715736ba|
|Tree app/src/main|93e19f6b0a49f2d0dff2afeec3f77595f460d90d|
|Tes app/src/test|139c6a5fea1264da1d19b4eb75f93bbbe673740d|
|CP57, sumber #92|c8c8a63a9b3315a65fdbc7fcdeecfacdf1a7a44b|
|Pemeriksa R3 sesudah #92|9fa3c057c74457ab815e04499b592466494e7eb2|
|CP58, bukti pra-paket|98592d258d9ad2f691745b7e814b162347a20128|
|main terverifikasi|16182d3eb13f8f624b888010059ce021ef139f11|

CP47.txt mencatat pemeriksaan closure termasuk 651 baris, 268 disposisi callback, 19 komponen, mutasi dan 3.172 metode. CP48 membekukan N1–N12 serta pembanding terpisah. Kebijakan disjoint CAS sudah di kontrak penyerahan CP47. Detail implementasi pemeriksa R3 kandidat dibuat setelah kegagalan #92. CHECKPOINTS.tsv mencantumkan commit sebelum checkpoint dan SHA produksi masing-masing. remote-through58.txt mencatat push yang telah dicocokkan. Hash CP59 berasal dari Git dan DELIVERY.txt di samping arsip agar tidak ada referensi diri. SHA I35 mengikat basis pemeriksaan CP58, verifikasi pengiriman mencakup CP59.

[Diff](ASU-WO031-R2-1-PRODUCTION-DIFF.tsv) menghubungkan 62 file produksi, 15 file tes dan tool ringkasan dengan blob lama, blob baru, SHA-256 dan commit. Tidak ada perubahan workflow, manifest, izin, schema, migrasi, konfigurasi repo atau fitur OFF. AppDatabase tetap versi 18. Tanda tangan lokal hanya untuk build uji. Tidak ada pemasangan pada HP Owner.

## Implementasi dan batas bukti

### Profil, penerima dan log

- 8b78832 dan 29c9554 membawa MessageBinding dari pesan ke callback. Adapter memeriksa posisi, kepemilikan item, isi dan epoch, lalu melepas callback ketika recycle. Fragment memeriksa tiket di sink. Regrant tidak memulihkan epoch. Hasil rows.txt pada V4 5/6 gagal lalu kandidat 6/6 berhasil. recheck57.txt mencakup EXTRA_TEXT dalam chooser, clipboard, TTS manual, voice jaringan, IPC dan dua salinan crash. Tidak ada klaim aplikasi lain menerima isi.
- O4 dan O5 memisahkan hak menyimpan, menampilkan, memakai ulang, mengekspor dan bertindak. [Matriks penerima](ASU-WO031-R2-1-AUTHORITY.tsv) memuat 20 alat dan 18 jalur lain. Kolom statis CP47 berasal dari baseline/tools.tsv dan inventaris R2-0. ON/OFF menguji ModeGate. Jalur OFF menahan eksekusi. Tidak menjalankan efek berbahaya untuk membuktikan sisi ON. Pemanggilan melalui notifikasi, PendingIntent, approval, binder, Activity, TTS, helper Accessibility dan Termux memiliki derajat bukti berbeda. Tidak semua 268 callback diuji ulang secara dinamis.
- 62d285c mengalihkan pencatatan langsung ke DiagnosticLog dan StructuredErrorLogger, mengganti penyimpanan pesan, stack dan identitas mentah dengan metadata teknis. CrashLogger menulis laporan minimal ke dua lokasi. Biayanya riwayat detail crash berkurang. V4 memiliki marker dalam dua salinan dan Throwable di log. Kini 0/2 salinan mengandung marker. Jalur pemasangan handler diuji secara terbatas. Handler sebelumnya dan crash nyata sistem belum diverifikasi.

### AC04 dan AC05

- 0ed00f9 memeriksa TurnModality sebelum pintu draf, aturan, shortcut dan provider. Teks kutipan dipisahkan dari instruksi. Negasi, informasi, simulasi dan rencana dibedakan pada grammar T1. Periksa R04–07, N3/N4, dua UI dan mixed. R04 dan R06 V4 sebelumnya masing-masing memanggil model serta web pada dua UI. Empat panggilan ini sekarang nihil. R08 melalui dua UI tetap memberi 71 dan draf, tanpa kirim. Uji tidak mengamati semua penulisan yang mungkin dilakukan Android.
- 90af751, 3624840 dan e6d10ec memisahkan hitungan dan topik pada GoalFrame, ConversationClauses, ClauseSearch dan OnlineProjection. Kueri harus cocok dengan potongan sumber dan grammar yang didukung. Jalur campuran menonaktifkan history, memori dan dokumen untuk kueri tersebut. Topik lanjutan memakai satu nilai publik dalam RAM dengan owner, revisi, epoch, daftar tujuan dan hak history. Tidak ada TTL atau tabel baru. Data observasi, keluaran alat dan tanggapan provider tidak otomatis menjadi mandat.
- baseline/transport.tsv menunjukkan 11 baris post/web dengan marker pada V4, termasuk R01, R03 dan R09. Kandidat akhir mengukur 26 skenario post, 14 web dan 4 urlcontrol. Total 20+12+4 POST dan 8+6 URL aktual di fetcher tiruan. public-bodies.json menyimpan lima payload sintetis unik tanpa kunci atau header. Setiap SHA di wire57.jsonl dihubungkan kembali ke byte UTF-8. Dua digest system statis. Tidak terdeteksi marker pada kandidat. Double terpisah dari serializer. Enam pengiriman tambahan ProjectionWireR21Test mencakup angka publik, lanjutan sah serta pergantian hak. Header dinamis, lapisan OS dan semua kemungkinan bentuk bahasa tidak sepenuhnya diverifikasi. Pengenalan topik publik masih memakai aturan leksikal. Belum ada bukti hak per fragmen untuk setiap masukan bebas.
- Bukti awal dipertahankan di CP51-post, CP51-b, wire-first, withheld-first dan cp55. Masalah ekspresi dalam kutipan diperbaiki. Empat transformasi sah yang sempat tertahan dipulihkan dalam batas satu kutipan lengkap. R14 sempat tertahan di CP55, kini 38.418 rupiah dan satu tautan publik pada kedua UI.

### AC06 dan AC07

- 1c8e9e5 menggunakan ProviderBudget tersinkronisasi per turn, membatasi satu percobaan per provider dan dua total. Flow berulang tidak memulai hak baru. Pemilihan dan penulisan memeriksa izin, tujuan, revisi dan pembatalan dalam chunk hingga 4.096 byte. Keluaran parsial memblokir provider kedua. WebSearchClient membatasi DDG lalu Bing dan tidak mengikuti redirect otomatis. WebPageReader memeriksa origin sebelum resolusi tujuan baru. Batas berlaku pada pemanggilan terukur. Identitas logis jika pemanggil membuat turn atau pencarian baru dari nol, serta retry di bawah transport, belum terbukti universal.
- [Transport](ASU-WO031-R2-1-TRANSPORT.tsv) memisahkan 9 transport lama, 11 kondisi stream, 44 pengujian publik, 6 fase koneksi dan 2 pemeriksaan tujuan. NA berarti tidak diobservasi pada lapisan tersebut. Probe41 V4 G gagal biasa, Q 429, Q2 429, G2 sukses. Sekarang G lalu Q berhenti. Timeout sebelum byte keluaran masih boleh memakai Q. Partial, cancel, STOP, revoke, ABA dan pergantian profil tidak memakai Q. Uji ulang koleksi flow pada direct dan rate tidak menambah panggilan. Sembilan kontrol historis memiliki tabel byte identik. 10 provider, 1.720 byte request dan 6 HTTP tiruan. Hak 22/22 tanpa doubleTake.
- 43ec81b, 3624840 dan 057a52e memeriksa target literal dan mandat asli, membatasi usulan berbasis pengamatan serta callback aktivasi. LiteralSearch memutus siklus paket tanpa mengubah grammar receipt v1. Hasil yang belum diketahui tidak boleh menjadi bukti sukses. dev-unknown dan regresi recovery menyediakan contoh tanpa replay. Pengujian terbatas belum membuktikan jaminan semua efek eksternal.

### AC08

- Gunakan [34 baris hasil](ASU-WO031-R2-1-INTELLIGENCE.tsv) dari baseline/bank.tsv. Sebanyak 24 episode tunggal dan empat multi, termasuk hak, fallback, history dan recover. Isi hasil dibandingkan dengan target CP47, bukan jumlah hasil parser. Ada 32 bukti lengkap dan 2 parsial. Pada chat, fixture lama selalu mengusulkan web yang tidak diizinkan. Kontrol terpisah chat-ok memakai masukan sama dan jawaban sah. Pada rights, pencabutan terjadi setelah double model dimulai dan sebelum web. Penulisan HTTP model dinilai terpisah.
- history menyimpan satu baris pengguna dengan promptEligible=false tanpa bukti catatan terpisah. recover membaca satu hasil setelah membuka ulang Room dan nol setelah rotasi. Tidak ada bukti UI review sesudah kematian proses untuk hasil tersebut. Keduanya tetap parsial.
- Di luar denominator, open.tsv memuat 16 ok, 1 order dan 14 explore. P1b V4 hilang 45. Kandidat memunculkan 45 sekali saat web kosong. P2b V4 hilang 37. Kandidat mempertahankan 37 sambil menahan kueri di luar grammar. P2a tetap berhasil. P1b dan reverse memperlihatkan urutan hasil lokal lebih dulu. Pengiriman lokal mendahului pengajuan web untuk melindungi hasil independen saat web tidak tersedia. Urutan literal “lalu” belum terpelihara. Tidak menunda hasil dengan sleep atau mengganti skor lama.
- price tidak mengarang harga dari tautan. dependency meminta satu izin. v1-guard dan hold masing-masing satu klarifikasi. Tidak ada pertanyaan pada kontrol jelas yang diuji. Kasus explore masih memuat ambiguitas dan penahanan. CH31 development dan controls diuji lokal. Tidak ada pemeriksaan isi 32 pasangan sisihan atau klaim lulus privat.

### AC09

- 35ba9b6 memakai SearchHandoff per hasil dalam proses. Snapshot pemilik dan finality, identitas tugas serta tahap sumber menjaga klaim yang ada. Satu AtomicLong memegang konflik pertama dengan jam monoton System.nanoTime. Perubahan waktu yang tak pasti ditahan. Jendela lintas kanal diperiksa sebelum arm dan saat token dikonsumsi. Hanya konflik yang pasti belum diambil boleh memulai usaha kedua. Pengecekan kesiapan terjadi sebelum arm. Penghitung terpisah untuk chat dan suara. Await writer di luar transaksi, timeout hanya saat menunggu. Take sukses menutup kanal walau ACK negatif. Nilai return negatif tidak mengizinkan retry.
- SearchWrites mengenali SQL CAS prioritas Room yang tertutup dan binding task. Perubahan B dan C yang terbukti lepas dari himpunan sumber tidak mengganggu A. Perubahan sumber bersama, operasi mentah, asal tak dikenal atau finality gagal tetap dilindungi. Uji typedPriorities menuntut 101 dan satu chat. twice dan second 000 asli dipertahankan sebagai pembanding V4. Uji negatif kandidat juga menggunakan UPDATE mentah tak terklasifikasi untuk mencapai konflik kedua. Uji positif terpisah membuktikan CAS murni.
- take.tsv menggeser jam di dalam penerima sesudah arm. Tiga putaran × dua kanal × tiga titik. Take positif 6/6 pada 1.499.999.999 ns. Tepat dan sesudah 1.500.000.000 ns hasil 0/12. Token lama selama dan sesudah callback selalu nol, tidak ada arm ketiga. Pergeseran jam kedua tidak menggeser t0 awal.
- [Race](ASU-WO031-R2-1-RACE.tsv) merekonstruksi 16 jejak DL02 dari dl57.jsonl. Putaran 0 pemanasan. Enam positif memiliki delta 12.556.357–29.732.300 ns. Enam dispatcher tertunda 1.665 ms berhenti tanpa take positif. Setiap putaran dua penerus dan satu pemenang CAS. t0 observer mendahului invalidated. tSettle menghitung hasil saat kontrol kembali ke harness. Ini observasi lokal, tanpa receipt persisten. Lihat baseline/race-v4.tsv untuk keterlambatan lama. partialRace lama HISTORICAL_UNRESOLVED.
- schedules57.tsv memuat 11 jadwal × 3. H1 mempertahankan ACK positif sebelum return lambat. after mengambil satu kali lalu ACK negatif dan STOP. lost tidak arm. relevant, failed dan slow menahan. unknown, twice dan second tidak melampaui dua. Pemeriksaan profil, sesi, regrant, perubahan sumber, cancel dan retensi juga ada di Outer30Test. Waktu konflik terpisah dari durasi provider, usia hasil atau retensi. Tidak ada jaminan lintas kematian proses atau tidur perangkat.

## GitHub Actions dan delta oracle

[Ledger](CI_LEDGER.tsv) mencatat input manual compare_ch24=false, tiga attempt baru masing-masing satu, job dan SHA. Runner standar. Tidak ada pembatalan atau rerun baru. Job historical bersyarat dilewati. Dua job restart emulator API 29 dan 33 sukses pada tiap run. Itu bukti untuk skenario workflow yang tersedia. Pengujian batas ns, POST, suara dan urutan merupakan pengujian lokal terpisah.

|Run|Putusan dan tindak lanjut|
|---|---|
|#89 attempt 2|Pembanding V4 3.172 tes, 324 suite, lint 0/279. Tidak dibebankan ke R2-1|
|#90 CP52|17 gagal. Perbaikan proyeksi, kutipan, target dan fixture endpoint. ci90.txt menyimpan kegagalan termasuk CH24 D10|
|#91 CP55|1 gagal, siklus planner → llm → planner. Ekstraksi parser kueri bersama, tes arsitektur tetap|
|#92 CP57|JUnit app 2.900 dan discovery 293, 332 suite. Nol error, failure dan skip. CH24 48/48, CH30 18/18, R2 12/12. Gagal pada ringkasan R3 sebelum build APK, lint dan release|

[Regresi](ASU-WO031-R2-1-REGRESSION.tsv) menggunakan digest SHA-256 nama modul, suite dan metode berurutan. Ringkasan suite diperiksa per jumlah dan kegagalan. Kolom gagal_90/91 nol berarti tidak tercantum dalam daftar gagal, termasuk jika metode baru belum ada. Nilai JUnit_92 diturunkan dari kehadiran dalam digest penuh dan nol kegagalan di suite, tanpa klaim rekaman per metode dari XML individual. CI mengambil 59 kontrol R4 lama, termasuk regresi WriterFence. Outer30Test 57 metode, WriterFence30Test 3. Tiga metode Challenge31Test berada di ringkasan. Tidak ada ringkasan CI produk yang hijau.

Tujuh berkas tes historis diubah. CrashLoggerTest melarang raw stack. Consent19Test dan TwoBrainAdaptiveTest menguji batas dua, termasuk larangan sukses keempat. P4E1BRoutingFallbackTest juga membedakan web yang baru diusulkan dari mandat eksplisit. Router26Test menahan observasi tanpa label. LlmProviderHttpTest memakai path tiruan sesuai endpoint produksi. Outer30Test memisahkan writer tak terklasifikasi dari prioritas bertipe. Versi asli tetap dapat diambil dari CP47.

**R3** Fixture Continuity30Test tetap dibekukan pada SHA-256 c3fef459e72dffad38550af92beeeb50fd5aefd61cc658b7f303132600d2987e. CI #92 berhenti saat baris 67 meminta empty lalu false. Pembagian empat gagal dan empat lolos berasal dari replay lokal SDK uji 35. A1 C0 D0 D1 memperbarui prioritas baris independen dengan CAS READY/47 dan sumber tetap identik. Kandidat harus menerima langsung dengan satu snapshot lebih sedikit, tetap menuntut digest hasil, pemilik, kanal, riwayat dan jurnal. D sekarang satu offer, sehingga pemeriksaan during untuk offer kedua ada di take.tsv. B1 rollback tetap perlu satu penolakan dan revalidasi, C1 sumber berubah tetap nol. A0 dan B0 tidak berubah. Pemeriksa asli dan checksum lama utuh. tools/ci-summary.py memakai pemeriksa kandidat untuk R3. Belum ada eksekusi penuh setelah perubahan pemeriksa. Lihat REPRODUCE.md untuk kesalahan awal dan cara menguji keduanya.

Arsip Actions #90–92 sebanyak 11 serta 2 pembanding #89 diunduh dan diperiksa digest serta integritas ZIP. artifacts.tsv menyimpan ID, ukuran, SHA dan jumlah isi. ciNN-artifacts.json mencatat tanggal kedaluwarsa layanan. Ringkasan dan bukti terpilih ditahan secara lokal di paket. Tidak ada APK CI final. Build lokal Gradle offline lolos setelah penyediaan identitas debug temporer eksternal, apksigner v2 valid. Lint lokal 268 warning, nol error. Dibanding #89 sebanyak 11 GradleDependency tak muncul pada lint offline, tanpa klaim perbaikan. Warning kompilasi debug lintas modul 247 menjadi 248. Parameter history pada TwoBrainRouter sengaja dipertahankan untuk kompatibilitas pemanggil sambil menolak konteks tak berlabel. Tidak ada tambahan lain berdasarkan multiset path dan pesan.

## Kinerja dan biaya

Gunakan hanya baris V4-pair dan CP57-pair di [matriks performa](ASU-WO031-R2-1-PERFORMANCE.tsv) untuk delta V4 dengan keluaran dan paket identik. Setiap kelompok mempunyai satu pemanasan dan 30 sampel. Persentil memakai nearest rank. CP55 dan CP57 pada hitungan 45 dan pratinjau adalah perbandingan integrasi lain. D14 dan biaya historis di baseline memakai kondisi berbeda, termasuk jalur yang menahan lebih banyak pekerjaan. Tidak ada penghematan kinerja yang dikreditkan hanya karena pekerjaan ditolak.

|Tugas|p50/p95 awal V4 → kandidat, µs|p50/p95 akhir V4 → kandidat, µs|Jumlah pada masing-masing versi|
|---|---|---|---|
|Hitung|3999/5974 → 4024/8131|6627/8596 → 6758/11132|30 jawaban, 900 operasi berkas, 0 SQL, model dan web|
|Campuran|5392/12512 → 5128/8954|99671/167724 → 101207/182300|30 hitungan, 30 tautan, 11.100 operasi berkas, 1.620 SQL termasuk 300 tulis, 30 model 5.370 byte, 30 adapter web|

Kenaikan p95 akhir sekitar 29,5% dan 8,7%. Latensi perlu diperiksa kembali. Nol SQL Main pada 181 pengamatan, nol file Main pada 113 pengamatan extra dan 62 pengamatan matched per versi. Hitungan mencakup panggilan berkas langsung seperti exists dan length serta QueryCallback Room. I/O transitif, alokasi heap dan kernel tidak terukur. HTTP jaringan tidak dihitung dari adapter. Tiga JVM per versi menjalankan 62 episode termasuk startup. Median CPU user+sys 36,000 → 37,209 detik, puncak RSS median 464.912 → 514.748 KiB. Beban bersamaan, framework dan sampel kecil membatasi interpretasi. p99, tarif, token, baterai dan performa ponsel tidak diestimasi.

## Keputusan

Tidak ada promosi. I32 FAIL dan sembilan kriteria parsial. Batas keamanan dan strategi penahanan di [rollback](ASU-WO031-R2-1-ROLLBACK.md). Hentikan pada R2-1. Audit terpisah diperlukan sebelum penutupan. R2-2 hanya proposal. PR #1 Draft, V4 REJECT, T1 PARTIAL, T2 dan WO-032 HOLD, ACC-01 OFF. V12 serta F-10 berada pada Owner.
