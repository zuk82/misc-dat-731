# Serah terima WO-ASU-CODEX-TAKEOVER-001

Mulai di codex/asu-takeover-001. Pastikan git merge-base --is-ancestor aed92f1 HEAD dan git diff 1aeb196 HEAD -- app kosong. Verifikasi SHA256SUMS.txt dari direktori audit atau root paket yang sesuai. Gunakan prosedur 02 dan cocokkan test_inventory.tsv dengan XML di evidence/final. Bandingkan 07 dengan implementasi dan lakukan review terpisah sebelum keputusan integrasi. Log build dipadatkan ke task, diagnostik dan durasi. Lihat source.patch dari rescue di ZIP. APK tidak disertakan.

Prioritaskan WO-ASU-CP-08D-OR1-R1-VERIFY-002 untuk audit independen, penghentian proses Android dan status UI pada kegagalan. Lanjutkan backlog CP-08 setelah temuan kritis selesai. Gunakan 13 untuk pekerjaan restorasi terpisah. CI hanya satu dispatch dalam mandat ini, jangan ulangi tanpa otorisasi. Hindari downgrade atau penghapusan ledger untuk memulihkan status.

## Titik masuk

[Identitas dan perubahan main](03_REPOSITORY_IDENTITY.md) · [Lingkungan dan perintah](02_ENVIRONMENT_BASELINE.md) · [Baseline](05_BASELINE_REPRODUCTION.md) · [Audit](06_INDEPENDENT_TECHNICAL_AUDIT.md) · [Hasil lokal](14_REGRESSION_RESULTS.md) · [APK](15_BUILD_AND_APK_EVIDENCE.md) · [CI](16_CI_VERIFICATION.md) · [Risiko](17_REMAINING_GAPS.md) · [Rollback](19_ROLLBACK_PLAN.md)

Untuk status setelah pembekuan, jalankan gh run list --branch codex/asu-takeover-001 --workflow android-build.yml dan gh pr list --state all --head codex/asu-takeover-001. Deskripsi draft PR bila dibuat menyimpan URL CI dan identitas artefak. Salinan lokal ZIP memuat XML dan log sanitasi. Setelah retensi tiga hari, bangun ulang dari SHA sumber dengan kunci debug sendiri, hash binary dengan kunci berbeda dapat berubah.
