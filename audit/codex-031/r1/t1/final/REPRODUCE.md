# Reproduksi T1 FINAL · Estafet 02

Dari akar checkout Git penuh pada branch kerja atau akar ZIP yang diekstrak. Gunakan Bash, Python 3.10+ tanpa optimasi dan direktori sementara baru di luar checkout. Langkah offline tidak menjalankan aplikasi atau mengakses data sisihan. Untuk tahap Git, pastikan SHA remote cocok dengan serahan.

```bash
set -euo pipefail
f=audit/codex-031/r1/t1/final
export TMPDIR=$(mktemp -d /workspace/replay31.XXXXXXXX)
if test ! -e CHECKPOINT.txt; then
  bash "$f/source.sh"
fi
bash "$f/verify.sh"
```

verify.sh memeriksa checksum internal bila CHECKPOINT.txt tersedia, memutar ulang closure, menilai bank terbaru dan memeriksa kedua hasil UI pada jejak yang sama. Assertion dua full-claimed memang harus muncul. Bank fallback harus tetap mencatat kegagalan reverse. Exit 0 pemeriksa menyatakan kesesuaian dengan bukti yang dilaporkan. Lihat ACCEPTANCE_MATRIX.tsv untuk status engineering. Untuk memeriksa hubungan ZIP dengan Git dari checkout yang memiliki commit serahan, gunakan `python3 -B "$f/package.py" verify PATH_ZIP`. Untuk membuat ZIP baru pilih mode build dan nama yang belum ada. APK tidak berada di Git atau ZIP.

## Sumber dan lingkungan

- Basis mandat 4690d9d, pembanding D14 2831849. C adalah 5deb91b. V1–V4 mengikuti CANDIDATE*.txt, setiap file memuat commit, tree aplikasi, tes, workflow dan discovery. Periksa `git diff SHA1 SHA2 -- app discovery tools .github` untuk pengikatan bukti setelah commit dokumentasi. candidate.patch.gz merekam kandidat terdahulu, candidate4.patch.gz adalah selisih aplikasi akhir terhadap 4690d9d.
- Untuk arsip lama gunakan checkout terpisah 4690d9d, dari akar jalankan `python3 -B audit/codex-031/r1/t1/closure/package.py build PATH_BARU`. Untuk Android R1 opsional periksa `python3 -B "$f/android.py" /path/ASU-ENV-ANDROID-01-R1-EXECUTOR.tar.gz | cmp - "$f/android.txt"`. Log terpilih ada di android/. Fixture dan asal ada di ../d14/android dan android/source.txt. Tidak menjalankan isi arsip Owner.
- Regresi dua partisi, lint, build dan emulator standar dilakukan Actions. CI pada ci/89.tsv adalah workflow_dispatch branch kerja, compare_ch24=false. Jangan mengirim ulang untuk pemeriksaan arsip. Perintah `python3 -B "$f/ci/status.py" 89-2` mengambil status online jika masih tersedia. Retensi membuat daftar artefak bisa berubah.
- Runtime tambahan memakai Linux Cloud 4 vCPU, Temurin 17.0.19, Android SDK 34, build-tools 34.0.0, Gradle wrapper 8.7, Kotlin 1.9.24 dan Robolectric 4.14.1 dengan JAR non-instrumented. Pakai JAVA_HOME, ANDROID_HOME, GRADLE_USER_HOME dan PATH pada host. Tidak ada akun, provider nyata atau perangkat fisik.

## Pengulangan lokal opsional

Gunakan hanya bila dibutuhkan. Dari akar checkout serahan, pilih satu sumber untuk tiap direktori baru. Untuk v3 ganti ref kandidat dengan d45f952 sebelum menjalankan. Probe v3 terdahulu memakai 16bb45c dan cf90b9d, aplikasi dan tes identik. Simpan hasil setiap percobaan di luar Git terlebih dahulu.

```bash
set -euo pipefail
f=$PWD/audit/codex-031/r1/t1/final
d=$f/../d14
w=$(mktemp -d /workspace/wo31.XXXXXXXX)
export RUNNER_TEMP=$w/c TMPDIR=$w JAVA_TOOL_OPTIONS=-Drobolectric.usePreinstrumentedJars=false
mkdir "$w/c" "$w/a"
git worktree add --detach "$w/A" 2831849c745c5ac7bb68f85a0e43ea5c2eebd97d
git worktree add --detach "$w/F" "$(head -1 "$f/CANDIDATE4.txt")"
cd "$w/F"
# Bila diperlukan salin POM dan JAR cache native 1.0.16 sebelum setup.
base=org/robolectric/nativeruntime-dist-compat/1.0.16
cache=$GRADLE_USER_HOME/caches/modules-2/files-2.1/org.robolectric/nativeruntime-dist-compat/1.0.16
if test -d "$cache"; then
  mkdir -p "$w/c/asu-test-repo/$base"
  cp "$cache"/*/* "$w/c/asu-test-repo/$base/"
fi
bash "$f/../relay/setup.sh"
ln -s "$w/c/sdk" "$w/c/asu-test-repo" "$w/a/"
export OFFLINE=1
for side in A F; do
  (cd "$w/$side"
   if test "$side" = A; then export RUNNER_TEMP=$w/a; fi
   bash audit/codex-030/r4/local.sh classpath
   ./gradlew --offline --max-workers=3 -Dorg.gradle.jvmargs=-Xmx5g -Pkotlin.compiler.execution.strategy=in-process :discovery:bundleLibRuntimeToJarDebug)
done
./gradlew -I tools/ci-native-runtime.gradle -I audit/codex-030/r4/local.gradle --offline --max-workers=3 -Dorg.gradle.jvmargs=-Xmx5g -Pkotlin.compiler.execution.strategy=in-process :app:testDebugUnitTest --tests '*Challenge21Test.productionTurns' --tests '*Outer30Test.nestedCommit2' --continue
bash "$f/preview.sh" "$w/probes"
rc=0
bash "$f/fallback.sh" "$w/probes" || rc=$?
test "$rc" = 1
diff -u <(cut -f1-2,10 "$f/v4/fallback.tsv") <(cut -f1-2,10 "$w/probes/fallback.tsv")
bash "$f/bounds.sh" "$w/probes"
bash "$f/edges.sh" "$w/probes"
# Hentikan pekerjaan berat lain sebelum memulai dua seri berikut.
bash "$d/series.sh" official "$w/A" "$w/a" "$w/c" "$w/paired"
bash "$d/save.sh" "$w/paired" "$w/official"
bash "$f/equivalent.sh" "$w/A" "$w/a" "$w/c" "$w/equalrun" "$w/equivalent"
python3 -B "$f/costs.py" "$w" >"$w/costs.tsv"
bash "$f/target.sh" "$w/target"
bash "$f/off.sh" "$(git rev-parse HEAD)" "$w/off"
bash "$f/schedule-fixed.sh" "$w/fixed"
bash "$f/nested.sh" "$w/nested"
bash "$f/controls.sh" "$w/ctrl" "$w/gates"
bash "$f/network.sh"
bash "$f/bytes.sh"
bash "$f/ui.sh" "$w/ui"
```

Gunakan cache dependensi yang lengkap untuk mode offline. Pada v3, simpan kegagalan Challenge21 G15, fallback 14 baris dan edges 5 baris sebelum melanjutkan uji lain. Untuk simulasi rollback wajib cocokkan HEAD checkout dengan argumen off.sh, juga bila hanya ada commit bukti sesudah aplikasi. Gunakan classpath checkout tersebut, bukan JAR dari cabang lain. Patch penahanan hanya untuk salinan uji. Jangan melakukan reset atau menjalankan patch di checkout pemilik.

## Serahan akhir

Periksa berkas lepas dengan SHA256SUMS eksternal di direktori unduhan. ZIP menyimpan manifest internal SHA256SUMS.txt, CHECKPOINT.txt, alat dan bukti. Gunakan direktori ekstraksi baru di luar repositori. Jalankan bagian pertama dokumen ini dari sana. Git dan Android SDK hanya diperlukan untuk pemeriksaan sumber atau APK yang terpisah. handoff.py memeriksa setiap baris indeks relatif terhadap direktori final, termasuk hash, ukuran, 62 rujukan kriteria dan 14 jawaban. Indeks mengecualikan dirinya sendiri. Seluruh berkas termasuk indeks dicakup manifest ZIP, kecuali manifest itu sendiri. Kolom SHA_referensi menunjukkan sumber data atau acuan rekonsiliasi, bukan commit penulisan berkas. Tabel yang mencakup banyak sumber mengacu pada SHA per baris atau rekaman input.

Dari clone Git penuh baru di cabang kerja, cocokkan HEAD dengan baris pertama CHECKPOINT.txt. Jika cabang bergerak, gunakan worktree detached pada SHA serahan. Untuk membandingkan ulang indeks di salinan bersih, jalankan dari akar
```bash
python3 -B "$f/index.py"
git diff --exit-code -- "$f/EVIDENCE_INDEX.tsv"
python3 -B "$f/package.py" verify "$ZIP"
```
ZIP adalah jalur absolut arsip lengkap. Untuk membangun kembali arsip, gunakan build dan jalur keluaran yang belum ada. Versi kompresor dapat memengaruhi hash arsip baru. Bandingkan isi per berkas.

### Pemeriksaan Actions terpisah

Saat hak akses dan retensi masih berlaku, ambil snapshot dengan ci/status.py 89-2. Untuk setiap ID di ci/89-2-status.json simpan ZIP asli dari GitHub Actions di direktori ART dengan nama ID.zip. Jangan masukkan ke repo. Jalankan dari akar checkout
```bash
python3 -B "$f/ci/archives.py" "$f/ci/89-2-status.json" "$ART" | cmp - "$f/ci/89-2-archives.txt"
unzip -p "$ART/18391566794.zip" app-debug.apk | cmp - "$APK"
sha256sum "$APK"
b="$ANDROID_HOME/build-tools/34.0.0"
"$b/apksigner" verify --verbose --print-certs "$APK"
"$b/zipalign" -c 4 "$APK"
"$b/aapt" dump badging "$APK" | grep -E '^(package|sdkVersion|targetSdkVersion|application-debuggable)'
```
APK adalah jalur berkas debug yang diserahkan terpisah. Bandingkan dengan ci/89-apk.txt. Dari enam job di ci/89-2-logs.tsv, periksa SHA checkout dan baris Artifact ID di GitHub Actions. Bandingkan isi log terdekode kedua job build serta kedua job API 33. Di luar masa retensi, verify.sh hanya memeriksa snapshot, hasil, hash dan cuplikan yang tersimpan. Pemeriksa ini tidak mengunduh atau menjalankan ulang job.
