# WO-ASU-CODEX-027 · READY_FOR_INDEPENDENT_AUDIT

Keputusan ini berlaku untuk batas WO-027 dan memerlukan penerimaan Owner. ACC-01 tetap OFF. V12 milik Owner. Tidak ada merge, force push, rilis atau mandat berikutnya.

## Sumber dan otoritas

[Draft PR #1](https://github.com/zuk82/misc-dat-731/pull/1) · cabang codex/asu-takeover-001. [CI #78](https://github.com/zuk82/misc-dat-731/actions/runs/52511850156) menguji 320b10e252d2b12e2b903644ca8e23ace450519b. Perbedaan dari kandidat lokal cf779d7ad82bca8cd9b9df892e31feea6ab34c5b hanya di audit. Handoff setelah CI hanya mengubah audit dan docs. 1/3 dispatch dipakai. Dua tersisa tidak diperlukan. Job historical opsional tidak dipilih. Tidak ada JUnit skip.

## Hasil dan batas keputusan

- VERIFIED_INTEGRATION · F01. Sebelum perubahan, A/B memakai label rujukan dan D/E memicu timer walau sumber tidak tunggal atau hilang. Setelah perubahan A/B/G menghasilkan nilai tepat, C literal tetap utuh. Empat tujuan positif selesai, tiga kasus ditahan secara benar. Ini berarti 4/7 tujuan lengkap, 4/4 yang memenuhi prasyarat dan 7/7 keputusan sesuai oracle. D dan F tetap menghasilkan 45. Tabel candidate.tsv memuat observasi, bukan hanya putusan JUnit.
- VERIFIED_COMPONENT · F01. Delapan evaluasi batas adapter termasuk kontrol positif. Nol draf dan nol timer pada tujuh mutasi. Identitas lokal mengacu pada observasi dan operasi. Tidak ada penyimpanan permanen nilai baru. Pengujian tidak menjamin seluruh ragam bahasa. Bila rujukan tidak terurai, gunakan bentuk eksplisit dan kutip literal.
- VERIFIED_INTEGRATION · F02. Profil kosong, perubahan metadata umum dan profil baru semula terlihat aktif. Ketiganya kini tetap nonaktif. Pilihan eksplisit bertahan setelah hapus isi. Cabut mengosongkan slot. Uji profil memakai Room dan pembukaan ulang berkas. Tidak ada perubahan skema. Format lama yang ambigu membutuhkan persetujuan ulang.
- VERIFIED_COMPONENT · F10. Invalidasi lama hilang sesudah pembaruan keluarga lain. ID acak per preferensi dan satu baca terkunci menjaga pembaruan independen. Rollback tidak mengembalikan hint gagal pada kontrol I. Batas satu menit tetap berlaku.
- VERIFIED_EMULATOR · API 29. Upgrade dan T40 lulus. Termux 0.118.3, pemeriksaan efek positif/negatif, D/E1, pencabutan dan empat interupsi tanpa replay lulus. Setelah interupsi hasil tetap tidak pasti. Start dingin dan force-stop menghasilkan RESULT_UNKNOWN. Ini bukti penanganan ketidakpastian, bukan penyelesaian dua perintah.
- VERIFIED_EMULATOR · API 33. Restart, otorisasi lintas aplikasi, reboot dan strategi dua keluarga lulus. Uji strategi setelah kematian proses memakai masukan sintetis dan pergeseran waktu untuk kedaluwarsa. Seluruh rangkaian Chat CH27 diukur terpisah di Robolectric.
- NOT_VERIFIED · Perangkat fisik, cloud nyata, kesinambungan 24 jam, penghematan energi, kuantil stabil dan kesetaraan bytecode tidak diklaim.

## Regresi dan artefak

Lokal dan CI lulus 2951 uji, 306 suite, 2944 identitas warisan. Ringkasan suite identik per byte. Lint lokal 0/268, CI 0/279, sama dengan baseline CI. Peringatan compiler baru pada fixture mencakup simulasi baterai memakai sendStickyBroadcast dan inisialisasi redundan. Tidak ada perubahan broadcast produksi. Build release hanya kompilasi Kotlin.

Gunakan APK debug CI. Identitas paket dan SDK sama dengan APK lokal. Keduanya lolos apksigner v2 dan zipalign 4. Kunci debug berbeda sehingga tidak menjamin instalasi pembaruan langsung. Daftar 16.488 kelas sama, 10 entri DEX berbeda. Jangan hapus data pengguna demi memasang APK. Lihat ci-apk.json, local-apk.json dan dex-comparison.json. Enam ZIP diperiksa SHA-256 serta CRC. ID, retensi dan digest ada di ci-52511850156.json. Simpan salinan unduhan sebelum kedaluwarsa.

## Biaya dan pemulihan

Sepuluh pasangan per kondisi, setelah pemanasan. Sumber gagal menghasilkan 10 vs 20 probe dengan median 0,914 vs 0,087 ms. Sumber pulih 10 vs 10 dengan median 1,258 vs 0,074 ms. Penghematan probe tidak menjamin penghematan waktu. Rincian ada di cost.tsv dan README.md. Tidak ada panggilan berbayar.

Untuk berhenti menggunakan strategi, jalankan /strategi nonaktif di profil terkait. Untuk rollback kode, evaluasi 0e5e998 pada cabang terisolasi setelah pencabutan. Jangan membuka profil aktif dengan versi lama yang dapat mengasumsikan izin. Jangan ulangi tindakan tak pasti. Tidak ada downgrade Room. Reproduksi dan jejak revisi ada di README.md.
