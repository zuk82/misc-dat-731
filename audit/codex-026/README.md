# aSu · WO-026

Mulai dari [handoff](HANDOFF.md) dan [validasi](validation.json). [Mandat](../../docs/work-orders/WO-ASU-CODEX-026.md) berasal dari 177086c. [Protokol](protocol.md) dan pengujian CH26 dibekukan sebelum perubahan aplikasi.

## Menggunakan strategi di Chat

Pada instalasi baru, mode awal tetap OFF. Nilai bawaan memori hanya memberi konteks sementara satu Chat. Persistensi memerlukan memori aktif yang telah dipilih melalui pengaturan atau perintah `/strategi aktif` dengan izin memori yang berlaku.

- Ketik `/strategi status` untuk melihat versi, metode dasar dan alasan preferensi sementara. Untuk baterai, PROPERTY memakai BatteryManager dan BROADCAST memakai status baterai Android terbaru. STAT dan FILE memeriksa ruang tersedia bagi aplikasi pada volume data internal yang sama. Nilai MiB dibulatkan ke bawah.
- `/strategi nonaktif` dan `/strategi cabut` mengosongkan dua versi dan mematikan pembelajaran ini. `/strategi aktif` memerlukan izin memori yang masih berlaku. `/strategi hapus` mengosongkan dua versi tanpa mengganti sakelar.
- `/strategi pulihkan` menggunakan satu versi preferensi terdahulu yang masih sah dalam cakupan sama. Waktu awal tetap berlaku. Setiap pembacaan memerlukan otorisasi dan data baru. Kontrol ini mencakup preferensi persisten untuk baterai dan penyimpanan. Kontrol memori global dan bukti peluncuran tetap terpisah.
- Contoh uji manual pada profil uji dengan sesi aktif dan mode ON adalah `Berapa ruang kosong internal?` dan `Cek baterai dan hitung 6 kali 7`. Jangan mengubah izin perangkat pengguna untuk menguji jalur kegagalan.

## Cara membaca bukti

[Baseline](baseline.tsv), [percobaan pertama](first.tsv), [kandidat](candidate.tsv). Setiap baris memuat urutan operasi, rencana, akses adapter, metode yang sungguh dipanggil, keadaan dan pemeriksaan isi. OTHER menunjukkan bagian belum didukung. V berarti terverifikasi pada lingkup subtugas. H berarti ditahan. Tidak ada target eksternal pada CH26. effects menghitung efek lokal yang diamati termasuk revisi timer. questions menghitung tanda tanya. ns mengukur waktu satu giliran JVM. Kolom contract memeriksa kesesuaian dengan harapan termasuk penahanan yang tepat. C1 dan C2 tidak dihitung sebagai penyelesaian penuh.

Gunakan `sha256sum -c audit/codex-026/CH26.sha256` dari akar checkout. Untuk integritas salinan bukti jalankan `sha256sum -c SHA256SUMS.txt` dalam direktori audit ini. APK debug terpisah dari ZIP bukti.
