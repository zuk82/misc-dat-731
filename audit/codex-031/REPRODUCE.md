# Reproduksi lokal WO-031

Gunakan clone lengkap branch `codex/asu-takeover-001` dan akar checkout bersih. Ambil SHA paket dari CHECKPOINT.txt di ZIP atau gunakan HEAD dengan dokumen audit ini. Semua perintah dijalankan di akar repo. Gunakan Bash, Python 3 tanpa -O, JDK Temurin 17.0.19, Gradle wrapper 8.7, Android SDK 34, build-tools 34.0.0 dan dukungan SQLite Robolectric. Atur JAVA_HOME, ANDROID_HOME, PATH dan GRADLE_USER_HOME sesuai lokasi mesin. Bila JVM memerlukan proksi, gunakan proksi dan trust store resmi lingkungan. Tidak ada CI, perangkat atau layanan model sungguhan.

## Periksa bukti tersimpan terlebih dahulu

```bash
set -euo pipefail
A=audit/codex-031
R=audit/codex-030/r4
src=2831849c745c5ac7bb68f85a0e43ea5c2eebd97d
git diff --exit-code "$src" -- app/src discovery/src tools .github
git diff --exit-code edcd4fc -- .github
git diff --stat edcd4fc "$src" -- app/src/main app/src/test tools
(cd "$R/ci-final" && sha256sum --quiet -c SUMMARY.sha256)
(cd "$A" && sha256sum --quiet -c EVIDENCE.sha256)
python3 -B "$A/verify-traces.py"
export RUNNER_TEMP=$(mktemp -d)
D=$RUNNER_TEMP
python3 -B "$A/measure.py" "$D/replay"
for f in scenarios.tsv clauses.tsv metrics.tsv cost.tsv; do cmp "$D/replay/$f" "$A/results/$f"; done
python3 -B "$A/r4.py" "$A/results/rollback.jsonl.gz"
python3 -B "$A/r4.py" "$A/results/regression/regression.jsonl.gz"
```

verify-traces.py memanggil check.py terpisah atas setiap rekaman. Kode 1 untuk base-dev, base-reserve dan first-reserve harus cocok dengan daftar kegagalan masing-masing. Jangan menilai exception, baris hilang atau fixture tidak lengkap sebagai kegagalan perilaku biasa. Kunci enam sisihan tidak dapat dibuat ulang setelah dibuka. Jangan menjalankan ulang #86 atau kandidat pertama untuk membentuk pembanding baru. Jika ada kerusakan, gunakan git show dari commit 88b3cee, b5b49df atau 7694fdf untuk memulihkan rekaman dan metadata pasangannya.

## Uji ulang bila ada alasan menjalankan produk

Simpan direktori keluaran baru. Gunakan satu Gradle aktif per worktree. Semua pengujian memasang I/O sintetis hanya pada batas luar. RUNNER_TEMP harus tetap sama setelah setup. setup.sh memeriksa hash runtime native, org.json dan SDK Robolectric 10/13/14/15 dari Maven. Pada pengukuran ini URL pertama runtime native mengembalikan 403, sumber kedua Maven Central berhasil dengan hash yang ditentukan.

```bash
bash "$R/setup.sh" >"$D/setup.log" 2>&1
record_stage() {
    local label=$1 code=0
    shift
    test ! -e "$D/$label.log"
    "$@" >"$D/$label.log" 2>&1 || code=$?
    echo "$code" >"$D/$label.exit"
    return "$code"
}
record_stage post bash "$A/run.sh" all "$D/post.jsonl"
record_stage post-check python3 -B "$A/check.py" "$D/post.jsonl"
test "$(wc -l < "$D/post.jsonl")" -eq 69
record_stage target bash "$A/targeted.sh"
app=app/build/test-results/testDebugUnitTest
dis=discovery/build/test-results/testDebugUnitTest
cp -r "$app" "$D/target-xml"
python3 -B "$A/junit.py" "$D/target" "$D/target-xml"
python3 -B "$A/ch23.py" "$D/target-xml"
python3 -B tools/ch30.py
record_stage disable bash "$A/rollback.sh" "$src"
CH31_OUT="$D/reg.jsonl" record_stage reg bash "$R/local.sh" regression
python3 -B "$A/junit.py" "$D/reg-results" "$app" "$dis"
python3 -B "$A/check.py" "$D/reg.jsonl"
python3 -B "$R/traces.py" "$app"/TEST-*Outer30Test.xml "$D/reg-results/regression.jsonl.gz"
python3 -B "$A/r4.py" "$D/reg-results/regression.jsonl.gz"
python3 -B tools/ch28.py
python3 -B tools/ch29.py
python3 -B tools/ch30.py
python3 -B audit/codex-030/r2/oracle.py "$app"/TEST-*Publication30Test.xml
python3 -B audit/codex-030/r3/oracle.py "$app"/TEST-*Continuity30Test.xml
record_stage build python3 -B "$R/build-local.py"
bash "$R/check-apk.sh" app/build/outputs/apk/debug/app-debug.apk
diff -u "$R/lint.tsv" lint-index.tsv || true
```

local.sh regression menjalankan partisi isolated dengan forkEvery=1 untuk tiga suite, menyalin XML, menjalankan remaining serta discovery, memeriksa tabrakan nama lalu memanggil semantic17.py dan ci-summary.py. junit.py membaca identitas per metode dari kedua modul dan melaporkan selisih set terhadap daftar 3.161 metode. Bandingkan jumlah, hasil semantik dan efek. ID sesi sintetis, mikrodetik, penjadwalan callback SQL, sertifikat sementara serta hash APK baru dapat berbeda. Skrip check-apk.sh mencetak label asal R4 pada baris pertama. Gunakan identitas APK WO-031 di results/apk.txt. Jangan instal atau unggah APK.

## Menonaktifkan pilot secara terisolasi

Gunakan STOP dan hentikan distribusi jika integritas diragukan. Pertahankan status, bukti, pemilik, checkpoint dan RESULT_UNKNOWN. Jangan mengulangi pencarian atau menghapus baris pemenang. Setelah targeted.sh menghasilkan classpath, rollback.sh membuat worktree detached baru dari SHA teruji di RUNNER_TEMP, memeriksa bahwa sumber cocok, dan menerapkan disable.patch hanya di sana. Semua frame pilot menjadi pratinjau tertahan dan validasi revisi rantai campuran menolak pemulihan. Ini sengaja menahan juga hasil pilot yang sah. Jalur publikasi R4 tetap tersedia untuk tugas nonpilot. Tidak ada sakelar runtime atau patch penahanan dalam APK yang diserahkan.

Skrip mengompilasi dua sumber yang berubah dan satu probe khusus memakai kompiler Kotlin 1.9.24, friend path serta classpath unit Gradle melalui RunR4. Kelas tersendiri ditempatkan di awal classpath. Probe memeriksa bahwa kelas yang dimuat sungguh menolak revisi, dua pesan ditahan dan tidak ada tugas planner, model atau web. Outer30Test dan WriterFence30Test tidak diubah. Hasil ini memeriksa penahanan lokal di JVM. Jangan menerapkan rollback pada branch bersama. Untuk kembali ke kandidat, gunakan checkout bersih tanpa patch dan jalankan kembali pemeriksaan terdampak sebelum meminta keputusan Owner.

## Memeriksa distribusi

```bash
# Ganti lokasi ini dengan direktori yang memuat tiga berkas dan APK LOCAL.
dist=/workspace/WO031
(cd "$dist" && sha256sum -c ASU-WO031-SHA256SUMS.txt)
python3 -B "$A/package.py" verify "$dist/ASU-WO031-Evidence.zip"
unzip -tq "$dist/ASU-WO031-Evidence.zip"
mkdir "$D/unpack"
unzip -q "$dist/ASU-WO031-Evidence.zip" -d "$D/unpack"
(cd "$D/unpack" && sha256sum --quiet -c SHA256SUMS.txt)
cmp "$D/unpack/$A/ASU-WO031-Engineering.md" "$dist/ASU-WO031-Engineering.md"
```

package.py build PATH_BARU membuat ZIP dari berkas terlacak di HEAD melalui daftar terbatas. Mode verify memeriksa nama, duplikasi, CRC, manifest dan isi byte demi byte terhadap commit dalam CHECKPOINT.txt. Tanpa Git, periksa checksum luar sebelum ekstraksi dan checksum dalam sesudah ekstraksi. Bukti dan kode berada di GitHub. Paket dan APK berada di Cloud dengan retensi mengikuti ruang kerja. Simpan salinan dan checksum bersama sebelum sesi berakhir. Tidak ada artefak CI WO-031.
