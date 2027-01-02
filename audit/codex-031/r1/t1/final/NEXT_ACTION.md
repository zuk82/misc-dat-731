# Estafet 02 | T1_PARTIAL

WO-ASU-CODEX-031-R1-T1-FINAL · ASU-031-CLOSURE-3E2205E

[Putusan dan 14 jawaban](ASU-WO031-R1-T1-FINAL-Engineering.md) · [Matriks](ACCEPTANCE_MATRIX.tsv) · [Indeks](EVIDENCE_INDEX.tsv) · [Reproduksi](REPRODUCE.md)

Mulai dari akar clone Git penuh pada codex/asu-takeover-001. Dalam ZIP, mulai dari REPRODUCE.md. Cocokkan commit serahan dengan CHECKPOINT.txt dan bedakan dari kandidat CI 8b72ed76ea240097a51c537e1afcf6f94040f910.

```bash
set -euo pipefail
f=audit/codex-031/r1/t1/final
git status -sb
git rev-parse HEAD HEAD:app/src/main
git ls-remote origin refs/heads/codex/asu-takeover-001
tail -1 "$f/STATUS.tsv"
export TMPDIR=$(mktemp -d /workspace/replay31.XXXXXXXX)
bash "$f/source.sh"
bash "$f/verify.sh"
```

1. **F11 / D13**. Bandingkan [percobaan awal](../closure/race.tsv), [jadwal](race.tsv) dan [jejak V4](v4/timing.jsonl.gz). Bila ada rekaman asli tambahan, cocokkan identitas pekerja, install/restore, ACK negatif, kembalinya dispatch, pelepasan writer dan akhir transaksi dengan tenggat. Tanpa pembeda, pertahankan PARTIAL. Untuk kejadian baru tangkap urutan itu sejak awal dan pertahankan oracle serta anggaran 1.500 ms.
2. **D01**. Kurator menyiapkan dua penilaian sesuai [protokol](D01.md). Pelaksana tidak membuka 32 pasangan. Belum ada keputusan penerimaan.
3. **D11**. Catat terpisah kebutuhan uji kehilangan proses tepat di sela CAS dan ACK. Jangan menyamakan Binder, restart atau tampilan JVM dengan jaminan menyeluruh.
4. **T2 HOLD**. Simpan reverse, P1b dan P2b sebagai backlog [D06 dan D04](DECISIONS.md). Skor fallback tetap 18/19. Jangan memperluas parser.

CI #89 selesai. Jangan dispatch ulang tanpa perubahan atau kebutuhan baru. Pertahankan attempt 1 gagal, UI 34/36, rollback 55/56, CI #88 dan semua pemanasan. Gunakan off.sh hanya pada salinan uji bila perlu. Bila terindikasi kebocoran, hentikan pengujian, gunakan STOP dan jangan ulangi UNKNOWN. PR #1 tetap Draft, tanpa merge, perubahan main, workflow atau aktivasi. WO-032 HOLD, ACC-01 OFF. V12 dan F-10 milik Owner.

ASU-031-CLOSURE-27-END
