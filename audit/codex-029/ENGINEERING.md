# WO-ASU-CODEX-029 · Revisi 2

**READY_FOR_INDEPENDENT_AUDIT** dalam pilot pencarian terkelola. Sembilan P0 dan dua P1 memenuhi [matriks penerimaan](ACCEPTANCE_MATRIX.tsv). Kontrol T02 3/3 lulus. Tidak ada P1 terbuka di dalam cakupan pengukuran. CH29 merupakan benchmark internal. Audit independen belum dilaksanakan.

## Perubahan yang terukur

Pada pembanding produksi CI #81, permintaan mencari karet atau rotan lalu kopi berhenti setelah karet kosong. Kini hasil rotan memenuhi pilihan pertama, lalu kopi dicari sekali. Jika kopi kosong, tugas tetap parsial. Hasil kenari pada kasus prefix juga dipertahankan ketika jambu kosong dan salak berhasil. Pengganti tidak menghapus kewajiban lada. Tidak ada giliran pengguna atau permintaan model untuk menyusun sisa tersebut.

| Hasil CH29 | CI #81 | Kandidat |
|---|---:|---:|
| Tugas layak selesai mandiri | 8/14 | 14/14 |
| Selesai dan dilaporkan atau dapat dibaca setelah interupsi | 7/14 | 14/14 |
| Episode memenuhi seluruh oracle | 13/27 | 27/27 |
| Klaim penuh pada kontrol yang harus ditahan atau parsial | 5/13 | 0/13 |
| Keberhasilan sah yang dipertahankan | 8/8 | 8/8 |

Dari 27 episode kandidat, 14 selesai mandiri, 0 dibantu, 4 parsial, 9 tertahan aman, 0 gagal dan 0 belum diuji. Ada 13 pemberitahuan penuh dan satu interupsi sesudah CAS. Penerimaan pesan pada interupsi tersebut tidak pasti. Pemilik dapat membaca status tersimpan tanpa aksi ulang. Enam tugas baru tuntas, termasuk satu dari empat variasi akhir. Dari 27 pasangan, 14 membaik, 13 tetap lulus, 0 mundur dan 0 tidak terukur. Lihat [analisis](PAIRED_RESULTS.md), [pasangan](PAIRS.tsv) dan [hasil per sasaran](SLOTS.tsv).

## Implementasi dan biaya

Mandat awal menentukan kelompok wajib, alternatif dan urutan. Checkpoint Room menyimpan kemajuan per kelompok terpisah dari riwayat percobaan. Bukti harus sesuai kueri dan sumber hasil, termasuk row lama. CAS menjaga pengurangan jatah dan hak publikasi. Status terminal, event, metrik, Chat dan ringkasan mengikuti bukti tujuan. Kendali STOP, izin, sesi serta ketidakpastian tetap berlaku.

Untuk 27 episode, I/O pencarian naik dari 48 ke 61, hit tepat dari 30 ke 41 dan penulisan planner dari 318 ke 415. Enam tugas yang baru lengkap menyumbang tambahan 11 panggilan. Usulan perencanaan turun dari 4 ke 2. Seluruh 21 pencarian majemuk tidak memerlukan usulan tambahan. Puncak tambahan kewajiban 1.170/2.048 byte dan riwayat 1.682/4.096 byte termasuk kontrol kapasitas delapan entri. [Biaya per episode](COST.tsv) dan [rancangan](ARCHITECTURE.md) memisahkan kontribusi tersebut.

## Validasi dan batas

[CI #82](https://github.com/zuk82/misc-dat-731/actions/runs/52649008149) lulus pada 006826857f286576187b38fe7f84c0b9ac867965. Dispatch 1/3. Regresi lokal dan CI masing-masing lulus 3.033/3.033, termasuk 2.997 identitas warisan, tanpa skip. Lint CI 0 error dan 279 peringatan, indeks identik dengan CI #81. Debug, kompilasi release, instrumentation, API 29/33, Termux 0.118.3, H09 dan terminal-r1 lulus. Empat dari empat interupsi H09 berakhir tanpa replay.

[APK debug CI](https://github.com/zuk82/misc-dat-731/actions/runs/52649008149/artifacts/18200570113) tersimpan dalam ZIP dengan retensi sampai 2 Januari 2027 pukul 01.04 UTC. Seluruh enam digest artefak, tanda tangan v2, sertifikat dan zipalign terverifikasi. [Regresi](REGRESSION_SUMMARY.md) · [Identitas APK](apk.txt) · [Bukti](evidence-manifest.json) · [Serah terima](HANDOFF.md) · [Draft PR #1](https://github.com/zuk82/misc-dat-731/pull/1)

Pilot baru terbatas pada satu sampai empat sasaran literal. Kontrol lama lima dan delapan kueri lulus. CH29 memakai adapter sintetis dan Room dalam Robolectric. Bukti emulator terpisah. Perangkat fisik, provider cloud nyata dan ketahanan 24 jam belum diuji. [Batas pembuktian](LIMITATIONS.md) menjelaskan metrik dan ruang lingkup. ACC-01 instalasi baru tetap OFF. V12 dan F-10 tetap milik Project Owner. Tidak ada merge atau rilis produksi.
