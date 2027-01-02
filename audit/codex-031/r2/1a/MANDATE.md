# WO-ASU-CODEX-031-R2-1A

## Engineering Correction — Runtime, Authority & Evidence Integrity

Kode verifikasi ASU-031-R21A-CP70
Project aSu Android
Repository zuk82/misc-dat-731
Branch codex/asu-takeover-001
Role Engineering Executor
Prioritas CRITICAL
Metode GitHub Actions First dan checkpoint estafet.

Baca seluruh mandat sampai penanda akhir sebelum bekerja.

## 1. Identitas sumber

Produksi CP69
96ef1bf413cfea779e490b069dab9a8a64804d50

Bukti CP70
264bd8fa314370b119862e8fdafc109f8dfe9158

HEAD penyerahan
9ee54a08aa637de19f12e3131d77beb19418b0d9

CI #96
Run 53257566152

PR #1 tetap Draft.

Verifikasi remote, ancestry, identitas kandidat, kesetaraan tree produksi dan checkpoint terbaru.

Apabila terdapat perkembangan remote, periksa delta sebelum menentukan titik kerja. Jangan menimpa pekerjaan Eksekutor lain.

Gunakan worktree terisolasi apabila checkout awal berada pada main atau branch berbeda.

## 2. Dokumen wajib

Baca secara selektif dan menyeluruh bagian relevan.

- audit/codex-031/r2/0/
- audit/codex-031/r2/1/
- audit/codex-031/r2/1/closure/
- audit/codex-031/r2/1/closure-delivery/GITHUB_HANDOFF.md
- audit/codex-031/r2/mandates/WO-ASU-CODEX-031-R2-1-CLOSURE.md
- Paket EXECUTOR audit ASU-A015-R2-1-A terlampir.

SHA-256 paket EXECUTOR audit A015-A

6bd004a7c9a5bedd0ecf359d2f559cc1959e5eb25a02e4ade94e31ee13bd644a

Cocokkan checksum dan manifest internal.

Jangan meminta PRIVATE.zip.
Jangan membuka 32 pasangan sisihan.

Jika lampiran tidak tersedia, lanjutkan pemeriksaan sumber dan pekerjaan independen yang memungkinkan. Catat bukti yang belum tersedia. Jangan mengarang isi lampiran atau mengklaim reproduksi yang belum terjadi.

## 3. Keputusan Project Owner

R2-0 PASS.
R2-1 PARTIAL.
Penutupan R2-1 REJECT berdasarkan audit A015.
R2-1A diotorisasi untuk implementasi korektif.

Anda diizinkan melakukan perubahan produksi terbatas, pengujian, fixture, pemeriksa bukti, dokumentasi, commit dan push pada branch pengembangan resmi.

Perubahan harus memiliki keterkaitan langsung dengan temuan mandat ini.

Room tetap versi 18.
Migrasi 18 menuju 19 belum diotorisasi.

R2-1B merupakan pekerjaan arsitektur kecerdasan terpisah.
R2-2 belum diotorisasi.

## 4. Tujuan utama

Perbaiki kelemahan runtime, kewenangan tindakan, konkurensi, anggaran provider dan integritas bukti.

Pertahankan kecerdasan, keberhasilan pekerjaan sah, privasi, efisiensi dan kompatibilitas aplikasi.

Jangan memperoleh kelulusan dengan mempersempit fungsi produk, menolak seluruh permintaan, menambah klarifikasi yang tidak diperlukan, menghapus pengujian atau melonggarkan oracle.

## 5. A015-A AUD01 — Jam dan tenggat O3

Audit independen menemukan 9 dari 18 percobaan terlarang diterima pada simulasi tidur API 33.

Pembanding elapsed menerima 0 dari 18.

Periksa penggunaan kombinasi System.nanoTime dan SystemClock.elapsedRealtimeNanos.

Tetapkan satu sumber waktu monotonik Android yang mencakup deep sleep untuk seluruh perhitungan O3.

Gunakan elapsedRealtimeNanos pada jalur produksi apabila sesuai dengan kontrak.

Clock harus dapat diinjeksi secara deterministik dalam pengujian.

Ketentuan wajib.

- Awal waktu sejak konflik pertama yang memenuhi syarat.
- Batas tetap 1.500 ms.
- Delta kurang dari 1.500 ms dapat memenuhi syarat.
- Delta tepat atau lebih dari 1.500 ms wajib ditolak.
- Tidak memulai ulang waktu akibat pergantian penerus.
- Tidak memulai ulang waktu akibat perubahan kanal.
- Jangan menggunakan wall clock untuk tenggat O3.
- Pertahankan pemeriksaan hingga titik take sebenarnya.
- Tangani nilai waktu tidak valid secara konservatif.

Pisahkan tenggat pengiriman otomatis dari kebijakan retensi hasil.

Jangan memperpanjang batas untuk menyembunyikan lag.

Uji minimal 1.499, 1.500, 1.501 dan 1.650 ms, dengan variasi ketertinggalan scheduler, deep sleep, perbedaan kemajuan clock, Main tertunda dan dua penerus.

Pertahankan kontrol keberhasilan sebelum tenggat.

## 6. A015-A AUD02 — Callback suara dan otorisasi

Audit menemukan masukan recognizer lama diproses setelah pergantian profil dan sesi, termasuk A-B-A.

Telusuri seluruh siklus callback suara.

- Registrasi.
- Peluncuran pengenalan.
- Penerimaan hasil.
- Penempatan pada input.
- Pengiriman otomatis bila tersedia.
- Riwayat, tampilan, provider dan efek lanjutan.
- Pembatalan dan penghancuran lifecycle.

Ikat callback pada identitas pemilik yang benar, profil, sesi, generasi dan otorisasi relevan.

Validasi kembali pada titik penerimaan akhir.

Callback lama wajib ditolak setelah kehilangan hak, meskipun profil kemudian kembali ke identitas awal.

Uji minimal.

1. Pemilik sah tanpa perubahan.
2. Pergantian profil.
3. Pergantian sesi pada profil sama.
4. Profil A-B-A.
5. STOP.
6. Pencabutan dan pemberian ulang izin.
7. Activity recreation.
8. Fragment recreation.
9. Pembatalan recognizer.
10. Callback terlambat atau berulang.

Buktikan tidak ada masukan, jawaban, penyimpanan, provider maupun efek tidak sah.

Jangan merusak pengenalan suara yang sah.

## 7. A015-A AUD03 — TTS, ACK dan timeout

Audit menemukan ACK audio positif ketika mesin belum siap serta kemungkinan kehilangan status coroutine setelah take berhasil.

Bedakan secara eksplisit.

- Belum ditawarkan.
- Ditawarkan.
- Konflik tanpa take.
- Take berhasil.
- Enqueue diterima.
- Enqueue ditolak.
- Penyelesaian terkonfirmasi.
- Status ambigu.
- Dibatalkan atau kedaluwarsa.

Sesuaikan representasi dengan arsitektur aktual tanpa membuat kompleksitas yang tidak diperlukan.

ACK positif harus memiliki arti yang dapat dibuktikan.

Jangan menganggap pemanggilan fungsi sebagai bukti penerimaan audio.

Jangan menganggap enqueue sebagai bukti audio telah terdengar oleh pengguna.

Periksa race timeout sebelum dan setelah take, termasuk withTimeoutOrNull dan pembatalan coroutine.

Take yang telah berhasil tidak boleh dilaporkan sebagai pasti belum terjadi.

Status ambigu tidak memperoleh replay otomatis.

Uji mesin belum siap, gagal inisialisasi, enqueue gagal, timeout, shutdown, STOP, perubahan sesi, callback terlambat, dan jalur sukses normal.

Pisahkan bukti sintetis dari perangkat fisik.

## 8. A015-A AUD04 dan AUD07 — Konkurensi dan pemulihan

Audit menemukan objek baru dapat memulai ulang waktu dan kesempatan pengiriman.

Dua instance terpisah dapat melakukan take pada uji komponen tanpa CAS luar.

CAS Room menahan jalur integrasi yang telah diuji.

Petakan identitas pekerjaan dari sumber sampai penerima akhir.

Periksa seluruh constructor, factory, wrapper, retry, recovery dan jalur rekonstruksi.

Pastikan batas kesempatan berlaku atas identitas pekerjaan logis sesuai kontrak O3, termasuk ketika objek direkonstruksi dalam proses yang sama.

Jangan mengandalkan keberadaan CAS tanpa membuktikan bahwa setiap jalur produksi terkait melewatinya.

Periksa khusus.

- Dua penerus bersamaan.
- Dua instance untuk pekerjaan sama.
- Konflik pekerjaan yang tidak berkaitan.
- Receiver kehilangan kesiapan.
- Aktivitas dibuka ulang.
- Room dibuka ulang.
- Claim sebelum take.
- Take sebelum ACK.
- ACK sebelum settlement.
- Pembatalan dan timeout.
- Kematian proses pada batas transaksi.

Perbaiki seluruh jalur yang dapat dikoreksi secara aman menggunakan schema 18.

Jangan menambah tabel, kolom atau penyimpanan persisten tersembunyi sebagai jalan pintas.

Jika pemulihan lintas proses memerlukan catatan persisten baru, dokumentasikan batas kemampuan schema 18 dan serahkan kebutuhan tersebut kepada R2-2.

Jangan menyatakan exactly-once lintas proses tanpa bukti yang memadai.

Tidak boleh ada replay otomatis atas status ambigu.

## 9. Pemeriksaan tambahan kewenangan penerima

Analisis statis tambahan menunjukkan kemungkinan pemeriksaan current pada IO tidak diulang ketika take berlangsung di Main.

Periksa AsuChatOrchestrator, SearchHandoff, SearchPublication, DeliveryAuthority dan dependensi aktual yang terkait.

Buktikan bahwa perubahan STOP, generasi, profil, sesi dan izin antara pemeriksaan awal dan take tidak menyebabkan penerimaan tidak sah.

Periksa keterkaitan antara keberhasilan suara, pengiriman Chat dan penulisan riwayat.

Hak DISPLAY, STORE, SPEAK, EXPORT dan ACT harus dipertahankan sesuai kontrak masing-masing.

Kegagalan satu kanal tidak boleh otomatis menghapus hak atau keberhasilan kanal lain tanpa dasar kontrak.

Jangan menjalankan SQL, operasi berkas atau pekerjaan berat di Main untuk memenuhi pemeriksaan ini.

## 10. A015-A AUD05 — Anggaran provider

Audit menemukan rekonstruksi melalui parsing ulang dan wrapper teks dapat membuka kembali anggaran.

Pada web, dua permintaan dapat menjadi dua ditambah dua melalui pembungkusan ulang.

Telusuri minimal.

- GoalFrame.
- RemoteTurn.
- TwoBrainRouter.
- AiBrain.
- ProviderBudget.
- ProviderUsage.
- WebSearchClient.
- ClauseSearch.
- AsuChatOrchestrator.
- Wrapper, retry, fallback dan callback relevan.

Gunakan identitas operasi logis yang eksplisit.

Pertahankan anggaran yang sama selama masih dalam operasi logis yang sama.

Jangan memakai kesamaan teks sebagai satu-satunya identitas pekerjaan.

Pengguna yang secara sah memulai permintaan baru harus tetap memperoleh anggaran baru.

Pertahankan batas kontrak provider dan web yang telah disahkan.

Periksa percobaan gagal, 429, timeout, pembatalan, partial response, streaming, fallback, retry dan rekonstruksi frame.

Jangan membuka fallback baru setelah keluaran parsial apabila kontrak melarangnya.

Jangan mencampurkan anggaran tujuan independen yang memang memperoleh otorisasi terpisah.

Gunakan transport sintetis.
Dilarang menghubungi provider produksi.

## 11. A015-A AUD06 — Integritas pemeriksa R3

Audit menemukan 12 dari 39 kontradiksi sintetis masih diterima pemeriksa CP69.

Reproduksi dan periksa minimal seluruh variasi berikut.

- order
- fakeEvent
- replayModel
- fakeSettlement
- journal
- missingRaw
- wrongSource
- oldData
- lateRights
- snapshotAfter
- crossSuccess
- widenTime

Pertahankan seluruh pemeriksaan sah sebelumnya, termasuk empat koreksi DL-R21-01.

Periksa hubungan antara sumber, identitas pekerjaan, urutan, waktu, penerima, otorisasi, take, ACK, settlement, jurnal dan bukti mentah.

Periksa kebutuhan saksi D selama penawaran kedua.

Gunakan validasi semantik, bukan hanya kecocokan hash atau keberadaan kolom.

Pemeriksa tidak boleh menerima kontradiksi setelah pelaku uji memperbarui checksum.

Pertahankan variasi positif sah, termasuk perbedaan pemenang penerus yang benar-benar diizinkan.

Dilarang melakukan hardcode terhadap ID mutasi, angka waktu sampel atau jawaban fixture agar lulus.

Tambahkan mutasi independen yang belum pernah digunakan sebelumnya.

Buktikan seluruh kontrol positif tetap diterima.

Perubahan tools/ci-summary.py diizinkan apabila diperlukan untuk memperkuat pemeriksaan.

Perubahan workflow GitHub tidak diizinkan.

## 12. Koreksi pengukuran kecerdasan

Dev Lead mengonfirmasi kelemahan pada intelligence.py.

Episode chat menerima penolakan, tetapi diberi IMPLEMENTED_VERIFIED menggunakan jawaban dari episode recover.

Perbaiki pemeriksa dan rekonsiliasi hasil historis.

Setiap subtujuan harus dinilai berdasarkan bukti episode yang memenuhi oracle terkait.

Keberhasilan kontrol lain tidak boleh menggantikan kegagalan episode utama.

Bedakan secara eksplisit.

- Penyelesaian pekerjaan sah.
- Penahanan yang benar.
- Pratinjau yang benar.
- Penolakan berlebihan.
- Klarifikasi yang diperlukan.
- Kehilangan subtujuan.
- Hasil parsial sah.
- Tidak terverifikasi.

Hitung ulang hasil 34 subtujuan menggunakan bukti yang tersedia.

Jangan mempertahankan angka 32/34 apabila tidak lagi didukung pemeriksa yang benar.

Jangan mengubah arsitektur bahasa, planner atau semantik umum dalam mandat ini.

Serahkan kebutuhan koreksi kecerdasan kepada R2-1B.

## 13. A015-A AUD08–AUD11

Pertahankan kegagalan CI #94 sebagai bukti historis.

Jangan mengarang penyebab spesifik ketika saksi per kasus tidak tersedia.

Tambahkan diagnostik tersanitasi yang memungkinkan kegagalan serupa diidentifikasi pada masa depan.

Rekonsiliasi perbedaan lint 268 dan 279 berdasarkan konfigurasi, versi dan identitas masalah.

Periksa keutuhan APK, tanda tangan dan hasil build.

Perbaiki ketidakkonsistenan dokumentasi antara CP63, CP69, CP70 dan HEAD penyerahan.

Pertahankan seluruh keterbatasan historis.

## 14. Pembekuan sebelum perubahan

Sebelum perubahan produksi pertama, wajib membuat checkpoint yang memuat.

- Identitas sumber.
- Daftar temuan dan klasifikasi.
- Skenario reproduksi.
- Oracle dan kontrol positif.
- Matriks kegagalan.
- Anggaran CI.
- Rencana rollback.
- Daftar perubahan yang diusulkan.

Reproduksi CP69 menggunakan fixture dan bukti yang sah sebelum melakukan koreksi terkait.

Pisahkan kegagalan kandidat lama, kegagalan instrumen dan keterbatasan lingkungan.

Jangan mengubah oracle setelah melihat hasil tanpa mencatat alasan, delta dan dampaknya.

## 15. Tahapan implementasi

Laksanakan berurutan.

P0 — Verifikasi sumber, bukti dan pembekuan.
P1 — Reproduksi temuan A015.
P2 — Koreksi O3 dan clock.
P3 — Koreksi callback dan kewenangan.
P4 — Koreksi TTS, ACK dan timeout.
P5 — Koreksi deduplikasi dan identitas pekerjaan.
P6 — Koreksi anggaran provider dan web.
P7 — Penguatan pemeriksa R3 dan kecerdasan.
P8 — Regresi, performa, kompatibilitas dan rollback.
P9 — CI final, rekonsiliasi dan penyerahan GitHub.

Setiap tahap harus menghasilkan bukti terukur.

Jangan berhenti setelah menyusun proposal.
Mandat ini mengotorisasi implementasi aktual dalam lingkup yang ditentukan.

Lanjutkan seluruh tahapan yang dapat dilaksanakan tanpa meminta persetujuan ulang untuk pekerjaan yang telah diotorisasi.

## 16. GitHub Actions First

Gunakan GitHub Actions sebagai jalur utama untuk pengujian yang didukung workflow.

Gunakan Cloud untuk implementasi, diagnostik, reproduksi terarah dan eksperimen yang tidak tersedia di workflow.

Anggaran maksimal 5 dispatch baru.
Rerun maksimal 1 dan hanya untuk gangguan infrastruktur yang dapat dibuktikan.

Anggaran berlaku kumulatif lintas estafet.

Jangan menjalankan dispatch hanya untuk menghabiskan anggaran.

Tunggu run aktif selesai sebelum dispatch berikutnya apabila workflow menggunakan cancel-in-progress.

Gunakan standard GitHub-hosted runner yang tersedia.
Jangan menggunakan runner berbayar tambahan.

Gunakan integrasi GitHub atau gh yang telah terautentikasi dan diizinkan.

Jangan membuat, menyalin atau meminta kredensial baru.

Catat run ID, attempt, SHA, alasan, hasil, artefak dan sisa anggaran pada CI_LEDGER.tsv.

Regresi final harus mencakup keseluruhan identitas 3.193 pengujian terdahulu beserta pengujian baru yang relevan.

Rekonsiliasi setiap perubahan jumlah tes.

Pastikan emulator API 29 dan 33, build debug, kompilasi release, lint dan tanda tangan APK diperiksa sesuai kemampuan workflow.

Jangan menganggap CI hijau sebagai bukti seluruh jalur runtime telah memenuhi kontrak.

## 17. Efisiensi dan performa

Ukur kandidat awal dan akhir dengan keluaran setara.

Periksa minimal.

- p50, p95 dan p99.
- Waktu respons pertama dan akhir.
- Operasi berkas dan SQL Main.
- Total operasi berkas dan SQL.
- Penggunaan model dan web.
- Jumlah HTTP dan byte payload.
- Alokasi dan penggunaan memori bila tersedia.
- Latensi callback, konflik, take dan ACK.
- Penyelesaian subtujuan sah.

Pisahkan warm-up dan pengukuran utama.

Jangan melakukan pengukuran sensitif bersamaan dengan kompilasi atau regresi berat.

Pertahankan ambang yang telah disahkan.

Penghematan yang berasal dari pekerjaan sah yang tidak dikerjakan tidak boleh diklaim sebagai peningkatan efisiensi.

Tidak boleh menambah polling aktif, busy waiting, sleep arbitrer atau timeout yang diperpanjang untuk menutupi kegagalan.

## 18. Rollback

Sediakan rollback per kelompok perubahan.

Uji reverse dan forward patch pada salinan bersih.

Periksa kompilasi dan perilaku tiap kelompok yang layak dipulihkan secara independen.

Jangan merekomendasikan rollback yang menghidupkan kembali pelanggaran privasi, duplikasi atau kehilangan otorisasi tanpa mengungkapkan risikonya.

Pertahankan data, schema dan kompatibilitas pengguna.

Rollback source saja tidak cukup untuk menyatakan rollback perilaku aman.

## 19. Checkpoint dan estafet

Mulai CP71 apabila belum digunakan.

Jika remote sudah berkembang, gunakan nomor berikutnya yang sah tanpa menimpa checkpoint lama.

Simpan seluruh pekerjaan di bawah

audit/codex-031/r2/1a/

Setiap checkpoint penting wajib di-commit, di-push dan diverifikasi pada GitHub.

Minimal mencatat.

- SHA sumber dan SHA implementasi.
- Tahapan selesai.
- Temuan terbuka.
- Bukti dan checksum.
- Perubahan produksi.
- Perintah reproduksi.
- Hasil pengujian.
- CI_LEDGER.tsv.
- Sisa anggaran.
- NEXT_ACTION.md.

Buat checkpoint setelah pembekuan, setiap kelompok koreksi besar, sebelum dispatch penting, setelah hasil CI dan sebelum penyerahan akhir.

Jika kuota atau konteks mendekati batas, prioritaskan checkpoint remote dan paket estafet.

Eksekutor berikutnya harus dapat melanjutkan langsung dari GitHub tanpa meminta Owner mengunggah ulang seluruh pekerjaan.

Jangan mengulang pengujian sah yang masih dapat digunakan berdasarkan kesetaraan sumber, konfigurasi dan bukti.

## 20. Publikasi bukti GitHub — WAJIB

Seluruh hasil audit tersanitasi yang digunakan, laporan engineering, matriks, sumber pengujian, pemeriksa, bukti reproduksi dan paket penyerahan wajib tersedia melalui GitHub.

Gunakan pola fallback repository CP70 yang telah terbukti berhasil.

Lokasi utama

audit/codex-031/r2/1a/

Lokasi distribusi

audit/codex-031/r2/1a-delivery/

Sediakan minimal.

1. OWNER.md
2. ENGINEERING.md
3. ACCEPTANCE.tsv
4. FINDINGS.tsv
5. FAILURE_MATRIX.tsv
6. AUTHORITY.tsv
7. CALLBACK.tsv
8. PROVIDER_BUDGET.tsv
9. R3_MUTATIONS.tsv
10. INTELLIGENCE.tsv
11. PERFORMANCE.tsv
12. ROLLBACK.md
13. CI_LEDGER.tsv
14. EVIDENCE_INDEX.tsv
15. CHECKPOINTS.tsv
16. REPRODUCE.md
17. NEXT_ACTION.md
18. RELEASE_NOTES.md
19. EXECUTOR.zip
20. EVIDENCE.zip
21. SHA256SUMS.txt
22. GITHUB_HANDOFF.md

Sertakan salinan mandat ini dan sumber audit publik yang diizinkan setelah pemeriksaan sanitasi.

APK debug tetap menggunakan artefak GitHub Actions.
Cantumkan URL, run ID, artifact ID, digest, ukuran dan masa retensi apabila tersedia.

Jangan memasukkan APK, cache Gradle, SDK atau dependensi besar ke Git.

Dilarang mempublikasikan PRIVATE.zip, kredensial, token, private key, informasi akun, data pengguna, korpus sisihan atau informasi sensitif.

Periksa isi arsip sebelum push.

Unduh ulang paket penyerahan dari GitHub.
Verifikasi checksum, ekstraksi, kelengkapan dan reproduksi pada checkout bersih.

Gunakan URL permanen berbasis SHA.

Apabila publikasi gagal, laporkan penyebab aktual dan pertahankan status penyerahan PARTIAL.

Link lokal /workspace saja tidak memenuhi syarat penyerahan akhir.

## 21. Acceptance criteria

Nilai setiap kriteria secara terpisah.

RA01 Identitas sumber dan ancestry.
RA02 Integritas paket audit.
RA03 Pembekuan sebelum koreksi.
RA04 Reproduksi AUD01–AUD07.
RA05 Clock O3 sesuai kontrak.
RA06 Batas tepat 1.500 ms ditolak.
RA07 Deep sleep dan scheduler tertunda.
RA08 Dua penerus tanpa take ganda.
RA09 Rekonstruksi objek tanpa kesempatan tambahan.
RA10 Isolasi konflik pekerjaan berbeda.
RA11 Callback lintas profil ditolak.
RA12 Callback lintas sesi dan A-B-A ditolak.
RA13 STOP dan perubahan generasi.
RA14 Otorisasi akhir pada Main.
RA15 Preservasi masukan suara sah.
RA16 ACK TTS sesuai keadaan sebenarnya.
RA17 Timeout sebelum dan sesudah take.
RA18 Status ambigu tanpa replay otomatis.
RA19 Independensi Chat, TTS dan riwayat.
RA20 Anggaran provider lintas wrapper.
RA21 Anggaran web lintas rekonstruksi.
RA22 Preservasi permintaan baru yang sah.
RA23 Pemeriksaan seluruh mutasi A015.
RA24 Preservasi kontrol positif R3.
RA25 Mutasi tambahan independen.
RA26 Koreksi pemeriksa kecerdasan.
RA27 Rekonsiliasi seluruh 34 subtujuan.
RA28 Preservasi privasi dan modalitas.
RA29 Tidak ada regresi fungsi sah.
RA30 Operasi Main dan performa.
RA31 Regresi lengkap dan identitas tes.
RA32 Emulator API 29 dan 33.
RA33 Build, lint dan tanda tangan.
RA34 Rollback source dan perilaku.
RA35 Integritas checkpoint estafet.
RA36 Penyerahan GitHub terverifikasi.
RA37 Batas kemampuan schema 18 terdokumentasi.
RA38 Prasyarat R2-1B dan R2-2 terdokumentasi.

Gunakan status.

PASS
PARTIAL
FAIL
NOT_VERIFIED
BLOCKED

Setiap status wajib mempunyai rujukan bukti, SHA kandidat, metode dan batas verifikasi.

Jangan menyamakan dokumentasi keterbatasan dengan keberhasilan implementasi fitur yang belum tersedia.

## 22. Jawaban wajib kepada Project Owner

1. Apa akar penyebab setiap temuan AUD01–AUD11?
2. Mana yang berhasil direproduksi secara independen?
3. Mana yang dipastikan sebagai cacat produksi?
4. Mana yang hanya merupakan kelemahan instrumen?
5. Apakah tenggat O3 kini konsisten selama deep sleep?
6. Apakah batas waktu dapat dimulai ulang tanpa hak?
7. Apakah callback lama masih dapat memasuki sesi baru?
8. Apakah perubahan profil A-B-A telah tertangani?
9. Apakah ACK TTS benar-benar mencerminkan enqueue?
10. Apakah timeout dapat menyembunyikan take positif?
11. Apakah dua instance dapat mengambil hasil sama?
12. Apakah anggaran provider dapat dibuka kembali?
13. Apakah anggaran web dapat dibuka kembali?
14. Apakah seluruh 12 kontradiksi R3 telah ditolak?
15. Apakah pemeriksa lama dan baru tetap dapat direproduksi?
16. Berapa subtujuan yang benar-benar terselesaikan?
17. Berapa yang hanya berupa penahanan sah?
18. Apakah ada penahanan berlebihan baru?
19. Bagaimana perubahan waktu respons dan biaya?
20. Apakah rollback aman secara perilaku?
21. Apa yang masih memerlukan persistensi baru?
22. Apakah R2-1B dapat dimulai secara independen?
23. Apa risiko migrasi Room 18 menuju 19?
24. Apa risiko residual tertinggi?
25. Apakah R2-1A layak diterima dalam lingkup schema 18?

## 23. Larangan

- Jangan mengubah main.
- Jangan merge atau release.
- Jangan mengubah status Draft PR #1.
- Jangan force-push.
- Jangan mengubah workflow GitHub.
- Jangan membuka 32 pasangan sisihan.
- Jangan mengubah keputusan V12 dan F-10.
- Jangan mengaktifkan ACC-01.
- Jangan mengimplementasikan R2-1B.
- Jangan mengimplementasikan R2-2.
- Jangan melakukan migrasi Room.
- Jangan melakukan kontak provider produksi.
- Jangan menginstal aplikasi pada perangkat Owner.
- Jangan menghapus bukti kegagalan historis.
- Jangan mengurangi fungsi demi memperoleh PASS.
- Jangan mempublikasikan bukti privat.

## 24. Putusan akhir

Gunakan salah satu.

R2_1A_PASS
R2_1A_PARTIAL
R2_1A_REJECT
R2_1A_BLOCKED

Keberhasilan R2-1A tidak otomatis mengesahkan keseluruhan R2-1 ataupun T1.

Sampaikan laporan akhir dalam bahasa Indonesia.

Cantumkan SHA produksi final, SHA checkpoint, identitas CI, seluruh temuan terbuka dan tautan GitHub langsung untuk semua paket penyerahan.

Hentikan pekerjaan setelah penyerahan R2-1A.

PR #1 tetap Draft.
T1 PARTIAL.
T2 HOLD.
WO-032 HOLD.
ACC-01 OFF.
Room 18.
V12 dan F-10 tetap milik Project Owner.

Konfirmasikan kode ASU-031-R21A-CP70, 24 bagian mandat, 38 acceptance criteria, 25 pertanyaan Owner dan penanda akhir sebelum bekerja.

ASU-031-R21A-38-END
