# WO-ASU-CODEX-007

Cabang codex/asu-takeover-001, Draft PR #1, basis b29a216. Lihat [baseline](../codex-006/README.md).

## H09

TermuxActivity dan TermuxActionExecutor memakai TermuxBridge. Pertahankan otorisasi, Safe Mode, tiket ExecutionControl dan pemeriksaan penyimpanan. Job Room bukan bukti efek. TermuxOutcomeObserver memeriksa keadaan secara terpisah untuk operasi yang didukung. Jangan ulangi pekerjaan dengan hasil tak diketahui.

Bash lokal mereproduksi kode 7 menjadi 0 setelah rm. ScriptExitTest menjalankan argumen pembungkus produksi dengan HOME sementara. Kegagalan rm menulis ASU_CLEANUP_FAILED ke stderr tanpa mengganti status skrip. Periksa status dan bukti target secara terpisah. Pembatalan pemantauan tidak menghentikan proses Termux.

Lihat [matriks H09](H09.tsv), [status](status.tsv), [142 kriteria](acceptance.tsv) dan [24 skenario H](blueprint-supplement.tsv). Sumber kandidat a71e2d4d688bde6557c8842bdc79bf52c5581efa. Persetujuan akhir tetap pada pemilik. Instalasi baru tetap OFF sesuai keputusan ACC-01.

## Batas jaminan

- TermuxJobManager mencatat QUEUED sebelum IPC. Untuk baris CREATED, hanya satu pembaruan bersyarat yang boleh mengirim. Jika pencatatan gagal, jangan kirim. Rekonsiliasi mencari semua baris tertunda dan pencarian langkah menggunakan task_id serta step_id. Pekerjaan tak pasti memerlukan pemeriksaan sebelum tindakan baru. Tidak ada jaminan tepat sekali pada penyedia eksternal.
- TermuxBridge memberi identitas baru pada setiap receiver. Penghapusan bersyarat melindungi token yang dipakai ulang. Timed out berarti waktu tunggu habis. Balasan yang langsung diterima manager masih dapat merekonsiliasi hasil, tetapi receiver dinamis tidak hidup setelah proses mati. Proses yang sudah dikirim tidak dapat dihentikan lewat protokol ini. Kode 0 hanya menyatakan perintah selesai.
- LocalAdvice membaca status saja untuk pekerjaan terakhir yang diingat dalam proses dan tiket aktif. Tidak ada pencarian lintas profil ketika tiket hilang. Draf menggunakan satu versi sebelumnya dan masa berlaku 15 menit. Tugas wajib dan jam tetap dilindungi saat memindahkan kelebihan waktu. Tidak ada pengiriman kalender, pesan atau perintah otomatis.
- LocalLaunch mengamati tanda terima yang sama hingga 20 kali selama sekitar tiga detik. GoalOutcomeGate meminta alamat lengkap pada elemen alamat yang terlihat dari paket tujuan. Alamat tersembunyi atau dipersingkat dapat menghasilkan ketidakpastian. Tampilan alamat tidak membuktikan transaksi pada server. ExternalBoardTest memakai satu APK target di luar aSu dengan dua Activity. Dua paket penerima yang berbeda dan kematian proses saat tautan dimuat masih perlu dibuktikan.
- ExecutionControl menulis hold di berkas preferensi kedua ketika penulisan utama gagal. Aktivasi eksplisit memperbarui generasi tugas. Kedua berkas tetap memakai penyimpanan perangkat yang sama. Jika semua penulisan gagal dan proses mati, sistem tidak dapat membedakan keadaan itu dari status lama. Periksa mode, cabut izin lama dan minta konfirmasi baru sebelum melanjutkan.

## Reproduksi

Gunakan checkout bersih, Temurin 17, SDK 34, Gradle 8.7, kunci debug lokal sementara dan dependensi Maven. Gunakan kunci yang sama untuk kedua APK pada uji upgrade. Jangan menimpa kunci pengguna.

```sh
git switch --detach a71e2d4d688bde6557c8842bdc79bf52c5581efa
bash gradlew :app:testDebugUnitTest :discovery:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :testboard:assembleDebug :app:compileReleaseKotlin :app:lintDebug --continue
python3 tools/ci-summary.py
"$ANDROID_HOME/build-tools/34.0.0/apksigner" verify --verbose app/build/outputs/apk/debug/app-debug.apk
```

Periksa kegagalan JUnit di XML dan keluaran Gradle. ci-summary.py hanya menghitung. Workflow android-build.yml menjalankan emulator terisolasi. Tiga dispatch sudah digunakan. Jangan menjalankan skrip emulator pada perangkat pribadi. Arsip CI untuk APK berlaku tiga hari dan bukti perangkat serta ringkasan tes tujuh hari. Periksa digest arsip dari Actions secara terpisah dari SHA-256 APK lokal. Kunci debug CI bersifat sementara.

## Uji pemilik dan tindak lanjut

1. Pada perangkat uji kosong Android 10 dan 13, periksa mode OFF, startup, kembali dari latar, ukuran teks besar, rotasi, tema, fokus TalkBack dan tombol Aktivitas. Periksa pula upgrade dengan kunci kompatibel dan data uji sintetis.
2. Gunakan instalasi Termux terisolasi yang diizinkan. Mulai tanpa izin, pastikan tidak ada efek. Setelah persetujuan eksplisit dan kebijakan mengizinkan, jalankan skrip baca dua baris berisi pwd dan date. Cocokkan status, kode dan tampilan riwayat. Kode 7 dan kegagalan persiapan hanya memerlukan ScriptExitTest di host. Pertahankan batas Safe Mode.
3. Uji penghentian pemantauan, jeda, stop darurat, perpindahan profil, pencabutan izin, proses mati dan reboot dengan pekerjaan jinak. Pastikan pekerjaan lain tetap terpisah, tidak ada pengiriman ulang, dan tidak ada pengalaman baru dari hasil tak pasti. Verifikasi berkas uji melalui probe independen sebelum menilai D/E1.
4. Uji penerima kedua, URL salah, izin berubah saat memuat, kematian proses setelah penerima mencatat satu efek dan pemulihan tanpa pengiriman ulang. Periksa jumlah penerimaan, bukti D, proyeksi E1 saat memori aktif dan hilangnya saran setelah pencabutan.
5. Untuk rollback, hentikan distribusi debug dan buat commit korektif pada cabang kerja. Pertahankan generasi tugas dan bukti yang sudah dicabut. Jangan hapus data atau memasang APK bertanda tangan berbeda di atas instalasi pengguna.
