# WO-028 · Pemulihan adaptif dan pengiriman terverifikasi

Mulai dari [status](STATUS.md), [laporan](ENGINEERING.md), [regresi](REGRESSION_SUMMARY.md) dan [handoff](HANDOFF.md). Jalur keputusan ada di [arsitektur](ARCHITECTURE.md). Pemetaan AC01–AC13 bersifat rekonstruksi dari mandat R1. Baca [batas bukti](LIMITATIONS.md).

## Pemeriksaan dari klon bersih

Gunakan JDK 17, SDK 34 dan riwayat Git lengkap. Dari akar jalankan perintah berikut.

```sh
d=audit/codex-028
sha256sum -c "$d/CH28.sha256"
(cd "$d" && sha256sum -c SHA256SUMS.txt)
python3 tools/ch28_metrics.py
git diff --exit-code -- "$d/RECOVERY_METRICS.tsv"
diff -u "$d/local-suites.json" "$d/ci-suites.json"
git diff --exit-code ed1ad9e HEAD -- . ':!audit/codex-028'
```

[Protokol](PROTOCOL.md) menjelaskan eksekusi ulang dengan dependensi tersedia. Jangan memakai XML dari pengukuran terarah untuk regresi. Pengujian awal R1 menjalankan R1TerminalTest, Challenge28Test dan Recovery28Test. Untuk memeriksa reproduksi negatif terhadap b6618a8, gunakan checkout sementara dan salin hanya R1TerminalTest.kt akhir. Jalankan metode checkpointDelivery. Baris tersimpan 0 dan argumen 1 harus memberi nol pesan. Dua pemanggil dapat bertumpang tindih dan menghasilkan dua pesan pada kode lama. Waktu dan urutan penjadwalan dapat berbeda.

CH28_CI79_LOCAL dan METRICS_CI79_LOCAL menyimpan pengukuran lokal lama pada kandidat #79. PAIRS.tsv tetap berlaku karena hasil dan seluruh penghitung selain waktu identik. CH28_FINAL dan RECOVERY_METRICS memuat hasil lokal R1. Berkas ci80-* berisi ringkasan job terfilter. Manifest mencatat digest ZIP asli. APK diekstrak terpisah. Arsip bukti distribusi tidak memuat kunci, data perangkat, APK atau log mentah.
