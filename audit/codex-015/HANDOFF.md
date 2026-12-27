# Serah terima teknis · aSu WO-015

Gunakan cabang `codex/asu-takeover-001`, [Draft PR #1](https://github.com/zuk82/misc-dat-731/pull/1) menuju `development/executor2-stage-e`. Baca [NEXT_ACTION](NEXT_ACTION.md). HEAD awal 73cf75e, sumber yang diuji 69d86ae. Periksa `git diff 69d86ae HEAD -- . ':!audit/codex-015' ':!docs/NEXT_ACTION.md'`. Perbedaan produksi memerlukan validasi baru. Arsip WO lama tetap utuh.

## Reproduksi

Pada checkout bersih siapkan Temurin 17, Android SDK platform 34 dan build-tools 34.0.0, Python 3 dan Bash. Ikuti [.github/workflows/android-build.yml](../../.github/workflows/android-build.yml) secara lokal. Tidak ada izin dispatch tersisa sesudah #46.

```bash
set -eu
export RUNNER_TEMP="$(mktemp -d)"
bash tools/ci-native-runtime.sh
./gradlew -I tools/ci-native-runtime.gradle :app:testDebugUnitTest :discovery:testDebugUnitTest
python3 tools/ci-summary.py
./gradlew :app:assembleDebug :app:compileReleaseKotlin :app:assembleDebugAndroidTest :app:lintDebug :testboard:assembleDebug :secondboard:assembleDebug :thirdboard:assembleDebug
python3 tools/lint-index.py
(cd audit/codex-015 && sha256sum -c SHA256SUMS.txt)
```

Bandingkan pasangan modul dan nama suite dengan ringkasan #43, jumlah setiap suite lama wajib dipertahankan. ZIP bukti memuat suite-delta.tsv, XML lokal tanpa keluaran konsol, ringkasan CI, hasil perangkat tersaring, daftar perubahan dan indeks lint. Untuk memeriksa lampiran, jalankan kelas main `com.example.asu.files.HeapRead` dengan java -Xmx12m, classpath app/build/tmp/kotlin-classes/debug dan debugUnitTest ditambah kotlin-stdlib 1.9.24. Satu baris 8 MiB menghabiskan 57.344 byte pembacaan hingga batas 50.000 unit UTF-16. Uji ini mengukur konsumsi input teks. ZIP dan DOCX punya batas masukan dan ekspansi. PDF memakai penyimpanan sementara dan batas keluaran. Alokasi internal PDFBox dan waktu pembatalan kode pustaka masih perlu diukur pada Android.

## Verifikasi perangkat dan batas kepercayaan

Gunakan AVD bersih dan data khusus uji. Ikuti urutan job restart pada workflow, termasuk APK terdahulu 0ac68c3 yang dibangun dengan kunci runner yang sama. Uji startup, pembaruan, rollback dan reboot. Pada API 29 gunakan Termux 0.118.3 dan tools/check-provider.sh. Hanya fixture terisolasi yang mengatur izin dan menonaktifkan Safe Mode sementara untuk skrip. Periksa effects.txt, provider.txt dan h09-interrupt.txt. Pertahankan deny jika izin dicabut. Pada API 33 gunakan ketiga board dan tools/check-external-board.sh. Periksa target, hasil, pencabutan, unjuk kerja progres dan navigasi. Bukti UI terbatas aplikasi uji. Simulasi respons hilang memakai loopback, belum ada transaksi jaringan publik.

Klaim D dan proyeksi E1 diuji melalui empat identitas, pencabutan DELETE dan tiga sisanya setelah reboot. Generasi otorisasi masih lokal proses. Tambahkan uji lintas perubahan izin dengan generasi numerik sama sebelum memperluas pemakaian. Jurnal induk yang terputus tidak boleh dipromosikan hanya karena dua hash baru cocok. Callback setelah pembatalan diuji berurutan. Rekonsiliasi 121 pending terhadap 121 pekerjaan baru dilakukan dua kali. Jadwal semua interleaving, penulis di luar lease dan konflik filesystem eksternal belum tercakup.

## Instalasi dan pemulihan

Debug com.example.asu.qxpdjj 0.2 kode 2, Android 10+, target 33. Verifikasi SHA256SUMS, `apksigner verify --verbose --print-certs` dan fingerprint CI di validation.json. APK unduhan berasal dari job build. Job perangkat dan build lokal menghasilkan APK sendiri. Untuk pembaruan di tempat periksa package, sertifikat yang sama dan versi yang diizinkan Android. Jika kunci berbeda, gunakan profil uji terpisah atau bangun ulang dengan kunci semula. Jangan hapus data pengguna demi instalasi. Untuk rollback kode siapkan commit pembalik di cabang kerja sesuai otorisasi, uji kompatibilitas data dengan salinan terisolasi sebelum memasang versi terdahulu. Jangan memaksa downgrade.

Di Android 10 fisik, ukur startup dingin, PSS, daya, pembaca berkas dan pembatalan. Periksa sensor saat layar mati, kegagalan pendaftaran, start/stop berulang, ambang guncangan dan alarm palsu. Uji TalkBack, mikrofon sekali pakai, aksesibilitas dicabut, mode pesawat dan proses mati. AppFunctions, vendor dan MCP memerlukan penyedia dan izin terverifikasi. Penjadwalan latar OEM, penggantian penyedia dan inisiatif berkelanjutan tetap terbatas. Jangan mengaktifkan ACC-01 atau menandatangani V12.
