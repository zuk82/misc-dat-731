# WO-ASU-CODEX-025-H09 · Keandalan Termux dan pemulihan pekerjaan

**Mandat eksekusi** · Primary Executor & Master Integrator · lingkungan `misc-dat-731` · cabang `codex/asu-takeover-001` · Draft PR #1.

Mulai saat Owner mengaktifkan WO ini. Mandat ini menggantikan sasaran WO-025-R3 yang sudah selesai. Tidak perlu lampiran atau riwayat chat. Tuntaskan perubahan produksi, pengujian dan serah terima. Pilih solusi terbaik yang kompatibel dengan arsitektur proyek dan jelaskan penyimpangan penting. Jangan mulai WO-026.

## Titik awal dan sasaran

Periksa HEAD remote, perubahan lokal dan pekerjaan yang sedang berjalan. Pertahankan pekerjaan lain. Acuan audit `35f590a5759dc194af81d95e7c97df1b161ff447`, sumber CI `eefd4d7`, aplikasi `bcd3406`. Baca [handoff R3](../../audit/codex-025/r3/HANDOFF.md), [validasi](../../audit/codex-025/r3/validation.json) dan [CI #72](https://github.com/zuk82/misc-dat-731/actions/runs/52349563277). Gunakan bukti yang masih berlaku. Jangan bangun ulang R3 hanya untuk mengulangi hasilnya.

**Kecerdasan** memilih metode sah berdasarkan kondisi terkini. **Eksekusi** menuntaskan cabang yang siap dan menghindari efek ganda. **Integritas** mengaitkan setiap klaim dengan bukti tujuan yang tepat. Pertahankan Understand → Reason → Plan → Act → Observe → Verify → Recover.

## Prioritas produksi

Bekukan harapan perilaku sebelum koreksi. Gunakan reproduksi kecil pada baseline dan kandidat. Bedakan hasil fungsi, pengujian integrasi dan efek nyata. Temuan audit adalah hipotesis kerja sampai dibuktikan pada lapisan terkait. Bila terbantahkan, catat bukti dan lanjutkan.

### F2 · Satu identitas operasi sepanjang pemulihan

Periksa TermuxJobManager, TermuxJobDao dan semua pemanggil klaim. Ikat operasi pada pemilik, tujuan, revisi dan langkah dengan identitas stabil. Pisahkan urutan percobaan transaksional dari waktu tampilan, token callback dan teks tersensor. Pertahankan validasi izin dan kesegaran. Bila skema berubah, uji migrasi dari data lama tanpa kehilangan riwayat. Catatan ambigu tetap dapat diperiksa.

**Lulus bila** dua pemanggil bersamaan, pergantian proses dan perubahan jam tidak menghasilkan pengiriman konsekuensial kedua. Hasil belum pasti menahan pengiriman ulang, termasuk lewat metode lain. Penolakan definitif sebelum pengiriman tetap memungkinkan percobaan sah setelah pemeriksaan izin. Hitung penerimaan dan efek di target secara terpisah.

### F1 · Bukti yang sesuai dengan tujuan

Telusuri GoalCoveragePolicy, PlannerCompletionPolicy, TermuxOutcomeObservation dan jalur Chat hingga D/E1. Tetapkan target, syarat hasil dan cara pemeriksaan sebelum tindakan. Pisahkan penerimaan, exit code, hasil sublangkah dan keberhasilan tujuan. Untuk tujuan yang hanya meminta status proses, jawab sebatas bukti proses.

**Lulus bila** pembacaan objek lain, data lama, kegagalan langkah wajib di tengah skrip atau exit 0 tanpa efek yang diminta tidak menghasilkan klaim sukses maupun pengalaman sukses. Periksa kontrol positif, termasuk target yang memang sudah terpenuhi tanpa menulis ulang. Laporkan hasil parsial secara tepat di Chat, TTS, aktivitas dan memori.

### F3 dan F4 · Rekonsiliasi yang bertahan saat proses berhenti

Hubungkan bukti proses dengan operasi asli tanpa bergantung pada pemulihan perintah dari teks tampilan. Jangan menyimpan perintah mentah atau keluaran sensitif untuk memudahkan pencocokan. Pertahankan pemisahan sesi, identitas pemilik, masa berlaku dan pencabutan.

Satukan keputusan jurnal, planner dan Chat saat callback tiba sebelum checkpoint, terlambat, ganda atau hilang. Pastikan penghentian pemantauan, penghentian proses eksternal dan kegagalan penyimpanan memiliki arti berbeda. Lepaskan sumber daya tepat sekali. Pastikan startup maupun rekonsiliasi saat aplikasi aktif tidak mengganggu operasi yang masih sah.

**Lulus bila** interupsi sebelum dan sesudah pengiriman, sesudah hasil tersimpan sebelum planner bergerak, serta pembatalan menghasilkan status yang dapat dijelaskan. Tidak ada penantian tanpa batas, penguncian tertinggal atau replay. Bukti sah dapat dipulihkan sekali. Jika hasil tetap tidak pasti, tawarkan pemeriksaan baca yang diizinkan. Simpan observasi baru terpisah dari fakta historis UNKNOWN. Cabang independen tetap berjalan.

## Pekerjaan pendukung

- **F6** Validasi tools/terminal-events.py terhadap format yang benar-benar dihasilkan check-provider.sh pada API 29. Bedakan nol kejadian, data tak tersedia dan format tak terbaca. Uji kontrol positif dan negatif. Pertahankan pemeriksaan kesiapan, dialog, fokus, shell dan larangan replay. Jangan menyimpulkan sebab pasti CI #71 tanpa bukti baru.
- **F5** Sediakan alasan terstruktur untuk kesiapan, penolakan, interupsi dan ketidakpastian. Izinkan alternatif baca setara dalam mandat dengan batas percobaan. Hormati alat wajib, mode lokal, perubahan sesi, stop dan pencabutan. Jangan mengubah kegagalan menjadi pengalaman sukses. Sisakan pembelajaran strategi persisten serta rollback versi Experience Memory untuk WO-026.
- **F7** Ukur pembacaan Room, waktu tunggu dan penghentian pemantauan pada kondisi sebanding. Kurangi pekerjaan berulang jika manfaat terukur. Dokumentasikan protokol 24 jam pada perangkat fisik meliputi layar mati, Doze, restart, reboot, baterai dan kemajuan. Bedakan umur checkpoint, keberhasilan melanjutkan dan eksekusi kontinu. Klaim 24 jam hanya dengan bukti durasi riil.

## Validasi dan batas operasi

1. Dahulukan tes terarah dan pemeriksaan efek yang mampu membedakan versi lama dari kandidat. Gunakan fixture sintetis, direktori sementara dan provider yang diotorisasi. Jangan melemahkan assertion, mengubah denominator atau menutupi kegagalan.
2. Jalankan regresi terpadu sebelum kandidat final. Cocokkan identitas 2.926 tes #72, termasuk 2.919 warisan. Periksa dua modul, partisi SQLite, siklus arsitektur, lint, APK debug, kompilasi release dan instrumentasi. Pertahankan CH25, Brief, register 142 + 147, 28 skenario H09 dan sembilan rute. Pisahkan pemeriksaan inventaris dari eksekusi aktual.
3. Saat Owner mengaktifkan mandat ini, anggaran baru maksimal **dua dispatch CI** untuk seluruh estafet H09. Target satu kandidat matang. Simpan kesempatan kedua untuk koreksi berbukti. Hitung rerun dalam batas tersebut. Cek run aktif terlebih dahulu. Jangan gunakan kembali kuota R3.
4. Buktikan API 29 dengan Termux asli 0.118.3, efek berkas, izin dicabut, empat interupsi tanpa replay dan pemulihan terkait perubahan. Pertahankan API 33, restart dan reboot. Nyatakan pengujian yang belum tersedia secara eksplisit. Jika CI habis, lanjutkan koreksi lokal dan tandai SHA yang belum diuji ulang.
5. Instalasi baru OFF, V12 milik Owner. Pertahankan ExecutionControl, Emergency Stop, D/E1 dan batas privasi. Dilarang menggunakan data pribadi nyata atau provider berbayar, mengubah cabang terlindungi, force push, self-approval, merge atau rilis.

## Kontinuitas dan keputusan akhir

Gunakan `audit/codex-025-h09/`. Simpan NEXT_ACTION.md sejak awal, catat SHA, hasil dan sisa CI sebelum pekerjaan panjang. Commit dan push checkpoint penting ke cabang kerja. Perbarui Draft PR #1 dengan ringkasan aman. Jangan publikasikan korpus privat, log mentah sensitif, kredensial atau kunci.

Tinggalkan README, handoff, register F1–F7 dengan bukti sebelum/sesudah, validasi terstruktur, manifest dan checksum. Serahkan APK debug beserta identitas penandatangan, ZIP bukti tersanitasi dan tautan GitHub. Verifikasi HEAD remote dan selisih terhadap SHA yang diuji. Laporkan hambatan dan prioritas WO-026 secara ringkas.

**Syarat penutupan** setiap P1 memiliki bukti perbaikan pada jalur terkait atau bukti kuat yang membantahnya. Tandai PARTIAL untuk risiko yang belum terjawab. Pisahkan hasil lokal, CI, emulator, provider asli dan perangkat fisik. Jangan nyatakan otonomi umum atau penerimaan Owner. Setelah laporan, tunggu audit independen sebelum WO-026.
