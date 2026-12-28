# WO-025-R3 · Audit kesiapan Termux

**Sumber** · Basis ded46222d586e6fc1183f749b63f024d0f6c2a26 mencakup 6f2306f. Kandidat eefd4d779a90921e07c5a0e929c1b38b156d6d2a. Tidak ada selisih pada app, discovery atau workflow dari bcd3406. Perubahan R3 hanya menyentuh skrip AVD, kontrol sintetis dan bukti. Seluruh pemeriksaan efek Android tetap berlaku.

## Rekonstruksi #71

[Jejak tersaring](../ci71-bootstrap.txt) · [run](https://github.com/zuk82/misc-dat-731/actions/runs/52344603432). Termux terpasang dan peluncuran dingin berhasil. Sampel pertama menunjukkan proses tanpa shell interaktif, fokus bukan jendela utama, dan UiAutomation gagal membaca root. Proses tidak teramati pada sampel 2–8. Dialog terdeteksi pada sampel 5–8 setelah peluncuran kedua. Pemeriksaan kesiapan berhenti sebelum input, pemberian izin fixture dan instrumentasi provider. Tidak ada bukti cukup untuk menyimpulkan crash spesifik, penyebab dialog atau kegagalan aSu. Urutan kejadian tidak membuktikan hubungan sebab akibat.

## Batas dan kontrol

1. tools/hosted-emulator.sh memakai AVD API 29 kosong di runner dengan KVM. Tunggu sys.boot_completed, jalankan upgrade dan navigasi, lalu tools/check-provider.sh. Kegagalan tahap dicatat dan diteruskan ke status akhir. Sumber APK Termux 0.118.3 x86_64 dipatok dengan SHA-256 3550e61f4d9eb49b712fd1bd9519dc37085a4d8eb597c57a340f0a64859b7144.
2. tools/terminal-bootstrap.sh menunggu satu pemilik dan satu shell interaktif sebelum UiAutomation pertama. Hanya saat belum mengetik dan tidak ada reader, dua cek proses absen berurutan mengizinkan satu peluncuran ulang Activity. Tidak ada percobaan ulang perintah. Identitas ambigu, timeout dan kondisi tidak siap menahan input. Jika bootstrap gagal, tools/terminal-events.py hanya mengeluarkan jumlah event Android tertentu untuk proses yang tepat. Tidak adanya event tidak membuktikan tidak ada crash. Kegagalan awal tetap menghasilkan exit 1.
3. Pemeriksaan lanjutan mengharuskan foreground, fokus aplikasi, sesi shell, status layar, satu terminal aktif yang terlihat dan tidak ada dialog. Untuk FIFO, rantai reader yang diharapkan harus cocok. Setelah dump dan sebelum Enter, PID harus tetap cocok dengan pemilik yang diamati. Kegagalan mengirim teks atau perubahan proses setelah pengetikan menghentikan skrip tanpa Enter dan tanpa replay. Pemeriksaan berurutan ADB tidak atomik. Tidak ada mekanisme menutup dialog secara otomatis.
4. RUN_COMMAND hanya diberikan pada fixture uji. Pemeriksaan mencakup pencabutan dan pemberian kembali, penarikan izin di tengah pekerjaan serta penolakan job baru. Instrumentasi memeriksa status, ID, digest dan efek target. Pengamatan proses keluar saja tidak cukup. Diagnostik hard link punya oracle terpisah dari keberhasilan alur berkas.
5. Empat interupsi menunggu child sha256sum yang tertahan FIFO sebelum menghentikan pemanggil. Pemulihan memeriksa ID sama dan RESULT_UNKNOWN tanpa stdout atau exit code sintetis. Skenario terlambat memakai dua pembacaan digest dan probe berkas terpisah agar penulisan ganda terdeteksi. Pemeriksaan itu sendiri tidak mengulang efek awal.

## Verifikasi lokal

Dari akar checkout kandidat jalankan perintah berikut.

```bash
set -e
for f in tools/{check-provider,terminal-bootstrap,test-terminal-bootstrap,hosted-emulator}.sh; do bash -n "$f"; done
bash tools/test-terminal-bootstrap.sh
python3 tools/test-terminal-ready.py
git diff --exit-code bcd3406 eefd4d7 -- app discovery .github
```

[53 kontrol](controls.txt) terdiri dari 7 kondisi bootstrap, 5 rantai input sintetis, 1 pemeriksaan privasi event dan 40 kontrol tampilan, fokus, proses serta FIFO. Semua lulus. Host lokal tanpa /dev/kvm. Hasil emulator hanya berasal dari GitHub Actions. Bukti lama yang digunakan kembali meliputi XML tersaring 2926 kasus, digest 2919 identitas warisan, dua partisi dan APK lokal yang diverifikasi ulang. [R2](../HANDOFF.md) menyimpan batas pengujian sebelumnya.
