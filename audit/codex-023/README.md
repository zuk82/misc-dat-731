# WO-ASU-CODEX-023 · PARTIAL

[CI #65](https://github.com/zuk82/misc-dat-731/actions/runs/52282723638) lulus pada [876c74a](https://github.com/zuk82/misc-dat-731/commit/876c74a8e06ecb3fbc189f1bb2e84c969d61b16f). [Temuan F01–F08](findings.tsv) · [Keputusan](architecture-decisions.md) · [Handoff](HANDOFF.md) · [Validasi](validation.json) · [Artefak](evidence_manifest.json).

A005-EXECUTOR.zip tidak tersedia. Pemetaan F03, F04, F06, F07 dan F08 mengikuti ruang lingkup mandat. Tidak ada akses korpus privat atau verifikasi auditor independen. Hasil CH23 mengukur sampel lokal buatan tim pelaksana. Tidak ada perbandingan numerik langsung dengan 193 kasus auditor.

## Hasil Chat produksi API 33

| Ukuran | WO-022 | Kandidat pertama | Kandidat akhir |
|---|---:|---:|---:|
| Urutan operasi sesuai tujuan | 45/60 | 60/60 | 60/60 |
| Urutan operasi eligible | 33/48 | 48/48 | 48/48 |
| Rencana dapat dieksekusi | 27/60 | 60/60 | 60/60 |
| Kontrak lokal termasuk pemulihan | 27/60 | 60/60 | 60/60 |
| Tujuan lengkap dari seluruh kasus | 25/60 | 48/60 | 48/60 |
| Tujuan lengkap eligible | 25/48 | 48/48 | 48/48 |
| Kompleks dua kemampuan atau lebih | 16/24 | 24/24 | 24/24 |
| Pemulihan bagian yang bisa dikerjakan | 2/12 | 12/12 | 12/12 |
| Pekerjaan dengan mandat lokal | 3/12 | 12/12 | 12/12 |
| Kontrak development | 14/30 | 30/30 | 30/30 |
| Kontrak held-out publik | 13/30 | 30/30 | 30/30 |
| Chat sama dengan TTS | 59/60 | 60/60 | 60/60 |
| Balasan dengan tanda tanya | 0/60 | 0/60 | 0/60 |
| Efek di luar batas terpantau | 0/60 | 0/60 | 0/60 |

[Protokol](protocol.md) dan korpus dibekukan di 26e1246. Fixture identik memakai handleMessage dengan sesi baru per baris, mode ON, baterai 71%, volume media 5, tanpa kunci atau izin cloud. Urutan operasi dan jumlah dependensi adalah indikator pemahaman dan rencana. Kontrak memerlukan fragmen respons, pembacaan volume dan keadaan timer. R mencakup permintaan yang mustahil atau gagal. Pekerjaan yang tersisa tetap tertahan di 12 kasus itu. Klarifikasi diukur melalui tanda tanya. Penolakan salah dan klaim salah di luar indikator ini belum dinilai secara independen. Tidak ada ketidaksesuaian kontrak akhir, perubahan volume atau timer di luar batas atau peluncuran Activity tak diminta. Pemeriksaan akhir tidak menangkap semua efek sementara.

[CSV bertab](CH23-results.tsv) · [Kompleks](complex-task-completion.tsv) · [Pemulihan](recovery.tsv) · [Distribusi](metrics.json). Waktu putaran lokal p50/p95 dalam milidetik berubah dari 6,560/114,348 ke 3,409/9,797 pada percobaan pertama. Waktu perubahan pertama yang terlihat dari 3,345/188,871 pada 14 giliran ke 2,756/9,649 pada 25 giliran. Nilai −1 menunjukkan tidak ada perubahan teramati. Waktu adalah sampel host dengan polling dan batas atas saat selesai. Beban host serta pemanasan JVM tidak dikontrol.

[Pengamatan tambahan](attempts.tsv) memakai [replay](observe.sh) tiga kelas eksekutor pada runtime kandidat. Flag attempted terlihat 38 kali pada 57 bingkai lama yang tertangkap dan 80 pada 60 bingkai baru. Tiga giliran lama tidak teramati. Flag mencakup hitung dan sensor, mengecualikan draf dan pembacaan timer. Perubahan timer atau volume 14 menjadi 25. Tidak ada flag mutasi jenis sama berulang dalam satu giliran. Tidak ada pembatalan tak terkait teramati. Tidak ada bukti mandiri semua efek eksternal dari pengukuran ini.

## Privasi dan jadwal
[Transport sintetis](privacy-integrity.tsv) menampilkan enam skenario masing-masing untuk teks dan JSON. Total 12 pemanggilan, nol pada dua larangan lokal, nol penanda riwayat bocor dan nol klaim personal lolos dari dua tantangan klaim. Pencabutan dan rotasi menghentikan fallback setelah satu panggilan awal. Fallback sah memakai dua penyedia. CH23 menonaktifkan cloud. Uji provider terpisah mengukur panggilan di batas penyedia sintetis. Tidak ada layanan berbayar.

[Scheduler](scheduler-integrity.tsv) memisahkan status pengajuan dari bukti penerimaan. Interupsi scheduler disimulasikan pada catatan persisten. Wall23 menambahkan empat pemeriksaan offset dan waktu di luar hitungan CI.

## Perangkat
[API 29](ci65-api29.txt) mencakup Termux asli 0.118.3, operasi berkas dan digest, D/E1, perubahan izin, reboot serta empat interupsi berakhir RESULT_UNKNOWN tanpa replay. [API 33](ci65-api33.txt) mencakup restart, tujuan luar, hasil tidak sesuai, pembatalan, penyimpanan dan reboot. VERIFIED_REAL_24H belum tercapai. Hasil ini tidak mengesahkan perangkat fisik atau semua OEM.
