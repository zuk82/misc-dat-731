# Verifikasi penyerahan

Kandidat yang digunakan untuk mereproduksi kode adalah 988e45ba7129433d7da93eb48bcad2978b20f62c. Gunakan Git dengan riwayat CP59 dan checkout bukti beku. Jalankan perintah berikut dari direktori Closure.

```bash
sha256sum --quiet -c SHA256SUMS.txt
python3 -B verify_closure.py
python3 -B package.py /tmp/closure-release
bash verify_delivery.sh /tmp/closure-release
```

Untuk memeriksa unduhan, letakkan tujuh aset dalam direktori kosong, lalu berikan lokasinya sebagai argumen verify_delivery.sh. Skrip memeriksa hash luar, hash dalam setiap ZIP, kesetaraan isi, patch balik dengan git apply --check dan replay pada checkout kandidat yang terpisah. EVIDENCE berisi berkas bukti. EXECUTOR menyediakan overlay bukti dan patch produksi serta integrasi. Riwayat Git dipakai sebagai anchor CP59 dan sumber harness induk.

Pembuatan ZIP menggunakan urutan leksikografis, waktu tetap dan kompresi deflate. Perbedaan versi zlib dapat mengubah hash ZIP yang dibangun ulang. Hash aset terbit dan hasil unduh ulang dicatat terpisah sesudah SHA checkpoint tersedia supaya tidak ada rujukan hash ke diri sendiri. Periksa indeks pascapublikasi untuk putusan akses aktual.
