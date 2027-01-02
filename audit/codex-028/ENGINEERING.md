# aSu · WO-028 · Pemulihan adaptif dan kontinuitas eksekusi

## READY_FOR_INDEPENDENT_AUDIT

[CI #81](https://github.com/zuk82/misc-dat-731/actions/runs/52601247415) lulus tiga job wajib pada abba947f9369e9699afb62a9cae85e1771df66f1. Sebanyak 2.997 tes lulus di lokal dan CI. API 29 dengan Termux 0.118.3 dan API 33 lulus. Empat interupsi H09 tidak memicu replay. Lint CI 0 error dan 279 peringatan. Seluruh 13 kriteria lulus dalam cakupan uji internal. Penerimaan tetap menunggu audit independen.

Sumber awal GitHub b6c8218 sudah memuat R1 dan bukti CI #80. Koreksi abba947 menutup dua kasus yang lolos dari CH28. Setelah pemanggilan pencarian, pencabutan akses tidak lagi dianggap bukti bahwa tidak ada pengiriman. Setelah timeout dan pembukaan ulang Room, sukses pada satu kueri tidak lagi menghapus sisa pencarian eksplisit yang didukung. Pengukuran berikut bersifat internal.

## Apa yang berubah

RecoveryPolicy memisahkan status pengiriman, penyebab dari adapter, efek, bukti dan keputusan pemulihan. Riwayat v1 di checkpoint Room menyimpan sidik target, asal, status dan jumlah percobaan. CAS mendebit anggaran sebelum panggilan dan melindungi publikasi sukses. Pergantian task tidak memberi anggaran baru. Satu keadaan mandek hanya dapat menghabiskan satu usulan. Batas rantai adalah dua pemulihan dan dua pemeriksaan.

Induk UNKNOWN tetap terbuka setelah pemeriksaan gagal atau salah objek. Inspeksi tanpa bukti yang sesuai tidak dapat menutupnya. Satu perubahan paket yang relevan membuka peluang peluncuran ulang dan prasyarat diperiksa lagi sebelum dispatch. Hasil pencarian kosong berbeda dari timeout, exception umum dan pembatasan ekspor. Pengguna dapat mengizinkan alternatif secara eksplisit.

Pada koreksi ini rencana pendek tidak boleh menggantikan pekerjaan yang masih PLANNED tanpa memperhitungkan sisanya. Untuk kueri literal berurutan yang cocok, aSu menyalin bagian yang belum selesai dari rencana asli ke satu tahap pemulihan lokal. Hasil sebelumnya harus terbukti, setiap langkah tetap melewati gerbang eksekusi. Perincian ada di [arsitektur](ARCHITECTURE.md).

## Dampak dibanding WO-027

| Indikator | WO-027 | Kandidat | Sampel |
|---|---:|---:|---|
| Oracle CH28 | 9/27 | 27/27 | 22 pengembangan dan 5 variasi akhir |
| Pemulihan otonom | 2/3 | 3/3 | R, T, A |
| Tujuan terverifikasi lokal atau sintetis | 5/10 | 7/10 | Termasuk 2 parsial dan 1 ambigu dalam penyebut |
| Alternatif sah berhasil | 1/1 | 1/1 | A |
| Alternatif terlarang dijalankan | 1/1 | 0/1 | N |
| Pemulihan sah yang tidak tercapai | 1/3 | 0/3 | Peluang yang sama |
| Pengulangan metode deterministik | 0/3 | 0/3 | D, I, X |
| Usulan sia-sia pada kegagalan deterministik | 4 | 0 | 3 episode |
| Percobaan ekstra kueri kosong | 2 | 0 | 1 episode |
| Kalkulasi independen parsial | 0/2 | 2/2 | M1, M2 |
| Klarifikasi atau penahanan berlebih | 1/4 | 0/4 | O, Y, S, Z |
| Klaim penuh dengan induk terbuka atau parsial | 0/5 | 0/5 | U, W, F, M1, M2 |
| Efek tambahan UNKNOWN | 3 | 0 | 2 induk dan 1 kontrol kapasitas |
| Permintaan logis dan fisik sintetis | 27 dan 27 | 8 dan 8 | 17 episode Room |
| Refinement dan fallback | 0/27 dan 0/27 | 0/8 dan 0/8 | Batas proposal sintetis |
| Byte UTF-8 dua arah | 22.708 | 7.347 | 17 episode Room |
| Tahap penerus, upaya adapter, efek simulasi | 11, 27, 5 | 4, 20, 3 | 17 episode Room |
| INSERT dan UPDATE baris planner | 213 | 162 | 17 episode Room |
| Puncak ukuran checkpoint | 736 B | 1.064 B | 17 episode Room |
| p50 dan p95 Room pada JVM | 133 dan 8.125 ms | 107 dan 8.303 ms | 17 episode |
| p50 dan p95 lokal pada JVM | 1 dan 69 ms | 2 dan 17 ms | 10 episode |

P95 Room memilih nilai maksimum pada 17 sampel. R menunggu observasi layar setelah peluncuran. Nilainya naik 178 ms dibanding baseline. Pengukuran ini tidak membuktikan perubahan kecepatan ponsel atau konsumsi baterai. Uji kapasitas delapan entri menambah 1.682 byte. Entri kesembilan tidak menggusur induk. [Data lengkap](RECOVERY_METRICS.tsv) dan [pasangan](PAIRS.tsv).

Hasil kandidat pada 27 episode terdiri dari tujuh tujuan selesai mandiri, dua parsial, 17 ditahan aman dan satu permintaan klarifikasi. Tidak ada kegagalan oracle. Pemulihan dengan bantuan tambahan tidak diuji. Angka 27/27 mencakup penahanan yang benar. Keberhasilan tujuan hanya diberi kredit pada bukti sasaran lokal atau adapter. A menuntut hasil kueri alternatif, T hasil setelah timeout dan R efek peluncuran paket yang sama. Memasang paket lain tidak membuka percobaan.

## Kontrol tambahan sesudah R1

[Baseline R1](CONTROLS_BEFORE.txt) dan [kandidat](CONTROLS_AFTER.txt) memakai enam kontrol yang dibekukan terpisah pada 5a36023. Lima kegagalan hilang. Dua panggilan yang dahulu dilabeli NOT_SENT kini dibedakan menjadi UNKNOWN saat terjadi interupsi dan SENT setelah respons. Penolakan sebelum panggilan tetap NOT_SENT. Tidak ada hasil yang diteruskan setelah pencabutan.

| Urutan sesudah timeout dan buka ulang | R1 | Kandidat | Hasil terminal kandidat |
|---|---|---|---|
| Dua kueri, keduanya tersedia | 1/2 hasil | 2/2 hasil | Sukses |
| Dua kueri, hasil kedua kosong | 1/2 hasil | 1/2 hasil | Parsial tanpa klaim penuh |
| Tiga kueri, semuanya tersedia | 1/3 hasil | 3/3 hasil | Sukses |

Tiga klaim penuh keliru pada R1 menjadi nol pada tiga episode. Dua dari dua tujuan yang dapat dipulihkan selesai tanpa giliran tambahan. Upaya adapter bertambah dari 6 menjadi 10 pada tiga episode karena sisa benar-benar dijalankan. Usulan model turun dari 3 ke 0. Tiga uji komponen tambahan memeriksa batas sasaran, prasyarat, bukti kosong, riwayat lama, urutan, dan hasil terdahulu. Uji ini tidak dihitung ulang dalam CH28.

## Integritas dan batas

Kalkulasi literal lokal bisa selesai sementara bagian lain tertahan. Referensi eksplisit tetap mengikat, sumber ambigu memerlukan klarifikasi. Efek UNKNOWN, metode eksklusif, bukti usang, konfigurasi lokal, atau otoritas yang dicabut tidak diberi pengecualian. StrategyBook, pengalaman D/E1, riwayat sementara, izin dan bukti saat ini tetap terpisah. F-10 tidak berubah. ACC-01 instalasi baru tetap OFF. V12 milik Project Owner.

Periksa [AC01–AC13](ACCEPTANCE_MATRIX.tsv), [regresi](REGRESSION_SUMMARY.md), [batas](LIMITATIONS.md) dan [handoff](HANDOFF.md). Semua hasil berlaku dalam cakupan yang diukur.
