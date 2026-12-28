# Tindakan penerus WO-024-R1

1. Mulai dari [handoff](HANDOFF.md). Cocokkan SHA branch dan sumber teruji, verifikasi SHA256SUMS.txt dari direktori ini dan CH24.sha256 dari akar. Jangan mengubah partisi atau oracle CH24. Gunakan hasil CI yang telah disegel untuk revisi yang sama.
2. Prioritaskan uji penerimaan independen pada fixture baru yang disiapkan evaluator. Untuk F01/N02 ukur byte pada batas transport termasuk stream, pembatalan dan pencabutan selama fallback. Untuk N01 ukur state aplikasi yang diminta dan pengganti saat handler hilang atau izin berubah. Gunakan data sintetis tanpa kredensial produksi.
3. Uji F02 pada perangkat laboratorium dengan penghentian proses persis sebelum dan sesudah notify, kegagalan commit, boot, Doze dan pergantian pemilik. Pastikan satu operasi mempunyai paling banyak satu pengajuan. Pantau H09 selama 24 jam pada perangkat yang diizinkan sebelum menyatakan ketahanan fisik.
4. Perluas F05/F07 dengan dua objek sejenis, revisi eliptis dan dependensi lintas sesi yang memerlukan bukti baru. Pertahankan pembacaan ulang keadaan setelah UNKNOWN. Ukur umur sampel OEM ketika baterai berubah cepat. Lanjutkan F03, F04, F06 dan F08 sesuai [temuan](findings.tsv).

Instalasi baru tetap OFF. Jangan mengaktifkan provider produksi atau otonomi tanpa pengawasan berdasarkan benchmark ini. Draft PR #1 tetap terbuka. Keputusan V12 pada Project Owner.
