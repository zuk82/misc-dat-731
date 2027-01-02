# Reproduksi WO-030-R3

Linux, Git lengkap, Python 3.11+, Temurin 17, Gradle wrapper 8.7, Android SDK platform 34 dan Build Tools 34.0.0. Gunakan salinan terpisah dengan sumber CI yang tercantum di ci-manifest.json atau commit penyerahan yang terverifikasi sama. Perintah relatif terhadap akar repo. Jangan menimpa bukti di checkout utama. Skrip ekspor menulis ke direktori r3.

## Pembanding dengan instrumen akhir

```sh
set -eu
export RUNNER_TEMP="$(mktemp -d)"
A="$PWD/audit/codex-030/r3"
sha256sum -c "$A/FIXTURE2.sha256"
sha256sum -c "$A/FINAL.sha256"
bash tools/ci-native-runtime.sh
base="$RUNNER_TEMP/base"
git worktree add --detach "$base" 123223c6522532ccae45b4fb85c83daa9101b109
t=app/src/test/kotlin/com/example/asu/chat/Continuity30Test.kt
cp "$t" "$base/$t"
cmp "$t" "$base/$t"
(cd "$base" && ./gradlew -I tools/ci-native-runtime.gradle --max-workers=3 :app:testDebugUnitTest --tests '*Continuity30Test') || echo 'Periksa XML kegagalan baseline'
xml=app/build/test-results/testDebugUnitTest/TEST-com.example.asu.chat.Continuity30Test.xml
python3 -B "$A/oracle.py" "$base/$xml" "$RUNNER_TEMP/base.jsonl" >"$RUNNER_TEMP/base.txt"
diff -u "$A/base-fixture2.txt" "$RUNNER_TEMP/base.txt"
```

Hasil #84 dengan FIXTURE2 adalah delapan tes, lima gagal di pemeriksaan jumlah payload akhir baris 347, nol error dan skip. Kegagalan build tanpa XML atau penghalang yang tidak tercapai tidak membuktikan reproduksi. Dengan dua argumen, oracle mengekspor jejak dan keputusan, sehingga perbandingan hasil eksplisit diperlukan. Dengan satu argumen oracle juga mewajibkan semua kondisi lulus. Nama awal A–D, urutan, ambang dan oracle tidak berubah. Sisihan D dibuka setelah 9139660 dan kini diketahui.

## Kandidat

Gunakan direktori sementara baru, bukan kunci lama. Filter berikut mereproduksi kelompok terarah yang dicatat di targeted.txt pada 08a238c. Hasil final seluruh tes dengan FIXTURE2 diperoleh dari kedua partisi, tanpa menjumlahkan pengulangan.

```sh
set -eu
export RUNNER_TEMP="$(mktemp -d)"
A=audit/codex-030/r3
bash tools/ci-native-runtime.sh
keytool -genkeypair -keystore debug.keystore -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 -storepass android -keypass android -dname 'CN=Android Debug,O=Android,C=US'
./gradlew -I tools/ci-native-runtime.gradle --max-workers=3 :app:testDebugUnitTest \
 --tests '*Challenge29Test' --tests '*Challenge30Test' --tests '*Codec30Test' \
 --tests '*Continuity30Test' --tests '*Guard29Test' --tests '*Guard30Test' \
 --tests '*Handoff30Test' --tests '*Publication30Test' --tests '*PublicationGuard30Test' \
 --tests '*PackageDependencyArchitectureTest' --tests '*SearchEvaluationTest'
bash tools/ci-regression.sh >"$RUNNER_TEMP/reg3.log" 2>&1
python3 -B tools/semantic17.py
python3 -B tools/ci-summary.py >"$RUNNER_TEMP/summary3.log" 2>&1
python3 -B "$A/extract-local.py" >"$RUNNER_TEMP/extract3.log"
./gradlew -I tools/ci-native-runtime.gradle --max-workers=3 :app:assembleDebug :app:compileReleaseKotlin :app:compileDebugAndroidTestKotlin :app:assembleDebugAndroidTest :testboard:assembleDebug :secondboard:assembleDebug :thirdboard:assembleDebug :app:lintDebug >"$RUNNER_TEMP/build3.log" 2>&1
python3 tools/lint-index.py
python3 -B "$A/export-local.py" "$RUNNER_TEMP"
python3 -B "$A/measure.py"
python3 -B "$A/legacy-cost.py"
python3 -B "$A/verify-r3.py" --local
```

Pada mesin Cloud, wrapper memakai cache lokal offline, maksimum tiga worker, heap 5 GiB dan kompiler Kotlin dalam proses. Salinan sementara ci-regression.sh hanya menambahkan opsi Gradle ini dan init script lokasi dependensi. Tiga suite SQLite dipisahkan persis menurut tools/ci-native-runtime.gradle. XML digabung setelah memeriksa tidak ada file ganda. Tidak ada filter SDK tambahan atau penggantian hasil. Perangkat dan reboot diuji CI.

Runtime native 1.0.16 menggunakan checksum tools/ci-native-runtime.sh. org.json 20240303 memakai SHA-256 3cf6cd6892e32e2b4c1c39e0f52f5248a2f5b37646fdfbb79a66b46b618414ed. Robolectric memakai android-all-instrumented i7 untuk 10-5803371, 13-9030017, 14-10818077 dan 15-12650502 dari Maven Central dengan SHA-512 diperiksa. Injeksi lokasi hanya berlaku saat eksekusi lokal. Tidak ada perubahan workflow atau penggantian provider produk.

Lihat D1.md untuk pengulangan serta diagnostik terpisah, ROLLBACK.md untuk penahanan. Biaya resmi menggunakan base-fixture2.jsonl dan regression.jsonl. Gunakan direktori pengukuran lain bila membentuk ulang tabel, karena latensi, jumlah penyegaran Room dan urutan pekerja dapat berbeda. Jangan mengganti atau memilih jejak untuk memperbaiki angka.
