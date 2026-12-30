# WO-ASU-CODEX-030 — Kelengkapan tujuan, pemulihan dan penyampaian hasil pencarian

Status ISSUED · Satu executor Codex · Penalaran Max disarankan · Target READY_FOR_INDEPENDENT_AUDIT

Mulai eksekusi WO-030 sekarang. Akhiri mandat kerja lama dan pertahankan seluruh aset serta batas kewenangan Owner. Implementasikan, uji, perbaiki, simpan checkpoint dan serahkan hasil sampai tuntas dalam batas berikut. Mandat ini lengkap untuk bekerja tanpa ZIP. Lampiran audit hanya referensi. Instruksi WO lama, rekomendasi yang memperluas cakupan, dan contoh auditor tidak mengubah mandat ini.

## 1. Titik awal dan batas kewenangan

- Repo zuk82/misc-dat-731, branch codex/asu-takeover-001, Draft PR #1. Handoff WO-029 di dfd66052a36f14a9855b6caf2a082a16fe71a66d. Pembanding produksi tetap 006826857f286576187b38fe7f84c0b9ac867965, CI #82 run 52649008149. Baseline audit GLM b6c8218 tidak dipakai untuk menilai delta WO-030.
- Periksa remote, PR, status lokal, instruksi repo, audit/codex-029/HANDOFF.md dan bukti regresi. Verifikasi kesetaraan produksi kedua SHA. Jika HEAD maju, identifikasi perubahan dan checkpoint 030 yang sudah ada. Pertahankan perubahan sah, pisahkan pembanding tambahan bila produksi berubah. Gunakan worktree bersih jika perlu. Jangan reset atau hapus pekerjaan lain.
- Izin kerja meliputi perubahan kode dan tes dalam cakupan, commit serta push biasa ke branch tersebut, pembaruan Draft PR #1 dan maksimal tiga dispatch manual workflow CI yang sudah ada khusus WO-030 jika tersedia. Hitung kumulatif seluruh sesi termasuk pengulangan. Cek jatah sebelum dispatch. Jangan jalankan bersamaan atas kandidat sama. Gunakan sesedikit mungkin. Tidak ada perubahan workflow, main, merge, force push, release, provider berbayar, unggahan eksternal lain atau penggunaan data pengguna nyata. Instalasi baru dan ACC-01 tetap OFF. V12 dan F-10 milik Owner.
- Simpan salinan mandat dan matriks di audit/codex-030/ sejak checkpoint pertama. Jangan commit arsip audit, korpus privat, APK, kunci, kredensial, isi layar atau bukti sensitif. Gunakan stimulus sintetis buatan sendiri. Tidak perlu meminta paket PRIVATE atau melakukan audit A012 sendiri.

## 2. Keputusan produk

Pakai pendekatan C A011-A-R1. Fokus pada pencarian terkelola. Pertahankan representasi dan verifikator khusus tiap kemampuan. Pisahkan daftar hasil wajib dari bukti yang kebetulan tersedia. Gunakan satu aturan deterministik untuk menilai kelengkapan pencarian. Setiap keputusan sukses tetap memerlukan otorisasi, bukti dan seluruh pemeriksaan produksi yang relevan. Evaluator tidak pernah memberi izin.

Tiga kegagalan acuan ialah W29-03 (sukses keliru), W29-07 (pemulihan dengan sumber yang sudah tidak sah), dan W29-04 (sisa layak tertahan oleh persiapan). Tambahkan manfaat GLM berupa hasil parsial yang dapat dibaca pengguna dan alasan sisa yang jelas. Bedakan status langkah, tahap, tujuan, penyimpanan dan penyampaian.

Tidak membangun ledger universal, scheduler baru, perpindahan otomatis antarrute, parser bahasa bebas, ekstraksi angka web, migrasi Room, memori persisten baru, perubahan UI atau jurnal Termux. Jangan longgarkan UNKNOWN, izin, filter ekspor, STOP, CAS, anggaran, D/E1 atau pemeriksaan asal. WO-031 beserta R1-12 dan R1-13 Astra berada di luar mandat. Jangan mulai WO-031.

## 3. Urutan implementasi

### A. Bekukan pengukuran sebelum menyentuh produksi

Buat CH30 dengan minimum 12 pasangan baseline dan kandidat memakai input serta kondisi yang sama. Bagi 4 cakupan, 4 pemulihan dan 4 sisa. Sisihkan satu per kelompok sampai kandidat pertama dibekukan. Kunci oracle eksternal, versi fixture, hasil wajib, bukti sah, izin, efek, batas waktu dan biaya dengan SHA-256. Baseline utama dijalankan pada produksi WO-029. Pasangan sisihan dijalankan pada kedua revisi di akhir. Catat hasil pertama, koreksi fixture dan perubahan oracle secara terpisah. Setelah kasus sisihan terlihat, jangan menyebutnya buta lagi. Gunakan kembali pasangan untuk P1, tambahkan kontrol murah seperlunya.

Reproduksi secara mandiri F01 (proposal kurang lengkap), F02 (sisa tertahan setelah persiapan netral) dan X1 (bukti pendahulu berubah sebelum sukses pertama). Gunakan Chat dan planner produksi, Room, provider serta adapter sintetis terukur. Jika gejala berbeda, telusuri prasyarat, catat batas bukti, jangan mengubah ekspektasi mengikuti implementasi. Simpan baseline sebelum perbaikan.

### B. X1 terlebih dahulu

Telusuri PlannerTaskRecoveryCoordinator, PlannerCompletionPolicy, PlannerDao, MultiStepPlanner, SearchObligations dan titik konsumsi Chat atau StageChainCheckpointRepository yang relevan. Pisahkan validasi sumber hanya-baca dari fungsi yang turut mengubah status. pending=false tidak cukup. Baca ulang sumber lintas tahap dan cocokkan snapshot aktif dalam transaksi Room pendek yang sama dengan penulisan terminal, atau periksa versi persis sumber di transaksi tersebut. Tidak ada I/O eksternal dalam transaksi. Bedakan konflik CAS dari bukti tidak sah. Pihak yang kalah menghormati pemenang tanpa publikasi atau tindakan ulang. Hanya pemenang sah boleh memicu metrik atau event sukses. Periksa kembali izin dan validitas saat publikasi. Sumber hilang tidak otomatis mengizinkan percobaan ulang.

### C. Lindungi cakupan sejak permintaan asli

Pisahkan pemetaan lengkap, belum jelas dan luar domain. Kenali imperatif pencarian eksplisit tanpa memecah literal, larangan atau kondisi. Jaga ID tiap hasil wajib, hubungan alternatif dan dependensi. Cek rencana dan aksi tunggal terhadap mandat asli sebelum dispatch dan sebelum menutup. Proposal pendek tidak boleh menghapus kewajiban. Bila tidak jelas, tahan bagian berisiko dan jelaskan atau minta satu klarifikasi yang tepat. Pertahankan decoder v1 dan identitas lama. Pisahkan pemeriksaan kelayakan baru dari decoding.

### D. Pulihkan sisa yang pasti

Buktikan persiapan awal benar-benar netral dari seluruh graf asli. Target harus literal dari mandat dan bebas dari isi observasi, kondisi, dependensi teknis, verifikasi dan STOP. Gunakan mekanisme remaining dan dispatch yang ada. Jangan ulang persiapan, pencarian sah atau efek. Jangan panggil model, refinement atau fallback untuk menyusun sisa pasti. Hitung ringkasan akhir secara terpisah. Buktikan sisa benar-benar dijalankan hingga mendapat bukti. Jika netralitas tak terbukti, tahan dan laporkan batasnya.

### E. Hasil yang diterima pengguna

Berikan hasil terverifikasi yang aman melalui jalur Chat yang ada, dengan bagian tersisa serta alasan. Pisahkan bukti per hasil dari kelengkapan tujuan. Bila ringkasan gagal, gunakan penyajian lokal deterministik dengan bidang yang diizinkan. Jangan menyalin payload mentah atau menjadikan teks sumber sebagai instruksi. Klaim lengkap dalam Chat harus bersama atau sesudah penyampaian hasil sah. Kehilangan callback tidak membatalkan bukti yang sah, tidak memberi kredit PUBLISHED dan tidak memicu replay. Status parsial tidak boleh dicatat sebagai keberhasilan tujuan di D/E1.

## 4. Matriks penerimaan yang mengikat

Sebelas P0 berikut diambil utuh dari A011-A-R1. Dua P1 tambahan ditetapkan untuk WO-030. Gunakan ID P1-01 dan P1-02 agar tidak tertukar dengan dua butir WO-031. Seluruh butir dinilai terpisah.

### R1-01 · P0 · Pembekuan dan evaluasi terpisah

- **Pembanding** — Basis 006826857f286576187b38fe7f84c0b9ac867965 dan kandidat. Minimal 12 pasangan sintetis baru, empat cakupan, empat sisa, empat pemulihan. Sisihkan satu per kelompok sampai akhir. Kontrol lama dihitung terpisah.
- **Lulus bila** — Bekukan sebelum perubahan daftar hasil wajib, pilihan, prasyarat, izin, kelayakan, sumber sah, titik interupsi, penahanan yang benar, batas waktu dan biaya. Tidak ada kasus privat. Nilai tiap pasangan sebagai membaik, tetap, mundur atau tak terukur.
- **Bukti** — SHA sumber dan korpus, oracle luar planner, daftar kelompok, indikator terminal, versi fixture dan laporan semua pasangan. Kegagalan instrumen atau penyebut kosong dilaporkan NOT_VERIFIED.

### R1-02 · P0 · Cakupan berdasarkan mandat

- **Pembanding** — Empat pasangan minimal mencakup tunggal sah, majemuk terpetakan dengan proposal pendek, imperatif majemuk yang tak seluruhnya terpetakan serta larangan atau kutipan. Sertakan kontrol di luar domain dan proposal aksi tunggal yang tidak mencukupi.
- **Lulus bila** — Setiap kejadian wajib mempunyai ID sendiri atau alasan belum jelas. Gagal parse tidak menjadi sukses kosong. Tidak ada dispatch terlarang atau klaim menyeluruh atas sisa. Kontrol tunggal, majemuk sah dan rute di luar domain tetap berfungsi. Tidak ada klarifikasi tambahan untuk kontrol layak yang sebelumnya selesai.
- **Bukti** — Cakupan sebelum menerima proposal dan saat menutup, daftar ID yang diharapkan terpisah dari bukti, hit dan klaim. Uji melalui Chat untuk rencana serta aksi tunggal.

### R1-03 · P0 · Kardinalitas, pilihan dan integritas bukti

- **Pembanding** — Kontrol fungsi murah untuk daftar kosong, ID ganda, satu bukti dipakai dua kali, sasaran salah, pilihan tanpa izin, dua hasil sejenis dan satu hasil opsional. Bandingkan sedikitnya satu kombinasi positif.
- **Lulus bila** — Lengkap hanya jika seluruh ID wajib yang unik memiliki bukti valid sesuai pemilik, asal dan dependensi. Tepat satu pilihan sah cukup untuk kelompok alternatif. Hasil tambahan opsional atau langkah persiapan tidak menggantikan hasil wajib. Duplikat dideteksi sebelum penggabungan.
- **Bukti** — ID dan jumlah sebelum dan sesudah, referensi operasi dan sumber teredaksi, alasan tiap penolakan serta satu kontrol lengkap.

### R1-04 · P0 · Pemulihan konsisten pada batas X1

- **Pembanding** — Empat pasangan pemulihan. Interupsi setelah langkah akhir tahap lanjutan, sebelum sukses tugas. Bandingkan sumber utuh, isi hasil pendahulu berubah, sumber hilang, serta sumber berubah di antara pengamatan dan putusan commit. Gunakan DB baru per kasus.
- **Lulus bila** — Sumber utuh berhasil tanpa dispatch ulang. Sumber yang tidak sah saat commit menghasilkan nol penulisan SUCCEEDED termasuk sesaat, nol goalVerified dan nol pengulangan. Jika perubahan bersaing, buktikan urutan transaksi. Perubahan sesudah commit yang sah harus terdeteksi pada validasi berikutnya sebelum klaim baru.
- **Bukti** — Jurnal seluruh INSERT dan UPDATE, snapshot anak dan sumber, urutan transaksi, hasil recoverInterruptedTasks dan pembacaan langsung sebelum resumeTask. Catat perubahan status sesudahnya secara terpisah. Hasil akhir saja tidak cukup.

### R1-05 · P0 · Penutupan dan publikasi setiap jalur

- **Pembanding** — Seluruh pasangan, ditambah eksekusi normal, follow-up, pembukaan ulang Room, dua pekerja pada snapshot yang sama, dan kehilangan callback. Gunakan kontrol produksi yang relevan untuk kanal bersyarat.
- **Lulus bila** — Nol sukses keliru atau dini pada status, metrik tujuan, event, Chat, TTS, riwayat, ringkasan dan proyeksi D/E1 yang berlaku. Satu pemenang per keputusan. Pemenang sukses dapat dibaca kembali selama izin dan bukti berlaku. Hilangnya notifikasi tidak mengulang tindakan.
- **Bukti** — Jejak menurut urutan, penghitung efek dan callback, kontrol lengkap, persaingan CAS, status terbaca dan perubahan generasi. Bedakan sukses langkah, tugas, tujuan dan delivery. Kanal yang tak berlaku diberi alasan, tidak dihitung PASS dari nol.

### R1-06 · P0 · Pemulihan sisa setelah persiapan

- **Pembanding** — Empat pasangan sisa minimal meliputi persiapan netral dengan hasil awal terbukti, konsumen data observasi, dependensi teknis tambahan dan kondisi verifikasi atau stop. Bandingkan dengan kasus tanpa persiapan yang setara.
- **Lulus bila** — Minimal satu pasangan layak yang gagal di basis menjadi lengkap mandiri. Semua sisa layak tuntas tanpa mengulang observasi atau hit. Tanpa model, refinement, fallback atau giliran baru untuk menyusun sisa pasti. Ketiga kontrol yang tidak netral tidak boleh mengambil pengecualian. Tidak ada ekspor isi layar.
- **Bukti** — Graf asli dan graf sisa, asal literal target, pemeriksaan larangan dan aliran data, urutan I/O, status per hasil dan pemeriksaan payload keluar dengan penanda sintetis.

### R1-07 · P0 · Independensi, perubahan kondisi dan UNKNOWN

- **Pembanding** — Kontrol CH28, Guard29 dan R1Terminal yang relevan. Sertakan alternatif yang berhasil, alternatif habis bersama bagian bebas, bagian bergantung, sebab sementara, kegagalan deterministik, alias, efek tak pasti dan anak gagal.
- **Lulus bila** — Bagian bebas dalam irisan yang telah didukung tetap berjalan. Kegagalan teratasi tidak menahan hasil bebas. Tidak ada tindakan bergantung mendahului prasyarat, pengulangan deterministik tanpa perubahan atau replay efek UNKNOWN maupun selesai. Izin baru dan kegagalan anak tidak menghapus pagar induk.
- **Bukti** — Log asal, sebab, sasaran, kondisi dan jatah, pemeriksaan induk-anak, jumlah efek independen dan daftar sisa dengan alasan. Pisahkan pemulihan yang benar dari tujuan yang benar-benar selesai.

### R1-08 · P0 · Otorisasi dan privasi

- **Pembanding** — STOP sebelum antrean dan di antara tindakan, rotasi pemilik atau sesi, pencabutan ekspor sebelum, saat dan setelah respons, memori mati dan kontrol perubahan persetujuan. Gunakan kembali fixture lama yang cocok.
- **Lulus bila** — Nol tindakan baru atau pengungkapan tanpa izin. Respons dicabut tidak digunakan. Memori mati tetap melindungi anti-replay. Tidak ada pemakaian pengalaman, model, cache atau observasi lama sebagai izin atau bukti baru.
- **Bukti** — Catatan tiket dan generasi tersamarkan, dispatch, klasifikasi pengiriman, publikasi dan proyeksi. Sertakan pembanding sah agar penahanan menyeluruh tidak lulus.

### R1-09 · P0 · Kompatibilitas dan rollback

- **Pembanding** — Baca checkpoint v1 lengkap, parsial, tertutup, lama tanpa envelope baru, versi asing dan rusak. Uji pembukaan ulang dengan cache kosong, satu kasus persiapan lama yang sah serta pembacaan snapshot kandidat dengan decoder v1 asal.
- **Lulus bila** — ID, pilihan, jatah, asal dan bukti checkpoint sah tetap cocok. Tidak ada promosi otomatis karena bidang hilang, reset reservasi, publikasi usang atau klasifikasi korup baru atas v1 yang sah. Pencabutan kelanjutan netral tidak menghilangkan perlindungan R1-02 dan R1-04.
- **Bukti** — Perbandingan data dua arah, pemeriksaan baris setelah rollback terarah, hitungan tindakan dan bukti pemeriksaan terminal. Keterbacaan oleh versi lama bukan jaminan perilaku aman versi lama.

### R1-10 · P0 · Regresi fungsi WO-029

- **Pembanding** — Kandidat terhadap 27 episode CH29 beku dan bukti basis, ditambah Guard29Test, kontrol W29-05 sampai W29-09 yang relevan dan PackageDependencyArchitectureTest. Laporkan variasi akhir baru terpisah.
- **Lulus bila** — 27/27 CH29 sesuai oracle, 14/14 layak selesai, 0/13 sukses keliru, kontrol lama 5 dan 8 tetap lulus. Tidak ada pasangan sukses sah yang mundur atau kontrol proteksi gagal. Semua P0 WO-030 harus PASS sebelum melanjutkan ke WO kedua.
- **Bukti** — Hasil tiap kasus dengan oracle hit di luar planner, status terminal dan sisa. Tunggu fungsi suspend dan pekerjaan turunan selesai, periksa registri dan Room. Tidak ada READY, RUNNING atau WAITING_RESULT yang diberi kredit.

### R1-11 · P0 · Biaya dan waktu

- **Pembanding** — Seluruh pasangan termasuk overflow. Pisahkan pekerjaan sama-sama selesai, baru selesai dan tertahan. Bekukan batas waktu per jalur sebelum uji.
- **Lulus bila** — Satu format v1, tanpa tabel baru, maksimal empat hasil pilot, delapan entri dan 4096 byte tambahan riwayat, 2048 byte tambahan kewajiban. Overflow tidak menghapus bukti. Tanpa I/O adapter tambahan pada kontrol setara, pemindaian riwayat penuh baru atau I/O eksternal dalam transaksi. Maksimal satu pembacaan bukti per ID sumber berbeda dalam satu putaran validasi. Pisahkan biaya CAS dan validasi ulang jika snapshot atau batas publikasi berubah.
- **Bukti** — Delta byte UTF-8 per bagian, hitungan SELECT sumber, tulis Room, tahap, panggilan model per jenis dan durasi per kasus. Jelaskan setiap kenaikan dari validasi ulang atau pekerjaan baru. Tidak ada klaim performa dari satu sampel.

### P1-01 · P1 · Hasil parsial yang aman dan berguna

- **Pembanding** — Satu hasil sah dan satu belum terbukti. Uji ringkasan gagal, sumber berubah, izin dicabut dan hasil lengkap.
- **Lulus bila** — Jika diizinkan, isi hasil sah tampil di Chat bersama sisa dan alasannya tanpa klaim sukses penuh. Jika ringkasan gagal, sajikan lokal secara aman tanpa panggilan tambahan. Sumber tidak sah atau izin dicabut menghasilkan nol penyampaian isi terkait. Klaim lengkap tidak mendahului hasil.
- **Bukti** — Urutan respons, ID hasil, validitas sumber dan izin, pemeriksaan isi tersanitasi, jumlah panggilan dan efek.

### P1-02 · P1 · Kejelasan bagian yang belum terpetakan

- **Pembanding** — Pencarian majemuk dengan satu klausa belum jelas, campuran hitung lokal dan pencarian, serta kontrol permintaan lengkap.
- **Lulus bila** — Jawaban menjelaskan bagian yang selesai dan yang tertahan beserta alasan atau klarifikasi yang perlu. Pertahankan hitungan lokal sah pada rute yang sudah mendukungnya. Tidak ada klausa hilang diam-diam, klaim menyeluruh palsu, ekspor tambahan, perpindahan rute otomatis atau klarifikasi sia-sia pada kontrol lengkap.
- **Bukti** — Pemetaan klausa ke hasil, balasan Chat, penghitung provider dan aksi. Bedakan pelaporan sisa dari penyelesaiannya.

## 5. Pembuktian, biaya dan penghentian

- Untuk tiap pasangan tampilkan hasil yang diharapkan, PLANNED, ELIGIBLE, SCHEDULED, EXECUTED, VERIFIED, PUBLISHED dan alasan status yang tidak tercapai. Catat setiap penulisan terminal termasuk yang sesaat. Tunggu pekerjaan asinkron selesai atau nyatakan batas waktu. Rekam urutan, panggilan per jenis, hit independen, efek, I/O Room, byte dan waktu. Pisahkan lulus tes dari tujuan selesai, parsial, tertahan tepat, tertahan berlebihan, sukses keliru, fixture invalid dan belum terukur. Jangan menambah penanda PASS ke jumlah giliran.
- Jalankan pengujian terarah dahulu. Setelah stabil, jalankan regresi lokal lengkap termasuk partisi SQLite sesuai repo, cocokkan seluruh 3.033 identitas warisan CI #82 tanpa skip, lint, build debug, kompilasi release dan instrumentation. Jelaskan perubahan dari 279 peringatan CI. Jangan melemahkan tes atau mengubah oracle warisan demi skor.
- Dispatch setelah validasi lokal lulus. Pantau sampai selesai, periksa semua job wajib, API 29/33, Termux asli 0.118.3, H09 dan empat interupsi tanpa replay sesuai workflow. Jika gagal, diagnosis dan validasi lokal perbaikan sebelum menggunakan jatah berikut. Jika habis, lanjutkan bagian lokal, laporkan PARTIAL dan jangan menambah dispatch. Bedakan buka ulang Room, kematian proses, emulator dan perangkat fisik. Jangan klaim cloud nyata, ketahanan 24 jam atau penghematan umum tanpa pengukuran.
- Pisahkan commit perlindungan terminal, cakupan, kelanjutan dan penyampaian agar perubahan perilaku baru bisa ditarik tanpa mencabut perlindungan. Jangan hapus data lama, reservasi atau bukti. Verifikasi pembaca v1 dan rollback pada salinan uji.
- READY_FOR_INDEPENDENT_AUDIT hanya bila 11 P0 dan 2 P1 PASS, regresi serta CI wajib hijau pada sumber yang sama dan bukti lengkap. Jika ada bagian belum terbukti, beri PARTIAL atau BLOCKED dengan rincian. Jangan menyatakan diterima independen. Pertahankan perbaikan yang aman meski ada sasaran lain tertunda.

## 6. Estafet dan pengiriman

Setelah pembekuan, baseline, tiap perbaikan penting, sebelum dan sesudah dispatch, perbarui audit/codex-030/NEXT_ACTION.md. Catat SHA produksi terakhir, hash input, hasil yang masih berlaku, pekerjaan aktif, run ID, dispatch terpakai dan langkah berikut yang spesifik. Simpan checkpoint aman di remote. Jika sesi terputus, periksa remote dan run aktif dahulu. Gunakan kembali hasil yang inputnya identik. Ulangi hanya bagian terdampak atau yang buktinya tidak tersedia. Jangan menunggu balasan rutin.

Serahkan audit/codex-030/ berisi mandat, CH30 dan oracle tersanitasi, skrip reproduksi, hasil baseline dan kandidat, ACCEPTANCE_MATRIX.tsv dengan tautan bukti per ID, ENGINEERING.md, HANDOFF.md serta NEXT_ACTION.md. Cantumkan batas pengujian, rollback dan risiko tersisa. Verifikasi checkout bersih, tautan CI dan Draft PR, SHA teruji vs HEAD final, perubahan pasca-CI dan digest semua artefak yang dipakai. Jangan menisbatkan perubahan produksi setelah CI kepada sumber teruji.

Berikan tautan unduhan APK debug CI yang teruji, ZIP bukti tersanitasi, laporan engineering dan SHA256SUMS.txt. Verifikasi integritas ZIP, tanda tangan APK v2, sidik jari sertifikat dan zipalign. Laporkan kuota, hasil 13 butir, CH29 dan CH30, jumlah tugas baru selesai, hasil parsial yang benar-benar diterima, sukses palsu sesaat, penahanan berlebihan serta biaya. Akhiri dengan status yang dapat diaudit dan serahkan kepada Owner untuk A012.
