# Reproduksi lokal tanpa dispatch

Mulai di checkout bersih penyerahan cabang codex/asu-takeover-001 dengan histori lengkap. Pertahankan bukti asli. Jalankan pemeriksa tersimpan sebelum memutuskan perlu tidaknya pengukuran baru.

```bash
set -euo pipefail
O=audit/codex-030/r4
(cd "$O" && sha256sum --quiet -c SHA256SUMS.txt)
sha256sum --quiet -c "$O/FIRST.sha256" "$O/FIXTURE.sha256"
python3 -B "$O/verify.py"
```

Untuk eksekusi baru gunakan Linux, JDK 17, Python 3.11+, Gradle wrapper 8.7, Android SDK platform 34 dan build tools 34.0.0. Set JAVA_HOME, ANDROID_HOME, GRADLE_USER_HOME dan PATH sesuai mesin. Lokal memakai Temurin 17.0.19, 4 CPU efektif dan RAM 16 GiB. Room 2.6.1, SQLite AndroidX 2.4.0, Robolectric 4.14.1 API 33 untuk CH30-R4. Partisi regresi mengikuti SDK masing-masing suite. Tidak perlu aplikasi terpasang, akun provider, kredensial atau data pengguna.

```bash
root=$PWD
A=$root/$O
export RUNNER_TEMP=$(mktemp -d)
bash "$A/setup.sh"
# Bila cache Gradle sudah tersedia, export OFFLINE=1
base=$RUNNER_TEMP/base-tree
git worktree add --detach "$base" eb790a46a0aa5444b501674651edf3c1676772c0
core=(commit1 commit2 rollback1 rollback2 partialCommit1 partialCommit2 partialRollback1 partialRollback2)
dest=$RUNNER_TEMP/recheck
mkdir "$dest"
(
  cd "$base"
  test "$(git rev-parse HEAD:app/src/main)" = "$(git rev-parse ecf371e:app/src/main)"
  sha256sum -c "$O/FIXTURE.sha256"
  bash "$A/local.sh" classpath
  bash "$A/run.sh" baseline Outer30Test || grep -qx 'STATUS 56 21 0' "$RUNNER_TEMP/baseline.log"
  bash "$A/run.sh" baseRepeat Outer30Test "${core[@]}" || test "$(grep -c '^STATUS .* 1 1 0$' "$RUNNER_TEMP/baseRepeat.log")" = 8
  FILES="$A/Probe30.kt" bash "$A/run.sh" probe Probe30
)
bash "$A/local.sh" classpath
bash "$A/run.sh" candidate Outer30Test
bash "$A/run.sh" repeat Outer30Test "${core[@]}"
python3 -B "$A/inspect.py" "$RUNNER_TEMP/inspect-src"
FILES="$RUNNER_TEMP/inspect-src/*.kt" bash "$A/run.sh" inspected Inspect30Test \
 nestedCommit1 nestedCommit2 nestedOuter1 nestedOuter2 nestedChild1 nestedChild2 \
 endFailure cancelWaiter commitUnknown thrown
for name in baseline baseRepeat candidate repeat inspected; do
  python3 -B "$A/traces.py" "$RUNNER_TEMP/$name.log" "$dest/$name.jsonl.gz"
done
```

Pencatatan probe berada di bawah SearchWrites. Nama output berbeda dari direktori source. JUnitCore memakai classpath Gradle aktual dan kompiler Kotlin 1.9.24 dengan friend path. Kedua sisi memakai fixture yang sama. Pembanding sengaja gagal pada ketepatan kanal. Periksa penyebab, hitung dan jejak sebelum menyimpulkan. Kegagalan kompilasi, resource, barrier atau prasyarat tidak dihitung sebagai reproduksi.

```bash
bash "$A/local.sh" targeted >"$RUNNER_TEMP/targeted.log" 2>&1
cp -r app/build/test-results/testDebugUnitTest "$RUNNER_TEMP/targeted"
bash "$A/local.sh" regression >"$RUNNER_TEMP/regression.log" 2>&1
python3 -B "$A/export.py" "$dest" "$RUNNER_TEMP/targeted"
python3 -B "$A/build-local.py" >"$RUNNER_TEMP/build.log" 2>&1
bash "$A/check-apk.sh" app/build/outputs/apk/debug/app-debug.apk
```

Dua partisi memakai aturan tools/ci-native-runtime.gradle, forkEvery=1 untuk tiga suite terisolasi. Setelan lokal hanya menyuntikkan lokasi dependensi terverifikasi, tiga worker, heap 5 GiB dan kompilasi dalam proses. build-local.py membuat kunci debug sekali pakai di luar checkout dengan konfigurasi ASU_DEBUG_KEYSTORE bawaan proyek. Berkas kunci dibersihkan setelah build. Setiap build baru mempunyai sertifikat dan SHA-256 APK sendiri. Jangan masukkan kunci atau APK ke Git. Cache offline harus mencakup dependensi AndroidX Test dan lint. Jika belum ada, gunakan Google Maven serta Maven Central sesuai settings.gradle.kts dan konfigurasi proksi JVM mesin bila diperlukan. XML unit, lint dan APK adalah hasil mesin setempat. Instrumentation dibangun saja.

## Penahanan di worktree terpisah

```bash
h=$RUNNER_TEMP/hold-tree
sha=c2861fe74298dedac8a835b9328d5506ff947ad5
git worktree add --detach "$h" "$sha"
(
  cd "$h"
  python3 -B "$A/hold.py" "$h" "$sha"
  sha256sum -c "$A/hold-source.txt"
  ./gradlew -I tools/ci-native-runtime.gradle -I "$O/local.gradle" --max-workers=3 \
    -Dorg.gradle.jvmargs=-Xmx5g -Pkotlin.compiler.execution.strategy=in-process \
    :app:testDebugUnitTest --tests '*HoldOuterTest'
  python3 -B "$A/traces.py" app/build/test-results/testDebugUnitTest/TEST-*HoldOuterTest.xml "$dest/hold.jsonl.gz"
)
cp "$A"/{score.py,PLAN.tsv,inspect-check.py,measure.py} "$dest/"
python3 -B "$dest/score.py"
python3 -B "$dest/inspect-check.py"
python3 -B "$dest/measure.py" "$dest"
```

Jangan gabungkan hasil ulang, metode, backlog dan variasi diagnostik. Waktu dinding, nomor thread, identitas sintetis, penyegaran Room dan pemenang lomba dapat berubah. Jejak tersimpan mengunci hasil yang dilaporkan. methods.tsv.gz berisi daftar metode terurut dengan kolom modul, kelas dan metode tanpa header atau baris kosong di akhir. Bandingkan seluruh daftar dan himpunan setelah mengeluarkan 59 metode di new-tests.tsv melalui verify.py. Bila perubahan instrumen diperlukan, simpan kegagalan awal dan bandingkan ulang kedua sisi dengan fixture identik.

## Cara membaca jejak

Buka dengan gzip -dc atau score.load. Satu objek per kondisi. Peristiwa berurutan berupa mikrodetik sejak awal, nama, nilai, thread, transaksi terluar dan kedalaman. Nol untuk transaksi berarti di luar sesi tercatat. q memuat helper, tabel, alias sumber serta aktor. P berarti planner, H riwayat, R penyegaran Room, X tabel selebihnya. vN menandai putaran tertentu, B penulis, outside pembaca lain. w memuat helper, operasi, tabel dan aktor. Untuk B, end/true dicatat tepat sesudah delegate berakhir dan inTransaction bernilai false. notified berasal dari penunggu pendamping. Urutan penjadwalan penunggu sesudah sinyal dapat berbeda.

enter memuat urutan, kanal dan nomor kesempatan. close dan prepare mendahului kesempatan per kanal. snapshot memuat sumber dan ukuran hasil, -1 berarti bukti ditolak. daoExit adalah keluarnya pembungkus bila panggilan kembali normal. nativeReturn mengukur pelepasan barrier sintetis pada callback query atau listener, bukan bukti bahwa panggilan native dapat diinterupsi. TIMING memakai take kosong pertama sebagai proksi konservatif awal konflik dan memisahkan waktu pembatalan, pelepasan dan kembali. rights memuat validitas otorisasi awal, kecocokan pemilik/sesi, generasi, izin jarak jauh, riwayat dan keadaan kontrol. CTH menghitung take Chat, take suara dan entri hasil setelah buka ulang.
