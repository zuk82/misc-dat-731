# WO-ASU-CODEX-029 · Revisi 2

Mulai dari [status](STATUS.md), [laporan](ENGINEERING.md), [serah terima](HANDOFF.md) dan [matriks](ACCEPTANCE_MATRIX.tsv). [Mandat teknis](00_MANDATE.md), [kontrak asli](10_ACCEPTANCE_CRITERIA.tsv), [protokol](PROTOCOL.md) dan [oracle](CH29_FROZEN.tsv) dibekukan sebelum perubahan produksi. [Hasil berpasangan](PAIRED_RESULTS.md), [arsitektur](ARCHITECTURE.md), [regresi](REGRESSION_SUMMARY.md) dan [batas pembuktian](LIMITATIONS.md) menjelaskan ruang lingkup.

## Pemeriksaan dari akar klon GitHub

Gunakan branch codex/asu-takeover-001 dengan riwayat sampai commit produksi dan jalankan dari HEAD penyerahan. Perbedaan setelah sumber CI dibatasi pada bukti dan penunjuk dokumentasi.

```sh
set -e
d=audit/codex-029
git rev-parse HEAD
sha256sum -c "$d/FROZEN.sha256"
(cd "$d" && sha256sum -c BASELINE.sha256 && sha256sum -c SHA256SUMS.txt)
cmp "$d/CH29_FROZEN.tsv" app/src/test/resources/challenge29.tsv
cmp "$d/local-suites.json" "$d/ci-suites.json"
python3 tools/ch29_metrics.py
git diff --exit-code -- "$d"
git diff --exit-code 006826857f286576187b38fe7f84c0b9ac867965 HEAD -- . ':!audit/codex-029' ':!docs/NEXT_ACTION.md'
```

## Reproduksi pengujian

JDK 17, Android SDK 34, build-tools 34.0.0, Gradle Wrapper dan kunci debug lokal. Siapkan RUNNER_TEMP seperti di CI. Konfigurasi lokal offline memakai dependensi cache dan artefak native dengan SHA yang sama. CI membuat kunci debug sementara. Tidak diperlukan data pengguna atau kredensial produksi.

```sh
set -e
export RUNNER_TEMP="${RUNNER_TEMP:-$(mktemp -d)}"
bash tools/ci-native-runtime.sh
./gradlew -I tools/ci-native-runtime.gradle :app:testDebugUnitTest \
  --tests '*Challenge29Test' --tests '*Guard29Test' --tests '*Challenge28Test' \
  --tests '*Continuity28Test' --tests '*RetryGuard28Test' --tests '*Recovery28Test' \
  --tests '*R1TerminalTest' --tests '*PackageDependencyArchitectureTest'
bash tools/ci-regression.sh
python3 tools/semantic17.py
python3 tools/ci-summary.py
python3 tools/ch24-report.py candidate
python3 tools/ch29.py > "$RUNNER_TEMP/ch29.tsv"
python3 tools/ch28.py > "$RUNNER_TEMP/ch28.tsv"
./gradlew :app:assembleDebug :app:compileReleaseKotlin :app:compileDebugAndroidTestKotlin \
  :app:assembleDebugAndroidTest :testboard:assembleDebug :secondboard:assembleDebug \
  :thirdboard:assembleDebug :app:lintDebug
python3 tools/lint-index.py
```

Untuk investigasi historis saja, 483df791f9543469186d0fc789ea52c2146b70ae berisi pengamat beku di atas produksi CI #81. Run awal sudah tersimpan di CH29_BASELINE.tsv. Pada revisi ini 14 assertion gagal. Jangan mengganti pengamatan tersebut. CH29_DIRECTED.tsv dan CH29_FINAL.tsv menyimpan uji terarah pertama dan regresi penuh kandidat. Waktu per episode bisa berbeda. Bandingkan sasaran, hit, tindakan, publikasi dan keputusan.

## Verifikasi distribusi

Paket bukti terpisah dari APK. Setelah mengekstrak ZIP bukti, jalankan sha256sum -c DISTRIBUTION.sha256 dari akar paket. Verifikasi berkas APK hasil ekstraksi artefak GitHub menggunakan SHA-256 di apk.txt, apksigner verify --verbose --print-certs, zipalign -c 4 dan unzip -tq. Hash ZIP Actions diberikan terpisah dalam manifest. Untuk membangun APK dari sumber gunakan klon GitHub.
