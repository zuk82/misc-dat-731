# Serah terima WO-ASU-CODEX-029 · Revisi 2

**READY_FOR_INDEPENDENT_AUDIT** untuk pilot. [Draft PR #1](https://github.com/zuk82/misc-dat-731/pull/1) pada codex/asu-takeover-001 tetap draft. [Status dan seluruh checkpoint](STATUS.md) · [Laporan](ENGINEERING.md) · [Matriks](ACCEPTANCE_MATRIX.tsv) · [Reproduksi](README.md).

| Acuan | Identitas |
|---|---|
| Produksi dan CI | 006826857f286576187b38fe7f84c0b9ac867965 |
| Bukti lokal | 67c52d5bbbe1acf4a765c59d85e1a5c5c8f51d34 |
| Bukti CI | 015197d3173561d3c555ea265d66b307309020af |
| Run | [#82 · 52649008149](https://github.com/zuk82/misc-dat-731/actions/runs/52649008149), attempt 1, satu dispatch dari tiga |
| APK | [ZIP debug](https://github.com/zuk82/misc-dat-731/actions/runs/52649008149/artifacts/18200570113) · [SHA-256 dan sertifikat](apk.txt) · [Manifest GitHub](evidence-manifest.json) |

SHA-256 APK setelah ekstraksi adalah b46588265269e2221ee1653151a033e15c2ca94e698f04ef04b878163e5b683d. Retensi ZIP Actions sampai 2 Januari 2027 pukul 01.04 UTC. Simpan salinan APK dan ZIP bukti distribusi beserta checksum yang diberikan kepada Owner. APK dan kunci tidak berada dalam Git. Kunci debug sementara dapat menghalangi pembaruan di atas instalasi dengan sertifikat berbeda.

## Verifikasi audit

1. Jalankan pemeriksaan klon bersih pada README.md. Kontrak asli tidak diubah. Commit pembekuan 483df79 dan baseline 0aa56f7 mendahului produksi. Tidak perlu mengulang baseline yang masih utuh.
2. Cocokkan repair dengan dry, short dengan shortDry, prefix, order dengan reorder dan four dengan finalDry di PAIRS.tsv serta SLOTS.tsv. Hit dan panggilan diamati di luar planner. Periksa bukti tiap kanal melalui CH29_FINAL.tsv dan CONTROLS_AFTER.txt. Jangan menganggap kehilangan notifikasi sebagai tugas baru yang selesai.
3. Telaah bukti H09, empat interupsi dan pembukaan ulang Room secara terpisah. Penerimaan pesan dapat tak pasti sesudah CAS. Status pemilik tetap dapat diperiksa tanpa redispatch. [Batas pembuktian](LIMITATIONS.md) mencatat skenario yang belum diuji.

Tidak ada P0 atau P1 terbuka dalam pilot. Audit independen adalah langkah berikutnya. Sisa kuota dua dispatch tidak perlu digunakan untuk SHA yang sudah hijau. Perangkat fisik, cloud nyata dan 24 jam belum diuji. ACC-01 instalasi baru OFF. V12 dan F-10 milik Owner. Tidak ada merge, force push, perubahan workflow atau rilis.

## Pemulihan bila ada regresi

Hentikan rantai aktif dan simpan bukti Room terlebih dahulu. Bila Owner memutuskan rollback, siapkan perubahan balik biasa atas 0068268 kemudian 2fed73d di branch kerja dan tinjau kompatibilitas checkpoint sebelum pengujian ulang. Jangan menjalankan ulang aksi dengan status UNKNOWN, memulihkan jatah dari cache, atau menghapus data. Tidak ada migrasi skema. Sumber lama belum memahami kewajiban tambahan sehingga kontinuitas tugas lama harus diverifikasi sebelum eksekusi.
