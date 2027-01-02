# Reproduksi dari checkout bersih

Gunakan Linux, JDK Temurin 17, Android SDK platform 34 dan build-tools 34.0.0. Atur JAVA_HOME dan ANDROID_HOME. Gunakan checkout Git lengkap untuk pemeriksaan register historis. Semua emulator wajib terisolasi. Jangan gunakan instalasi pribadi Termux atau perangkat dengan data pemilik.

```bash
git clone --branch codex/asu-takeover-001 https://github.com/zuk82/misc-dat-731.git asu-026
cd asu-026
git rev-parse HEAD
git diff --exit-code 9b656509b21fdedebdacf0600d89c2339255b22f HEAD -- app discovery tools .github
sha256sum -c audit/codex-026/CH26.sha256
sha256sum -c audit/codex-025/CH25.sha256
(cd audit/codex-026 && sha256sum -c SHA256SUMS.txt)
export RUNNER_TEMP="$(mktemp -d)"
bash tools/ci-native-runtime.sh
./gradlew -I tools/ci-native-runtime.gradle :app:testDebugUnitTest --tests '*26Test' --tests '*Challenge24Test' --tests '*Adaptive24Test' --tests '*ReadStrategyTest' --tests '*TermuxReliabilityPhase4Test' --tests '*TermuxProtocolTest' --tests '*PackageDependencyArchitectureTest'
bash tools/ci-regression.sh
python3 tools/semantic17.py
python3 tools/ci-summary.py
python3 audit/codex-025-h09/check_inventory.py
```

Bila perlu mereproduksi baseline, pakai worktree terpisah.
```bash
git worktree add --detach ../asu-026-before 6d8143f
(cd ../asu-026-before && ./gradlew -I tools/ci-native-runtime.gradle :app:testDebugUnitTest --tests '*Challenge26Test')
```

Ekspektasi baseline adalah satu metode gagal dengan B2, D1, D2 dan D3. Ekspor pertama tersimpan di baseline.tsv. report.py hanya membuat berkas baru sehingga tidak menimpa bukti.

Untuk membangun APK pada checkout uji sekali pakai, buat kunci debug lokal baru seperti workflow. Jangan menimpa keystore atau menambahkan kunci ke Git. Setiap job CI menggunakan kunci sementara berbeda.

```bash
test ! -e debug.keystore && keytool -genkeypair -keystore debug.keystore -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 -storepass android -keypass android -dname "CN=Android Debug,O=Android,C=US"
./gradlew -I tools/ci-native-runtime.gradle :app:assembleDebug :app:compileReleaseKotlin :app:compileDebugAndroidTestKotlin :app:lintDebug
"$ANDROID_HOME/build-tools/34.0.0/apksigner" verify --verbose --print-certs app/build/outputs/apk/debug/app-debug.apk
```

CI memakai .github/workflows/android-build.yml, compare_ch24=false. Lihat tools/hosted-emulator.sh untuk urutan API 29 dan 33. Pada API 29, build versi lama 0ac68c3e8b0e4a162fb151c4a0d9033c1332f79a menggunakan kunci yang sama dalam job upgrade. Pada API 33, tiga APK target dikompilasi dari checkout yang diuji. Jangan menjalankan dispatch tambahan untuk membaca bukti.

Lokal memakai Gradle Wrapper 8.7, Temurin 17.0.19, empat worker, JVM 4 GiB dan compiler Kotlin in-process. Cache dependensi lokal, artefak org.json dan Android jar Robolectric lokal tanpa preinstrumentasi dipakai dalam mode offline. Partisi isolated dan remaining memakai filter, fork dan penggabungan XML yang sama dengan ci-regression.sh. Dua modul diuji bersama pada partisi remaining. Angka waktu tidak dapat dibandingkan langsung dengan runner GitHub.
