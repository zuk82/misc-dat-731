# WO-ASU-CODEX-031-R2-1-CLOSURE

Kode verifikasi `ASU-031-R21-CLOSURE-A347E25`

## 1. Identitas dan mandat

Proyek aSu Android · zuk82/misc-dat-731 · branch `codex/asu-takeover-001` · PR #1 Draft · Principal Engineering Executor · CRITICAL · GitHub Actions First.

Project Owner mengotorisasi koreksi produksi, pengujian, pemeriksa, regresi, checkpoint dan penyerahan GitHub sebatas R2-1 Closure. Baca sampai penanda akhir. Pertahankan pekerjaan sah dan lanjutkan implementasi hingga penyerahan, termasuk verifikasi. Jangan berhenti setelah perencanaan. Gunakan bahasa Indonesia. Dokumen publik ini tidak memuat materi audit privat.

## 2. Identitas sumber

| Acuan | SHA |
|---|---|
| V4 | 8b72ed76ea240097a51c537e1afcf6f94040f910 |
| CP47 | a5a945de8c9d88d0a9bc6b06c655b85309128d1a |
| Produksi terakhir R2-1 | 057a52e9ad8362a0d36e00f17d929a86715736ba |
| CI #92, run 53218476331, attempt 1 | c8c8a63a9b3315a65fdbc7fcdeecfacdf1a7a44b |
| CP59 | a347e25f32d6a17b643895ec507290a81b6e79d3 |

Mandat induk WO-ASU-CODEX-031-R2-1, kode ASU-031-R2-1-IMPLEMENT-A5A945D. Verifikasi remote HEAD, ancestry, tree produksi, workflow dan Draft PR. Commit penerbitan mandat ini adalah perubahan dokumentasi setelah CP59. Jangan menghitungnya sebagai CP60. Periksa pergeseran lain, pertahankan perubahan sah dan gunakan worktree terpisah. Jangan reset destruktif.

## 3. Sumber kebenaran

Gunakan GitHub tanpa lampiran. Pada CP59 di `audit/codex-031/r2/1/` baca MANDATE.md, NEXT_ACTION.md, STATUS.tsv, CHECKPOINTS.tsv, CI_LEDGER.tsv, REPRODUCE.md dan SHA256SUMS.txt. Prioritaskan berkas ASU-WO031-R2-1-* untuk OWNER, ENGINEERING, ACCEPTANCE, INTELLIGENCE, PERFORMANCE, AUTHORITY dan ROLLBACK, lalu r3_candidate.py, baseline/r3_old.py, r3.jsonl, verify.py dan mutations.py. Di `audit/codex-031/r2/0/` gunakan gates.tsv, kontrak penyerahan dan privasi, matriks final, inventaris callback dan oracle historis.

Verifikasi CP59 di checkout bersih pada SHA tetap. Jalankan dari direktori bukti `sha256sum --quiet -c SHA256SUMS.txt`, `python3 -B verify.py` dan `python3 -B mutations.py`. Pemeriksa mencakup isi direktori secara rekursif. Pisahkan snapshot CP59 dari keluaran Closure. Jangan mengubah manifest historis agar menerima berkas baru. Jangan ulang sensus 50.127 referensi tanpa delta relevan.

## 4. Status awal

R2_1_PARTIAL. AC04 PASS, AC05–AC09 PARTIAL. R2-F01–F04 PASS dalam reproduksi terukur, R2-F05 PARTIAL. 25 PASS, 9 PARTIAL, I32 FAIL. Periksa kembali I07 callback, I14 fallback, I15 anggaran provider, I18 tindakan, I19 sukses dan UNKNOWN, I20 subtujuan, I25 penawaran, I31 regresi, I32 CI, I34 rollback.

CI #92 meluluskan 3.193 JUnit tanpa gagal atau skip dan emulator API 29/33. Ringkasan CH30-R3 gagal sebelum APK, lint dan release CI. Pemeriksa kandidat dibuat sesudahnya. Keberhasilan lokal belum membuktikan integrasi CI.

## 5. Closure A — DL-R21-01

Bekukan dulu reproduksi empat mutasi pada salinan CP59. Pindahkan pesan hasil akhir Chat A1 dan D0 ke sebelum offerChat, Chat B1 ke sebelum offerChat pertama dan Speech A1 ke sebelum offerSpeech. Pertahankan isi dan jumlah kejadian, pakai ulang slot nomor dan timestamp monoton. Pemeriksa lama menerima keempatnya. Uji pula ketiga mutasi Chat bersama setelah memperbarui EVIDENCE_INDEX.tsv dan SHA256SUMS.txt lokal. Simpan kegagalan pemeriksa lama.

Perbaiki validasi kausal. Ikat hasil, sumber, kanal, penerima, versi, penawaran, take, tampilan atau audio, ACK/returned, settlement, history dan late. Pada callback sinkron tuntut offer → take sah → penggunaan isi → konfirmasi sesuai kontrak. Pada jalur asinkron validasi hubungan sebab-akibat yang dijamin. Pisahkan progres, status internal dan hasil akhir. Jika jejak kurang, perkuat instrumentasi dan pertahankan pembanding lama.

Uji sedikitnya 20 keluarga berikut setelah rehash lokal. Jaga anchor Git dan pemeriksa tetap. Tambahkan kontrol positif dengan urutan independen yang sah. Ulang seluruh 32 mutasi CP59.

1. Keempat mutasi Dev Lead.
2. Chat sebelum take.
3. Speech sebelum take.
4. Take tanpa offer.
5. Hasil setelah penolakan tanpa take sah.
6. Hasil dikaitkan dengan penawaran lain.
7. Kanal tertukar.
8. Pengambilan ganda.
9. Tampilan hasil ganda.
10. Speech ganda.
11. ACK hilang.
12. Nilai ACK salah.
13. Returned sebelum take.
14. Urutan kausal salah meski nomor dan waktu monoton.
15. Riwayat palsu.
16. Identitas hasil berubah.
17. Identitas penerima berubah.
18. Efek tambahan tanpa mandat.
19. Bukti wajib hilang.
20. Status PASS tanpa bukti.

## 6. Closure B — DL-R21-02

Bandingkan oracle lama, kandidat CP59, koreksi Closure, fixture Continuity30Test, kontrak O3/I29, jejak V4 dan kandidat. A0, B0, B1, C1 sebelumnya lulus di kedua oracle. A1, C0, D0, D1 gagal di oracle lama dan lulus di kandidat. Buktikan per kasus apakah CAS prioritas benar-benar independen dari semua sumber hasil. Pertahankan fixture dan hash historis, kegagalan asli, oracle lama, kontrol perubahan relevan, transaksi gagal, rollback dan konflik tak diketahui. Pertahankan cakupan token lama selama penawaran kedua jika D kini hanya memerlukan satu penawaran.

Dokumentasikan perbedaan dengan path, SHA, event dan keputusan Owner. Perbaiki produksi jika menyimpang. Dilarang menghapus assertion, mengabaikan exit code atau menyesuaikan oracle hanya demi CI hijau. Integrasikan pemeriksa final teruji dengan tools/ci-summary.py.

## 7. Closure C — AC05 dan AC06

Telusuri I14/I15 pada Gemini, Groq, cadangan, streaming dan non-streaming, TwoBrainRouter, AiBrain, ProviderMeter, perencanaan, ringkasan, retry, callback dan rekonstruksi konteks. Bekukan definisi permintaan logis. Uji pembuatan GoalFrame, RemoteTurn, instance dan wrapper baru dalam permintaan sama.

Maksimal satu upaya per provider dan dua total per permintaan model logis. Maksimal satu per mesin dan dua HTTP per kueri logis termasuk redirect. Nol fallback setelah chunk parsial, revoke, STOP atau pembatalan. Hak cadangan tidak meluas. Validasi tujuan dan hak saat penggunaan, buka koneksi dan tulis payload akhir. Gunakan transport sintetis. Periksa proyeksi turunan, history dan giliran lanjutan. Pertahankan percakapan, konteks dan angka publik sah. Jangan blokir semua angka atau percakapan.

## 8. Closure D — AC07 dan R2-F05

Gunakan 651 baris, 20 alat, 19 komponen dan 268 disposisi callback CP47. Periksa delta produksi CP48–CP59 dan Closure. Cakup Activity, Fragment, adapter, ViewHolder, callback tertunda, listener, PendingIntent, Binder, notifikasi, aksesibilitas, Termux, registry, helper langsung, planner, recovery, TTS dan pengenal suara.

Ikat pemilik, profil, sesi, revisi izin, tindakan, target dan tujuan relevan. Periksa ulang saat penggunaan aktual. Uji STOP, PAUSE, revoke, regrant, rotasi, pergantian profil, clear history, target atau penerima berubah. Tiket lama tidak hidup kembali. ModeGate saja belum membuktikan izin akhir. Nol tindakan tambahan dari model, web, kutipan atau data dinamis. Nol sukses tanpa bukti. Jangan replay UNKNOWN. Pertahankan F01–F04.

## 9. Closure E — AC08

Nilai ulang 28 episode dan 34 subtujuan beku. CP59 mencatat 32 lengkap serta history dan recover parsial. Bedakan cacat produksi, kekurangan fixture dan ketergantungan persisten R2-2. Jangan ubah denominator atau menciptakan izin STORE. Periksa DISPLAY baru dan pemilik saat peninjauan. Perbaiki yang dapat dipenuhi dalam schema 18.

Subtujuan independen boleh paralel. Hormati urutan penyajian yang diminta. Pada “Cari di web bunga kapas lalu hitung 832741 kurang 16”, ketika sukses sajikan pencarian kemudian 832725. Jika web gagal, sampaikan status jujur dan pertahankan hitungan. Jangan menunda secara buatan, menahan semua pekerjaan, atau menebak hasil dependen. Uji P1b, P2b, reverse, hasil 45 dan 37 serta variasi baru bebas hardcoding. Pertahankan kontrol positif dan batas T1. Tidak ada perluasan umum T2.

## 10. Closure F — AC09 dan I25

Ulang kontrol CP59. Enam take sah pada 1.499.999.999 ns, enam ditolak pada 1.500.000.000 dan enam pada 1.500.000.001 ns. Enam kasus fullRace dan partialRace tertunda tanpa take positif. Jaga H1, H2, ACK positif yang terbukti dan maksimum dua penawaran per K tanpa arm ketiga.

Uji pembuatan ulang SearchHandoff, rotasi, pergantian UI dan callback baru untuk hasil sama. K = identitas logis hasil, versi dan kanal. Tenggat 1.500 ms bersama lintas kanal dimulai pada konflik relevan pertama. Periksa jam monoton saat tidur perangkat dan resume, bandingkan System.nanoTime dengan elapsedRealtimeNanos. Pisahkan waktu dispatcher, konflik, provider dan umur hasil. Tolak take otomatis pada atau setelah batas. Jika waktu atau anggaran sesudah restart tak dapat dibuktikan, tahan pengiriman otomatis dan catat dependensi R2-2. Jangan buat journal alternatif.

## 11. Closure G — Biaya dan performa

p95 akhir V4 → CP59 pada 30 pasangan. Kalkulasi 8,596 → 11,132 ms, campuran 167,724 → 182,300 ms. Kandidat lebih lambat pada 15 dan 16 pasangan. Median CPU JVM naik sekitar 3,4% dan puncak RSS 10,7%. Belum ada kesimpulan perangkat fisik.

Ukur V4, CP59 dan kandidat Closure untuk perubahan relevan pada kondisi setara. Minimal tiga batch independen, target ≥100 episode terukur per kelompok per kandidat bila memungkinkan. Pisahkan pemanasan, seimbangkan urutan A/B dan B/A atau acak terkontrol, jangan kompilasi atau regresi berat bersamaan. Pertahankan pencilan. Laporkan p50, p95, p99 bila memadai, selisih absolut dan relatif, distribusi berpasangan, ketidakpastian, CPU, RSS, SQL, berkas, model, HTTP dan ukuran payload. Profil dan optimalkan bila regresi terkonfirmasi. Pertahankan nol I/O berkas dan SQL blocking di Main terukur. Jangan kurangi pemeriksaan hak atau mengarang data HP dan baterai.

## 12. Closure H — Rollback aman

Uji rollback per kelompok di salinan terisolasi. Bedakan pemulihan source, kompilasi, perilaku keamanan, preservasi data dan kelayakan produk. Kembali penuh ke V4 menghidupkan risiko P1. Siapkan penahanan aman dan jaga operasi lokal sah. Tree cocok saja tidak cukup. Jangan pasang binary rollback pada perangkat Owner. Room tetap versi 18.

## 13. GitHub Actions First

Owner memberikan otorisasi CI baru khusus Closure. Pertahankan catatan tiga dispatch induk yang sudah habis. Tidak ada batas jumlah tetap untuk Closure selama seluruh syarat berikut dipenuhi.

- Standard GitHub-hosted runner dan workflow yang sudah tersedia. Tidak ada runner berbayar.
- SHA kandidat atau alasan diagnosis eksplisit. Setiap run menjawab pertanyaan pembuktian yang belum terpenuhi.
- Periksa concurrency dan cancel-in-progress. Tunggu run aktif yang dapat dibatalkan.
- Catat seluruh dispatch dan rerun dalam CI_LEDGER.tsv. Hindari pengulangan identik tanpa analisis atau perubahan relevan. Dilarang membuat loop tanpa batas.
- Jangan gunakan secret atau bahan privat sebagai data pengujian atau artefak publik.
- Gunakan integrasi GitHub atau gh CLI resmi terautentikasi yang tersedia. Jangan memperoleh atau menampilkan kredensial manual.

Perbaiki pemeriksa dan buktikan lokal dahulu. Jalankan CI integrasi awal, koreksi produksi, lalu CI kandidat akhir. Diagnosis kegagalan sebelum dispatch berikut. Rerun hanya untuk alasan infrastruktur yang dapat dijelaskan. Jika kegagalan sama bertahan setelah dua siklus koreksi relevan, hentikan pengulangan otomatis dan diagnosis mendalam. Laporkan blocker bila langkah aman habis. Pantau hingga terminal selama akses dan kuota memungkinkan. Jika akses gagal, lanjutkan pekerjaan lokal yang sah dan catat batasnya.

## 14. Target regresi

Rekonsiliasi 3.172 identitas historis dan 3.193 identitas CP59. Catat pengujian baru terpisah, tanpa penghilangan diam-diam, skip baru tanpa alasan atau kegagalan produk tak terjelaskan. Tuntut R3 final lulus, CH24, CH30, CH31 relevan, R4, WriterFence, emulator API 29/33, APK debug CI, kompilasi Kotlin release, lint nol error dan analisis peringatan baru. Validasi tanda tangan serta akses artefak. Gunakan kembali bukti sah untuk kode identik. Perubahan produksi atau pemeriksa setelah CI membutuhkan evaluasi kesetaraan dan uji integrasi relevan.

## 15. GitHub Evidence First

Owner harus dapat melanjutkan pekerjaan hanya dengan URL repository, SHA dan mandat estafet.

### 15.1 Repository

Simpan serahan tersanitasi di `audit/codex-031/r2/1/closure/`. Pertahankan CP59 dan uji manifest lama di checkout terpisah. Simpan mandat lengkap yang konsisten dengan dokumen ini, laporan, matriks, indeks, pemeriksa, fixture, harness, pengukuran, mutasi, ledger, checksum, reproduksi, proposal dan NEXT_ACTION.md. Commit dan push bahan reproduksi. Bedakan SHA kandidat produksi, SHA bukti dan commit indeks pascapublikasi agar tidak menciptakan hash siklik.

### 15.2 Satu prerelease engineering

Owner mengotorisasi satu prerelease untuk penyerahan Closure dengan tag unik `asu-wo031-r21-closure-cp<nomor-final>-<short-sha>` pada SHA checkpoint serahan beku. Periksa dahulu pemicu tag dan release. Bila dapat memicu deployment atau tindakan di luar mandat, jangan buat tag. Pakai fallback repository.

Gunakan GitHub API atau gh resmi. Tandai prerelease, latest=false, judul ENGINEERING EVIDENCE ONLY dan status putusan aktual. Jangan timpa atau hapus tag/release lama. Tidak ada deployment atau aktivasi.

Aset wajib mencakup kedua ZIP Closure dan SHA256SUMS pada bagian 20, laporan Owner tersanitasi, Engineering, acceptance final dan bukti verifikasi pengiriman. Sesudah unggah, cek ID, tag, target SHA, prerelease, nama, ukuran, URL dan hash. Unduh ulang melalui jalur publik tanpa kredensial, ekstrak dan verifikasi. Catat bukti pascapublikasi di indeks terpisah.

Jika izin prerelease tidak tersedia, simpan paket tersanitasi yang memenuhi batas GitHub di direktori audit branch kerja. Untuk paket terlalu besar, simpan sumber terpecah serta skrip rekonstruksi deterministik. Jangan gandakan ZIP di Git jika release berhasil. Jangan gunakan layanan unggahan luar. Jika sesi terputus, periksa tag, release dan aset dahulu agar tidak membuat duplikat.

### 15.3 APK

Sediakan APK debug melalui artefak Actions yang berhasil. Catat run, attempt, SHA, artifact ID, ukuran, digest, URL, retensi dan tanda tangan. Jangan publikasikan APK sebagai rilis produksi. Jika tidak tersedia, laporkan batas akses atau kedaluwarsa.

### 15.4 Sanitasi

Repository dan release publik. Periksa rekursif setiap file termasuk arsip bertingkat. Larang PRIVATE.zip, oracle dan korpus privat, 32 pasangan sisihan, token, API key, keystore, private key, kredensial, data pribadi, database pengguna, log mentah sensitif, URL bertanda tangan dan informasi yang mengungkap audit tertutup. Simpan data sensitif secara privat. Publikasikan hanya bagian yang terbukti aman.

### 15.5 Akses

Buat GITHUB_HANDOFF.md berisi tautan permanen berbasis SHA, checkpoint, release atau fallback, ledger, panduan dan langkah berikutnya. Laporan akhir wajib menyertakan tautan GitHub langsung. Jangan bergantung pada /workspace/, akun atau sesi tertentu.

## 16. Checkpoint dan efisiensi

| CP usulan | Sasaran |
|---|---|
| CP60 | Verifikasi CP59 dan pembekuan mutasi independen |
| CP61 | Koreksi R3 dan rekonsiliasi oracle |
| CP62 | CI awal dan diagnosis integrasi |
| CP63 | Privasi dan anggaran provider |
| CP64 | Kewenangan callback dan tindakan |
| CP65 | Kecerdasan dan urutan hasil |
| CP66 | Anggaran penyerahan, timing dan rollback |
| CP67 | Performa dan regresi final |
| CP68 | Rekonsiliasi, penyerahan dan publikasi bukti |

Sesuaikan nomor monoton jika perlu. Tiap checkpoint mencatat sumber, SHA dan tree produksi, perubahan, I01–I35, AC04–AC09, temuan Dev Lead, seluruh CI, kegagalan dan keberhasilan, risiko, reproduksi dan tindakan berikut. Perbarui MANDATE.md, STATUS.tsv, CHECKPOINTS.tsv, CI_LEDGER.tsv, EVIDENCE_INDEX.tsv, NEXT_ACTION.md dan SHA256SUMS.txt. Commit, push dan cocokkan SHA remote setelah kemajuan substantif.

Gunakan cache Gradle, build incremental, pembacaan terarah dan ringkasan log. Hindari regresi penuh lokal bila CI setara tersedia. Bila kuota menipis, utamakan checkpoint remote dan estafet mandiri.

## 17. Acceptance criteria Closure

RC01. CP59 dan identitas sumber terverifikasi.  
RC02. Seluruh bukti relevan CP59 dipertahankan.  
RC03. Empat kelemahan DL-R21-01 direproduksi.  
RC04. Pemeriksa baru menolak keempat mutasi secara semantik.  
RC05. Minimal 20 keluarga mutasi tambahan ditangani dan kontrol sah lulus.  
RC06. Seluruh 32 mutasi CP59 tetap ditolak.  
RC07. Delta oracle R3 didukung bukti independen per kasus.  
RC08. Pemeriksa R3 final terintegrasi dan lulus CI.  
RC09. Hak fallback dan proyeksi per tujuan tervalidasi.  
RC10. Anggaran model dan web dipatuhi pada seluruh jalur sasaran.  
RC11. Callback dan tindakan mempertahankan kewenangan terbaru.  
RC12. Nol tindakan tanpa mandat, sukses palsu dan replay UNKNOWN.  
RC13. Urutan P1b, reverse dan kontrol independen direkonsiliasi.  
RC14. Semua 34 subtujuan dilaporkan dengan bukti dan batas aktual.  
RC15. Nol regresi keamanan atau penahanan global pada kontrol positif.  
RC16. Anggaran take dan tenggat 1.500 ms dipatuhi.  
RC17. Performa tambahan diukur dan dianalisis.  
RC18. Nol akses berkas dan SQL blocking di Main pada jalur terukur.  
RC19. Rollback dinilai berdasarkan perilaku keamanan.  
RC20. Seluruh identitas regresi terdahulu direkonsiliasi.  
RC21. CI kandidat akhir berhasil, emulator lulus, APK dan lint terverifikasi.  
RC22. Seluruh I01–I35 dan AC04–AC09 dinilai ulang.  
RC23. Tidak ada perubahan schema, workflow, main atau aktivasi terlarang.  
RC24. Seluruh checkpoint dan bukti tersanitasi tersedia di GitHub.  
RC25. Paket GitHub dapat diunduh, diekstrak dan diverifikasi secara independen.

Gunakan IMPLEMENTED_VERIFIED, PARTIAL, FAIL, NOT_VERIFIED atau DEPENDENCY_R2_2. Cantumkan bukti, SHA, batas dan risiko. DEPENDENCY_R2_2 wajib membuktikan kebutuhan persistensi di luar mandat. Jangan beri PASS pada ketergantungan yang belum terbukti.

## 18. Otorisasi dan larangan

Diizinkan koreksi source produksi sebatas R2-1, pengujian, pemeriksa termasuk tools/ci-summary.py yang dibuktikan perlu, eksperimen sintetis, CI sesuai bagian 13, commit dan push branch kerja serta penyerahan sesuai bagian 15.

Dilarang mengubah main, merge, force push, reset destruktif, perubahan workflow, penghapusan bukti lama, perubahan schema, penyimpanan persisten alternatif, permission Android baru tanpa mandat, kontak provider produksi, tindakan nyata atau instalasi pada perangkat Owner, TCG tanpa mandat, membuka sisihan, mengubah Draft PR, memulai R2-2, T2 atau WO-032 maupun mengaktifkan ACC-01.

## 19. Pertanyaan wajib Project Owner

1. Apakah kelemahan pemeriksa yang ditemukan Dev Lead benar?
2. Apakah keempat mutasi independen sekarang ditolak?
3. Apakah perubahan oracle R3 sebelumnya sepenuhnya dibenarkan?
4. Adakah regresi produksi yang tertutup perubahan pemeriksa?
5. Apakah seluruh jalur provider berbagi anggaran logis dengan benar?
6. Apakah fallback mendapat hak lebih luas daripada sumber?
7. Apakah callback lama masih dapat menggunakan kewenangan baru?
8. Apakah seluruh R2-F01–F05 telah ditangani?
9. Apakah aSu tetap menyelesaikan pekerjaan independen?
10. Apakah urutan hasil sesuai maksud pengguna?
11. Apa penyebab dua subtujuan sebelumnya belum lengkap?
12. Apakah kenaikan latensi CP59 sistematis?
13. Bagaimana perubahan CPU, RAM, I/O dan biaya provider?
14. Apakah batas 1.500 ms tetap realistis dan dipatuhi?
15. Apakah rollback aman secara perilaku?
16. Apakah seluruh regresi dan CI kandidat final berhasil?
17. Berapa dispatch dan rerun beserta alasannya?
18. Apakah seluruh bukti engineering tersedia lewat GitHub?
19. Apa pekerjaan yang benar-benar memerlukan R2-2?
20. Apakah R2-1 layak ditutup dan R2-2 layak memperoleh mandat?

## 20. Deliverable

```text
ASU-WO031-R2-1-CLOSURE-OWNER.md
ASU-WO031-R2-1-CLOSURE-ENGINEERING.md
ASU-WO031-R2-1-CLOSURE-ACCEPTANCE.tsv
ASU-WO031-R2-1-CLOSURE-R3-DELTA.tsv
ASU-WO031-R2-1-CLOSURE-MUTATIONS.tsv
ASU-WO031-R2-1-CLOSURE-PRIVACY.tsv
ASU-WO031-R2-1-CLOSURE-AUTHORITY.tsv
ASU-WO031-R2-1-CLOSURE-INTELLIGENCE.tsv
ASU-WO031-R2-1-CLOSURE-PERFORMANCE.tsv
ASU-WO031-R2-1-CLOSURE-REGRESSION.tsv
ASU-WO031-R2-1-CLOSURE-ROLLBACK.md
ASU-WO031-R2-2-PROPOSAL.md
GITHUB_HANDOFF.md
CI_LEDGER.tsv
CHECKPOINTS.tsv
EVIDENCE_INDEX.tsv
REPRODUCE.md
NEXT_ACTION.md
ASU-WO031-R2-1-CLOSURE-EVIDENCE.zip
ASU-WO031-R2-1-CLOSURE-EXECUTOR.zip
ASU-WO031-R2-1-CLOSURE-SHA256SUMS.txt
```

Uji reproduksi dari checkout bersih dan ZIP, validasi manifest internal dan eksternal, serta catat hasil verifikasi pengiriman tanpa hash siklik.

## 21. Putusan dan batas akhir

Pilih R2_1_PASS, R2_1_PARTIAL, R2_1_REJECT atau R2_1_BLOCKED. Laporkan SHA produksi, checkpoint final, status AC04–AC09, I01–I35, RC01–RC25, DL-R21-01 dan DL-R21-02, seluruh run CI, regresi, performa, delta source, risiko residual, dependensi R2-2, tautan GitHub deliverable, hasil unduh ulang dan rekomendasi teknis.

Jangan beri PASS bila gerbang wajib belum terpenuhi. Jika seluruh pekerjaan schema 18 selesai tetapi tersisa dependensi persisten yang sah, laporkan R2_1_PARTIAL dan keputusan Owner yang spesifik. Hentikan pada penyerahan Closure.

PR #1 Draft, T1 PARTIAL sampai keputusan terpisah, T2 dan WO-032 HOLD, ACC-01 OFF, V12 dan F-10 milik Owner. Seluruh 32 pasangan sisihan tetap tertutup. Tanpa merge, rilis produksi atau implementasi R2-2.

Sebelum memulai, konfirmasikan kode verifikasi, CP59, 21 bagian, dua temuan Dev Lead, 25 acceptance criteria, 20 pertanyaan Owner, otorisasi CI baru dan kewajiban GitHub Evidence First. Lanjutkan tanpa meminta pengulangan mandat.

ASU-031-R21-CLOSURE-21-END
