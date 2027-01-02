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

## Riwayat validasi

- [#25](https://github.com/zuk82/misc-dat-731/actions/runs/52052757470) e00166e. API 33 lulus. API 29 gagal membuat penanda pada direktori yang belum ada. Dua dari 2.437 tes app gagal. Perbaikan menggunakan action unik receiver aktual dan memeriksa kode interupsi 143 tanpa mengandalkan teks Bash lokal.
- [#26](https://github.com/zuk82/misc-dat-731/actions/runs/52053558264) 38b7d50. API 29 lulus setelah direktori dibuat. Satu dari 2.440 tes app masih mengharapkan REJECTED saat pemantauan dibatalkan. Hasil yang tepat adalah RESULT_UNKNOWN. API 33 menemukan bahwa jendela pengamatan peluncuran terlalu singkat. Uji tetap mewajibkan hasil terverifikasi.
- [#27](https://github.com/zuk82/misc-dat-731/actions/runs/52054692917) a71e2d4. Kedua emulator dan langkah regresi lulus. [API 29](https://github.com/zuk82/misc-dat-731/actions/runs/52054692917/artifacts/17954251457) dan [API 33](https://github.com/zuk82/misc-dat-731/actions/runs/52054692917/artifacts/17954460755) memuat tangkapan layar. [Cuplikan log](emulator.txt) memuat hasil yang dapat diperiksa tanpa mengunduh gambar. Tangkapan layar belum diperiksa secara visual.
- Sepuluh peluncuran paksa BoardActivity melalui am start -W -S menunjukkan median TotalTime 654,5 ms di #24 dan 815 ms di #27. Ini waktu aplikasi penerima pada runner berbeda. Selisih tersebut belum membuktikan perubahan performa aSu. Ulangi dengan perangkat yang sama sebelum mengambil keputusan performa.

## Bukti lokal dan batas penerimaan

Kompilasi release Kotlin, APK debug, APK instrumentasi, APK target dan lintDebug selesai. Lint mencatat 303 peringatan dan nol error, dibanding 304 peringatan pada WO-006. APK lokal bertanda tangan v2, 32.890.908 byte, SHA-256 `973371f229afdede3188ce879f9314b17df658e06850881f8353113fda130284`.

Dari 2.441 kasus app lokal, 1.744 lulus dan 697 gagal karena JAR Robolectric Android 13 tidak tersedia. Seluruh 293 kasus discovery lokal lulus. Tidak ada skip lokal. Maven mengembalikan 429 atau 403 untuk JAR tersebut. Pengujian lokal menggunakan cache Gradle serta repositori sementara khusus dependensi yang kurang. Hasil lokal tidak digabung dengan hitungan CI.

Seluruh 87 kasus dari ScriptExitTest, TermuxActionExecutorTest, TermuxBridgeTest, TermuxJobPersistentTest, TermuxJobReconciliationTest, TermuxOutcomeObserverTest, TermuxReliabilityPhase4Test dan TermuxScriptSafetyTest lulus di host. Bersama 12 GoalOutcomeGateTest, tujuh AdaptiveDraftTest dan satu LocalAdviceTest, terdapat 107 kasus terarah dalam hasil regresi, tanpa hitung ganda.

Register 142 baris masih berisi 128 PARTIAL, 6 NOT_EXECUTED, 4 VERIFIED_EMULATOR, 3 VERIFIED_LOCALLY dan 1 BLOCKED. Status lama yang tidak diuji ulang tetap bersumber pada WO-006. Cakupan tambahan mengacu pada Master Blueprint v4.0 bagian 6, 8, 9 dan daftar H01–H24. Skenario Stage H yang belum dapat dibuktikan tetap terbuka. CP-08 hingga CP-12 masih PARTIAL. Jangan menganggap pencapaian satu skenario sebagai penutupan seluruh checkpoint.

[Penilaian rute](routes.tsv) memakai tingkat bukti minimum yang dapat ditunjukkan untuk integrasi. L0 berarti belum ada adapter eksekusi yang dapat ditunjukkan dalam penilaian ini. Kontrak parsial dapat tetap ada. L5 tidak diberikan untuk pengganti penyedia.

[Regresi #27](https://github.com/zuk82/misc-dat-731/actions/runs/52054692917/artifacts/17954028206) sukses dengan 2.441 kasus app dalam 226 suite dan 293 kasus discovery dalam 14 suite. Total 2.734 kasus, 12 lebih banyak daripada baseline. Hitungan skip CI tidak diperiksa terpisah. [Arsip APK debug CI](https://github.com/zuk82/misc-dat-731/actions/runs/52054692917/artifacts/17954237704) tersedia hingga 30 Desember 2026. Digest arsip dari GitHub adalah `e6d2f46263ad40adb62c3f8e19edd52033595fc7efa4904608a4f23d5642eaff`. Ringkasan tes dan bukti UI berakhir 3 Januari 2027. Salinan ZIP UI tidak dapat diambil ke Cloud. Simpan artefak sebelum kedaluwarsa.
