# WO-022 · Dari tujuan ke hasil teramati

[Handoff](HANDOFF.md) · [Tindakan berikut](NEXT_ACTION.md) · [Keputusan teknis](architecture-decisions.md) · [Batas perangkat](device-capabilities.tsv) · [Temuan](findings.tsv)

Sumber [e46c19f](https://github.com/zuk82/misc-dat-731/commit/e46c19f1a9325f8063e84d251fd199f62a7bb4f9). [CI #63](https://github.com/zuk82/misc-dat-731/actions/runs/52262126903) lulus 3/3 pada kandidat awal 7908ef1 dengan 2.888 tes. [CI #64](https://github.com/zuk82/misc-dat-731/actions/runs/52264678690) menguji koreksi larangan, isolasi recovery dan pembacaan baterai bersama volume. Cabang kerja tetap draft.

## Perubahan terukur

[Protokol beku](protocol.md) · [Reproduksi](reproduce.md) · [Semua hasil](CH22-results.tsv) · [Penyelesaian](task-completion.tsv) · [Recovery](recovery.tsv)

| Kontrak pengembangan | WO-021 | WO-022 |
|---|---:|---:|
| Frame lengkap dan rencana berurutan | 25/54 | 54/54 |
| Penyelesaian lokal terkontrol termasuk recovery | 15/26 | 26/26 |
| Recovery | 7/10 | 10/10 |
| Pembatasan dengan frame dan hasil sesuai | 8/10 | 10/10 |
| Frame yang membutuhkan perangkat atau jadwal aktif | 2/18 | 18/18 |

Uji ini mengukur jalur GoalFrame dan Countdown. Frame kosong pada baseline tidak membuktikan kegagalan seluruh Chat. Sebanyak 18 skenario D tetap di denominator pemahaman. Skor D hanya mengukur representasi tujuan. Angka 26/26 mencakup draf, perhitungan, timer Chat dan langkah yang memang harus ditahan. Tidak ada klaim generalisasi atau tingkat keberhasilan di perangkat fisik.

## Contoh perilaku

- “Hitung 7 bagi 0 lalu pasang timer 1 menit. Catat cek” menahan timer dan tetap membuat draf.
- “Jangan turunkan volume, kecilkan volume media” tidak mengirim mutasi audio. Arah sebaliknya tetap dapat diizinkan.
- “Cek baterai dan cek volume media” membaca dua kondisi tanpa urutan efek samping. Chat menyajikan hasil sesuai urutan permintaan.
- “Pasang timer persisten 7 menit” dan “ingatkan saya jam 08:30” menggunakan dua slot. “Batalkan pengingat” tidak menghapus timer.

Pengingat hanya memuat waktu. Timer Chat biasa tetap sementara. Intent Jam dan panel Wi-Fi belum menjadi bukti hasil akhir. Tidak ada pengakuan VERIFIED_REAL_24H.

## Validasi lokal di checkout bersih

Pada e46c19f, Gradle menyelesaikan 149 tugas termasuk APK debug bertanda tangan v2, kompilasi release, kompilasi instrumentation dan lint (0 error, 266 peringatan). Dua modul lulus 2.891 tes, termasuk 2.877 identitas lama, tanpa gagal, error atau skip. CH21 tetap 60/60. [Dua puluh giliran Chat per API](chat-turns.tsv) memeriksa balasan, TTS, riwayat dan efek terkontrol. Median waktu balasan 4,34 ms pada Robolectric API 29 dan 1,77 ms pada API 33. Angka ini tidak mewakili kecepatan ponsel.

[Probe tambahan](projection.tsv) mencakup 36 kasus E/R/H. Pada baseline 6 kasus tidak masuk frame dan 7 kasus menahan langkah wajib. Keduanya menjadi nol. Dalam kedua versi tidak ada pertanyaan tambahan bertanda tanya, VERIFIED pada slot yang seharusnya ditahan atau tanda percobaan pada slot terlarang. Probe ini tidak mendeteksi semua bentuk klaim palsu di luar jalur lokal. [Waktu masuk operasi timer](timer-entry.tsv) pada 9 kasus sepadan memiliki median 0,308 ms sebelum dan 0,255 ms sesudah. Batas pengukuran adalah pembacaan pertama clock sintetis, sebelum mutasi. Ini bukan pengukuran waktu munculnya efek fisik.

## Bukti CI final

[CI #64](https://github.com/zuk82/misc-dat-731/actions/runs/52264678690) lulus 3/3. Ringkasan suite identik dengan hasil lokal. Lint CI mencatat 0 error dan 277 peringatan. Seluruh lima arsip cocok dengan digest GitHub. APK CI lolos verifikasi v2. Emulator API 29 dan 33 lulus job restart. [Termux 0.118.3](h09.txt) pada API 29 melewati [empat gangguan](h09-interrupt.txt) tanpa replay. Hasil eksternal tetap RESULT_UNKNOWN. Bukti ini tidak mencakup perangkat fisik, penggunaan nyata 24 jam atau penerimaan pemilik.

[Validasi](validation.json) · [Manifest artefak dan masa simpan](evidence_manifest.json) · [Checksum](SHA256SUMS.txt) · [Ringkasan lokal](local-summary.txt)
