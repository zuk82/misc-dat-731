# WO-ASU-CODEX-018 · PARTIAL

[Handoff](HANDOFF.md) · [Langkah berikut](NEXT_ACTION.md) · [Pengukuran](behavioral-evaluation.tsv) · [Audit eksternal](external-findings.tsv)

ASU-EXTERNAL-AUDIT-002.zip tidak ditemukan di workspace, judul Dropbox, atau aset rilis yang diperiksa. Angka eksternal hanya berasal dari mandat. Tidak ada identitas atau isi 13 temuan yang direkonstruksi. AuditIndependentTest dan R2A adalah pengujian warisan, bukan bukti audit 002.

## Kontrol lokal terpisah

| Kelompok | Dev awal → pertama | Evaluasi awal → pertama | Kandidat evaluasi |
|---|---|---|---|
| Batas penyedia | 4 → 4 dari 4 | 2 → 20 dari 20 | 20/20 |
| Klaim dan informasi | 2 → 4 dari 4 | 10 → 20 dari 20 | 20/20 |
| Gabungan daya dan tujuan aplikasi | 1 → 3 dari 3 | 4 → 9 dari 9 | 9/9 |

Korpus sintetis disusun oleh pelaksana. Pemisahan berdasarkan indeks, tanpa evaluator buta independen. Commit 73204dc membekukan baris 1–48 sebelum perubahan produksi. Commit cdd73a0 membekukan 49–60 sebelum perubahan DeviceRequest, setelah pengerjaan P0 dimulai. Kontrol pengembangan 1–8 dan 49–51. Evaluasi pertama memakai Kotlin JVM untuk fungsi murni. Kolom awal adalah proksi aturan e792301, dengan dua regex pemilih dan nilai default kedua penyedia, pesan JSON informasional diteruskan sebagaimana adanya, serta parser DeviceRequest asli. Hasil true pada 49–60 berarti seluruh atribut yang diharapkan cocok, termasuk empat penolakan.

Kandidat diuji ulang dengan frozenLanguageControls dan combinedRequests. Angka tersebut tidak mengukur penyelesaian, efek ganda, pemulihan nyata atau rasio UNKNOWN pada audit eksternal. Klaim tindakan yang dibuat model tidak memasok bukti D. Status aksi aktual tetap memakai jalur bukti yang sudah ada. Filter bahasa dapat luput pada parafrasa lain atau menahan percakapan biasa. Verifikasi semua kanal publikasi, integrasi jarak jauh di luar AiBrain dan kebocoran lintas riwayat masih terbuka.

## Provenans

H09.tsv, acceptance.tsv, blueprint-crosswalk.tsv, nine-capabilities.tsv dan route-matrix.tsv adalah salinan historis identik dari codex-017. Pertahankan 28, 142 dan 147 identitas serta keputusan arsitektur dan gerbang rilis sebelumnya. Tidak ada promosi status berdasarkan salinan. Fresh install OFF, V12 hanya untuk pemilik. Tidak ada persetujuan, merge atau rilis.
