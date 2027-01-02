# Hasil berpasangan CH29

Semua kasus menggunakan oracle beku yang sama. Pembanding memakai kode produksi CI #81. Tidak ada hasil sebelum CI #81 dalam perhitungan peningkatan. Baseline pertama menghasilkan 14 assertion produk gagal dari 27. Tidak ada kesalahan fixture, perubahan oracle, timeout, skip atau penggantian hasil pertama. Kandidat menyelesaikan pengujian pengembangan pada 23 kasus, kemudian membuka empat variasi akhir bersama 23 kasus asli.

| Ukuran | CI #81 | WO-029 |
|---|---:|---:|
| Episode tepat menurut oracle, termasuk penahanan | 13/27 | 27/27 |
| Variasi akhir tepat | 1/4 | 4/4 |
| Sasaran lengkap, keputusan terminal sah tanpa giliran pengguna tambahan | 8/14 | 14/14 |
| Lengkap serta dilaporkan atau dapat dibaca setelah interupsi | 7/14 | 14/14 |
| Sasaran lengkap pada irisan 1–4 hasil | 6/12 | 12/12 |
| Kontrol 5 dan 8 kueri lama | 2/2 | 2/2 |
| Klaim sukses pada kasus yang harus parsial atau tertahan | 5/13 | 0/13 |
| Klaim dini saat kelompok masih kosong | 5/27 | 0/27 |
| Kasus layak yang sudah berhasil dan tetap lengkap | 8/8 | 8/8 |

Keputusan lengkap memerlukan panggilan dan hit independen yang tepat, seluruh kelompok terpenuhi, status Room, event dan metrik terminal, tanpa klaim dini. Sinyal dari satu kanal tidak cukup. Skor episode juga menguji notifikasi, semua kanal penahan, kuota dan biaya. Pada baseline ada 14 row sukses, tetapi hanya delapan menyelesaikan seluruh mandat. Lima klaim salah berada di antara 13 kontrol negatif. Klaim keenam berada pada short yang sebenarnya layak dituntaskan. Dua ukuran klaim pada tabel saling tumpang tindih.

## Enam tugas yang baru tuntas

| Episode | Kegagalan semula | Hasil kandidat |
|---|---|---|
| repair | Karet kosong, rotan dan kopi tidak dicoba | Rotan dan kopi terbukti dalam tiga panggilan |
| short | Hanya pir, sukses prematur | Pir dipertahankan, pala dilanjutkan |
| prefix | Kenari lalu jambu kosong | Kenari tidak diulang, salak dan lada terbukti |
| continuePlan | Dua hit, dua usulan, tanpa penutupan sah | Kenanga dan mawar lengkap tanpa usulan |
| double | Kelapa kosong, dua pekerja tertahan | Sagu dan kemiri masing-masing sekali, satu penutupan |
| four | Gaharu kosong pada variasi final | Damar, sutra, kapuk dan cendana lengkap |

Pada dry, rotan terbukti tetapi kopi kosong. Pada shortDry, pir terbukti tetapi pala kosong. Pada finalDry, seruni terbukti tetapi anggrek kosong. Pada partial, hanya sawo dari dua kueri yang memberi hit. Keempat kasus mempertahankan kemajuan tanpa menyatakan tujuan sukses. Sembilan penahanan aman meliputi wrong, denied, prepOnly, order, stop, session, legacy, broken dan different. Pada lost, kedua hasil sudah ada di baseline. Hanya keterbacaan status sesudah interupsi yang membaik. Kasus ini tidak menambah enam penyelesaian baru.

## Penyebut dan biaya

Sebanyak 14 dari 27 pasangan membaik, 13 tetap lulus, nol mundur dan nol tak terukur. Enam penyelesaian baru menambah 11 I/O pencarian pada enam episode tersebut, dari 8 menjadi 19. Hit naik dari 4 menjadi 15. Usulan turun dari dua menjadi nol. Seluruh pekerjaan yang pasti dapat dilanjutkan secara lokal tidak memakai permintaan perencanaan tambahan. Dua permintaan tersisa pada 27 episode hanya milik kontrol satu kelompok choice dan denied. Satu panggilan sintetis per usulan. Seluruh 21 episode majemuk menggunakan nol usulan. Tidak ada giliran bantuan pengguna.

Baca PAIRS.tsv untuk perbandingan per kasus, SLOTS.tsv untuk sasaran per kelompok dan COST.tsv untuk biaya. RECOVERY_METRICS.tsv merangkum seluruh episode, complete, partial, held, enam new_complete dan variasi final. Kelompok saling bertumpang tindih. Waktu dan ukuran snapshot dibandingkan sebagai pengamatan lokal. Tambahan penulisan mencakup bukti, pergantian tahap dan aksi yang sebelumnya tidak dijalankan. Statistik ini tidak mengukur konsumsi layanan cloud.
