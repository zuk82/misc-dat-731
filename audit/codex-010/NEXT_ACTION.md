# WO-010 • checkpoint final CI

Sumber `d5bafbdc92c2f1e228230a12af9aae1d3b423d37`. [Run 35](https://github.com/zuk82/misc-dat-731/actions/runs/52092202657). **3/3 dispatch terpakai.** Draft #1, OFF dan V12 tetap. Jangan ulangi CI.

1bc48e7 menutup WO-009, a6d20e3 menambah telaah pekerjaan, 7697ac7 menambah pemeriksaan Termux serta F04, F05 dan T40. [Run 33](https://github.com/zuk82/misc-dat-731/actions/runs/52088788193) gagal sebelum reboot dan perintah Termux. 4df5693 memperbaiki namespace tugas setelah Stop, prasyarat terminal dan penahanan permintaan tanpa sasaran. Uji lokal lulus 2.759 kasus, 78/78 evaluasi baru dan 30 negatif Chat lengkap.

[Run 34](https://github.com/zuk82/misc-dat-731/actions/runs/52090457985) lulus build, API 33 termasuk reboot dan F04. API 29 lolos T40, navigasi dan ProviderDeviceTest (Chat, proses tanpa output, exit 1 dan digest independen). Job gagal saat mencari teks dumpsys sesudah pm revoke. d5bafbd menguji izin langsung dari UID aplikasi, jurnal stabil dan dua digest di Chat. Kode produksi sama dengan 4df5693.

## Urutan lanjutan

1. API 29 dan 33 #35 lulus. Baca [validasi](validation.json) dan [handoff](HANDOFF.md). Lakukan tinjauan independen atas penghentian rantai, cakupan riwayat, pembatasan target dan pembuktian digest. Tambah korpus eksternal buta dengan perubahan profil, provider gagal dan koreksi bahasa di luar pola.
2. Pisahkan biaya data Room dan startup dengan urutan berimbang, awasi kenaikan PSS. Minta status COLD dan MainActivity sebelum menghitung setiap sampel. Jalankan tekanan RAM, beban panjang dan biaya idle.
3. Pada lingkungan terisolasi, uji H09 saat proses mati dan izin berubah di tengah kerja, callback terlambat serta bukti target sebelum D/E1. Lanjutkan F04 dengan layanan jaringan terkontrol, I24 lintas penyedia dan I38 penulis bersamaan. Uji target ketiga, interupsi suara, Vision serta privasi tangkapan dengan izin yang sah.
4. Tuntaskan CP-08–12 sebelum audit CP-13. Ikuti perbaikan CP-14, audit ulang CP-15 dan verifikasi pra-perangkat CP-16. Pemilik menetapkan ACC-01. Jalankan CP-17 di perangkat terisolasi, CP-18 oleh penerima independen dan CP-19 hanya dengan persetujuan rilis eksplisit. Jangan gabungkan PR ini selama gate terbuka.
