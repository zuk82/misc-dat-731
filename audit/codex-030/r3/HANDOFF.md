# WO-030-R3 · Serah terima untuk audit A012-A-R3

**READY_FOR_INDEPENDENT_AUDIT** dalam cakupan engineering internal. [Laporan](ENGINEERING.md) · [Matriks 23 butir](ACCEPTANCE_MATRIX.tsv) · [D1](D1.md) · [Reproduksi](LOCAL.md) · [Penahanan darurat](ROLLBACK.md) · [Tindakan berikut](NEXT_ACTION.md)

Repo zuk82/misc-dat-731 pada cabang codex/asu-takeover-001. [PR #1](https://github.com/zuk82/misc-dat-731/pull/1) tetap Draft. Sumber [CI #85](https://github.com/zuk82/misc-dat-731/actions/runs/52772790364) adalah `ecf371ee47a27104df3fed9cba1087b235de3a39`. Produksi terakhir `08a238ce310e19afc0f2eabe14cf38dea1222f6f`. Atribusi FIXTURE2 `480df7e8ea27563e7cc995f2c636471355eef525`. Bukti tambahan D1 dan pembanding lokal `76f7533a28db7670889bd8cf68181cd74fea6617`. Pencatatan dispatch `e2fd07d07dbd26ba8ee1de34addcc2dfd9bbfba7`. Gunakan COMMIT.txt dalam ZIP atau git log -1 --format=%H -- audit/codex-030/r3/HANDOFF.md untuk menemukan commit penyerahan.

## Pemeriksaan dari checkout bersih

Gunakan clone dengan histori lengkap pada revisi penyerahan dan Python 3.11+. Dari akar repo jalankan langkah berikut. Pemeriksa membaca bukti tersimpan tanpa Gradle, jaringan atau dispatch. Hasil ringkas ada di verification.txt.

```sh
set -eu
A=audit/codex-030/r3
test -z "$(git status --porcelain)"
(cd "$A" && sha256sum --quiet -c SHA256SUMS.txt)
(cd audit/codex-030/r2 && sha256sum --quiet -c SHA256SUMS.txt)
(cd audit/codex-030 && sha256sum --quiet -c SHA256SUMS.txt)
sha256sum --quiet -c "$A/FINAL.sha256" "$A/FIXTURE2.sha256" "$A/COMPARISON.sha256" "$A/LOCAL.sha256"
python3 -B "$A/verify-r3.py"
git diff --exit-code ecf371ee47a27104df3fed9cba1087b235de3a39 HEAD -- . ':(exclude)audit/codex-030/r3/**'
git diff --name-status ecf371e HEAD
git rev-parse HEAD:app/src/main
```

Pohon produksi harus `023d34c200776e2365707e83a37c9e15f65685c3`. FREEZE, FIRST, FIXTURE, CANDIDATE dan SOURCE mengacu pada revisi pencatatan masing-masing. SOURCE mencakup instrumen pra-FIXTURE2. Jangan menimpa rekaman tersebut. Bukti R2 dan R1 tetap pada direktori aslinya. Periksa kembali R2 pada 89261af bila perlu. Jejak sintetis lengkap di regression.jsonl adalah hasil lokal. Jejak CI per metode tidak diekspor oleh workflow. CI memeriksa XML dan identitas saat run, lalu menerbitkan jumlah per suite dan ringkasan tersanitasi.

## Pemeriksaan penyerahan

Simpan keempat berkas bersama. Manifest luar memuat tiga berkas lainnya. FILES.sha256 di akar ZIP dan SHA256SUMS.txt di r3 tidak memasukkan dirinya sendiri. Gunakan Android Build Tools 34.0.0 dan bandingkan identitas dengan [apk-check.txt](apk-check.txt).

```sh
set -eu
sha256sum -c ASU-WO030-R3-SHA256SUMS.txt
unzip -tq ASU-WO030-R3-Evidence.zip
dir=$(mktemp -d)
unzip -q ASU-WO030-R3-Evidence.zip -d "$dir"
(cd "$dir" && sha256sum --quiet -c FILES.sha256)
bash "$dir/audit/codex-030/r3/check-apk.sh" "$PWD"
```

## Pemeriksaan ulang artefak GitHub

Lihat [manifest run](ci-manifest.json), [digest ZIP dan retensi](ci-verified.json) serta [inventaris isi](ci-files.tsv). Sebelum masa retensi habis, jalankan dari checkout sementara. retrieve.py menulis keluaran di direktori skrip. Gunakan gh dengan otorisasi baca.

```sh
set -eu
A=audit/codex-030/r3
out=$(mktemp -d)
python3 -B "$A/retrieve.py" 52772790364 ecf371ee47a27104df3fed9cba1087b235de3a39 "$out"
bash "$A/check-apk.sh" "$out"
python3 -B "$A/verify-r3.py" "$out"
```

Untuk akses dengan konektor GitHub, unduh enam ZIP asli dengan download_workflow_artifact ke direktori keluaran sebagai ID artefak diikuti .zip. Gunakan fetch_workflow_job_logs untuk build 163341583431, API 29 163341583666 dan API 33 163341583211. Simpan sebagai build.txt, api29.txt dan api33.txt di direktori tersebut. Jalankan perintah dengan direktori yang telah diisi. Ukuran dan digest tetap dicocokkan terhadap metadata API sebelum ekstraksi. Jangan masukkan log mentah, URL bertanda tangan, kunci atau APK ke Git.

## Fokus audit

- Gunakan stimulus baru saat konflik selesai tepat di sekitar pembacaan, penawaran kedua serta penutupan transaksi riwayat. Periksa penolakan bila hak atau sumber berubah di antara keduanya.
- Periksa kehilangan listener sesudah pengambilan, pembersihan parsial bersamaan dan pembukaan ulang setelah kematian proses. Periksa kemungkinan hasil sah tidak sampai saat konflik berulang melampaui batas.
- Uji terpisah cakupan perangkat nyata, UI dan suara jika dibutuhkan. Uji emulator hanya mendukung kondisi yang dicatat. S4 awal tetap NOT_VERIFIED untuk netralitas. Varian pengganti telah diketahui.

Tidak ada sisa dispatch. ACC-01 dan instalasi baru OFF. Tidak ada merge, rilis produksi, perubahan workflow atau WO-031. V12 dan F-10 tetap milik Project Owner. Auditor terpisah dan Owner menentukan penerimaan.

## Identitas unduhan

- asu-wo030-r3-ci-debug.apk, 33.169.964 byte. SHA-256 `b5e75f1023913a07da363f407e507382f7ae3fc25253a83814c9c366059727b1`.
- Sertifikat debug tunggal dengan signature v2. SHA-256 `7bf9495eb176b8aba46752a9f527f01f9234f41db5ba7b018286df3f902a6784`.
- [Arsip APK GitHub](https://github.com/zuk82/misc-dat-731/actions/runs/52772790364/artifacts/18251351524) tersedia sesuai izin repo hingga 2 Januari 2027 pukul 14.58.54 UTC menurut metadata. SHA-256 ZIP `e5e2c284a75ae26ac9270bcb93f56b774e4b3a0b5bf52c2952206c6873dec9fc`. Simpan salinan APK yang diserahkan dan manifest luarnya bersama ASU-WO030-R3-Evidence.zip dan ASU-WO030-R3-Engineering.md.
