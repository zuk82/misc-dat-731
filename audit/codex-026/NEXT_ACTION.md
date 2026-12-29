# WO-026 · checkpoint awal
Cabang codex/asu-takeover-001, basis 177086c. CI terakhir #76 hijau, sisa WO-026 2/2. Rekam baseline CH26 sebelum produksi. Lanjutkan strategi baca, pemulihan, regresi, lalu satu kandidat CI. H09-R1 diterima dalam cakupan uji. A008 belum dimulai.
Baseline 6d8143f: CH26 7/11, D1 B2 D2 D3 gagal. Lanjutkan perubahan produksi. Sisa 2/2.

Percobaan pertama CH26 setelah integrasi awal 9/11, B2 dan D2 masih mengulang primer. Hasil disimpan di first.tsv. Kandidat berikut memakai pengikat proses jika BOOT_COUNT tidak tersedia, membuang alternatif gagal dan menambah uji kontrol. Persiapan receiver Termux dapat dibangun ulang sekali sebelum IPC. Perlu validasi terarah, regresi dan build, lalu cek SHA dan CI. Belum ada dispatch WO-026, sisa 2/2.

Checkpoint terarah lokal 7fcde11 dengan perangkat uji restart yang diperluas. CH26 11/11 dan kompilasi instrumentasi lulus. Regresi dua modul serta lint dan build berikutnya. Belum ada dispatch, sisa 2/2.

Regresi 1eb4f8e mengungkap H16–H18 pada kontrak CH24. Koreksi membaca penanda updated_at Room yang sudah ada. Izin awal tanpa tindakan pemilik hanya memberi cooldown satu Chat. Periksa kembali CH24, CH26, build dan dua modul dengan SHA ini. CI 0/2 terpakai.
