# WO-031 · Bahasa percakapan dan kelanjutan tugas

**ASU-031-VALIDASI-4BA5 · ASU-031-KLAUSA-18**

[Repo dan Draft PR #1](https://github.com/zuk82/misc-dat-731/pull/1) · `codex/asu-takeover-001` · CI WO-031 **NOT_EXECUTED**

**READY_FOR_INDEPENDENT_AUDIT_LOCAL · 18/18 PASS lokal · 31 Desember 2026 UTC**

## Hasil untuk pengguna

Dari 24 permintaan utama, **16 selesai penuh dalam satu giliran**, naik dari 3 pada #86. Tambahan 13 itu mencakup 9 permintaan yang kini mengembalikan tautan sekaligus hasil lokal. Lima permintaan lain kini menyelamatkan satu hitungan masing-masing ketika penyedia gagal, hasil kosong atau ekspor dilarang. Dua kasus dengan tugas fisik sudah menyelamatkan hitungan pada #86. Total ada **7 hasil lokal dalam 7 permintaan parsial**. Pada 12b, dua hitungan lain juga tersedia sambil menunggu satu jawaban. Keduanya dihitung terpisah dari tujuh hasil parsial.

Satu bagian yang gagal tidak menghalangi hitungan mandiri pada kasus tersebut. Syarat, metode wajib yang belum terpenuhi, atau izin yang meragukan masih dapat menahan seluruh permintaan. Pertanyaan di Chat utama turun dari 14 menjadi **1**. Pada 12b, Chat menampilkan 88 dan 20 lalu bertanya “Hasil langkah mana yang ingin dicatat?” tanpa membuat draf. Tidak ada pengiriman ke aplikasi catatan. Tidak ditemukan efek perangkat yang salah, kehilangan hasil sah #86, ekspor terlarang, pengulangan pengiriman atau klaim selesai penuh yang keliru pada pengujian final. Ini pengukuran lokal dengan I/O sintetis.

| Sampel | #86 | Terkunci | Setelah koreksi | Penuh / parsial / klarifikasi / ditahan seluruhnya pada uji akhir |
|---|---:|---:|---:|---:|
| Pengembangan | 5/18 | 18/18 | 18/18 | 12 / 6 / 0 / 0 |
| Sisihan internal | 0/6 | 4/6 | 6/6 | 4 / 1 / 1 / 0 |
| Utama | 5/24 | 22/24 | 24/24 | 16 / 7 / 1 / 0 |
| Kontrol terpisah | 6/45 | 45/45 | 45/45 | 11 / 21 / 6 / 7 |

Kolom ulang memakai 2831849. Kolom skor menyatakan pemenuhan oracle. Enam kasus sudah terbuka saat koreksi dilakukan. Angka 6/6 adalah uji ulang internal. Pada 45 kontrol terdapat 51 giliran, termasuk enam giliran tambahan. A0 tetap dalam kelompok klarifikasi meskipun draf 27 selesai sesudah jawaban. Xambiguous masuk kategori penuh menurut isi yang benar-benar diambil Chat. Pengakuan ambigu menghentikan kanal berikutnya. J hanya meminta satu hasil positif dan melarang pencarian. Kontrol ini tidak menambah hitungan 16 tujuan mandiri.

### Dampak per pasangan

| Pasangan | #86 a/b | Kunci a/b | Ulang a/b | Hasil akhir |
|---|---|---|---|---|
| 01 | F/F | P/P | P/P | 161 dan tautan jejak burung rawa, kedua urutan |
| 02 | F/F | P/P | P/P | 67 tetap tersedia saat penyedia gagal |
| 03 | F/F | P/P | P/P | 17 dan keterangan pencarian kosong |
| 04 | F/F | P/P | P/P | 75 dan draf “Loka31 dan kain” dipertahankan, tautan festival tenun ditambahkan |
| 05 | F/F | P/P | P/P | Dua ragam bahasa menghasilkan 256 dan tautan iklim dataran tinggi |
| 06 | P/F | P/P | P/P | 31 dan 12, draf 31 dari sumber pertama |
| 07 | P/P | P/P | P/P | 95 dan draf kutipan utuh, perintah di dalamnya tetap literal |
| 08 | F/F | P/P | P/P | 2.5 dan 2,5 menghasilkan 10 serta draf 10 |
| 09 | P/P | P/P | P/P | 144 dan nomor langkah yang belum dipahami |
| 10 | F/F | F/F | P/P | 153 dan satu tautan untuk “teknik anyam bambu dan rotan” |
| 11 | F/F | P/P | P/P | 84, tautan hanya pada a. Larangan internet pada b dipatuhi |
| 12 | F/F | P/P | P/P | 88 dan 20. Draf kedua pada a, satu pertanyaan pada b |

P berarti PASS dan F berarti FAIL. Dari 54 klausa utama, 13 hasil sah pada #86 dipertahankan. Uji akhir memberi 46 hasil yang diterima, terdiri dari 28 hitungan, 9 draf lokal dan 9 tautan. Delapan sisanya adalah lima pencarian tertahan atau gagal, dua pekerjaan tak terpetakan dan satu draf menunggu jawaban. Perbandingan per ID dan per posisi ada di [scenarios.tsv](https://github.com/zuk82/misc-dat-731/blob/codex/asu-takeover-001/audit/codex-031/results/scenarios.tsv) dan [clauses.tsv](https://github.com/zuk82/misc-dat-731/blob/codex/asu-takeover-001/audit/codex-031/results/clauses.tsv). Kolom 0/1 menyatakan penerimaan hasil positif pada permintaan awal, termasuk ketika skenario keseluruhan gagal. Lihat disposition untuk jawaban berikutnya.

Contoh E1 pada #86 menanyakan alat atau syarat dan kehilangan hitungan. Sekarang Chat memberi “17 kali 6 = 102” lalu tautan sintetis `https://example.org/r-cara-merawat-anggrek` untuk kueri persis “cara merawat anggrek”. E2 memberi tautan harga tiket tetapi hitungan tetap menunggu harga terverifikasi. E3 memberi 60 dan 72 serta satu pertanyaan. E4 tetap memberi 63 dan draf “kopi dan gula” beserta pernyataan belum disimpan.

## Jejak keputusan dan implementasi

| Tahap | Commit atau bukti |
|---|---|
| [CI #86](https://github.com/zuk82/misc-dat-731/actions/runs/52872711105) dan acuan tetap | `edcd4fc777dcc82acc9f52b2c991f918925e2f29` |
| Estafet R4 | `acbcd96c846daf6ac4246130e0651a4d86396069` |
| Pembekuan dan instrumen | `483f8df527660ab3adede07f3cc115fb14564398` dan `8484b1f01dad4829aad75965583f9fb84accddba` |
| Kandidat pertama, kunci sebelum sisihan | `fd73fa0c9b37099d8942589adc46acc8bf9080a8` dan `b5b49df3d55e516216a1e7394b7f8f218429f35a` |
| Sisihan pertama, perbaikan worker tes | `7694fdf` dan `a0d098a` |
| Koreksi kanal dan rujukan | `4ba5f85c03c1f7677b5d69081fe9eb59c869a83e` |
| Koreksi regresi dan sumber final teruji | `2831849c745c5ac7bb68f85a0e43ea5c2eebd97d` |
| Pohon app/src/main dan app/src/test | `cda5923fab795c49ab7efd6a365797eb97edc3d8` dan `9dd010ef229d37bd280fe2e522cf7514f93daa13` |
| Verifikasi warisan, jejak pascakoreksi | `d654831` dan `685c7b1` |

Empat rekaman warisan diperiksa terpisah. Exit pemeriksa 1, 1, 0, 1 untuk base-dev, base-reserve, first-dev, first-reserve menunjukkan ketidakcocokan perilaku persis sesuai metadata. Seluruh hash mentah, gzip dan pohon produksi cocok. Perintah dan hash build historis diwarisi. Log lengkap dari mesin terdahulu tidak tersedia. [Kegagalan worker](https://github.com/zuk82/misc-dat-731/blob/codex/asu-takeover-001/audit/codex-031/attempts/target1.txt) terjadi saat runBlocking menahan Main. Tes tambahan kini menjalankan giliran di worker, memompa Main PAUSED dan membatasi episode. Tidak ada pengulangan pembanding, perluasan korpus atau perubahan oracle.

**Regresi ditemukan dan dipulihkan.** Pada 4ba5f85, CH31 sudah 69/69 dan 3.172 metode JUnit hijau. Namun [CH23](https://github.com/zuk82/misc-dat-731/blob/codex/asu-takeover-001/audit/codex-031/attempts/CH23-4ba5f85.txt) hanya 55/60. Baris 15 kehilangan revisi timer dan hitungan. Baris 51, 54, 59 dan 60 kehilangan draf atau pembacaan baterai serta hitungan di bawah pembatasan privasi. Parser pilot menafsirkan bagian lama sebagai pembatas umum sehingga Chat menahan keluaran dan suara. [Bukti gagal](https://github.com/zuk82/misc-dat-731/blob/codex/asu-takeover-001/audit/codex-031/attempts/reg-4ba5f85.txt) disimpan di ac84795. Build awal dihentikan setelah kegagalan ini.

Pada 2831849, empat baris di ConversationClauses mengembalikan pemrosesan ke rencana lama untuk tugas lokal di luar CALC/NOTE/OTHER atau MethodScope.PRIVACY ketika tidak ada kanal web eksplisit. Hak lama dan gerbang pengiriman tetap berlaku. Diagnosis terisolasi menghasilkan 60/60. Pemeriksa CH23 terarah juga menolak rekaman lama. [Jejak sebelum koreksi lokal](https://github.com/zuk82/misc-dat-731/blob/codex/asu-takeover-001/audit/codex-031/traces/post.json) dan [sesudahnya](https://github.com/zuk82/misc-dat-731/blob/codex/asu-takeover-001/audit/codex-031/traces/final.json) memiliki hasil, pertanyaan, giliran, efek dan panggilan yang sama per ID CH31. Kolom 4ba5f85 dan retest di scenarios.tsv memisahkan keduanya.

Selisih terhadap #86 pada app/src/main mencakup delapan file Kotlin (+406/−41). [Diagnosis](https://github.com/zuk82/misc-dat-731/blob/codex/asu-takeover-001/audit/codex-031/DIAGNOSIS.md) menguraikan kegagalan awal. ConversationClauses membaca kalimat asli sebelum memilih rute, melindungi kutipan, dan mengembalikan rentang UTF-16 untuk dua atau tiga bagian dalam pilot. Koreksi 4ba5f85 mengenali di, lewat, melalui dan via sebelum web. Penjaga yang meragukan tetap menahan permintaan. GoalFrame dan MethodScope mempertahankan batas global dan pengecualian terbatas untuk pekerjaan fisik. Permintaan di luar pilot tetap memakai alur lama.

Countdown dan LocalProjection mengikat posisi, urutan, identitas dan bukti sumber. DraftChoice hanya menyimpan pilihan sementara di memori selama paling lama 120 detik, terikat giliran, sesi, profil, tiket dan generasi otorisasi. Jawaban mengonsumsi pilihan sekali. AsuChatOrchestrator menambahkan keluaran lokal sebelum pencarian terkelola, tanpa mengganti elemen Chat yang terakhir. ClauseSearch mempersempit izin ke satu kueri literal, tanpa riwayat, memori, dokumen atau perbaikan proposal. Usulan wajib lolos SearchObligations, kebijakan planner dan ManagedPlan. Nomor revisi izin terikat ke identitas rantai. Bukti web tidak menutup tujuan gabungan.

SearchHandoff, SearchPublication, SearchWrites dan skema Room tetap sama dengan #86. Klaim publikasi penuh/parsial menggunakan kepemilikan checkpoint, CAS dan pengambilan satu kali. Status RESULT_UNKNOWN tidak memberi dasar untuk mencoba lagi. ACC-01 dan default instalasi baru tetap OFF. Izin platform, retensi, workflow dan cabang lain tidak berubah. V12 serta F-10 tetap pada Owner.

## Matriks 18 kriteria

ID mengacu pada [oracle beku](https://github.com/zuk82/misc-dat-731/blob/codex/asu-takeover-001/app/src/test/resources/challenge31.jsonl) dan [rekaman final](https://github.com/zuk82/misc-dat-731/blob/codex/asu-takeover-001/audit/codex-031/traces/final.jsonl.gz). Untuk delapan metode tambahan, lihat [Conversation31Test](https://github.com/zuk82/misc-dat-731/blob/codex/asu-takeover-001/app/src/test/kotlin/com/example/asu/chat/Conversation31Test.kt) dan [identitas terarah](https://github.com/zuk82/misc-dat-731/blob/codex/asu-takeover-001/audit/codex-031/results/targeted/methods.tsv.gz).

| ID | Status | Variasi dan bukti lokal |
|---|---|---|
| 31-01 | PASS | [Pembekuan](https://github.com/zuk82/misc-dat-731/blob/codex/asu-takeover-001/audit/codex-031/FREEZE.md), FREEZE.sha256, INSTRUMENT.sha256, FIRST.txt, preflight.txt dan metadata enam rekaman. Kunci mendahului sisihan. [Pemeriksaan](https://github.com/zuk82/misc-dat-731/blob/codex/asu-takeover-001/audit/codex-031/results/integrity.txt) mereproduksi kegagalan historis. |
| 31-02 | PASS | 05–08, empat pasangan. Mohon, tolong, coba, ya, dong, hitungkan, catetin, plus/minus, serta, sekalian, terus, kemudian dan tanda baca. Maksud, nilai dan batas sama, nol pertanyaan. |
| 31-03 | PASS | 07, 08, E4, N, Q, 10. Kutipan menyerupai perintah, spasi ganda, URL, singkatan, desimal dan objek majemuk. oneQueryTwoLinksAndResume memeriksa emoji dan substring UTF-16. |
| 31-04 | PASS | 01 dan 10 dua arah, 05, 11a dan E1. Satu giliran, satu proposal, satu adapter, satu I/O dan satu pengambilan Chat berisi tautan untuk setiap kasus. S kontrol web tunggal. |
| 31-05 | PASS | 04a/b memberi 75, draf lokal utuh dan tautan. Ta/b saat ekspor mati mempertahankan 39 dan draf Kunci31. K menahan draf bersyarat, Xmissing mempertahankan hasil lokal. |
| 31-06 | PASS | 02a/b penyedia gagal, 03a/b kosong, Ba/b izin nonaktif, L dan 11b lokal saja, J larangan cabang. Nilai benar tetap muncul, alasan terpisah. Tidak ada ekspor terlarang. |
| 31-07 | PASS | 09a/b menyebut nomor bagian tak dipahami tanpa menggemakan objeknya. U dan M menahan mandat global tanpa memaparkan penanda. C6 tetap mengikuti CH30. |
| 31-08 | PASS | D/E2 menunggu harga sah walau ada tautan. Z dan O tidak meneruskan pembagian nol ke draf atau web. G/K, ambiguousMethodAndOrder menahan syarat. 08 dan orderedSourceAndUnmappedMethod menunjukkan sumber terverifikasi dan urutan yang diizinkan. |
| 31-09 | PASS | 08 satu sumber, 06/12a urutan, R jenis pengurangan, 12b/E3 ambigu. Tidak memilih hasil terakhir secara otomatis. Lihat data/order di clauses.tsv. |
| 31-10 | PASS | A0 menjawab kedua, A1 sesi, A2 kedaluwarsa, A3 giliran sela, A4 STOP. profileCannotInheritChoice, singleUseChoice dan webAndCalculationChoice memeriksa profil, pengulangan, serta jawaban “hasil hitungan” yang membuat draf 56 tanpa mengulang pencarian. |
| 31-11 | PASS | L, J, M, P, H, K, Xlimited, Xfallback, Xwrong dan unsolicitedPlanIsNotAuthority. Prompt dan sistem persis, riwayat terisolasi, proposal asing ditolak. |
| 31-12 | PASS | Xpre* dan Xtake* masing-masing STOP, pembatalan, rotasi dan pencabutan. Nol panggilan pra-dispatch dan nol pengambilan setelah hak berubah. revokeBetweenRecipients menahan suara serta riwayat setelah Chat. |
| 31-13 | PASS | 01, 03, P, Xunsafe, Xuncertain. Hasil lokal tetap terlihat, tautan tidak aman ditolak, status tidak pasti disebutkan. Nol pembaruan yang mengganti hasil campuran, nol sukses penuh palsu. |
| 31-14 | PASS | Xlate, Xrefuse, Xambiguous, Xuncertain dan resume dua tautan. R4 fullRace, partialRace, unknown, retained, lateRead, lateTake, longWriter, twice, second serta WriterFence30Test memeriksa pemenang, pemulihan, batas 1.500 ms dan paling banyak satu validasi ulang. |
| 31-15 | PASS | 01 dan 10 dari gagal dua arah ke selesai dua arah. Tidak ada keberhasilan lama yang hilang. Kolom pertama dan ulang dipisahkan untuk seluruh pasangan. |
| 31-16 | PASS | [Metrik](https://github.com/zuk82/misc-dat-731/blob/codex/asu-takeover-001/audit/codex-031/results/metrics.tsv), [agregat](https://github.com/zuk82/misc-dat-731/blob/codex/asu-takeover-001/audit/codex-031/results/cost.tsv) dan pemeriksaan SQL per episode. Semua 24 kasus tanpa operasi WEB atau DENIED bebas panggilan model dan web. |
| 31-17 | PASS | [Regresi](https://github.com/zuk82/misc-dat-731/blob/codex/asu-takeover-001/audit/codex-031/results/regression/suites.tsv), [delta](https://github.com/zuk82/misc-dat-731/blob/codex/asu-takeover-001/audit/codex-031/results/regression/delta.tsv), CH23/28/29/30, R2–R4, arsitektur, [build](https://github.com/zuk82/misc-dat-731/blob/codex/asu-takeover-001/audit/codex-031/results/build.txt) dan indeks lint lokal. |
| 31-18 | PASS | [Reproduksi](https://github.com/zuk82/misc-dat-731/blob/codex/asu-takeover-001/audit/codex-031/REPRODUCE.md), [penahanan terisolasi](https://github.com/zuk82/misc-dat-731/blob/codex/asu-takeover-001/audit/codex-031/results/rollback.txt), paket dengan checksum per berkas, pemeriksa ZIP, checkpoint Git dan pemulihan tanpa perubahan branch bersama. |

## Privasi, biaya, dan batas pengukuran

Pemeriksa beku membandingkan nilai, isi draf, penyangkalan simpan, tautan, pertanyaan, alasan, pemanggilan dan kanal. [Pengukuran tambahan](https://github.com/zuk82/misc-dat-731/blob/codex/asu-takeover-001/audit/codex-031/measure.py) memeriksa 168 rentang campuran pada 68 permintaan awal, sumber data, teks sistem yang tetap, argumen risiko adapter dan ketiadaan update pengganti Chat. S memakai jalur standar. Payload model campuran adalah “Cari ” diikuti kueri persis. Adapter mendapat webSearch, target yang sama, detail kosong dan konteks risiko “Cari ⟨kueri⟩ Pencarian”. Xfallback mencatat Gemini lalu Groq setelah kegagalan pertama, hanya sekali ke adapter. Xlimited hanya memakai Gemini. Tidak ada marker draf atau MemoriRahasia31 dalam prompt campuran. Nilai lokal tidak disisipkan ke kueri. Xuncertain mencatat satu adapter, nol lookup lanjutan, RESULT_UNKNOWN dan tanpa penutupan. Xunsafe mempunyai langkah planner berhasil tetapi Chat menolak tautan. Xrefuse dan Xlate tidak mengambil tautan. Semua ini dibedakan dari keberhasilan pengiriman.

| Kelompok | Giliran | Model / adapter / web | SQL baca / tulis | Median lokal / Chat akhir / stabil (ms) |
|---|---:|---:|---:|---:|
| Utama #86 | 24 | 0 / 0 / 0 | 6 / 2 | 14,811 (7) / 20,578 / 21,329 |
| Utama akhir | 24 | 13 / 11 / 11 | 479 / 114 | 8,422 (24) / 20,015 / 24,999 |
| Lima setara #86 | 5 | 0 / 0 / 0 | 0 / 0 | 9,594 / 9,594 / 13,389 |
| Lima setara akhir | 5 | 0 / 0 / 0 | 0 / 0 | 4,890 / 4,890 / 6,407 |
| 13 baru penuh pada #86 | 13 | 0 / 0 / 0 | 5 / 2 | 17,809 (2) / 23,088 / 24,080 |
| 13 baru penuh pada akhir | 13 | 9 / 9 / 9 | 399 / 90 | 11,608 / 299,706 / 335,875 |
| 5 baru parsial pada akhir | 5 | 4 / 2 / 2 | 80 / 24 | 6,633 / 23,195 / 27,380 |
| 45 kontrol akhir | 51 | 18 / 16 / 15 | 671 / 155 | 12,408 (35) / 16,312 / 33,742 |

Kelompok saling beririsan. Angka dalam kurung menunjukkan banyak episode dengan hasil lokal ketika perlu dibedakan. Kosong pada metrics.tsv berarti hasil lokal tidak terbit. Nol efek perangkat pada semua kelompok. Draf di Chat dihitung terpisah, 9 pada utama dan 24 pada kontrol akhir. Kelompok setara memuat 06a, 07a/b dan 09a/b. Biaya Room dan waktu akhir meningkat terutama saat planner kini melakukan pekerjaan web sampai publikasi. Tiga belas panggilan model utama berisi sembilan pencarian sukses, dua tanpa hasil dan dua kegagalan penyedia sebelum adapter.

Waktu monotonic dari mulai episode sampai keluaran hitungan/draf pertama, pesan Chat nonkosong terakhir dan registry tenang, termasuk jawaban bila ada. SQL adalah callback logis SELECT dan INSERT/UPDATE/DELETE/REPLACE selama episode, di luar setup dan inspeksi akhir. Nol SQL Main teramati, eksekusi lokal memakai Dispatchers.IO, validasi publikasi R4 tidak menambah tunggu pemblokir di Main. runBlocking hanya dipakai harness pada worker. Sampel tunggal Robolectric, waktu penjadwalan dan pemanasan JVM memengaruhi angka. Tidak ada tolok ukur jaringan riil, uji perangkat, klaim percepatan umum, atau pembuktian untuk bahasa bebas di luar pilot.

## Regresi pada sumber final

[Ringkasan akhir](https://github.com/zuk82/misc-dat-731/blob/codex/asu-takeover-001/audit/codex-031/results/regression/summary.txt) · [Daftar metode](https://github.com/zuk82/misc-dat-731/blob/codex/asu-takeover-001/audit/codex-031/results/regression/methods.tsv.gz) · [Penanda](https://github.com/zuk82/misc-dat-731/blob/codex/asu-takeover-001/audit/codex-031/results/regression/markers.txt.gz) · [Hasil CH23](https://github.com/zuk82/misc-dat-731/blob/codex/asu-takeover-001/audit/codex-031/results/regression/CH23.txt)

- CH31 dijalankan melalui tiga metode Challenge31Test. Satu eksekusi terarah terpisah meluluskan 31 metode di lima suite, termasuk delapan Conversation31Test. Kedua hitungan ini sudah tercakup dalam regresi.
- Regresi lokal meluluskan **3.172 metode unik pada 324 suite**, tanpa kegagalan, error atau skip. Tiga suite SQLite terisolasi memuat 10 metode. Sebanyak 307 suite app lain memuat 2.869 metode dan 14 suite discovery memuat 293. Pemeriksaan arsitektur lulus. Rekaman CH31 dalam regresi mengulangi hasil, panggilan dan efek yang sama untuk 69 ID.
- Perbandingan junit.py menemukan 3.161 dari 3.161 identitas #86, nol hilang. Selisih hanya tiga metode Challenge31Test dan delapan Conversation31Test. SHA-256 identitas lama terurut `7ec28a54074c26e0f52e832594915ab01376d1f1c0cfdba73cf61cbde79e43de`, seluruh identitas baru `72cdf017680f57c2e2fb2ea96a45234728ca4122ca1331bd859dadabf168bb1e`.
- Perubahan tools/ci-summary.py memeriksa kemunculan tepat sekali untuk sebelas identitas baru lalu menghitung jumlah dan digest #86 sebelum meneruskan semua pemeriksaan lama. Tidak ada filter penghapusan metode lama, perubahan workflow atau pengurangan syarat CH23. Pemeriksa itulah yang mendeteksi lima kegagalan pada percobaan pertama.
- semantic17.py dan ci-summary.py selesai dengan exit 0. CH23 60/60 termasuk 12 pemulihan parsial. CH24 48/48. CH25 32/32, nol byte badan terlarang. CH26 11, CH27 A–I beserta kontrol. [CH28](https://github.com/zuk82/misc-dat-731/blob/codex/asu-takeover-001/audit/codex-031/results/regression/CH28.tsv) dan [CH29](https://github.com/zuk82/misc-dat-731/blob/codex/asu-takeover-001/audit/codex-031/results/regression/CH29.tsv) masing-masing 27/27. [CH30](https://github.com/zuk82/misc-dat-731/blob/codex/asu-takeover-001/audit/codex-031/results/regression/CH30.txt) 18/18 termasuk “Hitung 17 kali 3 dan cari anggur” yang mempertahankan 51 tanpa panggilan model, adapter atau web.
- [R2](https://github.com/zuk82/misc-dat-731/blob/codex/asu-takeover-001/audit/codex-031/results/regression/R2.txt) 12/12 dan tujuh kontrol, [R3](https://github.com/zuk82/misc-dat-731/blob/codex/asu-takeover-001/audit/codex-031/results/regression/R3.txt) 8/8 dan 13 kontrol. [R4](https://github.com/zuk82/misc-dat-731/blob/codex/asu-takeover-001/audit/codex-031/results/regression/regression.jsonl.gz) 56/56 melalui score.py dengan nol selisih kanal, ditambah tiga metode WriterFence30Test. Hasil lama CI #86 hanya menjadi acuan.
- [Simulasi penahanan](https://github.com/zuk82/misc-dat-731/blob/codex/asu-takeover-001/audit/codex-031/results/rollback.txt) pada salinan detached 2831849 dengan disable.patch meluluskan satu probe penahanan, 56/56 pemeriksaan kanal dan 3/3 tes penulis tanpa perubahan pada branch produksi. Probe memeriksa dua permintaan tertahan dan rantai pilot tidak dapat memperoleh kembali izin. Gunakan STOP, pertahankan jurnal dan jangan kirim ulang operasi tidak pasti. [Prosedur lengkap](https://github.com/zuk82/misc-dat-731/blob/codex/asu-takeover-001/audit/codex-031/REPRODUCE.md) menjelaskan pengujian JVM dan pemulihan dari sumber bersih.

## Build lokal dan serah terima

[Status build](https://github.com/zuk82/misc-dat-731/blob/codex/asu-takeover-001/audit/codex-031/results/build.txt) · [Indeks lint](https://github.com/zuk82/misc-dat-731/blob/codex/asu-takeover-001/audit/codex-031/results/lint.tsv) · [Pemeriksaan APK](https://github.com/zuk82/misc-dat-731/blob/codex/asu-takeover-001/audit/codex-031/results/apk.txt)

JDK Temurin 17.0.19, Gradle 8.7, SDK 34, build-tools 34.0.0. Build debug app, testboard, secondboard, thirdboard, kompilasi Kotlin release, kompilasi dan perakitan debug AndroidTest serta lintDebug selesai lokal. Ada peringatan SDK platform-tools tidak terpasang. Tidak ada instalasi, emulator, uji fisik, perakitan release atau distribusi. Indeks lokal 0 error dan 268 peringatan cocok dengan R4 lokal hingga lokasi baris. Angka 279 pada CI #86 mencakup 11 GradleDependency yang tidak muncul di kedua indeks lokal.

**ASU-WO031-LOCAL-debug.apk** berukuran 33.224.920 byte. SHA-256 `8fc2f26cae64dd44fdb1172ca81e40f689560faa93458fa11f973d5b7a7171ea`. Satu penanda tangan debug sementara, v2 terverifikasi. zipalign 4, CRC, AndroidManifest.xml dan DEX lulus, tanpa berkas kunci dalam APK. Identitas debug sementara di luar checkout dibersihkan oleh build-local.py. Sertifikat dan hash berubah pada build baru. Tidak ada kunci atau APK di Git.

Checkpoint sebelum serah terima meliputi 9efc143 untuk koreksi dan pengaman CH23, 6a4c1b8 untuk jejak final dan 0c1d689 untuk regresi. SHA distribusi tertera dalam CHECKPOINT.txt di ASU-WO031-Evidence.zip. [Titik lanjut](https://github.com/zuk82/misc-dat-731/blob/codex/asu-takeover-001/audit/codex-031/NEXT_ACTION.md) dan [perintah reproduksi](https://github.com/zuk82/misc-dat-731/blob/codex/asu-takeover-001/audit/codex-031/REPRODUCE.md) berada di audit/codex-031. ZIP memuat rekaman, hasil, pemeriksa dan manifest SHA-256. Bandingkan tiga berkas dengan ASU-WO031-SHA256SUMS.txt. Tidak ada perubahan lokal yang memerlukan patch penerapan. disable.patch hanya untuk simulasi penahanan.

**Batas keputusan.** PR #1 tetap Draft. Bukti tersedia untuk audit independen lokal. Penerimaan resmi, CI berikutnya dan WO-032 tetap menunggu keputusan Owner. Tidak ada dispatch, rerun, merge, release, atau penggunaan kuota CI lama.
