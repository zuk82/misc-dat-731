# aSu · WO-028-R1 · Laporan engineering

## Keputusan dan diagnosis

Kegagalan publikasi pada [CI #79](https://github.com/zuk82/misc-dat-731/actions/runs/52560064146) berasal dari fixture terminal-r1. Job 162624650711 melaporkan SUCCEEDED, empat probe, satu mutasi dan nol publikasi. Dengan ManagedPlan.publish di JVM, checkpoint 0 dan panggilan 1 mengulang gejala tersebut. Menyamakan identitas pada fixture saja mengatasi penolakan. Fixture resume-read terpisah memakai identitas lama dari penyimpanan, sehingga tidak memerlukan koreksi.

Secara independen dua callback sah bersamaan menghasilkan dua publikasi sebelum koreksi produksi. Keduanya dapat memeriksa snapshot sebelum penutupan. Kini CAS atas snapshot yang dinilai harus menang sebelum publikasi sukses. Tidak ada pelonggaran kontrol sequence atau kewenangan. Lihat [arsitektur](ARCHITECTURE.md) dan [sebelum](R1_BEFORE.txt) serta [sesudah](R1_AFTER.txt).

Uji baru memverifikasi sequence nol dan berbeda, rantai lain, tahap lain, pemilik baris salah, umur berlebih dan checkpoint tertutup. Dua callback dengan sequence 37 menghasilkan satu pesan sukses. Sesudah membuka ulang, satu efek dan empat pemeriksaan tetap tercatat tanpa pengiriman ulang. Kontrol lama menahan target, bukti, sublangkah, revisi, masa berlaku, pencabutan dan rotasi sesi yang tidak sah.

## Hasil yang dapat diulang

| Ukuran | WO-027 | WO-028 awal | R1 |
|---|---:|---:|---:|
| Oracle internal | 9/27 | 27/27 | 27/27 |
| Recovery otonom | 2/3 | 3/3 | 3/3 |
| Tujuan fixture atau lokal terverifikasi | 5/10 | 7/10 | 7/10 |
| Kelanjutan parsial independen | 0/2 | 2/2 | 2/2 |
| Efek tambahan UNKNOWN | 3/3 | 0/3 | 0/3 |
| Panggilan provider sintetis | 27 | 8 | 8 |
| Byte proposal dua arah | 22.708 | 7.347 | 7.347 |
| Upaya adapter | 27 | 20 | 20 |
| Penulisan baris planner | 213 | 162 | 162 |
| Puncak checkpoint (byte) | 736 | 1.064 | 1.064 |
| p50 Room JVM (ms) | 133 | 59 | 48 |
| p95 Room JVM (ms) | 8.125 | 16.273 | 8.125 |

R berhasil saat handler untuk paket yang sama kembali tersedia. T pulih dari timeout pencarian bertipe. A memakai kueri alternatif yang diizinkan. Dua pekerjaan parsial tetap melaporkan bagian yang tertahan dan satu referensi ambigu memerlukan klarifikasi. Skor oracle memberi kredit untuk penahanan yang benar. Tujuh dari sepuluh tujuan eligible terbukti selesai.

## Latensi

Nearest rank p95 pada 17 episode Room memilih maksimum. Pada kandidat awal R menghabiskan dua jendela observasi 8 detik. Handler belum tersedia pada upaya pertama. Pada upaya kedua handler tersedia, dan fixture tidak menghasilkan snapshot layar baru. R1 menghilangkan waktu tunggu pertama. Upaya kedua masih memelihara kesempatan observasi, yang menghabiskan jendela penuh di harness. Sisa sekitar 125 ms mencakup setup, keputusan, Room dan penjadwalan yang tidak diprofilkan terpisah.

D, I dan X turun dari 8.056, 8.078 dan 8.049 ms ke 39, 40 dan 48 ms. Waktu R pada run terarah 8.193 ms, pada regresi 8.125 ms. Seluruh 12 kolom selain waktu identik antara CH28_CI79_LOCAL.tsv dan CH28_FINAL.tsv. Perubahan tidak mengurangi anggaran pemulihan atau hak observasi setelah dispatch. Hasil satu run bukan perkiraan distribusi latensi ponsel.

## Penyerahan

Lihat [regresi dan CI](REGRESSION_SUMMARY.md), [pemetaan R1](ACCEPTANCE_MATRIX.tsv), [keterbatasan](LIMITATIONS.md), [handoff](HANDOFF.md) dan [identitas APK](apk.txt). Nomor AC adalah rekonstruksi kerja karena teks asli tidak tersedia. Penerimaan formal tetap menunggu audit.
