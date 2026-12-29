# WO-ASU-CODEX-025-H09-R1 · Satu keputusan untuk hasil pekerjaan Termux

**Mandat eksekusi** · Primary Executor & Master Integrator · lingkungan `misc-dat-731` · cabang `codex/asu-takeover-001` · Draft PR #1.

Mulai saat Project Owner mengaktifkan R1. Audit independen H09 telah dilakukan. R1 menggantikan instruksi menunggu di handoff lama. Mandat ini mandiri, tanpa lampiran. Tuntaskan diagnosis, koreksi produksi yang diperlukan, pengujian dan serah terima. Jangan mulai WO-026.

## Hasil yang harus dirasakan pengguna

aSu mengakui pekerjaan yang terbukti selesai tanpa memutar ulang pemeriksaan atau tindakan. Jika hasil belum pasti, jelaskan bagian yang diketahui dan cara pemeriksaan yang diizinkan. Pekerjaan independen yang sah tetap maju. Pertahankan Kecerdasan, Eksekusi, Integritas dan alur Understand → Reason → Plan → Act → Observe → Verify → Recover.

## Titik awal

- Bandingkan HEAD dengan `04a81e48ae80cd0ed8d74014da384f043b29db2f`. Periksa status lokal, proses aktif dan perubahan penerus. Lindungi pekerjaan lain.
- Baca [handoff](../../audit/codex-025-h09/HANDOFF.md), [F1–F7](../../audit/codex-025-h09/findings.tsv) dan [CI #74](https://github.com/zuk82/misc-dat-731/actions/runs/52368864064) pada `1e2fa9c`. HEAD juga memuat koreksi teardown Phase4 yang baru lulus lokal. Gunakan kembali bukti yang masih berlaku.
- N01 dan N02 adalah hipotesis berdasarkan kode. N03 adalah risiko kompatibilitas. Bekukan kasus, hasil yang diharapkan dan cara menghitung efek sebelum mengubah produksi. Uji melalui jalur yang benar-benar dapat dicapai. Jika hipotesis terbantahkan, simpan bukti dan lanjutkan tanpa refactor yang tidak perlu.

## 1. N01 dan F1 · Satukan keputusan akhir

Telusuri MultiStepPlanner, PlannerCompletionPolicy, StageFollowUp, AsuChatOrchestrator, publikasi aktivitas, TTS dan D/E1. Periksa pemanggilan dengan tujuan dan ID tugas dibanding pemanggilan yang hanya menerima daftar langkah. Uji apakah keputusan akhir yang sah bisa diturunkan kembali menjadi VERIFICATION_PENDING, memicu pemeriksaan berulang atau kehabisan batas pemeriksaan.

Gunakan satu keputusan terminal yang dapat divalidasi ulang terhadap tujuan, pemilik, revisi, target, langkah, izin dan bukti terkini. Pisahkan saran perencanaan dari keputusan publikasi. Gunakan komponen yang ada. Pilih desain paling sederhana yang menghilangkan perbedaan keputusan. Pertahankan pemeriksaan izin saat publikasi dan hak pencabutan.

**Kriteria lulus**

- Lewat Chat produksi, satu mutasi berhasil dengan bukti tepat menghasilkan satu efek dan satu keputusan selesai. Tidak ada putaran verifikasi tambahan akibat hilangnya konteks. Bedakan validasi bukti tersimpan dari pemanggilan alat baru.
- Target berbeda, bukti usang atau dicabut, perubahan sesi, kegagalan sublangkah wajib dan exit 0 tanpa bukti efek tidak menghasilkan sukses palsu. Uji kontrol positif dan negatif pada jalur yang sama.
- Status planner, jurnal, Chat, aktivitas dan kelayakan pencatatan D/E1 konsisten sesuai makna masing-masing. Laporan privat tetap diam. Pertahankan kontrol positif TTS yang sah. Bedakan callback TTS dari audio perangkat nyata. Keberhasilan proses saja tidak membuktikan tujuan.
- Hitung panggilan pemeriksaan, dispatch, penerimaan, perubahan target dan publikasi secara terpisah. Tunjukkan keadaan akhir setelah dibuka kembali.

## 2. N02 · Verifikasi penambahan isi berkas

Telusuri APPEND_FILE dari permintaan hingga adapter, TermuxOutcomeObservation, OutcomeEvidencePolicy dan pemulihan. Pastikan dahulu apakah jalur tersebut didukung dan bisa dijalankan. Bila didukung, ikat target dan perubahan yang diharapkan sebelum dispatch. Verifikasi keadaan awal dan hasil akhir melalui observasi independen yang diizinkan. Hindari penyimpanan isi privat dan pembacaan berkas tanpa batas.

Buktikan isi awal terjaga dan tambahan sesuai mandat pada berkas sintetis. Uji tambahan tunggal, isi yang sudah memiliki akhiran sama, target salah, perubahan bersamaan, hasil tidak lengkap dan interupsi sesudah efek. Bedakan permintaan baru yang sah dari pemulihan operasi lama. Jangan menganggap akhiran yang sama membuktikan operasi ini telah terjadi. Jangan mengulang append saat hasil UNKNOWN.

Jika bukti yang cukup tidak tersedia, pertahankan ketidakpastian dan tawarkan pemeriksaan baca yang aman. Jika fitur tidak didukung, nyatakan batas sebelum bertindak. Jangan membuka kemampuan shell baru atau mengubah alat pilihan pengguna untuk mengejar skor.

## 3. F4 · Pemulihan tanpa pengiriman ulang

Uji secara terarah callback yang mendahului checkpoint, hasil yang tersimpan sebelum proses mati, pembatalan pemantauan bersamaan dengan callback, serta kegagalan simpan. Gunakan sinkronisasi deterministik bila memungkinkan. Pastikan pemulihan dapat berjalan saat aplikasi aktif dan setelah restart, tanpa menunggu selamanya, mengganggu pekerjaan aktif atau menulis efek kedua.

Setiap jalur melepaskan sumber daya sekali. Penghentian pemantauan tidak membuktikan proses eksternal berhenti. Callback usang tidak menghidupkan tugas lama. Observasi baru yang sah terpisah dari catatan historis UNKNOWN. Tahan hanya cabang terkait.

## 4. N03 · Kompatibilitas Room

Periksa tabel pendamping `shell_attempt_v1` di luar entitas Room v18. Verifikasi integritas hubungan pekerjaan dan tanda terima pada buka ulang database, upgrade, rollback dan upgrade ulang dengan data sintetis. Periksa perilaku catatan lama tanpa metadata, pembersihan data dan transaksi yang gagal. Catatan ambigu tidak boleh memperoleh izin atau bukti buatan. Tambahkan penjaga regresi untuk migrasi berikutnya. Hindari perubahan skema tanpa kebutuhan terbukti atau migrasi destruktif.

## 5. Validasi dan kuota

- Utamakan pengujian terarah sebelum regresi terpadu. Jangan mengulang audit penuh atau menambah tes repetitif. Jika ada masalah di satu jalur, lanjutkan pekerjaan independen. Jangan melemahkan assertion atau menghapus kasus lama.
- Pertahankan 2.935 identitas tes CI #74, kedua modul, partisi SQLite, arsitektur, CH25 32/32, Brief 80 positif dan 30 kontrol negatif. Periksa lint, APK debug, kompilasi release dan instrumentasi. Pertahankan register 142 + 147, 28 skenario H09 dan sembilan rute. Pisahkan inventaris dari cakupan runtime.
- Kuota WO sebelumnya habis. Hanya jika disetujui dalam pesan aktivasi R1, gunakan maksimal **dua dispatch baru** termasuk rerun dan seluruh estafet. Target satu kandidat matang. Kesempatan kedua hanya untuk koreksi berbukti. Periksa run aktif dan simpan SHA sebelum dispatch. Tanpa izin CI, selesaikan pekerjaan lokal dan tandai batas verifikasi.
- Buktikan API 29 dengan Termux asli, efek berkas, pencabutan izin, rollback dan empat interupsi tanpa replay. Pertahankan API 33, restart dan reboot. Jika memungkinkan ukur kasus R1 langsung di emulator. Tandai jelas kasus yang hanya diuji pada JVM atau provider sintetis. Jangan mengklaim ketahanan 24 jam atau perangkat fisik tanpa pengukuran nyata.

## 6. Handoff dan wewenang

Gunakan `audit/codex-025-h09-r1/`. Simpan NEXT_ACTION.md sejak awal. Commit dan push checkpoint aman sebelum pekerjaan panjang. Perbarui Draft PR #1 dan handoff dengan SHA yang diuji, HEAD final, perbedaan setelah CI, sisa kuota, status N01–N03/F1/F4 serta risiko WO-026. Sediakan laporan ringkas, bukti sebelum/sesudah, validasi terstruktur, APK debug beserta identitas sertifikat, ZIP tersanitasi dan SHA-256. Verifikasi ulang dari remote.

Gunakan data sintetis. Pertahankan OFF untuk instalasi baru, V12 milik Owner, ExecutionControl, Emergency Stop, isolasi profil, izin, D/E1 dan batas privasi. Tanpa data pribadi nyata, layanan berbayar, publikasi rahasia atau korpus privat, perubahan cabang terlindungi, force push, self-approval, merge atau rilis.

Nyatakan PARTIAL jika risiko material belum terjawab. Laporkan skenario yang gagal, dibantah atau belum diuji. Setelah laporan, tunggu audit independen sebelum WO-026.
