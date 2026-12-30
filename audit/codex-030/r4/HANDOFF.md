# WO-030-R4 · Titik masuk executor

**READY_FOR_INDEPENDENT_AUDIT_LOCAL** · R4 lokal · CI NOT_EXECUTED · [Draft PR #1](https://github.com/zuk82/misc-dat-731/pull/1)

Baca [laporan](ENGINEERING.md), [checkpoint terbaru](NEXT_ACTION.md), [matriks wajib](ACCEPTANCE_MATRIX.tsv), [variasi](VARIATIONS.tsv), [kriteria lama](LEGACY.tsv), [backlog](BACKLOG.tsv), [reproduksi](REPRODUCE.md) dan [penahanan](ROLLBACK.md).

## Mulai tanpa mengulang pengukuran

Checkout bersih dengan histori penuh. Jalankan dari akar repositori. Gunakan commit pada COMMIT.txt di ZIP atau temukan melalui riwayat HANDOFF.md. Periksa perubahan baru sebelum melanjutkan. Hash dalam INPUT.sha256 adalah identitas lampiran Owner, bukan prasyarat pengunduhan paket lain.

```bash
set -euo pipefail
O=audit/codex-030/r4
git fetch origin main:refs/remotes/origin/main
git show origin/main:AGENTS.md
git ls-remote origin refs/heads/codex/asu-takeover-001 refs/pull/1/head
git log -1 --format=%H -- "$O/HANDOFF.md"
git status --short
(cd "$O" && sha256sum --quiet -c SHA256SUMS.txt)
python3 -B "$O/verify.py"
```

Pemeriksa memakai Python 3.11+, tanpa Gradle atau dispatch. Di ZIP, jalankan di direktori ekstraksi setelah sha256sum --quiet -c FILES.sha256. Paket berisi bukti dan sumber terpilih. Diperlukan checkout lengkap untuk membangun aplikasi. Berkas APK LOCAL terpisah, bandingkan SHA-256 dengan apk.txt. APK tidak ditambahkan ke Git.

| Titik | SHA |
|---|---|
| CI historis #85 | ecf371ee47a27104df3fed9cba1087b235de3a39 |
| Handoff lama | d03e18062ba0f2b15c903861eef94cb389bf7897 |
| Pembekuan | 7e7556d44ebb341fcb35c19348df7954e7f81c7d |
| Instrumen berpasangan | eb790a46a0aa5444b501674651edf3c1676772c0 |
| Bukti #85 | f54879f9c0aff152a7f8a75fd5ed76e925db1b92 |
| Probe B | f12ce7122b41f0ca56dec1f696642af0a9c2a820 |
| Produksi R4 | abecafb7392230fbae632c2e41fb9d91ba1ab376 |
| Sumber tes terkunci | c2861fe74298dedac8a835b9328d5506ff947ad5 |
| Bukti berpasangan | 705e21e8e49c5c152d016eb5038ffc48a5d6b2f1 |
| Penahanan | 66a9743f4aa8e8dfe69dc57675b77467b0088069 |
| Regresi | d65a4837326efe95416e8b3c677e9dc50a61b2d7 |

## Batas mandat

34/34 wajib dan 23/23 lama lulus lokal, dua backlog belum terverifikasi. Semua 166 tes terarah dan 3.161 tes penuh lulus tanpa skip. Lint memuat 268 peringatan lama dan nol error. Hasil lokal terukur di identities.txt, partitions.tsv, controls.txt, verification.txt dan build.txt. Baca attempts/ untuk kegagalan awal. Verifikasi biaya D1 awal dan netralitas S4 awal tetap terbuka secara historis. Penilaian tidak mewarisi hasil emulator [#85](https://github.com/zuk82/misc-dat-731/actions/runs/52772790364). Metadata, masa simpan dan bukti historis di ../r3/ci-verified.json. R4 tidak membuat artefak Actions. APK dan ZIP diserahkan melalui workspace Cloud bersama ASU-WO030-R4-SHA256SUMS.txt. Tidak ada ID Actions atau jaminan retensi Cloud untuk berkas lokal. Bukti yang diperlukan untuk melanjutkan berada di Git. Simpan APK lokal dan manifest luar bersama paket ZIP.

Tidak ada sisa dispatch atau rerun. Jangan mengubah main, workflow atau konfigurasi izin. Jika ada dugaan pelanggaran integritas, STOP dan ikuti ROLLBACK.md. Audit independen berikutnya dapat memakai jadwal baru di batas end dan validasi, termasuk pergantian hak selama tunggu. BL-01 dan BL-02 tidak masuk denominator. ACC-01 dan instalasi baru OFF, V12 dan F-10 di tangan Owner, WO-031 HOLD. Keputusan penerimaan, CI tambahan, merge dan rilis memerlukan kewenangan Owner.
