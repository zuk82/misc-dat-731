# WO-025-R3 · Verifikasi Termux selesai

[CI #72 lulus](https://github.com/zuk82/misc-dat-731/actions/runs/52349563277) · [Handoff R3](r3/HANDOFF.md) · [Audit](r3/AUDIT.md) · [Validasi R3](r3/validation.json) · [Status](r3/NEXT_ACTION.md)

Build, API 29 dan API 33 lulus pada eefd4d7. Termux 0.118.3 berhasil melalui H09 termasuk empat interupsi tanpa replay. Kuota tambahan terpakai 1/1. Tidak ada dispatch tersisa. Dokumen di bawah ini dan validation.json di direktori induk adalah catatan historis R2. Bukti terbaru ada di r3/.

---

# WO-025-R2 · PARTIAL

[Handoff](HANDOFF.md) · [Bukti final](validation.json) · [CI #71](https://github.com/zuk82/misc-dat-731/actions/runs/52344603432)

Sumber aplikasi bcd3406. Sumber uji CI 016eeb0. Build, 2926 tes dan API 33 lulus. API 29 gagal sebelum input terminal. Perbaikan harness 6f2306f lulus 50 kontrol lokal. Anggaran WO-025 habis 3/3. Jangan dispatch lagi untuk WO ini.

Pada mandat baru, jalankan bash tools/test-terminal-bootstrap.sh dan python3 tools/test-terminal-ready.py. Uji pemulaan dingin pada AVD 29 kosong dengan Termux 0.118.3 yang dipatok. Konfirmasi shell, aktivitas dan widget sebelum input. Jika proses tetap hilang, klasifikasikan penghentian atau kegagalan ekstraksi dengan catatan tersaring tanpa isi terminal. Tuntaskan H09 dan buktikan empat interupsi tanpa replay pada sumber yang sama.

## Prioritas WO-026

1. Mulai dengan pencatatan bayangan pemilihan metode ekuivalen untuk satu keluarga baca. Gunakan hanya pengalaman D/E1 terverifikasi dan valid saat dipakai. Uji penggantian profil, pencabutan hak, pembaruan paket dan rollback tanpa mengembalikan kewenangan lama.
2. Bekukan evaluasi baru yang terpisah dari pengembangan. Sertakan pembatalan, penerima salah atau terlambat, gangguan setelah dispatch dan restart lintas aplikasi. Inspeksi sebelum melanjutkan. Jangan ulangi UNKNOWN.
3. Tetapkan anggaran latensi, RAM dan daya dari perangkat yang sama. Uji scheduler di sekitar notify, penghentian transport dan Termux 24 jam dengan waktu nyata serta pemeriksaan efek independen.

Belum ada otorisasi merge, rilis, penerimaan V12 atau layanan berbayar. Instalasi baru tetap OFF.

## Arsip checkpoint sebelum hasil akhir

Remote 1a02e5dac7aedb56b9fc568053feef9f5c981626 dan Draft #1 cocok. #69 dan #70 gagal. Sisa satu dispatch setelah validasi. Tidak ada regresi penuh lokal yang dapat diatribusikan ke R1 di workspace ini. Selidiki dua miss Brief, ukur koordinasi tanpa build, jalankan regresi termasuk SQLite, identitas, lint, arsitektur dan APK. Jangan menimpa enam berkas lokal codex-011.

R2 · Baseline R1 reproduksi 78/80 (26 dan 28), kontrol tanggal, sesi dan ringkasan saat tidak ada bukti berkas ditambahkan. Target 26 metode termasuk Matrix25 sementara lulus, 80/80 marker dan 42/42 pasangan. Matrix25 dikeluarkan sebelum regresi seperti protokol. Berikutnya verifikasi dua partisi, 2919 identitas lama, build dan lint. Masih satu dispatch.

Pra-dispatch · bcd3406a4c63b07f87f55057f0c4c7e51b0a97e1 lulus dua partisi lokal. XML 2926 kasus, 297 suite, 2919 identitas warisan cocok. Brief 80/80 dan 30/30 kontrol routing, arsitektur dan CH25 lulus. Lint 0 error, 267 peringatan, APK debug v2, Kotlin release dan instrumentasi lulus. Perubahan checkpoint ini hanya bukti. Verifikasi HEAD dan kirim satu dispatch terakhir bila riwayat masih berakhir pada #70.

Dispatch terakhir · [#71](https://github.com/zuk82/misc-dat-731/actions/runs/52344603432) pada 016eeb071fb22276e2ddd597d9696745d20d009a terkonfirmasi. Kuota WO-025 3/3 habis. Jangan kirim ulang. Periksa job dan digest artefak, bedakan hasil lokal dan emulator, selesaikan dokumentasi, paket dan Draft #1.
