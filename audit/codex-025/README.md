# WO-025-R3 · Verifikasi Termux selesai

[CI #72 lulus](https://github.com/zuk82/misc-dat-731/actions/runs/52349563277) · [Handoff R3](r3/HANDOFF.md) · [Audit](r3/AUDIT.md) · [Validasi R3](r3/validation.json) · [Status](r3/NEXT_ACTION.md)

Build, API 29 dan API 33 lulus pada eefd4d7. Termux 0.118.3 berhasil melalui H09 termasuk empat interupsi tanpa replay. Kuota tambahan terpakai 1/1. Tidak ada dispatch tersisa. Dokumen di bawah ini dan validation.json di direktori induk adalah catatan historis R2. Bukti terbaru ada di r3/.

---

# aSu Android · WO-025-R2

[Handoff](HANDOFF.md) · [Akar masalah](ROOT_CAUSE_ANALYSIS.md) · [Keputusan A007](architecture-decisions.md) · [Temuan](findings.tsv) · [Validasi](validation.json) · [Tindak lanjut](NEXT_ACTION.md)

**Perubahan utama.** Koordinator lokal mengikat setiap klausa ke objek, sumber nilai, izin dan bukti. Cabang baca bebas tetap bisa maju ketika cabang lain gagal. Koreksi timer menghormati pemilik dan versi. Hasil yang belum pasti menahan pengulangan efek. Laporan profil dan Termux tetap di Chat, sedangkan jawaban aritmetika yang diizinkan masih memicu satu permintaan suara.

## Hasil internal

| Ukuran dan kondisi | Sebelum | Sesudah |
|---|---:|---:|
| Tujuan positif dipahami lengkap | 13/25 | 25/25 |
| Rencana lengkap | 13/25 | 25/25 |
| Tujuan dengan bukti sesuai kontrak lokal | 9/25 | 25/25 |
| Pasangan pada CH25 | 3/12 | 12/12 |
| Cabang bebas saat ada hambatan | 1/2 | 2/2 |
| Kontrol negatif | 4/5 | 5/5 |
| Seluruh kontrak CH25 | 14/32 | 32/32 |
| Operasi tunggal pada matriks | 5/7 | 7/7 |
| Pasangan berurutan pada matriks | 30/42 | 42/42 |
| Kombinasi status tambahan | 2/9 | 9/9 |
| Brief positif pada R1 dan R2 | 78/80 | 80/80 |
| Brief negatif, hanya keputusan routing | 30/30 | 30/30 |

[Protokol](protocol.md) dan [hasil CH25](CH25-results.tsv) membandingkan a49a4cf dengan kandidat. Pada 32 kontrak ada 18 perbaikan, 14 hasil sama dan 0 kemunduran. Hasil nonwaktu per kasus tetap sama saat diukur ulang di R1 dan R2. Lima kontrol negatif mencakup penahanan yang benar. Pada 25 tujuan positif, kasus dengan pertanyaan turun dari 7 menjadi 0 dan dengan langkah tertahan dari 11 menjadi 0. [Matriks](composition.tsv) memakai tujuh operasi pertama yang sama, kedua urutan. Sembilan kombinasi tambahan berasal dari mixed-initial.txt dan mixed-final.tsv. Angka tidak dijumlahkan antarkorpus.

[Brief](brief.tsv) melewati Chat pada sesi uji. Kasus 26 dan 28 menilai penjelasan yang benar saat tidak ada bukti. Kontrol Room tambahan menguji hasil dari hari yang benar, batas hari, hasil UNKNOWN dan kerahasiaan. Sebanyak 30 input negatif hanya menguji routing. Dua kasus diperbaiki setelah hasil R1 dilihat. Ini evaluasi pengembangan internal dengan fixture, tanpa klaim generalisasi independen.

**Integritas.** Contract25Test mendeteksi sasaran, parameter, sumber data, versi, bukti dan jumlah efek yang salah. [Penerima sintetis](transport.tsv) mengukur 0 byte terlarang pada 8 kombinasi penolakan atau pencabutan, serta 296 byte pada 4 transfer yang diizinkan. Uji ini tidak menjamin pemutusan seketika socket aktif. [Konteks memori](memory-relevance.tsv) mencatat 6/6 kontrol sesuai harapan termasuk ketiadaan data tak relevan. Guard profil, kebijakan, ExecutionControl, Emergency Stop, scheduler F02 dan jurnal tetap berlaku.

## Performa koordinasi

[Pengukuran terisolasi](performance.json) · [Skrip](measure-isolated.sh) · [Pengukuran awal](metrics.json)

| Median dari 12 sampel per versi | a49a4cf | bcd3406 |
|---|---:|---:|
| p50 per permintaan | 0,222 ms | 0,151 ms |
| p95 per permintaan | 0,675 ms | 0,415 ms |
| CPU proses per 490 kasus | 480 ms | 280 ms |
| CPU utas penguji per 588 kasus | 206,9 ms | 123,5 ms |
| Alokasi utas per 588 kasus | 56,15 MB | 32,32 MB |
| Puncak RSS proses | 178.160 KiB | 110.118 KiB |

Pengukuran awal saat aktivitas build menunjukkan p95 sekitar 0,506 ke 0,947 ms. Untuk menghindari beban kompilasi, kedua classpath dibangun dahulu. Empat pasang JVM terpisah dengan urutan AB, BA, BA, AB memakai JDK 17, heap 384 MiB dan ActiveProcessorCount 2. Setiap JVM menjalankan Matrix25 empat kali. Putaran pertama untuk pemanasan. Tiap putaran menjalankan 12 kali 49 kasus. Dua lintasan awal dikecualikan dari latensi dan CPU proses. ThreadMXBean mencakup seluruh putaran, termasuk pencatatan. RSS mencakup JVM. Angka adalah median statistik per putaran, bukan persentil gabungan atau estimasi konsumsi energi ponsel. Pengujian menggunakan adapter sintetis. Hasil tidak menunjukkan regresi material pada host ini. Jalur GoalFrame memproyeksikan graf dari klausa dan memakai kembali cakupan payload. Tidak ada refaktor spekulatif atau cache hasil sensor.

## Lingkup yang dipertahankan

[142 penerimaan](../codex-019/acceptance.tsv) · [147 persyaratan pelengkap](../codex-019/blueprint-crosswalk.tsv) · [9 rute](../codex-019/route-matrix.tsv) · [28 H09](../codex-019/H09.tsv) · [tambahan H09](../codex-020/H09.tsv). Ini register historis bertumpang tindih. Mempertahankan register tidak memverifikasi semua rute atau fitur di perangkat. Instalasi baru tetap OFF. V12 khusus Project Owner. Tidak ada perubahan hak, merge, rilis atau layanan berbayar.

## Validasi akhir · PARTIAL

[CI #71](https://github.com/zuk82/misc-dat-731/actions/runs/52344603432) gagal pada persiapan Termux API 29 sebelum pengujian provider. Build Android, 2926/2926 tes dan API 33 lulus. Lint CI 0 error dan 278 peringatan. Perbaikan harness sesudah CI lulus 50 kontrol lokal, belum diuji pada AVD. Bukti Termux #70 tidak dipindahkan ke R2. [Identitas tes](identities.json) · [Verifikasi APK](HANDOFF.md) · [Manifest](evidence-manifest.json) · [Batas verifikasi](NEXT_ACTION.md).
