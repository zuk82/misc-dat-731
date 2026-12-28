# WO-019 · PARTIAL

Kode diuji [28c2c21](https://github.com/zuk82/misc-dat-731/commit/28c2c21389c0afbc02102381e3de2b0b7f4d1426). [CI #57](https://github.com/zuk82/misc-dat-731/actions/runs/52229967294) gagal pada H09 API 29. Commit berikutnya hanya bukti dan dokumentasi. Jangan membawa hasil API 29 dari #56 ke sumber akhir. Semua tiga dispatch telah dipakai.

## Status penerimaan

- Tiga P0 tidak muncul lagi pada kasus asli yang diulang. Lihat README untuk penyebut, pengujian awal dan batas. Hasil berlaku pada transport sintetis, tanpa kredensial layanan nyata. Tidak ada bukti bahwa seluruh cara mengungkapkan hasil sudah tercakup.
- 2866 kasus, 278 suite. Ringkasan suite GitHub dan lokal identik per byte. Identitas 2860 kasus warisan dikunci oleh tools/ci-summary.py. CH19 menguji keputusan dan slot. Keberhasilan perangkat tetap memerlukan receipt operasi.
- API 33 lolos termasuk restart, persetujuan eksternal dan pemulihan. Pada API 29, migrasi, T40 dan navigasi lulus. Termux 0.118.3 terpasang dan am start melaporkan Activity. Delapan pemeriksaan foreground gagal sebelum pengetikan pertama dalam tools/check-provider.sh. Belum diketahui apakah Activity kehilangan fokus, berakhir atau tidak terdeteksi. Tidak ada bukti baru tentang eksekusi shell, empat interupsi atau kelanjutan 24 jam dari run ini.
- Tidak mengubah workflow, melonggarkan syarat foreground, menjalankan perintah pada perangkat pribadi atau menyalin hasil #56. Arsip perangkat berakhir sesuai metadata GitHub. SHA bundel unduhan diberikan di luar bundel.

## Reproduksi

Gunakan worktree terpisah pada SHA sumber, JDK 17, SDK 34, debug.keystore sementara, tanpa kunci AI. Jalankan langkah .github/workflows/android-build.yml untuk kedua modul. Setelah testDebugUnitTest, jalankan python3 tools/semantic17.py lalu python3 tools/ci-summary.py. Bangun :app:assembleDebug :app:compileReleaseKotlin :app:assembleDebugAndroidTest :app:lintDebug. Periksa apksigner verify --verbose --print-certs. Untuk Audit 003 pasang harness dan korpus asli secara privat hanya di worktree sementara. Jangan unggah log mentah. Periksa SHA256SUMS.txt dari direktori ini.

## Distribusi debug

Pilih APK CI #57. Kedua APK lulus pemeriksaan tanda tangan v2, identitas paket dan SDK cocok. Sertifikat debug berbeda sehingga tidak dapat memperbarui instalasi dengan kunci lain secara langsung. Daftar 16.307 kelas sama, sepuluh entri DEX berbeda di luar META-INF. Belum ada bukti kesetaraan bytecode. Lint lokal 266 peringatan, CI 277, keduanya tanpa error. Lima arsip GitHub diperiksa terhadap SHA-256 GitHub dan CRC. validation.json memuat hash dan sertifikat lengkap.
