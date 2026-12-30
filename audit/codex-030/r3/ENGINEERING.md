# WO-030-R3 · Pemulihan pengiriman hasil pencarian yang sah

**READY_FOR_INDEPENDENT_AUDIT** · Putusan engineering internal · 30 Desember 2026 UTC

Kedua regresi A012-A-R2 tertutup pada jadwal yang diuji. Perubahan prioritas pekerjaan lain dan rollback transaksi tidak lagi menghilangkan hasil yang tetap sah. Listener Chat dan riwayat masing-masing menerima hasil satu kali. Tiga kiriman Chat usang dan satu permintaan TTS usang pada uji R2 tetap tertahan. Saat dua pekerja memperebutkan hasil parsial, satu penawaran menghasilkan satu entri riwayat. Penerimaan independen menunggu A012-A-R3 dan Project Owner.

[Draft PR #1](https://github.com/zuk82/misc-dat-731/pull/1) · [Bukti R3](https://github.com/zuk82/misc-dat-731/tree/codex/asu-takeover-001/audit/codex-030/r3) · [Matriks](https://github.com/zuk82/misc-dat-731/blob/codex/asu-takeover-001/audit/codex-030/r3/ACCEPTANCE_MATRIX.tsv)

## Perbandingan yang menentukan putusan

Baseline adalah [CI #84](https://github.com/zuk82/misc-dat-731/actions/runs/52732478126), commit `123223c6522532ccae45b4fb85c83daa9101b109`. Handoff R2 `89261af00e91a9f28dc1bb4239dcf8d6e07a24f9` memiliki produksi yang sama. Pembanding lokal menambahkan hanya Continuity30Test.kt dari FIXTURE2. Pengujian memakai Main terkontrol pada Robolectric 33, Room produksi dengan dua handle atas satu berkas dalam satu proses, planner dan Chat produksi serta model dan web sintetis. Pengamat tidak mengubah nilai DAO. Tidak ada korpus privat auditor.

Angka pada dua kolom hasil menyatakan **penerimaan listener Chat / permintaan TTS / pesan final tersimpan**. Pesan proses tidak masuk hitungan. Setiap baris dinilai dari isi lengkap, urutan, bukti sumber dan otorisasi, kemudian riwayat dibaca kembali setelah Room dibuka ulang.

| Kondisi | #84 | R3 | Hasil pengamatan |
|---|---|---|---|
| A0 · prioritas sebelum jeda | 1/1/1 | 1/1/1 | Kontrol lengkap meranti tetap terkirim. |
| A1 · prioritas saat jeda | 0/0/0 | 1/1/1 | TaskUiActions mengubah tugas lain dari READY/0 ke READY/47. Tidak ada eksekusi tugas lain. |
| B0 · parsial tanpa perubahan | 1/0/1 | 1/0/1 | Tiram diterima, kerang disebut sebagai sisa dan ketiadaan hasil dijelaskan. |
| B1 · rollback saat jeda | 0/0/0 | 1/0/1 | Isi induk sempat berubah. Setelah rollback, hash kembali persis dan hasil parsial sah diterima. |
| C0 · konflik, sumber sah | 0/0/0 | 1/0/1 | Dua tautan teluk dan muara tetap mencapai penerima. |
| C1 · konflik, induk berubah | 0/0/0 | 0/0/0 | Commit atas induk nyata dalam DB uji, baris aktif tetap sama. Pembacaan baru menolak hasil. |
| D0 · satu penerus | 0/0/0 | 1/0/1 | Satu hasil bakau. Penawaran lama tidak dapat dipakai lagi. |
| D1 · dua penerus | 0/0/0 | 1/0/1 | Dua snapshot awal identik. Satu penutupan, satu pencarian, satu hasil. |

**3/8 → 8/8.** Lima kondisi pulih, tiga tetap benar dan tidak ada kemunduran pada empat pasangan ini. R2-02 dinilai ulang karena audit sebelumnya menemukan kehilangan hasil sah meskipun penolakan isi usang berfungsi. Di luar pasangan R3, keenam kontrol positif R2 tetap lulus. P1B, P2B dan P6B tidak menyampaikan isi usang. P4B mempertahankan Chat sah dan menolak TTS serta riwayat setelah perubahan. P3B menahan isi saat rotasi sesi. R2.txt dan R2.jsonl memisahkan hasil tersebut dari pengukuran baru.

PAIRS.tsv menghubungkan nomor urut dan kedua jejak FIXTURE2. Pada A1, prioritas tersimpan di 191, penawaran lama berakhir dengan false di 196, pemeriksaan baru di 201, Chat di 210 dan permintaan TTS di 224. Pesan riwayat teramati di 246. Pada B1, mutasi di 280 dibatalkan di 282, tawaran lama berakhir di 287 dan Chat parsial diterima di 301. Pada C1, perubahan kedua tersimpan di 344 dan snapshot di 355 tidak membuka penawaran baru. Pada D1, dua penerus di 122 dan 123 berakhir dengan satu Chat di 210. Nomor berasal dari regression.jsonl lokal dan tidak menyatakan waktu lintas mesin.

## Mengapa pengiriman dapat dipulihkan

Pada #84, setiap perubahan planner membatalkan interval sejak pembacaan Room. Ini melindungi kesegaran, tetapi penawaran yang mengembalikan null juga menghentikan jalur ketika isi dan hak masih sah. Riwayat tidak diproses jika Chat berhenti. Mengabaikan penulis hanya karena ID berbeda berisiko melewatkan perubahan sumber terdahulu yang dipakai bersama.

Perubahan produksi terakhir `08a238ce310e19afc0f2eabe14cf38dea1222f6f` terbatas pada AsuChatOrchestrator, SearchHandoff, SearchPublication dan SearchWrites. Pohon app/src/main `023d34c200776e2365707e83a37c9e15f65685c3` sama sejak koreksi itu. Pohon #84 `73d4eaa645894355f5469215b936a306425dd5b3`. Grammar, evaluasi kewajiban, decoder v1, workflow, modul discovery dan skema Room tidak berubah.

1. **Keputusan tugas.** commitSearch tetap memeriksa snapshot dan sumber sebelum CAS sukses. Sukses yang sah pada waktu itu merupakan fakta historis. Perubahan kemudian dapat menggugurkan publikasi. X1 tetap sukses tanpa dispatch ulang. X2–X4 tidak pernah menulis sukses sesaat dan tetap RESULT_UNKNOWN sebelum serta sesudah resume.
2. **Kepemilikan hasil.** Hasil lengkap memakai penutupan terminal yang sudah ada. Untuk hasil parsial, deliverPartial memeriksa bukti dan memperebutkan penanda partialOffered pada envelope tahap melalui CAS. Penerus yang kalah tidak boleh membersihkan sumber pemenang. Penanda tersimpan mencegah replay. Himpunan aktif satu proses hanya menunda pembersihan dan dibersihkan dalam finally. Penanda bukan bukti bahwa listener telah menerima pesan.
3. **Kelayakan.** SearchWrites membedakan operasi SQL planner dari perubahan kewenangan. Keduanya mengakhiri interval baca, bahkan saat rollback. Perubahan hak juga mengganti identitas otorisasi. Menyalakan izin kembali tidak memulihkan hak lama. Pembacaan ulang memakai penanda baru sebelum searchSnapshot. Versi baris, sumber sebelumnya, nilai hasil, kewajiban, tiket, sesi, pemilik, izin ekspor, STOP dan masa berlaku tetap diperiksa. Pesan dan pilihan tautan dikunci pada hasil awal.
4. **Penawaran dan pengambilan.** Listener mengambil isi secara sinkron pada Main.immediate lewat take dalam onSearchReady. Penawaran hanya berlaku sekali pada thread penerima dan ditutup di finally. Hanya konflik SQL yang terbukti belum menyerahkan isi dan berakhir tanpa pengakuan dapat membuka kesempatan kedua. Listener hilang, pembatalan, kedaluwarsa, perubahan otoritas, exception atau pengakuan ambigu menghentikan jalur. Setelah isi diambil, respons false tidak memberi izin replay.
5. **Batas.** SearchHandoff.send memberi satu kesempatan baru per kanal. Penantian penulis dan upaya kedua berada dalam withTimeoutOrNull 1.500 ms, dengan pembatalan coroutine kooperatif. Tidak ada polling aktif. Snapshot Room mengurutkan pembacaan dengan transaksi sebelumnya. Pengujian penulis tertahan berhenti pada 1.502 ms tanpa penerimaan. Dua konflik berturut-turut menghasilkan dua upaya dan nol isi. Batas ini tidak menjanjikan durasi maksimum untuk callback eksternal yang memblokir.
6. **Suara dan penyimpanan.** Setelah Chat, TTS hanya diminta pada jalur yang memerlukannya. Keduanya memakai pemeriksaan masing-masing. Riwayat memeriksa kembali pemilik dan snapshot di IO, kemudian memvalidasi serta menyisipkan dalam satu transaksi. Upaya baru hanya boleh dilakukan bila tidak ada entri bertahan. Tidak ada transaksi melintasi callback, model atau TTS. Kontrol voiceOnly dan historyOnly memulihkan kanal berikutnya tanpa mengulang Chat.

Handoff30Test.competingPartial memaksa dua klaim nyata dan menahan pemenang sampai yang kalah selesai. Percobaan awal pada kandidat 9139660 kehilangan kedua penawaran karena pembersihan dini. Pada kandidat, dua pencarian untuk dua istilah, dua percobaan CAS, satu penawaran parsial jati dengan sisa pinus, satu entri riwayat dan tidak ada duplikasi setelah pemanggilan lanjutan. Lihat race.txt, controls.txt dan ATTEMPTS.md. Penutupan terminal, metrik tugas, pengambilan dan histori dinilai terpisah.

## D1 dan mutu pengukuran

D1 pertama tetap **NOT_VERIFIED untuk biaya**. JUnit 3.102 hijau tidak menghapus penolakan oracle. Penghitung lama mengurangkan dua angka global di sekitar panggilan suspend. Di antara keduanya, penerus lain dapat membaca baris yang sama. FIXTURE2 tetap menghitung seluruh SELECT pada jendela kerja serta selisih global untuk r3-root. Setiap validasi memiliki peta ID sendiri dalam konteks coroutine, dengan syarat himpunan ID tepat dan satu pembacaan masing-masing. Callback SQL sinkron. A dan D memerlukan satu ID, B dan C dua. Pembacaan audit akhir untuk mencocokkan riwayat setelah kerja selesai berada di luar sampel biaya kedua revisi.

Dua puluh empat pengulangan terpisah metode D1 asli lulus dengan dua penerus. Dalam diagnostik terjadwal, jendela yang sama mencatat dua SELECT global, satu di luar snapshot pada 176 dan satu di dalamnya pada 178. Tidak ada penambahan SQL. **Kelebihan yang direproduksi adalah cacat atribusi instrumen.** Tidak ada bukti pembacaan ganda di produksi dalam pengujian ini. Jejak awal tidak menyimpan pemanggil per SELECT, sehingga asal persis setiap pembacaan pada run awal tetap tidak diketahui. Lihat D1.md dan D1-overlap.jsonl.

Dari 08a238c ke 480df7e, hanya Continuity30Test.kt dan nama manifest di tools/ci-summary.py berubah di luar audit. Oracle, ambang, stimulus dan jalur produksi tetap. Sepuluh mutasi negatif ditolak. D1 disisihkan sampai 9139660, lalu sudah diketahui saat pengulangan. Pertahankan seluruh percobaan awal termasuk penghentian worker tanpa XML sebagai riwayat tanpa kredit.

## Biaya dan perilaku warisan

Sumber angka resmi adalah base-fixture2.jsonl dan regression.jsonl. COST.tsv memuat per kondisi jumlah sumber unik, pembacaan, operasi tulis, penawaran dan pengambilan, hit, model, metrik, penutupan serta waktu. PAIRS.tsv memuat urutan sampai riwayat dibaca kembali. Cakupan tiga kelompok berikut tidak tumpang tindih.

| Kelompok | SELECT #84 → R3 | Tulis | Snapshot | Web | Model |
|---|---|---|---|---|---|
| Tenang A0, B0 | 132 → 134 | 35 → 36 | 7 → 7 | 3 → 3 | 1 → 1 |
| Hasil sah dipulihkan A1, B1, C0, D0, D1 | 342 → 368 | 80 → 86 | 10 → 21 | 7 → 7 | 1 → 1 |
| Perubahan sah yang harus menahan C1 | 104 → 107 | 25 → 25 | 2 → 3 | 2 → 2 | 0 → 0 |
| **Total** | **578 → 609** | **140 → 147** | **19 → 31** | **12 → 12** | **2 → 2** |

Tambahan 31 SELECT sekitar 5,4% dan tujuh tulis 5%. Lima hasil baru tersimpan dan dua klaim parsial B0/B1 menjelaskan tambahan tulis. Enam validasi kedua, lima riwayat yang kini dicapai dan satu validasi TTS tambahan menjelaskan 12 putaran. Penawaran Chat 8 → 13, penawaran TTS 1 → 2. Sepuluh hit, enam metrik dan enam penutupan tetap. Nol SQL di Main teramati dan nol transaksi terbuka saat penawaran. Tidak ada pemindaian riwayat penuh baru. Selisih waktu 23.476 → 3.728 ms dipengaruhi pemanasan dan beban mesin. Tidak ada kesimpulan percepatan.

CH30 18/18 mempertahankan lima pengiriman lengkap, dua parsial dan pemulihan X1 terpisah. C5 memenuhi dua hasil meski usulan pendek. S1 menyelesaikan dua pencarian setelah satu observasi tanpa perencanaan ulang oleh model. S2/S3/S4 pengganti menjaga pembatas. C6 memberikan 51 dengan penjelasan penahanan dan C7 memberikan 56. S4 awal tetap NOT_VERIFIED untuk netralitas. Varian verifikasi pengganti sudah diketahui. Ini mendukung dipertahankannya penalaran dan kemandirian pada irisan yang diuji. Tidak ada pengukuran kecerdasan umum.

legacy-cost.tsv membandingkan jejak regresi #84 dengan regresi R3. CH30 1.030 → 1.038 SELECT dan 221 → 225 perubahan jurnal planner, dengan empat klaim parsial S2, S3, S4, S6. CH30-R2 915 → 932 SELECT, 223 → 225 tulis dan 33 → 37 putaran. Dua klaim parsial dan empat validasi ulang pada sumber tidak sah menjelaskan tambahan kerja. Sampel #84 di sini berasal dari ../r2/regression.jsonl, berbeda dari 919 SELECT dalam sampel terarah R2. R2-cost-vs83.tsv mempertahankan pembanding lama secara terpisah. Tidak ada tambahan panggilan web atau model pada pekerjaan setara. Batas lama tetap empat hasil, delapan entri, 4.096 byte pemulihan dan 2.048 byte kewajiban. CH28 delapan entri 1.682 byte dan CH29 puncak kewajiban 1.170 byte.

## Batas bukti

- Listener Chat mengamati isi. Permintaan TTS hanya menunjukkan permintaan. Riwayat dibuktikan melalui pembacaan kembali. Tampilan pada perangkat fisik, suara nyata, provider pencarian hidup, ketahanan 24 jam, pematian proses tepat pada jeda publikasi dan koordinasi lintas proses masih NOT_VERIFIED.
- Event dan metrik yang mendahului konflik boleh tetap sebagai bukti historis. Kontrol beforeMetric menahan event sukses serta metrik bila bukti hilang sebelum pencatatan. Perubahan saat event menahan klaim berikutnya. Pencabutan sebelum pengambilan tetap efektif.
- D/E1 tidak berlaku pada pencarian sintetis dengan memori mati. Kontrol memori aktif tanpa bukti kemampuan mengamati nol proyeksi. Proyeksi positif pencarian aktif tetap NOT_VERIFIED. Kontrol positif serta pencabutan D/E1 di emulator berlaku untuk kemampuan H09 dan rute Chat eksternal. Tidak ada kredit dari kanal yang tidak dipicu.
- Penahanan darurat 4/4 diverifikasi terhadap patch dan kelas diagnostik berhash sama pada 08a238c. Mode ini menahan juga hasil sah dan dapat tetap memberi pesan kemajuan. Gunakan STOP saat insiden. ROLLBACK.md memuat reproduksi terpisah. APK CI tidak berisi patch.

## Regresi dan CI final

[CI #85](https://github.com/zuk82/misc-dat-731/actions/runs/52772790364) selesai sukses pada 30 Desember 2026, 14.59 UTC, percobaan pertama. Sumber teruji `ecf371ee47a27104df3fed9cba1087b235de3a39` di codex/asu-takeover-001. Anggaran WO-030 habis, 3/3 pada #83, #84 dan #85. Tidak ada rerun. Seluruh perubahan sesudah #85 terbatas pada audit/codex-030/r3/. Lihat ci-trees.tsv dan perintah pembandingan di HANDOFF.md.

- **Lokal.** 107/107 terarah pada produksi akhir sebelum koreksi atribusi, lalu FIXTURE2 dan regresi penuh dua partisi. Tiga suite SQLite terpisah. Setelah penyelesaian dependensi cache luring, APK debug, kompilasi Kotlin release, kompilasi dan perakitan instrumentation serta lint lulus. Percobaan awal tetap tercatat. Lint lokal 0 error dan 268 peringatan, sama dengan lokal R2.
- **[Build 163341583431](https://github.com/zuk82/misc-dat-731/actions/runs/52772790364/job/163341583431).** Kedua lingkungan lulus 3.102/3.102, terdiri dari 2.809 app dan 293 discovery. Nol gagal, error atau skip JUnit. CI juga membangun debug, mengompilasi release dan instrumentation. Lint CI 0 error dan 279 peringatan, sama dengan #84 per aturan, tingkat dan berkas. Selisih 11 peringatan terhadap lokal ada di GradleDependency. Langkah opsional pembandingan historis CH24 tidak diminta. Kandidat CH24 48/48.
- **Identitas.** Seluruh 3.081 identitas warisan #84 lulus tepat sekali. SHA-256 daftar terurut `1afe59f19f3bbcba2a27164d713d915cd8bee6ac3995d947e95f4184a46ccb66`. Tambahan 21 di new-tests.tsv terdiri atas delapan kondisi dan 13 kontrol. Digest gabungan `3a1d7f319322a69bb28832cf67103e60ba0fd1251b5c93d15570775dd819e862` sama di CI dan lokal. Ringkasan CI memeriksa XML saat eksekusi. Artefak ringkasan memuat jumlah per suite. Jejak lengkap R3 dalam paket berasal dari regresi lokal.
- **Oracle.** CH23 60/60 semantik termasuk 12 pemulihan parsial. CH28 27/27. CH29 27/27 dengan 14/14 layak selesai, nol sukses keliru dari 13 lainnya. CH30 18/18 terukur, CH30-R2 12/12 dan CH30-R3 8/8. Lihat ci-build.txt, ci-suites.json, local-tests.txt dan controls.txt. Putusan juga memakai jejak perilaku, pembacaan kembali dan kontrol negatif.
- **[API 29 · 163341583666](https://github.com/zuk82/misc-dat-731/actions/runs/52772790364/job/163341583666).** T40 upgrade dan reupgrade dengan 19 tugas dan 19 jurnal, pemulihan dua kasus aktif tanpa dispatch ulang. Emulator segar memakai Termux asli 0.118.3 dari rilis GitHub x86_64. SHA-256 `3550e61f4d9eb49b712fd1bd9519dc37085a4d8eb597c57a340f0a64859b7144` diperiksa oleh tools/check-provider.sh. H09 lulus termasuk empat interupsi appdeath, late, revoke dan provider. Proses anak telah terlihat. Sesudah restart keempatnya RESULT_UNKNOWN tanpa replay. Lihat ci-api29.txt dan ci-h09.txt.
- **[API 33 · 163341583211](https://github.com/zuk82/misc-dat-731/actions/runs/52772790364/job/163341583211).** Enam titik restart bound, before, intent, between, sealed dan committed, penyimpanan, reboot serta pemulihan CH26 lulus. Rute eksternal mencakup pembatalan, STOP, pencabutan dan kematian proses. Lihat ci-api33.txt. Bukti ini tidak mengukur langsung jendela R3 di perangkat nyata.

## Putusan dan penyerahan

[ACCEPTANCE_MATRIX.tsv](https://github.com/zuk82/misc-dat-731/blob/codex/asu-takeover-001/audit/codex-030/r3/ACCEPTANCE_MATRIX.tsv) memuat **23 PASS internal** dalam cakupan mandat, terdiri atas 11 P0, dua P1, enam R2 dan empat R3. R2-02 berubah dari gagal dalam audit A012-A-R2 menjadi PASS engineering karena A1 dan B1 pulih bersamaan dengan tetap tertahannya C1 dan empat publikasi usang. Riwayat putusan auditor tetap berlaku untuk versi yang diauditnya. Bukti pembekuan, kompatibilitas dan reproduksi lama digunakan bila inputnya tidak berubah. Kontrol pengiriman diuji kembali pada kode final. Batas bukti di atas tetap berlaku.

Enam arsip GitHub diambil dengan konektor dan diperiksa terhadap metadata run. Ukuran, SHA-256 ZIP dan CRC seluruh 43 entri cocok. Inventaris ci-files.tsv mencatat SHA-256 tiap entri. Lihat ci-manifest.json, ci-verified.json, apk-check.txt dan verification.txt. Arsip bukti penyerahan merangkum hasil, jejak sintetis dan sumber terpilih. APK diserahkan terpisah. ASU-WO030-R3-SHA256SUMS.txt memuat tiga berkas lain. Diagnosis rollback tidak masuk ke APK.

| Objek | Identitas |
|---|---|
| [ZIP APK GitHub 18251351524](https://github.com/zuk82/misc-dat-731/actions/runs/52772790364/artifacts/18251351524) | 16.780.453 byte, retensi hingga 2027-01-02 14.58.54 UTC |
| SHA-256 ZIP GitHub | `e5e2c284a75ae26ac9270bcb93f56b774e4b3a0b5bf52c2952206c6873dec9fc` |
| asu-wo030-r3-ci-debug.apk | 33.169.964 byte, com.example.asu.qxpdjj 0.2, versionCode 2 |
| SHA-256 APK | `b5e75f1023913a07da363f407e507382f7ae3fc25253a83814c9c366059727b1` |
| Sertifikat debug tunggal | CN=Android Debug, O=Android, C=US · RSA 2048 |
| SHA-256 sertifikat | `7bf9495eb176b8aba46752a9f527f01f9234f41db5ba7b018286df3f902a6784` |
| Android Build Tools 34.0.0 | Signature v2 sah, zipalign -c 4 lulus, CRC APK lulus |

Kunci debug CI bersifat sementara. Kompatibilitas pembaruan di atas instalasi dengan sertifikat lain tidak dijamin. Reproduksi di LOCAL.md dan HANDOFF.md. Rollback aman di ROLLBACK.md. ACC-01 tetap OFF, termasuk instalasi baru. V12 dan F-10 tetap milik Project Owner. Tidak ada merge, rilis produksi, perubahan workflow atau pekerjaan WO-031. Tahap selanjutnya adalah audit terpisah A012-A-R3.
