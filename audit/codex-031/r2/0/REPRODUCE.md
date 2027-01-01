# Reproduksi R2-0

Paket berdiri sendiri untuk verifikasi bukti. Dari folder paket, periksa hash eksternal memakai ASU-WO031-R2-0-SHA256SUMS.txt yang diterima terpisah. Ekstrak ke direktori kosong. Di akar ekstraksi jalankan:

```sh
sha256sum -c SHA256SUMS.txt --quiet
python3 verify.py
```

SHA256SUMS melindungi isi hanya bila manifest itu sendiri autentik. Bandingkan hash ZIP terpisah dan Git remote. Untuk mengulang dari checkout Git bersih gunakan SHA dalam REMOTE.tsv di samping paket atau commit R20-CP37 branch codex/asu-takeover-001, repository zuk82/misc-dat-731. Perintah berikut dari akar repository.

```bash
set -euo pipefail
d=audit/codex-031/r2/0
v=8b72ed76ea240097a51c537e1afcf6f94040f910
git diff --exit-code "$v" HEAD -- . ':(exclude)audit'
sha256sum --quiet -c "$d/lock.txt"
python3 "$d/verify.py"
python3 "$d/baseline.py" | cmp - "$d/ASU-WO031-R2-0-BASELINE.tsv"
python3 "$d/map.py" | cmp - "$d/ASU-WO031-R2-0-AUTHORITY-MATRIX.tsv"
git log --format='%H %s' --grep='^R20-CP'
```

Untuk runtime, JDK Temurin 17, SDK 34, wrapper Gradle 8.7 dan cache dependensi Android debug dari lingkungan iLi. Gunakan JAVA_HOME=/workspace/temurin-17.0.19, ANDROID_HOME=/workspace/android-sdk, GRADLE_USER_HOME=/workspace/.gradle dan PATH yang memuat bin JDK 17. RUNNER_TEMP adalah path absolut privat baru. Siapkan salinan dua dependensi Maven Central sesuai prepare.sh. Versi org.json 20240303 dan org.robolectric android-all-instrumented 15-robolectric-12650502-i7. Di sesi pengukuran /tmp/r20test memuat kedua dependensi, tanpa jaminan lintas sesi. Gunakan cache terverifikasi atau unduh dari Maven Central sesuai izin. Jangan pakai akun, data atau kunci nyata.

```bash
export JAVA_HOME=/workspace/temurin-17.0.19 ANDROID_HOME=/workspace/android-sdk GRADLE_USER_HOME=/workspace/.gradle
export PATH="$JAVA_HOME/bin:$PATH"
export RUNNER_TEMP=$(mktemp -d)
ln -s /tmp/r20test/sdk /tmp/r20test/asu-test-repo "$RUNNER_TEMP/"
bash "$d/prepare.sh"
bash "$d/jvm.sh" clean fast slow relevant lost after H1 twice second unknown failed
for s in race extra ui crash room b post web urlcontrol; do bash "$d/$s.sh"; done
```

Setiap skrip selain jvm mencetak direktori baru. Ambil results lewat python3 "$d/sanitize.py" DIREKTORI. Untuk race dan extra ambil JSON sesudah tab pada baris OUTER30 di trial.log. Simpan seluruh galat termasuk pool closed pada room, jangan hitung bagian partial seri itu. crash menghentikan hanya JVM anak dengan exit 73, lalu JVM baru membuka DB sintetis yang sama. Jangan bagikan snapshot sementara. Uji dengan fixture sintetis, tidak ada kebutuhan API produksi. Jangan menyamakan keberhasilan JUnit dengan kelulusan produk. Cocokkan kategori dan urutan pada REPRODUCTION, bukan PID, waktu atau byte run yang berubah. Bila delay fullRace tidak teramati, jadwal belum tercapai.

Rujukan CP30 ada di audit/codex-031/r1/t1/final. Jalankan sha256sum -c inputs.sha256 dari folder berisi empat lampiran Owner dengan path manifest absolut. Baca hanya paket EXECUTOR. Uji ZIP tidak membutuhkan lampiran atau jaringan.
