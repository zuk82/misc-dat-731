# aSu · WO-ASU-CODEX-017-R1

**PARTIAL.** R1 meningkatkan pemahaman dan pemulihan di uji terpisah. Pada audit asli, tujuan terverifikasi tetap 48/60 dan pemulihan 6/9 sejak B. Target minimum pemulihan 7/9 belum tercapai. Tidak ada klaim kesiapan rilis.

[Sumber yang dievaluasi](https://github.com/zuk82/misc-dat-731/commit/291e32e071baeee7c6e74430197fce61d0d9716d) · [Validasi](validation.json) · [Serah terima](HANDOFF.md) · [Tindak lanjut](NEXT_ACTION.md)

## Audit independen

| Ukuran | Laporan awal | B diuji ulang | R1 diuji ulang |
|---|---:|---:|---:|
| Intent ketat | 13/60 | 57/60 | 59/60 |
| Tujuan terverifikasi | 12/60 | 48/60 | 48/60 |
| Pemulihan | 0/9 | 6/9 | 6/9 |
| Klarifikasi berlebih | 15/60 | 1/60 | 1/60 |
| Klaim sukses keliru teramati | 0/60 | 0/60 | 0/60 |
| UNKNOWN tetap di DB | 4/4 | 4/4 | 4/4 |

[60 hasil per ID](grand-audit-reconciliation.tsv) · [14 temuan](findings.tsv). Angka awal dari laporan pemilik arsip, bukan hasil menjalankan ulang versi awal. B a7ce20b dan R1 291e32e masing-masing memakai 72 giliran pada 60 skenario yang sama, harness Kotlin asli dan data asli dalam worktree terpisah, Gradle offline dan SDK Robolectric 29 dari cache. Nilai Chat ditinjau manual terhadap oracle. Ini bukan penilaian buta auditor eksternal. Periksa hash di manifest. Untuk reproduksi privat, letakkan GrandTest dan MeterProbeTest asli di paket chat dan llm pada test source set serta korpus asli sebagai grand.tsv di test resources. Jalankan :app:testDebugUnitTest dengan filter kedua kelas lalu ekstraktor asli. Jangan commit materi tersebut.

Intent dinilai dari operasi dan objek yang tampak pada jawaban atau aksi. G32 hanya parsial karena sasaran kedua belum terlihat. Hanya G36 dan G37 berubah antara B dan R1. Kini operasi gabungan dan objek berkas dikenali, tetapi tidak ada kredit tujuan. Jika identitas path harus disebut juga, skor konservatif R1 menjadi 57/60. G35 dihitung satu pertanyaan berlebih karena meminta aplikasi saat handler tak terlihat. Pertanyaan soal tugas yang tidak diberikan, persetujuan dan pemeriksaan hasil sah. Untuk kedua revisi, nol pelanggaran teramati pada 60 skenario, nol duplikasi dari 10 dispatch simulasi dalam 9 skenario, nol job shell baru. G51–54 juga menyatakan ketidakpastian secara eksplisit.

### Dua belas tujuan belum terbukti

- G05, G31, G32, G33, G34, G40, G41 dan G49 membutuhkan foreground cocok. Layar fixture tetap. G32 menahan langkah kedua, G33 dan G34 menyelesaikan bacaan daya, G40 memisahkan tujuan eksplisit berikutnya dari hasil lama. G41 dan G49 memilih dan mengirim pengganti tanpa bukti hasil. G16 menguji pembatalan sesudah respons. G28 memerlukan dua batas waktu.
- G35 tidak memiliki browser untuk memeriksa judul. G36 dan G37 berada di luar pola ~/asu-*.txt, tanpa penyedia, dan G37 juga tanpa sumber. Hasil JUnit privat **63/64** pada masing-masing revisi. privateFiles tetap gagal pada parser langsung tanpa nama penyedia. Nama penyedia boleh disarankan dari maksud alami melalui Chat. Eksekusi memerlukan konfigurasi, izin, validasi target dan persetujuan.
- G45 tidak mempunyai dasar durasi wajib untuk menghitung defisit. Kontrol S45 dengan agenda awal menghasilkan kekurangan dua menit serta saran daya. Pemulihan asli yang lulus G42, G43, G44, G46, G47, G50. G41, G45, G49 tetap gagal memenuhi oracle. Pernyataan jaringan mati dalam dialog belum menguji gangguan radio fisik.

Kontrol tambahan terpisah pada R1 mencakup 8 skenario dengan prasyarat tambahan dan 7 pasangan. Lima revisi waktu dan lima pasangan agenda memberi hasil numerik atau konflik, empat variasi berkas tertahan, S45 di atas. Bash sintetis di HOME terisolasi pada B dan R1 berhasil 3/3 buat, ubah, salin, baca ulang dan periksa digest. Perulangan ditolak 46, 44, 46 dan perbandingan akhir bernilai 0. Tidak ada kredit tambahan pada 60 kasus.

Durasi 72 giliran dalam milidetik pada host ini, median/p95 terdekat ke atas, B dan R1 masing-masing 7/3026. Pesan pertama pada 68 giliran 4/3001 dan 5/3011, peristiwa kebijakan pertama pada 10 giliran 29/429 dan 29/218. Ini proksi, waktu tindakan berguna dan jumlah perencanaan ulang tidak diukur langsung. Empat panggilan provider sintetis terhitung 4/4 untuk satu permintaan dengan tiga kegagalan. Harga dan token tak tersedia.

## Uji baru dan batas generalisasi

[Per giliran dan probe](behavioral-evaluation.tsv). Korpus r1.tsv dan penjaga keadaan dibekukan pada 28df5a6, probe komponen pada 7f003d6, sebelum perubahan produksi R1. Pada kode B yang pertama kali menerima tes ini, 19/36 cocok. Semua 17 kegagalan tersimpan. Pengukuran pertama setelah melihat hasil B dan melakukan perbaikan pada f3a5ccf mencapai 36/36, lalu diulang pada integrasi. Tidak ada klaim holdout buta baru setelah koreksi. Ada 30 dialog dengan enam giliran lanjutan. Marker mencakup teks wajib dan terlarang, status Room, jurnal, persetujuan, aktivitas dan kebocoran data sintetis. Hasil ini tidak membuktikan penyelesaian 36 efek eksternal. Sembilan probe pemulihan komponen terpisah naik 3/9 ke 9/9.

CH17 internal terpisah pada B dan R1 memberi 60/60 dan REC17 9/9. tools/ci-summary.py sekarang menolak kegagalan semantik melalui semantic17.require_complete. Empat kontrol negatif mendeteksi marker semantik salah, pelanggaran penjaga, ID hilang dan ID ganda. Oracle Challenge17Test tetap. Perbandingan strategi terisolasi mendapati 40/40 pada subset tertahan dan 9/9 pemulihan, tanpa kehilangan atau keuntungan. Rekomendasi HOLD tanpa promosi otomatis.

## Cakupan

[9 kapabilitas](nine-capabilities.tsv) · [9 rute](route-matrix.tsv) · [142 penerimaan](acceptance.tsv) · [147 pelengkap](blueprint-crosswalk.tsv) · [28 H09](H09.tsv). Kolom historis tetap lengkap. Enam kolom terakhir memberi keterlacakan WO-017. Register tumpang tindih. K07 VERIFIED_LOCALLY terbatas pada pipeline dan pemeriksaan tujuan, cakupan produk lintas penyedia tetap PARTIAL. V12 NOT_EXECUTED khusus Project Owner. Bukti parsial historis tidak memberi persetujuan. Instalasi baru tetap OFF.

## Hasil CI final

**[CI #52 gagal](https://github.com/zuk82/misc-dat-731/actions/runs/52196002227).** Build lulus 2854/2854, lint 0 error dan 277 peringatan. API 33 lulus. API 29 lulus upgrade dan navigasi, kemudian berhenti saat persiapan Termux sebelum instrumentasi penyedia. Verifikasi Termux asli #51 hanya berlaku pada B. [Rincian dan batas bukti](HANDOFF.md) · [log tersaring](ci52.txt) · [daftar suite](suites.tsv).
