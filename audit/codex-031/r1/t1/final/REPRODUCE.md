# Reproduksi T1 FINAL

Dari akar checkout Git penuh di codex/asu-takeover-001. Python 3 tanpa -O, Bash, Git. Keluaran baru di luar repo. SHA aplikasi di CANDIDATE2.txt, SHA run di ci/. Bedakan perubahan bukti setelah commit produksi. Pemeriksaan offline tidak mengeksekusi aplikasi.

```bash
set -euo pipefail
f=audit/codex-031/r1/t1/final
export TMPDIR=$(mktemp -d /workspace/replay.XXXXXXXX)
bash "$f/source.sh"
bash "$f/verify.sh"
```

Untuk ekstraksi ZIP, gunakan SHA256SUMS.txt internal dan verify.sh. source.sh khusus Git. File candidate.patch.gz memuat selisih 4690d9d sampai 909887b pada app, tanpa APK. Periksa dengan gzip -dc lalu git apply --reverse --check pada kandidat. android/ hanya keluaran sintetis yang dipilih beserta manifest asal. Untuk memeriksa juga tar R1 yang disediakan Owner, dari checkout Git jalankan python3 -B "$f/android.py" /path/ASU-ENV-ANDROID-01-R1-EXECUTOR.tar.gz dan bandingkan stdout dengan android.txt. Jangan menjalankan skrip lampiran.

## Uji runtime terarah bila diperlukan

Utamakan Actions untuk regresi, build, lint dan emulator standar. Gunakan artefak dan log yang sudah terikat SHA. Tidak ada kebutuhan dispatch ulang pada SHA yang sama. Profil biaya R1, kontrol di sela callback, fixture R4, pemulihan 36 kasus, digest XML dan jejak CH31 memerlukan alat lokal terpisah. Siapkan JDK Temurin 17.0.19, Android SDK 34 dan build-tools 34.0.0, Gradle wrapper 8.7 dan cache. Gunakan proxy dan truststore resmi. Classpath dihasilkan per checkout. setup.sh memeriksa SHA runtime. Bila sumber JAR membatasi unduhan, salin cache native yang digest-nya cocok ke jalur asu-test-repo yang diperiksa tools/ci-native-runtime.sh sebelum setup.

```bash
set -euo pipefail
f=$PWD/audit/codex-031/r1/t1/final
d=$f/../d14
k=audit/codex-030/r4
w=$(mktemp -d /workspace/wo31.XXXXXXXX)
export RUNNER_TEMP=$w/c TMPDIR=$w JAVA_TOOL_OPTIONS=-Drobolectric.usePreinstrumentedJars=false
mkdir "$w/c" "$w/a"
git worktree add --detach "$w/A" 2831849c745c5ac7bb68f85a0e43ea5c2eebd97d
git worktree add --detach "$w/F" "$(head -1 "$f/CANDIDATE2.txt")"
cd "$w/F"
bash "$f/../relay/setup.sh"
ln -s "$w/c/sdk" "$w/c/asu-test-repo" "$w/a/"
export OFFLINE=1
for side in A F; do
  (cd "$w/$side"
   if test "$side" = A; then export RUNNER_TEMP=$w/a; fi
   bash "$k/local.sh" classpath
   ./gradlew --offline --max-workers=3 -Dorg.gradle.jvmargs=-Xmx5g -Pkotlin.compiler.execution.strategy=in-process :discovery:bundleLibRuntimeToJarDebug)
done
bash "$f/preview.sh" "$w/probes"
bash "$f/bounds.sh" "$w/probes"
bash "$d/series.sh" official "$w/A" "$w/a" "$w/c" "$w/paired"
bash "$d/save.sh" "$w/paired" "$w/official"
bash "$f/equivalent.sh" "$w/A" "$w/a" "$w/c" "$w/equalrun" "$w/equal"
bash "$f/controls.sh" "$w/ctrl" "$w/gates"
bash "$f/network.sh"
bash "$f/bytes.sh"
bash "$f/ui.sh" "$w/ui"
bash "$f/schedule-fixed.sh" "$w/fixed"
bash "$f/target.sh" "$w/target"
bash "$f/off.sh" "$(head -1 "$f/CANDIDATE2.txt")" "$w/off"
```

Tunggu kompilasi dan regresi lokal berhenti sebelum series.sh. Pertahankan setiap percobaan. Kedua seri memakai sumber berbeda.
