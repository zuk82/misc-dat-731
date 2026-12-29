# aSu · H09-R1

Mulai dari [handoff](HANDOFF.md), [temuan](findings.tsv) dan [validasi](validation.json). Instruksi aktivasi berada di docs/work-orders/WO-ASU-CODEX-025-H09-R1.md pada b194176. H09 dan register F1–F7 tetap tersedia di direktori audit sebelumnya. WO-026 belum dimulai.

## Membaca bukti

- baseline.txt dibandingkan dengan targeted-final.txt. targeted.txt memuat kandidat awal. Angka tambahan dari probe lokal tidak menambah hitungan regresi CI.
- connection.txt memisahkan jejak lokal dari kegagalan runner. reproduce.md memberi langkah reproduksi. ReceiptProbe.kt di R1 menambah pemeriksaan tugas terkait dan tugas lain.
- local-8a2fd70.txt mencatat regresi lokal pertama. ci75-api29.txt dan ci75-api33.txt hanya mencakup dua job emulator yang lulus. Job build gagal. PDF Dropbox merupakan laporan sementara pada tahap tersebut.
- inventory.txt membandingkan register historis. Kolom cakupan eksekusi berasal dari tes dan hasil emulator, bukan dari banyaknya entri.
- Periksa SHA256SUMS.txt dari direktori ini dengan sha256sum -c SHA256SUMS.txt. Arsip distribusi tidak memuat APK, basis data, kredensial, tangkapan layar pribadi atau log mentah. Bandingkan APK terpisah dengan apk.txt.
