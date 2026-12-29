## WO-025-H09-R1 · Validasi terarah lulus, menunggu audit independen

[Handoff](../audit/codex-025-h09-r1/HANDOFF.md) · [Bukti](../audit/codex-025-h09-r1/validation.json) · [CI #76](https://github.com/zuk82/misc-dat-731/actions/runs/52421168314)

Kandidat 4b4840a lulus tiga job wajib, 2.938 uji dan empat interupsi tanpa replay. Kuota 2/2 habis. Append Android tidak didukung. Tinjau kontensi Room dan penundaan pemulihan tugas aktif. Pertahankan V12 milik Owner. Jangan mulai WO-026.

## Riwayat checkpoint

# H09-R1 · checkpoint awal
HEAD b194176 hanya menambah mandat atas 04a81e4. CI 74 lulus pada 1e2fa9c. Tidak ada run aktif. Kuota R1 2 tersisa. Bekukan kontrol lalu jalankan reproduksi sebelum koreksi.

## Ekspektasi
- N01/F1. Satu mutasi dengan bukti sebelum dan sesudah pada target tepat harus lolos validasi planner dan Chat sekali tanpa inspeksi tambahan, termasuk setelah buka ulang. Bukti kosong, salah, usang, sesi atau izin dicabut, sublangkah gagal harus ditahan. Pisahkan panggilan alat, Intent, penerimaan, perubahan target, publikasi, TTS dan D/E1. Bedakan kontrol sintetis dari provider asli.
- N02. Periksa dukungan nyata adapter. Jika tersedia, pertahankan prefix dan verifikasi seluruh hasil prefix + tambahan termasuk bila akhiran sama. Tolak bukti lintas target, perubahan bersamaan, hasil terpotong dan bukti hilang. Pemulihan tidak mengulang tindakan. Mandat baru boleh membuat efek baru.
- N03. Jaga Room 18. Periksa buka ulang, rollback dan upgrade ulang, transaksi gagal, penghapusan dan penggunaan ulang ID. Riwayat lama tidak memperoleh bukti baru.
- F4. Hasil sebelum checkpoint, stop dan callback bersamaan, hasil terlambat dan gagal simpan harus melepaskan monitor tanpa replay. Hitung Intent dan lease. Pertahankan pengujian #74, identitas, batas sesi dan privasi.

Reproduksi pada aplikasi b194176. R1TerminalTest via JUnitCore dan kelas debug H09. Tiga kegagalan di baseline.txt. appendFile menghasilkan Python satu baris dengan karakter terlarang yang ditolak sebelum startService bahkan saat Safe Mode nonaktif. Jangan mengubah pembungkus atau memperluas izin untuk mengaktifkannya. Perbaiki pengumuman kemampuan dan tolak sebelum jurnal. N01 dapat direproduksi pada kuota pemeriksaan nol. N03 terbukti untuk delete lalu insert identitas sama. Kuota 2.

Kandidat awal. Jalur Chat terarah pada kelas debug hasil koreksi mempertahankan satu efek, empat probe dan satu pesan. Tujuh kontrol negatif ditahan. Penolakan append kini sebelum jurnal. Metadata baru tidak diwariskan setelah hapus. Perlu validasi ulang setelah menambah pemeriksaan saat publikasi dan pemulihan aktif. Probe F4 tambahan di luar hitungan CI. Belum dispatch, dua tersisa.

CI #75 diluncurkan setelah cek run aktif dan SHA remote, 52417605411 pada 8a2fd704be3e1712c8f4b2f3ea01d549efcee52e. Satu dispatch tersisa hanya untuk koreksi terbukti. Delapan suite fokus 329 uji lulus pada kandidat awal. Enam metode pada kelas debug kandidat CI lulus termasuk pemulihan setelah rotasi dan perlombaan stop. Regresi terpadu lokal berjalan. Selesaikan hasil CI, verifikasi distribusi dan perbarui draf.

#75 build gagal pada DurableShellTest.atomicStepAcrossConnectionsAndReopen meskipun lokal 2938 lulus, emulator 29/33 lulus. Lihat connection.txt. Pembukaan Room kini menghindari DELETE tanpa yatim dan konversi kesalahan callback mencegah jalur penghapusan AndroidX 2.4. Uji 600 database lulus. Pada satu eksekusi enam probe setelah koreksi database, ReceiptProbe:65 gagal saat job aktif. Ulang identik lulus, penyebab persis intermiten belum diisolasi. Kaitkan token aktif langsung dengan ID tugas untuk menunda pemulihan tugas yang sama tanpa bergantung pada pembacaan jurnal. Gunakan ReceiptProbe.kt R1 menggantikan probe lama saat menguji kandidat kedua.

CI #76 52421168314 pada 4b4840a6ed641b9a1523b910eedde84de1e2668c setelah pemeriksaan remote dan enam probe lulus. Kuota R1 habis 2/2 termasuk rerun. Tanpa dispatch tambahan. Verifikasi hasil dan arsipkan bukti.
