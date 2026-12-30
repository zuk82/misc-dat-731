# WO-030-R2 · Integritas hasil pencarian sampai ke penerima

**READY_FOR_INDEPENDENT_AUDIT** · Penilaian engineering internal, 30 Desember 2026 UTC. Keputusan penerimaan menunggu A012-A-R2 oleh auditor terpisah.

Empat kegagalan publikasi A012-A yang direproduksi tertutup dalam pengujian. Pada #83, tiga pesan final usang mencapai listener Chat dan satu permintaan TTS terjadi setelah sumber berubah. Pada #84, keempat kiriman itu tertahan. Enam kontrol sah tetap mencapai Chat. Perubahan tidak mengulang pekerjaan untuk memperoleh hasil baru. Bukti ini mendukung dipertahankannya penalaran, kemandirian dan anti-replay pada tugas terukur. Tidak ada pengukuran kecerdasan umum, frekuensi di lapangan atau pengalaman pengguna fisik.

[Direktori bukti](https://github.com/zuk82/misc-dat-731/tree/codex/asu-takeover-001/audit/codex-030/r2) · [CI #84](https://github.com/zuk82/misc-dat-731/actions/runs/52732478126) · [Draft PR #1](https://github.com/zuk82/misc-dat-731/pull/1)

## Putusan dan sumber

Matriks ACCEPTANCE_MATRIX.tsv merekonsiliasi 11 P0, dua P1 dan enam tambahan dengan 19 PASS internal. R1-04, R1-05 dan P1-01 sebelumnya FAIL menurut A012-A. Ketiganya memerlukan bukti pada penerima. Sepuluh keputusan lain diwarisi hanya pada jalur yang masih sesuai dan diperiksa bersama regresi baru. Lihat A012-A-RINGKASAN.md, ../ACCEPTANCE_030.tsv dan ACCEPTANCE_R2.tsv. Korpus privat auditor tidak dipakai.

| Tahap | Identitas |
|---|---|
| Pembanding #83, run 52692683718 | `6dba51601ae3d292e1fa7463a6fb8579d23e1406` |
| Handoff R1 | `d714aac036903d357d0c1ad859bab8ddc927abca` |
| Beku, baseline terukur, kandidat pertama | `51328ec`, `cb91430`, `cdb4d03` |
| Koreksi lokal, bukti terarah | `900e64341fc5a31d6d16fd4389deea7fd553055a`, `0f46658` |
| Sumber #84, run 52732478126, attempt 1 | `123223c6522532ccae45b4fb85c83daa9101b109` |
| Checkpoint saat pengambilalihan | `fe55745aa499690fe18fd794283632e224e879bc` |
| app/src/main #83 → #84 | `cff6468887d6f4c371117ad3aa6b9ec276a6c941` → `73d4eaa645894355f5469215b936a306425dd5b3` |
| discovery, sama pada kedua sumber | `60665e4279435665dbb966d525a474eed0d1a718` |

trees.tsv memuat SHA lengkap. Kode dan tes 900e643 identik dengan #84. Sesudah dispatch hanya audit/codex-030/r2/ berubah. verify-r2.py memeriksa batas ini terhadap HEAD dan mengikat enam manifest pada commit asalnya. FIRST.sha256 berlaku pada cdb4d03. Perbedaan orkestrator berikutnya disengaja. Di worktree R1 d714aac, checksum dan verify30.py asli lulus. Penilaian R1 sebelum A012-A dipertahankan sebagai rekaman historis.

## Hasil enam pasangan

Angka di bawah menghitung **pesan final Chat / permintaan TTS / entri riwayat final**. Pesan kemajuan dan status tugas tidak dihitung sebagai hasil final. Kolom A berlaku di kedua revisi. Nomor urut berasal dari masing-masing eksekusi, tanpa perbandingan waktu antarproses.

| Kasus | A stabil | B pada #83 | B pada R2 | Peristiwa penentu pada B |
|---|---|---|---|---|
| P1 lengkap lintas tahap | 1/0/1 | 1/0/0 | 0/0/0 | Induk berubah pada 321, dibaca balik 322. Chat lama 324 hilang. |
| P2 parsial | 1/0/1 | 1/0/0 | 0/0/0 | Induk dihapus 269, diamati 270. Chat lama 272 hilang. |
| P3 sesi | 1/0/1 | 0/0/0 | 0/0/0 | Rotasi 317 mengganti generasi. Bukti tetap, penerima berubah. |
| P4 setelah Chat | 1/1/1 | 1/1/0 | 1/0/0 | Chat sah 168, sumber berubah 183, diamati 184. Permintaan lama 185 tertahan. |
| P5 dua penerus | 1/0/1 | 1/0/1 | 1/0/1 | Snapshot identik 122 dan 123, satu penerimaan 173. Buka ulang 193 tetap tertutup. |
| P6 dua handle Room | 1/0/1 | 1/0/0 | 0/0/0 | Sesudah baca 315, transaksi kedua 321 dan observasi 322 mendahului kembalinya hasil baca. |

P1B, P2B dan P6B mempertahankan baris anak yang sama. Mutasi induk uji sengaja dilakukan melalui SQL pada DB sintetis. Jadwal ini menguji integritas dan tidak menentukan seberapa sering penulis produksi membuat perubahan serupa. Penghapusan, pembaruan, pergantian pemilik dan pembatalan merupakan jalur invalidasi nyata. Perubahan isi bukti tidak dengan sendirinya membuktikan izin dicabut.

Pada P1A, listener menerima sagu dan aren beserta tautan sebelum satu klaim lengkap. P2A meneruskan tautan kenari, menyebut kemiri sebagai sisa serta alasan tidak ada hasil, tanpa klaim lengkap. P4A memeriksa kesamaan isi ketiga kanal. TTS tidak diminta pada jalur follow-up lain. Tidak ada kredit dari angka nol di sana. P5B membuktikan satu konsumsi, satu hit dan satu hasil, meski penerus pemenang dapat berbeda. Hasil baca ulang tidak dihitung sebagai pengiriman.

Robolectric API 33 menjalankan antrean Main terkontrol, Room berbasis berkas, planner dan orkestrator produksi dengan listener pengamat. Web dan model sintetis. FIXTURES.md, FREEZE.sha256 dan oracle.py dibekukan sebelum perubahan. P6 disisihkan sampai kandidat pertama. base-dev.jsonl dan base-reserved.jsonl memuat tiga kegagalan payload JUnit serta satu kegagalan TTS tambahan menurut oracle luar. PAIRS.tsv mencantumkan urutan lengkap. first.jsonl, candidate.jsonl dan regression.jsonl masing-masing 12/12 pada oracle yang sama. Pengukuran berulang tidak menambah penyebut. Percobaan gabungan pertama terhenti pada Guard30Test dan tetap NOT_VERIFIED di ATTEMPTS.md. Koreksi Main.immediate diuji tanpa mengubah oracle lama.

## Dari keputusan ke penyampaian

1. **COMMITTED.** PlannerDao.commitSearch menggunakan transaksi Room untuk mencocokkan baris, lalu SearchObligations.verifiedFindings memeriksa ID, asal, prasyarat, hasil dan baris terdahulu yang relevan. Ketidakcocokan mencegah sukses baru. X1 tetap terbaca sukses. X2–X4 tidak pernah menulis SUCCEEDED, termasuk sementara, dan tetap RESULT_UNKNOWN sebelum serta sesudah resume. Sukses yang sah saat commit tetap fakta historis bila perubahan datang belakangan.
2. **ELIGIBLE.** Setelah pemeriksaan pemilik dan tiket, StageChainCheckpointRepository.clear dengan expectedTerminal memperebutkan versi terminal lewat CAS. Jalur lengkap memerlukan baris tertutup yang benar, jalur parsial memerlukan baris parsial yang sama. AsuChatOrchestrator.deliverSearch menyiapkan pesan di IO. Setiap pengambilan membutuhkan snapshot Room baru yang sama dengan bahan pesan, hak ekspor, sesi, generasi, segel, izin eksekusi dan kondisi STOP yang sesuai. Validasi ulang tidak memanggil adapter.
3. **DELIVERED_TO_LISTENER.** SearchPublication.observe mengambil identitas interval sebelum pembacaan. Di Main.immediate, listener yang masih ada memanggil take secara sinkron dalam onSearchReady. Pengambilan satu kali memeriksa job aktif, umur checkpoint dan interval atomik yang sama tanpa penulis aktif. Inilah batas penerimaan logis. Penulis yang masuk lebih dahulu menggagalkan pengambilan. Perubahan sesudahnya tidak menarik kembali pesan yang sudah diterima. Pengambilan kedua atau terlambat menghasilkan null. Pengamatan pengujian mencatat panggilan onAiMessageAdded.
4. **SPEECH_REQUESTED.** Jika diminta, TTS memiliki pengambilan dan validasi baru sesudah Chat. P4B membedakan hilangnya kelayakan dari pembatalan pengiriman yang telah sah. onSpeechRequested hanya membuktikan ada permintaan.
5. **PERSISTED.** Setelah kanal sebelumnya berhasil, pembacaan dan penyimpanan pesan pemilik dilakukan dalam satu transaksi Room di IO. Perubahan interval atau kedaluwarsa dapat membatalkan sisipan. Perubahan lingkup sesudah transaksi memicu penghapusan terarah. Tidak ada transaksi melintasi listener, model, jaringan atau TTS. Ketiadaan entri riwayat saja tidak membuktikan ketiadaan penerimaan Chat.
6. **UI dan audio.** Tampilan hasil pada layar manusia, pemutaran dan suara yang terdengar tetap NOT_VERIFIED. Emulator memeriksa rute tersendiri. Tidak ada uji perangkat fisik, layanan berbayar, operasi 24 jam, kematian proses pada celah publikasi pencarian ini atau jaminan lintas proses.

## Penulis, kanal bersyarat dan kegagalan

AppDatabase memasang SearchWrites pada handle baca dan tulis. Penjagaan meliputi eksekusi pernyataan terkompilasi, execSQL, insert, update dan delete pada planner_tasks. Termasuk di dalamnya antrean, perubahan tahap, CAS terminal, pemulihan, pembaruan asinkron, pembatalan, penghapusan riwayat dan clearAllTables. Transaksi snapshot SQLite mengurutkan baca dengan transaksi tulis lebih awal. Setiap operasi tulis yang bersaing mengubah identitas interval, termasuk saat exception atau rollback. finally melepas hitungan penulis. Identitas lama tidak dipakai kembali. P6 menguji dua handle dalam **satu proses**. Penulis di luar AppDatabase atau proses lain berada di luar jaminan ini. Penulisan pada tugas lain pun dapat menahan kiriman sah secara konservatif.

UserPrefs mencakup lingkup riwayat, rotasi, profil, batas provider, ekspor, memori dan kunci. ExecutionControl.change, StageChainJobRegistry dan pengikatan segel di GoalAttestation ikut membatalkan interval. Status RAM tidak memberi otorisasi sendiri. Guard tambahan di controls.txt memeriksa insert, rollback pernyataan, update langsung, error, clear, tumpang tindih penulis dan pelepasan. STOP, ekspor mati lalu hidup, perubahan pemilik dan pembatalan saat penerimaan masing-masing mencatat satu penawaran, nol hasil dan nol riwayat. Kontrol sah menghasilkan satu hasil dan satu riwayat. Pembukaan ulang setelah pembatalan mempertahankan penutupan tanpa pengulangan.

MultiStepPlanner memeriksa kelayakan setelah commit sebelum notifikasi, metrik dan event. P1–P6 memuat sepuluh keputusan sukses dan sepuluh kenaikan metrik sah per revisi, dua kondisi parsial tanpa sukses. Guard beforeMetric menghapus sumber setelah commit sebelum pencatatan dan mengamati nol metrik serta nol event sukses. Mutasi pada event menahan klaim berikutnya. Ringkasan opsional yang gagal masih memberi hasil lokal setelah satu panggilan. Perubahan sumber atau pencabutan saat respons menahan pesan dan riwayat.

D/E1 tidak berlaku pada enam pasangan dengan memori mati. Kontrol memori aktif mengamati nol proyeksi bahkan pada pengiriman sah. persistVerifiedPlannerExperience memerlukan upaya terikat dan bukti kemampuan melalui OutcomeEvidencePolicy.plannerGoalProof. Tautan sintetis saja tidak memenuhi syarat. Proyeksi positif pencarian aktif tetap NOT_VERIFIED. Bukti positif dan pencabutan untuk kemampuan yang memenuhi syarat berasal dari H09 API 29 dan rute Chat eksternal API 33, termasuk pemeriksaan setelah izin dicabut. Bukti ini tidak dikreditkan sebagai proyeksi pencarian.

## Fungsi dan biaya

- Terarah 84/84. CH23 60/60 secara semantik termasuk kasus 27, CH24 kandidat 48/48, CH28 27/27, CH29 27/27 dengan 14/14 layak dan nol sukses keliru dari 13, termasuk kontrol five dan eight. CH30 18/18 dengan lima hasil lengkap di Chat, dua parsial dan X1 sebagai pemulihan terpisah. S4 awal tetap NOT_VERIFIED untuk netralitas karena STOP mendahului observasi. Pengganti verifikasi adalah varian yang sudah diketahui.
- C5 tetap memenuhi dua sasaran meski proposal pendek. S1 memakai satu observasi lalu menyelesaikan dua pencarian tanpa model sisa. S2, S3 dan S4 pengganti mempertahankan pembatas data, dependensi dan verifikasi. S3 dan S6 tetap memberi bagian yang terbukti. C6 memberi 51 dan alasan penahanan, C7 memberi 56. Dukungan bahasa majemuk tidak diperluas. Tidak ada perubahan parser, schema, format v1 atau jurnal Termux.
- COST.tsv membandingkan 12 kondisi CH30-R2 pada #83 dan kandidat terarah. SELECT 932 → 919, operasi tulis 223 → 223, putaran snapshot pengiriman 37 → 33, web 20 → 20, hit 18 → 18, model 2 → 2. P1B/P2B/P4B/P6B masing-masing tidak melanjutkan satu putaran. P5B mencatat 49 → 51 SELECT dengan tiga putaran dan dua pesaing. Regresi terpisah mencatat 49. Selisih terjadi pada jalur kompetisi tanpa tambahan validasi pengiriman atau adapter. Instrumen tidak mengatribusikan setiap SELECT ke pemanggil.
- Satu atau dua baris sumber per putaran penuh. Induk yang sama dibaca paling banyak sekali per putaran, termasuk kontrol dua bukti dari satu induk. Main SQL nol dalam jejak. Tidak ada pemindaian penuh baru. CAS dan pembacaan ulang di batas kanal berbeda dari duplikasi dalam satu putaran. Batas 60 detik per kasus dan 10 detik per penghalang. Total sampel 15.090 → 5.337 ms dipengaruhi pemanasan dan penjadwalan. Tidak digunakan sebagai tolok ukur performa.
- CH30-cost.tsv membandingkan 18 jejak CH30 akhir dengan ../CH30-final.jsonl. SELECT 1.039 → 1.030, mutasi jurnal planner 221 → 221, 20 panggilan web, 19 hit dan tiga proposal di masing-masing revisi. Definisi penghitung dan korpus berbeda dari 223 operasi di atas. Batas lama empat hasil, delapan entri, 4.096 byte riwayat pemulihan dan 2.048 byte kewajiban tetap berlaku. CH28 delapan entri 1.682 byte, CH29 puncak kewajiban 1.170 byte. Lihat controls.txt, ../SQL.tsv dan ci-build.txt.

## Verifikasi CI dan distribusi

[Run #84](https://github.com/zuk82/misc-dat-731/actions/runs/52732478126) selesai SUCCESS pada 10.54.23 UTC. Dua dari tiga dispatch kumulatif dipakai, #83 dan #84. Tidak ada pengulangan. historical hanya untuk compare_ch24=true dan dilewati sesuai input false. Langkah pemulihan saat gagal serta build pendahulu khusus API 29 pada job API 33 juga tidak berlaku.

| Job | Bukti yang diperiksa |
|---|---|
| build 163205214398 | 2.788 app + 293 discovery. Debug, compileReleaseKotlin, compileDebugAndroidTestKotlin dan lint berhasil. APK debug terverifikasi. |
| restart (29) 163205214690 | assembleDebugAndroidTest, upgrade dan reupgrade 19 tugas serta 19 jurnal, migrasi campuran, H09, Termux 0.118.3, dua restart, reboot, izin dicabut. appdeath, late, revoke, provider masing-masing mengamati anak dan pulih RESULT_UNKNOWN tanpa replay. |
| restart (33) 163205214730 | assembleDebugAndroidTest, enam batas restart, storage, reboot, penerima eksternal, persetujuan Chat, pencabutan D/E1 dan CH26 setelah proses mati. |

ci-suites.json sama dengan local-suites.json. Masing-masing 3.081/3.081, nol gagal, error atau skip. Digest 3.062 identitas lama `bc9035397c5481c9b701ae95939485ff2e1a0b9994e2d0eacd3c544040af5eaa`. Digest gabungan `1afe59f19f3bbcba2a27164d713d915cd8bee6ac3995d947e95f4184a46ccb66`. tools/ci-summary.py memeriksa per kasus dan 19 tambahan tepat sekali. new-tests.tsv memisahkan 12 kondisi dan tujuh kontrol. CI mengekspor agregat dan digest, tanpa XML mentah. Lint CI 0 error dan 279 peringatan, sama dengan #83 menurut aturan, tingkat dan berkas. Lokal 0 dan 268, sama dengan lokal R1. Selisih 11 GradleDependency pada app/build.gradle.kts. Tidak ada perubahan workflow.

gh membaca metadata. Penyimpanan langsung menolak akses ZIP sehingga enam arsip dan tiga log diambil dengan konektor GitHub, lalu diproses dengan retrieve.py. ci-manifest.json, ci-verified.json, ci-files.tsv dan ci-h09.txt mengikat job, masa retensi, ukuran, digest dan CRC. Seluruh enam ZIP cocok. APK dari artefak [18235115128](https://github.com/zuk82/misc-dat-731/actions/runs/52732478126/artifacts/18235115128) berukuran 33.151.348 byte. Retensi ZIP APK GitHub sampai 2 Januari 2027 10.54.16 UTC.

| Objek | SHA-256 |
|---|---|
| ZIP GitHub yang membungkus APK | `933d30e810578165958aa0e3ff1787f18a575c81f992450b33f7aa34c5e74563` |
| asu-wo030-r2-ci-debug.apk | `ca51e3167e918e3f3dbe7236c947c0185e09bf4243d6c8a1508e2646623b4932` |
| Sertifikat debug | `19fea046e3f8ef8eff4cd0ba1b75c812cc6a90abbce9565084df071603414cfb` |

Android Build Tools 34.0.0 mengonfirmasi satu penanda tangan CN=Android Debug, O=Android, C=US, RSA 2048, v2 sah, zipalign 4 dan CRC APK lulus. Paket com.example.asu.qxpdjj 0.2, kode 2. Digest dan sertifikat sama dengan job build. Kunci sementara berbeda dari #83 dan build lokal. Jangan menghapus data untuk memaksa pemasangan. Emulator memakai hasil build masing-masing job, tanpa klaim memasang biner distribusi yang byte-nya sama.

Empat diagnostik penahanan darurat lulus di worktree terpisah, dengan nol payload final dan tanpa pengulangan. Pesan kemajuan tetap mungkin muncul. Lihat hold-results.txt dan hold-traces.jsonl. Lihat HANDOFF.md untuk reproduksi dan ROLLBACK.md untuk penahanan darurat. Jangan kembali ke APK #83. ACC-01 dan instalasi baru tetap OFF. V12 dan F-10 milik Project Owner. Tanpa merge, rilis atau WO-031.
