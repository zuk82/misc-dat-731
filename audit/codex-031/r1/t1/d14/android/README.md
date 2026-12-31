# Uji D11 dua proses Android • NOT_VERIFIED

Keputusan Owner yang dibutuhkan ialah menyediakan AVD sekali pakai API 33 atau 34 yang mengizinkan pemasangan dua APK uji, pemeriksaan PID dan penghentian paksa hanya paket sintetis. Gunakan profil baru dan tanpa akun, jaringan, izin eksternal atau data pengguna. Jangan memakai perangkat pribadi. Dua JVM, dua coroutine, atau dua koneksi Room tidak memeriksa Binder. Tanpa hasil ini D11 dan 31-14 tetap terbuka.

Dalam checkout penyerahan, panggil perintah pertama dengan jalur baru. Script membuat salinan terpisah, menambah peer debug internal dan tes, tidak mengubah sumber main. Sediakan lingkungan build seperti REPRODUCE.md. APK normal dari paket bukti tidak memuat peer.

```bash
bash audit/codex-031/r1/t1/d14/android/prepare.sh "$BARU"
cd "$BARU"
python3 -B audit/codex-030/r4/build-local.py
```

Setelah AVD dan otorisasi tersedia, pilih serial emulator tersebut secara eksplisit. Periksa nama paket uji dan runner pada APK instalasi. Rangkaian berikut hanya untuk AVD kosong. Rekam keluaran instrumentasi, PID dan hasil kedua fase. Jangan memakai opsi pasang ulang.

```bash
set -eu
case "$SERIAL" in emulator-*) ;; *) exit 1 ;; esac
test "$(adb -s "$SERIAL" shell getprop ro.kernel.qemu | tr -d '\r')" = 1
pkg=com.example.asu.qxpdjj
test -z "$(adb -s "$SERIAL" shell pm list packages "$pkg")"
adb -s "$SERIAL" install app/build/outputs/apk/debug/app-debug.apk
adb -s "$SERIAL" install app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s "$SERIAL" shell pm list instrumentation
for phase in live restart; do
  if [ "$phase" = restart ]; then adb -s "$SERIAL" shell am force-stop "$pkg"; fi
  adb -s "$SERIAL" shell am instrument -w -r -e fixture disposable31 -e phase "$phase" \
    -e class com.example.asu.Owner31Test "$pkg.test/androidx.test.runner.AndroidJUnitRunner" > "$phase.txt"
  cat "$phase.txt"
  grep -q 'OK (1 test)' "$phase.txt"
done
```

Acak PID tidak menjadi bukti tunggal. Peer memeriksa UID, PID Binder lain, kegagalan lease kedua dan status tertahan. Pemilik memeriksa take tunggal stabil, PAUSE lintas proses sesudah arm, larangan resume melalui provider, generasi baru sesudah resume lokal, STOP serta penolakan tiket lama saat proses baru. Kegagalan, PID sama, IPC tidak terkonfirmasi atau salah satu fase hilang menghalangi pengesahan. Ini belum meliputi seluruh balapan kematian proses tepat di sela CAS dan ACK. Jangan memulihkan klaim ambigu.
