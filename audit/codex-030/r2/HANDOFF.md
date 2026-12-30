# WO-030-R2 · Serah terima untuk A012-A-R2

**READY_FOR_INDEPENDENT_AUDIT** dalam cakupan internal. [Laporan](ENGINEERING.md) · [19 keputusan](ACCEPTANCE_MATRIX.tsv) · [Penahanan darurat](ROLLBACK.md) · [Riwayat](NEXT_ACTION.md) · [Draft PR #1](https://github.com/zuk82/misc-dat-731/pull/1)

Sumber [#84](https://github.com/zuk82/misc-dat-731/actions/runs/52732478126) adalah `123223c6522532ccae45b4fb85c83daa9101b109`. Lihat [pohon Git](trees.tsv) dan [manifest](ci-manifest.json). HEAD penyerahan dapat diidentifikasi dengan `git log -1 --format=%H -- audit/codex-030/r2/HANDOFF.md` pada cabang resmi. Paket memuat COMMIT.txt. Seluruh perubahan sejak #84 dibatasi pada direktori bukti R2. Pembanding #83 adalah `6dba51601ae3d292e1fa7463a6fb8579d23e1406`. Tidak ada dispatch tambahan untuk penutupan.

## Pemeriksaan dari checkout bersih

Gunakan Python 3.11+ dan histori Git lengkap pada commit serah terima. Jalankan dari akar repo. [Pemeriksa](verify-r2.py) membaca bukti, memeriksa manifest terhadap revisi asal dan membentuk ulang tabel di direktori sementara. Tidak memanggil Gradle atau GitHub. FIRST.sha256 mengacu pada cdb4d03. Jangan memaksakan checksum kandidat awal pada produksi akhir.

```sh
set -eu
A=audit/codex-030/r2
test -z "$(git status --porcelain)"
(cd "$A" && sha256sum --quiet -c SHA256SUMS.txt)
(cd audit/codex-030 && sha256sum --quiet -c SHA256SUMS.txt)
python3 -B "$A/verify-r2.py"
git diff --exit-code 123223c6522532ccae45b4fb85c83daa9101b109 HEAD -- . ':(exclude)audit/codex-030/r2/**'
git diff --name-status 123223c HEAD
git rev-parse HEAD:app/src/main
```

Untuk audit R1 persis pada masanya, buat worktree terpisah di d714aac lalu jalankan `python3 -B audit/codex-030/verify30.py` di sana. Pemeriksa R1 memang mengharuskan pohon R1. [LOCAL.md](LOCAL.md) dan [reproduce.sh](reproduce.sh) memuat langkah pengukuran ulang dalam salinan terpisah bila dibutuhkan. Gunakan keluaran baru per run. P6 dan S4 pengganti sudah diketahui. Jangan menambahkan pengulangan sebagai kasus baru atau menimpa jejak beku.

## Asal artefak

GitHub menyediakan enam ZIP. [Daftar digest](ci-verified.json) dan [inventaris per berkas](ci-files.tsv) menyimpan ukuran, masa retensi, SHA-256 dan CRC. Paket bukti memuat hasil tersanitasi dan instrumen, tanpa kunci, APK, ZIP mentah atau log mentah. APK CI diserahkan terpisah. Untuk mengambil ulang sebelum retensi berakhir, gunakan checkout sementara karena retrieve.py menulis di direktori skrip.

```sh
set -eu
A=audit/codex-030/r2
out=$(mktemp -d)
python3 "$A/retrieve.py" 52732478126 123223c6522532ccae45b4fb85c83daa9101b109 "$out"
python3 -B "$A/verify-r2.py" "$out"
```

Jika akses penyimpanan langsung ditolak, ambil enam ZIP dengan GitHub download_workflow_artifact dan log job dengan fetch_workflow_job_logs. Simpan ZIP tanpa dikemas ulang sebagai ID numerik diikuti .zip di direktori keluaran di atas. Simpan log 163205214398 sebagai build.txt, 163205214690 sebagai api29.txt dan 163205214730 sebagai api33.txt. Jalankan ulang perintah dengan direktori itu. retrieve.py tetap membandingkan metadata GitHub, ukuran, SHA-256 dan CRC. Itulah jalur yang dipakai untuk #84. Jangan menyalin URL sementara atau log mentah ke Git.

## Pemeriksaan empat berkas penyerahan

Simpan empat berkas bersama. Daftar checksum luar mencakup tiga berkas lainnya. SHA256SUMS.txt di dalam direktori R2 mencakup berkas audit R2 selain dirinya. Gunakan Android Build Tools 34.0.0. Bandingkan keluaran terhadap [apk-check.txt](apk-check.txt) dan [job build](ci-build.txt).

```sh
set -eu
sha256sum -c ASU-WO030-R2-SHA256SUMS.txt
unzip -tq ASU-WO030-R2-Evidence.zip
apk=asu-wo030-r2-ci-debug.apk
unzip -tq "$apk"
"$ANDROID_HOME/build-tools/34.0.0/apksigner" verify --verbose --print-certs "$apk"
"$ANDROID_HOME/build-tools/34.0.0/zipalign" -c 4 "$apk"
```

SHA-256 APK `ca51e3167e918e3f3dbe7236c947c0185e09bf4243d6c8a1508e2646623b4932`. Sertifikat debug sementara `19fea046e3f8ef8eff4cd0ba1b75c812cc6a90abbce9565084df071603414cfb`. APK dari [artefak GitHub](https://github.com/zuk82/misc-dat-731/actions/runs/52732478126/artifacts/18235115128) berlaku pada sumber #84. Retensi GitHub sampai 2 Januari 2027 pukul 10.54.16 UTC. Salinan distribusi tidak bergantung pada masa retensi URL tersebut.

## Keputusan berikut

Auditor terpisah dapat menguji interleaving baru sebelum penerimaan, perubahan pemilik dan izin di antara kanal, penahanan berlebih karena penulisan bersamaan, bukti status versus payload, serta pembatalan setelah konsumsi. Keadaan UI, audio fisik, provider pencarian nyata, proyeksi positif pencarian dan koordinasi lintas proses tetap belum terverifikasi. Tidak ada penerimaan independen oleh pelaksana. Jatah tersisa satu dari tiga, tanpa kebutuhan dispatch. ACC-01 dan instalasi baru OFF. V12 dan F-10 pada Owner. Jangan merge atau memulai WO-031.
