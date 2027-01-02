# WO-028 · Pemulihan adaptif dan kontinuitas eksekusi

Mulai dari [status](STATUS.md), [laporan engineering](ENGINEERING.md), [matriks AC01–AC13](ACCEPTANCE_MATRIX.tsv), [regresi](REGRESSION_SUMMARY.md), [arsitektur](ARCHITECTURE.md), [batas bukti](LIMITATIONS.md) dan [handoff](HANDOFF.md). Angka R1 terpisah dari hasil akhir. Penomoran AC mengikuti teks WO-028.

## Memeriksa klon bersih

Gunakan branch codex/asu-takeover-001 dan riwayat Git yang mencakup sumber CI. Jalankan dari akar klon serah terima.

```sh
set -e
d=audit/codex-028
git rev-parse HEAD
sha256sum -c "$d/CH28.sha256"
sha256sum -c "$d/CONTROLS.sha256"
(cd "$d" && sha256sum -c SHA256SUMS.txt)
python3 tools/ch28_metrics.py
git diff --exit-code -- "$d/RECOVERY_METRICS.tsv" "$d/PAIRS.tsv"
cmp "$d/local-suites.json" "$d/ci-suites.json"
git diff --exit-code abba947f9369e9699afb62a9cae85e1771df66f1 HEAD -- . ':!audit/codex-028' ':!docs/NEXT_ACTION.md'
```

## Menjalankan ulang validasi

Gunakan JDK 17, Android SDK 34, build-tools 34.0.0, Gradle Wrapper, kunci debug lokal dan dependensi sesuai workflow. CI membuat kunci sementara. Tidak diperlukan kredensial produksi. Pengujian lokal memakai cache offline dan runtime Robolectric dengan hash yang sama. [Protokol CH28](PROTOCOL.md) menjelaskan oracle, batas pengamatan dan pengukuran. Untuk mereproduksi kegagalan R1 gunakan checkout sementara 5a36023 dan jalankan hanya Continuity28Test. Jangan ubah data CH28 beku.

```sh
set -e
export RUNNER_TEMP="$(mktemp -d)"
bash tools/ci-native-runtime.sh
./gradlew -I tools/ci-native-runtime.gradle :app:testDebugUnitTest \
  --tests '*Challenge28Test' --tests '*Recovery28Test' --tests '*R1TerminalTest' \
  --tests '*Continuity28Test' --tests '*RetryGuard28Test' --tests '*PackageDependencyArchitectureTest'
bash tools/ci-regression.sh
python3 tools/semantic17.py
python3 tools/ci-summary.py
python3 tools/ch24-report.py candidate
python3 tools/ch28.py > "$RUNNER_TEMP/CH28.tsv"
./gradlew -I tools/ci-native-runtime.gradle :app:assembleDebug :app:compileReleaseKotlin \
  :app:compileDebugAndroidTestKotlin :app:assembleDebugAndroidTest :testboard:assembleDebug \
  :secondboard:assembleDebug :thirdboard:assembleDebug :app:lintDebug
python3 tools/lint-index.py
```

## Paket bukti

CH28_BASELINE.tsv memuat hasil WO-027. CH28_CI79_LOCAL.tsv, CH28_R1.tsv dan CH28_FINAL.tsv menyimpan hasil kandidat berturut-turut. CONTROLS_BEFORE.txt dan CONTROLS_AFTER.txt membandingkan R1 dengan koreksi akhir. Tabel R1 dan berkas ci80 bersifat historis. Untuk #81 gunakan ci81-build.txt, ci81-api29.txt, ci81-api33.txt, ci-52601247415.json dan evidence-manifest.json. Hash APK ekstraksi terpisah dari hash ZIP GitHub.

Pada distribusi, verifikasi berkas luar dengan `sha256sum -c ASU-WO028-SHA256SUMS.txt` dari direktori unduhan. Buka ZIP dan periksa manifest internal di audit/codex-028. Gunakan `apksigner verify --verbose --print-certs asu-wo028-ci-debug.apk` dan `zipalign -c 4 asu-wo028-ci-debug.apk` dari build-tools. Bandingkan dengan apk.txt.
