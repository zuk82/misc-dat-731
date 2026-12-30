# WO-ASU-CODEX-030-R1 · Serah terima engineering

**READY_FOR_INDEPENDENT_AUDIT** untuk pilot pencarian terkelola. Semua 11 P0 dan dua P1 lulus secara internal. Penerimaan independen masih menunggu A012. [Laporan](ENGINEERING.md) · [Matriks](ACCEPTANCE_MATRIX.tsv) · [Reproduksi lokal](LOCAL.md) · [Manifest CI](ci-manifest.json) · [Tindakan berikut](NEXT_ACTION.md)

## Jejak Git

[Draft PR #1](https://github.com/zuk82/misc-dat-731/pull/1), cabang codex/asu-takeover-001 pada zuk82/misc-dat-731. Baseline [CI #82](https://github.com/zuk82/misc-dat-731/actions/runs/52649008149) menggunakan 006826857f286576187b38fe7f84c0b9ac867965. Handoff dfd66052a36f14a9855b6caf2a082a16fe71a66d dan pengukuran 42f9475 mempertahankan produksi itu. Hash input awal diperiksa di 33197b0. Versi akhir instrumen berada di INSTRUMENT.sha256. Oracle tetap sama. Kedua lampiran estafet cocok dengan mandat dan matriks Git, termasuk delapan checksum dalam ZIP.

| Tahap | Acuan |
|---|---|
| Produksi pasangan | 364aab19a35c44408b3b6bffd965aafa9ea04e28 |
| Pengambilalihan | 35d5717f25d2d487dcdf66e9e520aefaf0e39241 |
| Koreksi CH23 dan produksi akhir | 3fff2f9b4a4bacca193833ab33044392585e2ac8 |
| Sumber [CI #83](https://github.com/zuk82/misc-dat-731/actions/runs/52692683718) | 6dba51601ae3d292e1fa7463a6fb8579d23e1406 |
| Pohon produksi app/src/main | cff6468887d6f4c371117ad3aa6b9ec276a6c941 |
| Handoff | Gunakan git log -1 -- audit/codex-030/HANDOFF.md |

Hanya bukti, dokumentasi dan skrip audit sesudah CI. Identitas pohon dicatat di manifest. Semua pekerjaan sebelumnya di workspace lama dipertahankan. Tidak ada migrasi atau perubahan workflow. Tiga job wajib berhasil pada attempt 1, historical CH24 opsional dilewati dan CH24 kandidat tetap 48/48. Satu dari tiga dispatch digunakan. Hasil lokal dan CI masing-masing 3.062/3.062 tanpa skip, dengan 29 identitas tambahan. Lihat [ringkasan CI](ci-build.txt), [API 29](ci-api29.txt) dan [API 33](ci-api33.txt).

## Pemeriksaan dari checkout baru

Gunakan histori Git lengkap. Dari akar checkout pada revisi handoff jalankan pemeriksaan berikut. Python 3.11 atau lebih baru memadai. Perintah terakhir hanya menampilkan perubahan pasca-CI.

```sh
(cd audit/codex-030 && sha256sum -c SHA256SUMS.txt)
python3 -B audit/codex-030/verify30.py
sha256sum -c audit/codex-030/INSTRUMENT.sha256
sha256sum -c audit/codex-030/PAIRED.sha256
git diff --exit-code 6dba516 HEAD -- app discovery tools .github testboard secondboard thirdboard
git diff --name-status 6dba516 HEAD
```

[verify30.py](verify30.py) memeriksa pembekuan terhadap 33197b0, menghitung ulang hasil dari oracle dan memeriksa jejak serta ringkasan. [Matriks asli](ACCEPTANCE_030.tsv) tetap terpisah dari penilaian. [reproduce.sh](reproduce.sh) menjalankan tes di salinan kerja yang sudah disiapkan. Setelah regresi, gunakan python3 audit/codex-030/controls.py untuk mengekspor penghitung kontrol dari XML. Jangan menjumlahkan pengulangan lokal, CI, kontrol, pengukuran SQL atau replay sebagai pasangan baru.

## Distribusi

APK CI terdapat pada [artefak 18216644598](https://github.com/zuk82/misc-dat-731/actions/runs/52692683718/artifacts/18216644598). Retensi ZIP APK sampai 2 Januari 2027 06.28 UTC menurut GitHub saat diunduh. Lihat [enam digest ZIP dan retensi](ci-verified.json). Semua ukuran, digest SHA-256 dan CRC diperiksa. Artefak CI mungkin kedaluwarsa. Simpan empat berkas distribusi bersama. Git menyimpan bukti tersanitasi tanpa biner atau kunci. SHA-256 ZIP GitHub berbeda dari APK di dalamnya.

```sh
sha256sum -c ASU-WO030-SHA256SUMS.txt
unzip -tq ASU-WO030-Evidence.zip
"$ANDROID_HOME/build-tools/34.0.0/apksigner" verify --verbose --print-certs asu-wo030-ci-debug.apk
"$ANDROID_HOME/build-tools/34.0.0/zipalign" -c 4 asu-wo030-ci-debug.apk
```

## Pemulihan dan batas kewenangan

Untuk mengisolasi perubahan teks R1, tinjau diff 3fff2f9 pada Countdown.kt di cabang uji. Membaliknya mengembalikan kegagalan CH23 nomor 27. Untuk menahan kelanjutan netral, lihat [rollback terbatas](rollback.txt) dan bagian kompatibilitas di [laporan](ENGINEERING.md). Bukti rollback sebelumnya berlaku pada 364aab1. Jangan membalik penjagaan transaksi, menghapus data, atau mereset reservasi. Jangan menganggap pembaca v1 mempertahankan perilaku baru pada biner lama.

Instalasi baru dan ACC-01 tetap OFF. V12 dan F-10 milik Project Owner. Tidak ada merge, force push, perubahan main, rilis produksi, provider berbayar atau pekerjaan WO-031.
