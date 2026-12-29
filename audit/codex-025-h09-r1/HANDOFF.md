# WO-ASU-CODEX-025-H09-R1 · Handoff

## Keputusan

Koreksi terverifikasi dalam cakupan R1. Menunggu audit independen. Jangan memulai WO-026. Tidak ada merge, rilis, perubahan V12 atau pemberian izin baru. Kuota CI habis, dua dispatch termasuk semua rerun.

## Jejak keputusan

- 04a81e4 ke b194176 menambah mandat. CI #74 pada 1e2fa9c menyediakan 2.935 identitas dan bukti historis. Pembekuan ffca4a1 dan reproduksi 7e23590 mendahului perubahan aplikasi.
- [CI #75](https://github.com/zuk82/misc-dat-731/actions/runs/52417605411) pada 8a2fd704be3e1712c8f4b2f3ea01d549efcee52e lulus dua emulator namun gagal build. Regresi lokal lulus. Kondisi balapan terpisah ditemukan dan direproduksi. Lihat connection.txt.
- [CI #76](https://github.com/zuk82/misc-dat-731/actions/runs/52421168314) menguji 4b4840a6ed641b9a1523b910eedde84de1e2668c. Perbedaan setelah SHA ini hanya audit dan docs/NEXT_ACTION.md. Untuk HEAD penyerahan lihat SHA pada Draft PR #1 dan DISTRIBUTION.txt di ZIP. Dari checkout saat serah terima jalankan git rev-parse HEAD. Hash commit tidak dapat disertakan di dalam commit yang sama.
- Dua modul lulus 2.938 kasus tanpa gagal atau dilewati. Ringkasan suite identik per byte dengan hasil lokal awal. Identitas lama diverifikasi oleh tools/ci-summary.py. Tiga metode tambahan R1 memuat banyak kontrol. Register 142 + 147, 28 skenario dan sembilan rute tetap merupakan inventaris.

## Batas kepercayaan

[Temuan](findings.tsv) merinci N01–N03 dan F1/F4. Tidak ada klaim keberhasilan universal untuk shell. Evaluasi daftar langkah hanya bersifat saran. Keputusan publikasi memeriksa kembali bukti, izin, tujuan, pemilik dan revisi. Bukti yang tidak lagi sah menahan klaim. Satu pengiriman dan empat pemeriksaan primer pada penghapusan terarah. Pembacaan untuk audit terpisah. Laporan privat tetap diam. Uji permintaan TTS tidak mengukur audio. Keberhasilan proses dan D/E1 memiliki syarat berbeda.

Append melalui adapter Android tidak didukung. Jangan menafsirkan uji generator host sebagai izin atau bukti efek Android. Operasi dengan hasil tidak diketahui perlu observasi baru yang diizinkan dan tidak boleh dikirim ulang otomatis. Melepas monitor tidak membuktikan proses eksternal berhenti.

Uji lokal dengan penulis bersamaan tidak mensimulasikan seluruh kombinasi proses Android dan kegagalan penyimpanan. Belum ada pengujian 24 jam atau perangkat fisik. Ulang penjaga metadata ketika Room berubah. Audit independen perlu meninjau kontensi pembukaan dan batas pemulihan tugas aktif, termasuk kegagalan awal probe yang intermiten. Risiko ini harus ditinjau sebelum mandat berikutnya.

## Bukti CI akhir

Tiga job wajib lulus. Perbandingan CH24 opsional tidak dijalankan. API 29 dengan Termux 0.118.3 lulus terminal-r1, efek berkas, pencabutan, rollback dan upgrade ulang serta empat interupsi tanpa replay. API 33 lulus restart, eksternal dan reboot. Lihat ci76-api29.txt dan ci76-api33.txt. Kompilasi release, instrumen, lint dan APK debug lulus. Lint 0 error dan 278 peringatan, jumlah sama dengan #74. Lokal awal 267 peringatan. Enam ZIP GitHub diunduh dan diperiksa terhadap SHA-256 dan CRC. Lihat evidence-manifest.json dan apk.txt untuk sertifikat debug, versi dan hash. APK hanya untuk pengujian. Jangan hapus data instalasi lama bila sertifikat berbeda.
