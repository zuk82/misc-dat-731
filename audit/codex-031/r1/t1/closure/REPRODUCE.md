# Reproduksi penutupan T1

Mulai di akar checkout cabang codex/asu-takeover-001 pada SHA dalam CHECKPOINT.txt di ZIP, atau di akar ekstraksi. Gunakan Python 3 tanpa -O dan Bash. Direktori keluaran sementara harus terpisah dari pohon sumber. Keluaran dapat berisi assertion yang diharapkan dari dua kontrol UI. Periksa exit akhir, hasil UI tetap 34/36.

## Pemeriksaan arsip tanpa menjalankan aplikasi

```bash
set -euo pipefail
export TMPDIR=$(mktemp -d /workspace/recheck.XXXXXXXX)
l=audit/codex-031/r1/t1/closure
if test -f CHECKPOINT.txt; then sha256sum --quiet -c SHA256SUMS.txt; fi
if test -d .git || test -f .git; then
    bash "$l/anchor.sh" | cmp - "$l/anchor.txt"
    git apply --reverse --check "$l/A-C.patch"
fi
bash "$l/verify.sh"
```

verify.sh menggunakan data keluaran baru di salinan privat untuk memenuhi jalur yang ditentukan replay.sh. Pemeriksa lama tidak diedit. Perintah ini memeriksa D14 dari jejak asli, termasuk kedua pembanding historis, diagnosis, percobaan, seri resmi, kontrol tambahan, UI dengan dua kegagalan yang diharapkan, CH31 dan R4. Penilaian identitas, WriterFence dan kasus per ID memakai proof.py. Pemeriksa berikut menguji CH31 secara terpisah.

```bash
a=audit/codex-031
python3 -B "$a/check.py" "$l/reg/CH31.jsonl.gz"
python3 -B "$a/r1/legacy.py" "$l/reg/CH31.jsonl.gz"
python3 -B "$a/r4.py" "$l/reg/regression.jsonl.gz"
python3 -B "$a/r4.py" "$l/disabled/rollback.jsonl.gz"
```

## Membangun ulang hanya bila keluaran hilang atau tidak sebanding

Perlu clone Git lengkap, checkout penyerahan bersih, JDK Temurin 17.0.19, Gradle wrapper 8.7, Kotlin 1.9.24, SDK Android 34 dan build-tools 34.0.0. Tetapkan JAVA_HOME, ANDROID_HOME dan GRADLE_USER_HOME. Gunakan cache proyek yang telah disiapkan dan proxy serta truststore resmi lingkungan untuk unduhan yang diizinkan. Di lingkungan ini Gradle memakai properti proxyHost dan proxyPort dari HTTP_PROXY dan HTTPS_PROXY serta /etc/ssl/certs/java/cacerts. Hanya repositori dependensi, tanpa layanan AI atau perangkat. Pastikan tidak ada pekerjaan yang sama masih aktif.

```bash
set -euo pipefail
src=5deb91bc71b66ff6056097655e0f70b7eaa7f4f3
r=audit/codex-031/r1
l=$PWD/$r/t1/closure
k=audit/codex-030/r4
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/build-tools/34.0.0:$PATH"
export RUNNER_TEMP=$(mktemp -d /workspace/T1-recovery.XXXXXXXX)
export TMPDIR=$RUNNER_TEMP JAVA_TOOL_OPTIONS=-Drobolectric.usePreinstrumentedJars=false
w=$RUNNER_TEMP
git worktree add --detach "$w/C" "$src"
git worktree add --detach "$w/build" "$src"
cd "$w/C"
bash "$r/t1/relay/setup.sh"
export OFFLINE=1
bash "$k/local.sh" classpath > "$w/classpath.log" 2>&1
rc=0
bash "$l/remaining.sh" > "$w/remaining.log" 2>&1 || rc=$?
echo "$rc" > "$w/remaining.exit"
test "$rc" = 0
python3 -B "$l/partition.py" app > "$w/app.tsv"
python3 -B "$l/partition.py" discovery > "$w/discovery.tsv"
bash "$l/collect.sh" "$w/results"
bash "$l/chain.sh"
offcode=0
bash "$l/quarantine.sh" "$w/off" > "$w/off.log" 2>&1 || offcode=$?
echo "$offcode" > "$w/off.exit"
cd "$w/build"
OFFLINE=0 python3 -B "$k/build-local.py" > "$w/build.log" 2>&1
bash "$l/build-check.sh" "$w/build-check" "$w/build.log"
```

SQLite sudah memiliki daftar 10 metode, hitungan tiga suite dan tiga hash XML pada 72da285. Ketiganya diikat oleh HELD.sha256. XML mentah tidak ada di checkout. recover.sh memerlukan XML asli, sehingga di sini join.py memasok daftar metode dan hitungan tersimpan pada inisialisasi inventaris junit.py, serta identitas pada ci-summary.py. Data XML baru tetap dibaca apa adanya. Semua asersi termasuk digest historis tetap berlaku. Ringkasan JUNIT app dari ci-summary meliputi partisi baru saja. Jumlah gabungan ada di reg/identity.txt. Periksa juga local/app.tsv dan local/discovery.tsv dengan hasil nama metode, tanpa membandingkan hash XML antarrun yang berbeda waktu.

## Penahanan, pemulihan dan bukti Android

Hentikan distribusi dan gunakan STOP lebih dahulu bila integritas diragukan. Pertahankan jurnal, checkpoint, identitas, otorisasi, data dan UNKNOWN. Jangan memulai ulang efek ambigu. quarantine.sh membuat worktree detached lain melalui rollback.sh. Hanya salinan itu menerima disable.patch dan quarantine.patch. Pengujian memuat kelas salinan lebih dahulu pada classpath JVM. Penahanan ini sengaja konservatif dan dapat menolak masukan yang sah. Ia berlaku untuk kelas masukan yang diuji. Tidak ada sakelar runtime atau perubahan produksi di APK. chain.sh menguji efek perubahan predikat revisi pada satu rantai yang sudah ada sebelum CAS, dengan injeksi pengujian terpisah. Untuk kembali, gunakan checkout C baru tanpa patch, verifikasi ulang hasil dan minta penerimaan Owner sebelum mengaktifkan kembali. Jangan melakukan reset atau rollback pada cabang bersama.

Untuk uji dua proses gunakan ../d14/android/README.md sesudah otorisasi Owner. Gunakan APK fixture baru di AVD terisolasi. Jangan memasang APK penyerahan. CI tidak diperlukan untuk menilai paket.

## Arsip

Di akar checkout yang sesuai, perintah berikut membuat paket baru dengan allowlist dari Git. Perintah verify membandingkan isi arsip dengan commit tercatat. Nama hasil harus belum ada. APK debug dibuat dengan kunci sementara dan diperiksa terpisah, sehingga hash rebuild dapat berbeda.

```bash
l=audit/codex-031/r1/t1/closure
python3 -B "$l/package.py" build "$TMPDIR/proof.zip"
python3 -B "$l/package.py" verify "$TMPDIR/proof.zip"
```

## Jika jadwal partialRace melewati tenggat

Pada penutupan ini tahap quarantine.sh berhenti di R4 dengan exit 1. Jalankan langkah build terpisah walau pemeriksaan tersebut gagal. Simpan log dan jejak pertama dari direktori yang dicetak sebagai output= sebelum mengerjakan apa pun lagi. Jangan menimpa log pertama. Perintah berikut khusus untuk keadaan tersebut dan menggunakan kelas penahanan yang sama. Prefix h merupakan path absolut direktori closure di checkout penyerahan. Jalankan dari worktree C setelah regresi berhenti. Periksa ulang kandidat dan hash patch.

```bash
h=$l
x=$(sed -n 's/^output=//p' "$RUNNER_TEMP/off.log")
python3 -B audit/codex-030/r4/traces.py "$x/disabled.log" "$RUNNER_TEMP/first.jsonl.gz"
bash "$h/recheck.sh" "$x" "$RUNNER_TEMP/retested"
```

Hasil pertama dan uji ulang adalah dua penyebut R4 terpisah. Hasil uji penahanan untuk enam pesan tetap berasal dari percobaan pertama. Uji WriterFence berjalan tersendiri. race.py membaca seluruh jejak dan membandingkan interval sejak konflik. Pengukuran ulang latensi D14 tidak diperlukan.
