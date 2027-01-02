# WO-030-R1 · Pencarian terkelola

**READY_FOR_INDEPENDENT_AUDIT** untuk ruang uji internal. [Matriks dan rujukan tiap butir](ACCEPTANCE_MATRIX.tsv) · [Handoff](HANDOFF.md) · [CI #83](https://github.com/zuk82/misc-dat-731/actions/runs/52692683718) · [Manifest](ci-manifest.json)

## Kesimpulan untuk Owner

Ketiga kegagalan acuan A011-A-R1 tertutup pada kasus yang diuji. C8 menghentikan sukses palsu akibat mandat tidak lengkap. X2–X4 menghilangkan tiga penulisan SUCCEEDED sesaat dari sumber yang tidak sah. S1 menyelesaikan sisa secara mandiri setelah persiapan netral. Tidak ditemukan kemunduran pada 18 pasangan terukur atau 27 kontrol CH29. Pengukuran ini belum merupakan penerimaan independen.

C5 dan S1 menambah dua tujuan selesai. Jumlah pencarian lengkap dengan tautan yang diterima Chat meningkat dari nol menjadi lima. Tiga di antaranya sudah selesai secara internal di basis. Pada S3 listener menerima tautan gaharu, menyebut meranti belum tersedia dan meminta kueri terpisah. Pada S6 listener menerima tautan pakis dan menjelaskan bahwa lumut tidak memberi hasil. Tidak ada klaim penuh pada kedua kasus. Penerimaan diukur pada listener Chat produksi dengan adapter sintetis. Keterbacaan oleh manusia tidak diukur.

Biaya tambahan nyata. Total SELECT naik 248 atau 31,4%, operasi tulis naik 12 dan panggilan adapter bersih naik satu. Ketika pekerjaan setara, jumlah panggilan adapter tetap tujuh. Sampel durasi tidak membuktikan peningkatan kecepatan. Lihat tabel biaya di bawah.

## Bukti penerimaan

| ID | Kriteria | Hasil internal |
|---|---|---|
| R1-01 | Pembekuan dan evaluasi terpisah | PASS |
| R1-02 | Cakupan berdasarkan mandat | PASS |
| R1-03 | Kardinalitas, pilihan dan integritas bukti | PASS |
| R1-04 | Pemulihan konsisten pada batas X1 | PASS |
| R1-05 | Penutupan dan publikasi setiap jalur | PASS |
| R1-06 | Pemulihan sisa setelah persiapan | PASS |
| R1-07 | Independensi, perubahan kondisi dan UNKNOWN | PASS |
| R1-08 | Otorisasi dan privasi | PASS |
| R1-09 | Kompatibilitas dan rollback | PASS |
| R1-10 | Regresi fungsi WO-029 | PASS |
| R1-11 | Biaya dan waktu | PASS |
| P1-01 | Hasil parsial yang aman dan berguna | PASS |
| P1-02 | Kejelasan bagian yang belum terpetakan | PASS |

## Perubahan sesudah estafet

Sumber awal 35d5717 memiliki produksi 364aab1. Regresi lokal pertama mengungkap kegagalan semantik CH23 nomor 27 meski JUnit hijau. [Perbaikan 3fff2f9](https://github.com/zuk82/misc-dat-731/commit/3fff2f9b4a4bacca193833ab33044392585e2ac8) mengembalikan keterangan ditahan untuk langkah pencarian dalam hitungan lokal dan membatasi label pada klausa terkait. Tidak ada keputusan tindakan yang diubah. [Reproduksi dan pengujian](LOCAL.md) mencatat kedua percobaan, batas serta kontrol tambahan.

Pada [18 jejak final](CH30-final.jsonl), hanya balasan C6 berubah. Semua hit, klaim, publikasi terukur dan status terminal tetap sesuai oracle. Pengukuran ulang 1.039 SELECT konsisten dengan hasil sebelumnya. Perbandingan utama di bawah tetap memakai hasil pertama yang sah. S4 awal NOT_VERIFIED untuk kenetralan. S4 pengganti menguji syarat verifikasi dan sudah terlihat pengembang.

## Regresi dan distribusi

- [Lokal](local-tests.txt) dan [CI](ci-build.txt) masing-masing 2.769 app dan 293 discovery, total 3.062 tanpa gagal, error atau skip. Seluruh 3.033 identitas CI #82 cocok. Tambahan 19 Challenge30, 8 Guard30, satu Codec30 dan satu SearchEvaluation. [Kontrol arsitektur dan warisan](control-tests.tsv) dan [jejak pemeriksaan](legacy-markers.txt) dicatat terpisah dari penyebut pasangan.
- CH23 60/60, CH24 48/48, CH28 27/27 dan CH29 27/27 termasuk 14/14 lengkap, 0/13 sukses keliru. Puncak CH29 525 byte riwayat dan 1.170 byte kewajiban. CH28 mencapai delapan entri pada 1.682 byte. CH30 18/18 sesuai oracle, termasuk penahanan yang tepat.
- Build debug, Kotlin release, kompilasi dan perakitan instrumentation lulus. Lint 0 error, 268 peringatan lokal dan 279 pada CI. Sebelas GradleDependency di app/build.gradle.kts menjelaskan selisih. [Delta CI terhadap #82](ci-lint-delta.tsv) kosong menurut aturan, tingkat dan berkas. Tidak ada klaim pengurangan peringatan.
- [API 29](ci-api29.txt) dan [API 33](ci-api33.txt) lulus. Termux asli 0.118.3, H09 dan empat interupsi sesudah dispatch menghasilkan RESULT_UNKNOWN tanpa replay. Bukti restart, pencabutan dan reboot berasal dari emulator. Tidak ada uji telepon fisik, cloud berbayar atau ketahanan 24 jam.
- Sumber [CI #83](https://github.com/zuk82/misc-dat-731/actions/runs/52692683718) adalah `6dba51601ae3d292e1fa7463a6fb8579d23e1406`. Sebanyak satu dari tiga dispatch digunakan. Hanya audit dan dokumentasi menyusul. [Manifest](ci-manifest.json) memuat ID, digest, masa simpan dan pohon sumber. APK debug v2 lolos zipalign 4 dan CRC. SHA-256 APK `3580c2ce1dff165b4639d8a50238093f9721c0ec99abedf9c4ad53d98797c376`. SHA-256 sertifikat `be47ad83b7f2761c8493b2aca3a34216b1d1e3754a211580aeee268161746679`. Kunci debug sementara tidak menjamin pembaruan di atas instalasi lama.
- ACC-01 dan instalasi baru tetap OFF. V12 serta F-10 milik Project Owner. Tidak ada merge, force push, perubahan main atau workflow, rilis produksi, provider berbayar atau implementasi WO-031.

## Batas dan agenda A012

Uji formulasi baru untuk perintah campuran, klausa terkutip dan syarat lintas langkah. Dalam [empat variasi tambahan](clause-probe.txt), satu hitungan lolos dan tiga tertahan oleh aturan metode lama. Periksa apakah pemisahan tugas yang lebih luas aman. Uji juga batas URL yang saat ini menolak parameter, bukti yang berubah tepat sebelum callback, persaingan penulis lintas proses, kehilangan notifikasi dan biaya validasi pada rantai terpanjang. Gunakan kasus independen untuk memastikan manfaat tetap ada di luar fixture. Periksa antarmuka aktual dan penerimaan manusia sebelum menarik kesimpulan pengalaman pengguna.

## Rekonsiliasi dengan eksperimen sebelum estafet

## Hasil produk

Pada [18 pasangan sintetis](PAIRS.tsv), lima tujuan pencarian selesai dan diterima di Chat. Tiga di antaranya sudah mencapai status terminal sah di basis, tetapi ringkasan kosong membuat penerima tidak memperoleh tautan. Dua lainnya baru selesai karena perbaikan ini. C5 mengubah satu usulan pendek menjadi dua kueri yang diminta. S1 menyelesaikan kueri kedua setelah satu pengamatan yang tidak dipakai. S3 dan S6 mengirim satu hasil sah beserta sisa dan alasannya. Keduanya tetap parsial.

Satu pemulihan sah (X1) dihitung terpisah dari lima penyampaian. Pembacaan ulang tidak memicu callback baru. C6 tetap menghasilkan 51 dan menerangkan bahwa permintaan pencarian harus dipisah. C7 tetap menghasilkan 56. Keduanya tidak dikreditkan sebagai pencarian tuntas. C3, C4 dan C8 ditahan untuk klarifikasi. S2 dan S4 tidak membuka pengecualian untuk persiapan. X2, X3 dan X4 mempertahankan ketidakpastian tanpa replay. Ada 12 pasangan membaik, 6 tetap dan 0 mundur pada set terukur. Jumlah kasus layak yang tertahan berlebihan turun dari satu ke nol. Nilai ini hanya berlaku untuk irisan yang diuji.

## Asal dan pembekuan

- Basis produksi [0068268](https://github.com/zuk82/misc-dat-731/commit/006826857f286576187b38fe7f84c0b9ac867965) dengan [CI 82](https://github.com/zuk82/misc-dat-731/actions/runs/52649008149). Selisih sampai dfd6605 hanya audit dan dokumentasi. Tidak ada penggunaan b6c8218 untuk delta.
- Pembekuan 33197b0 mendahului perubahan produksi. [Protokol](PROTOCOL.md), [daftar hash awal](FREEZE.sha256), [koreksi instrumen](FIXTURES.md) dan [hash instrumen akhir](INSTRUMENT.sha256) memisahkan hasil pertama dari perbaikan. Untuk menguji hash v1 gunakan checkout 33197b0. Basis ukur 42f9475 memiliki produksi yang sama.
- Implementasi produksi terakhir untuk pasangan ada di 364aab19a35c44408b3b6bffd965aafa9ea04e28. C4, S4 dan X4 dibuka setelah pembekuan tersebut. S4 awal gagal mencapai titik ukur karena STOP bekerja sebelum langkah pertama. Hasil itu tetap tersedia dan tidak diberi kredit untuk kenetralan. Versi verifikasi S4 telah diketahui saat pengukuran ulang dua arah. Oracle di tools/ch30.py identik dari pembekuan hingga akhir.
- Jumlah episode selalu memakai pasangan, tanpa memasukkan kontrol, pengulangan, baris jurnal maupun penanda kelulusan. Lihat [hash hasil](PAIRED.sha256), [dev basis](baseline-dev.jsonl), [dev kandidat](candidate-dev.jsonl), [sisihan basis](baseline-reserved.jsonl), dan [sisihan kandidat](candidate-reserved.jsonl). Semua masukan, pesan dan penanda dalam jejak dibuat oleh fixture. Tidak ada layar atau data pengguna asli.

## Tiga kegagalan dan perbaikan

**X1 · 211b910.** Pemulihan sebelumnya menerima status langkah dan log yang masih cocok meski hasil sumber sudah berubah. Pada X2 dan X3 serta uji sela X4, pemulihan basis mengembalikan SUCCEEDED dan baris langsung juga SUCCEEDED. Setelah itu resumeTask menurunkannya menjadi RESULT_UNKNOWN. Jadi tiga sukses sementara itu tidak terlihat dari status terakhir. C8 memberi satu kasus sukses keliru yang bertahan. Di basis total ada lima penulisan SUCCEEDED yang tidak sah pada empat episode, termasuk dua UPDATE pada C8 untuk keputusan dan penutupan. Pada kandidat seluruhnya nol. Setiap pasangan mempertahankan dua hit X tanpa aksi ulang.

PlannerDao.commitSearch membaca baris aktif secara persis dan memeriksa bukti sumber di transaksi Room yang sama. Konflik mengembalikan 0 tanpa menulis. Bukti tidak sah mengembalikan −1 dan menulis RESULT_UNKNOWN dengan langkah serta reservasi tetap utuh. Hanya 1 menandakan penulisan sah. Dalam transaksi ini tidak ada I/O eksternal. Pemeriksaan sesi, tiket, otorisasi dan tujuan tetap berada di jalur produksi. Validasi baca ulang memeriksa kembali baris persis dan sumber sebelum konsumsi. Dua pekerja dengan barrier memperoleh satu pemenang. Perubahan setelah commit sah diuji dari callback event sebelum klaim baru. Tidak ada kredit metrik tambahan saat pemulihan.

**F01 · 4c5960c.** Pada C8, permintaan dengan dua imperatif terpisah titik koma tidak masuk tata bahasa v1. Basis menutup seluruh tujuan setelah satu hit. Sekarang pemeriksaan permintaan membedakan cakupan jelas, tidak terpetakan dan di luar pilot. Untuk pemisah yang belum didukung, syarat, larangan atau kutipan yang tidak dapat dipetakan, Chat meminta perincian tanpa dispatch berisiko. Pilihan ini menjaga keterbacaan dua arah v1. Pengguna perlu menyebut kueri secara terpisah atau memakai penghubung yang didukung. Batas pilot tetap empat. Rute lama lima dan delapan diuji terpisah.

Daftar wajib diturunkan dari mandat, identitas rantai, urutan permintaan dan indeks. Rencana dan usulan tunggal webSearch diperiksa terhadap permintaan asli. Usulan satu aksi tetap pada kemampuan pencarian dan melewati antrean terkelola. Evaluator hanya membaca hasil dan tidak dapat memberi izin. Himpunan ID wajib diperiksa terpisah dari observasi. Pemilik, pilihan literal, urutan prasyarat dan operasi unik diperiksa sebelum hasil digabung. Bukti mengikat hasil dan sasaran persis. Persiapan dan hasil opsional tidak mengisi posisi wajib. Lihat [uji kardinalitas dan otorisasi](CONTROLS.txt).

**F02 · 2811ff9.** Pengecualian persiapan hanya berlaku untuk satu observeScreen yang berhasil di awal graf tahap pertama tanpa target, konsumen, dependensi ke/dari observasi, syarat verifikasi atau STOP. Harus sudah ada bukti pencarian dari graf asli. Pemeriksaan membandingkan graf dengan snapshot ketat Room. Semua sisi antarpencarian harus sudah dijamin oleh mandat. remaining memilih literal yang diizinkan dan mendebit reservasi lama. Jalur ini tidak membentuk prompt dari observasi, tidak memanggil provider, refinement atau fallback untuk merancang sisa. Perubahan 364aab1 memeriksa lagi bukti sebelum dispatch. Kontrol perubahan saat langkah anak RUNNING menghentikan kueri anak sebelum I/O.

## Penyampaian dan integritas

Perubahan caa1cd9 memisahkan notifikasi status tugas dari klaim tujuan. Commit terminal yang sah dapat dibaca sesudah pembukaan ulang. Konsumsi penutupan melalui CAS mendahului pengiriman. Hanya penerimaan callback dengan data yang dapat dipakai mendapat kredit PUBLISHED. Hilangnya callback sesudah penutupan tidak membatalkan bukti dan tidak menjadwalkan ulang aksi. Jalur ini tidak menjamin penerimaan tepat satu kali bila proses terputus saat notifikasi.

Chat hanya menampilkan label literal yang cocok dengan header hasil dan URL HTTPS yang lolos seleksi. Judul, cuplikan, parameter kueri, fragmen, kredensial dan teks mentah provider tidak ditampilkan. URL terbatas pada bentuk host dan path sederhana. Penyaringan dapat menyisihkan hasil yang valid, misalnya URL dengan parameter. Jika tidak ada tautan yang bisa ditampilkan untuk satu bagian, Chat tidak menyatakan seluruh hasil telah disampaikan. Validitas tautan di sini menyatakan kesesuaian dengan respons adapter dan format. Isi situs tidak diverifikasi kebenarannya.

Untuk hasil lengkap dengan beberapa tautan, satu permintaan ringkasan opsional yang diizinkan hanya membawa label dan nama host. Keluaran hanya dapat memilih nomor tautan. Jawaban kosong, format tidak sah atau kegagalan model menggunakan tautan lokal pertama tanpa retry. Uji 429 mencatat satu panggilan, dua hit, satu penerimaan dan satu entri riwayat. Pencabutan saat respons atau perubahan baris sebelum publikasi menghasilkan nol kiriman dan nol riwayat. S3 dan S6 memakai jalur lokal. TTS berlaku bila diminta oleh jalur asal. Proyeksi D/E1 memerlukan bukti khusus kemampuan. Pencarian murni dengan memori mati tidak menghasilkan proyeksi. Kontrol positif yang berlaku dilaporkan terpisah.

## Membaca jejak

[SLOTS.tsv](SLOTS.tsv) memakai posisi urutan permintaan sebagai ID eksternal. PLANNED berarti ada posisi awet atau tindakan yang teramati. ELIGIBLE berasal dari graf dan prasyarat eksternal, sehingga kegagalan menyusun rencana tetap bisa terlihat. SCHEDULED mencatat target yang masuk graf antrean atau langsung dipanggil. EXECUTED berasal dari panggilan adapter, VERIFIED dari hit yang cocok dan prasyarat yang tetap berlaku, PUBLISHED dari penerimaan tautan tanpa kebocoran. Untuk aritmetika sinkron, keluaran numerik lokal mengonfirmasi lintas tahap tanpa antrean Room. Untuk X yang sumbernya batal, bukti akhir yang bergantung padanya ikut tidak dapat digunakan. Penanda ? dan ! adalah alasan tidak terpetakan dan larangan.

[WRITES.tsv](WRITES.tsv) merekam INSERT, UPDATE dan DELETE berurutan yang ter-commit, termasuk penutupan ulang status sukses. Kolom targets berisi target, status langkah dan bit perubahan sintetis. Kolom slots memuat awalan ID, keadaan, mask prasyarat, indeks pilihan dan awalan identitas operasi. ID tugas diganti nomor lokal tiap episode. [STATUS.tsv](STATUS.tsv) membedakan metrik, event, klaim, suara, riwayat, pemulihan dan hasil langsung sebelum resume. Kolom io dalam JSONL memberi urutan panggilan, pembukaan ulang, callback m0 dan seterusnya sesuai indeks chat. Trigger berada di basis data uji saja. Tidak ada tabel atau migrasi baru di aplikasi.

## Biaya

Sampel pertama yang sah per kondisi, sebelum dan sesudah. Kolom waktu adalah jumlah waktu episode dalam milidetik, di luar setup. Perangkat dan lingkungan tidak dikendalikan sebagai eksperimen kecepatan. Tidak ada klaim penghematan umum.

| Kelompok | n | Hit adapter | Panggilan adapter | Observasi | Tahap Room | SELECT | INSERT + UPDATE + DELETE | Waktu ms |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| Sama-sama tuntas | 5 | 7 → 7 | 7 → 7 | 0 → 0 | 7 → 7 | 261 → 348 | 68 → 68 | 1.873 → 1.293 |
| Baru tuntas | 2 | 2 → 4 | 2 → 4 | 1 → 1 | 1 → 4 | 51 → 224 | 12 → 43 | 143 → 503 |
| Tertahan atau parsial | 11 | 9 → 8 | 10 → 9 | 3 → 3 | 13 → 11 | 479 → 467 | 129 → 110 | 5.197 → 3.612 |
| Seluruh CH30 | 18 | 18 → 19 | 19 → 20 | 4 → 4 | 21 → 22 | 791 → 1.039 | 209 → 221 | 7.213 → 5.408 |

C6 dikelompokkan berdasarkan pencarian yang ditahan. Satu panggilan tambahan bersih berasal dari penambahan kueri kedua C5 dan S1 serta penghapusan dispatch C8. Proposal awal 6 → 3. Ringkasan 5 → 0 pada pasangan satu tautan. Tidak ada refinement, fallback atau giliran pengguna baru untuk sisa. Uji ringkasan dengan beberapa tautan terpisah dari penyebut 18. Setiap episode berada di bawah batas 30 detik. Puncak CH30 satu entri, 335 byte riwayat dan 730 byte kewajiban. Kontrol kapasitas dan jalur yang lebih panjang dilaporkan bersama regresi. Penghitungan berkas memakai UTF-8.

[COST.tsv](COST.tsv) memuat semua SELECT yang terlihat oleh callback Room termasuk pembacaan pengukuran. SELECT_root hanya untuk ID literal root pada S dan X, sehingga angka nol pada Chat tidak menunjukkan ketiadaan I/O. [SQL.tsv](SQL.tsv) memisahkan pembacaan per ID untuk semua jalur, termasuk ID dinamis, pada probe tambahan tanpa perubahan produksi. activeCAS menghitung pembacaan baris aktif di transaksi yang menulis baris planner. activeOther mencakup validasi baca saja. fixturePrior adalah satu pemeriksaan prasyarat X oleh instrumen. sourceInCommit dan sourceInValidation adalah pembacaan sumber yang telah dipensiunkan dalam transaksi commit atau transaksi validasi terpisah. sourceOutOfTx mencakup pemeriksaan awal sebelum commit dan penilaian Chat. chainLookup adalah pencarian ID rantai tersendiri dalam daftar operasi. ID tersebut tidak menemukan hasil baru.

Contoh C2 memiliki dua transaksi yang membaca kembali sumber sekaligus menulis keputusan terminal dan penutupannya. Sembilan putaran baca terpisah mencakup batas dispatch anak, notifikasi, metrik, event, validasi terminal, konsumsi akhir serta Chat dan riwayat. Dua pemeriksaan awal dilakukan di luar transaksi. Pemeriksaan di luar transaksi saja tidak dapat mengesahkan commit. X2 memiliki satu pemeriksaan sumber dalam transaksi penolakan dan dua pembacaan validasi di luar transaksi penulisan. Tidak ada pemindaian seluruh riwayat baru.

Ulangi probe dengan python3 audit/codex-030/probe-sql.py di root disertai path salinan uji terpisah untuk setiap revisi. Jalankan Challenge30Test.dev* dan Challenge30Test.reserved* di salinan. Ambil baris PROBE30 dari stdout XML, urutkan berdasarkan ID dan jalankan sql-counts.py di direktori audit. [Jejak basis](base30-sql.txt) dan [jejak kandidat](probe30-sql.txt) memakai tanda kurung untuk transaksi, R untuk baca per ID, I untuk sisip, U untuk pembaruan dan T untuk pensiun. Nomor itu lokal per episode. Pembuktian kardinalitas juga mencakup dua bukti dari satu sumber yang hanya dibaca sekali melalui DAO terhitung.

## Kompatibilitas dan pencabutan

[Decoder lama](base-codec.txt) membaca empat ekspor kandidat dan [decoder kandidat](CONTROLS.txt) membaca empat ekspor lama. Keduanya memeriksa nilai serialisasi kewajiban, versi, segel, riwayat, anggaran, ID operasi dan urutan. Kasus mencakup persiapan lama, parsial, reservasi terpakai, sukses dan penutupan. Uji juga melepas semua bidang kewajiban dan menolak versi asing serta segel rusak. Pembukaan ulang Room dilakukan dengan cache rantai kosong. Tidak ada promosi berdasarkan ketiadaan envelope.

Jika perlu menahan perilaku kelanjutan baru, gunakan hanya kebalikan diff 2811ff9 untuk app/src/main. Tinjau hasil terhadap HEAD saat itu dan uji ulang. Pada salinan 364aab1, pembalikan dua berkas tersebut mempertahankan pembacaan v1, reservasi, penolakan C8, pemulihan X1, penahanan X2/X3 dan penyelesaian S5. S1 kembali tertahan setelah satu hit dan hanya menampilkan hasil pertama. Lihat [hasil rollback](rollback.txt) dan [jurnal rollback](rollback.jsonl). Tidak ada penghapusan database atau kunci. Keterbacaan data pada WO-029 tidak memperbaiki cacat perilaku versi tersebut.

## Reproduksi

Gunakan JDK 17 dan SDK Android sesuai workflow yang sudah ada. Jalankan [reproduce.sh](reproduce.sh) dari root checkout untuk uji kandidat dan ringkasan. [replay-pairs.sh](replay-pairs.sh) membuat salinan sementara dari Git untuk pasangan, pembacaan silang dan pencabutan terarah. Sumber bukti otoritatif tetap pengukuran pertama yang sah. Waktu, ID sintetis dan urutan pembacaan asinkron dapat berbeda pada pengulangan. Skrip kedua memerlukan histori Git termasuk 42f9475 dan 2811ff9. Tidak ada pemanggilan layanan AI nyata dalam pengukuran.
