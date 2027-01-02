# WO-ASU-CODEX-025-H09 · Keandalan Termux dan pemulihan pekerjaan

Baca [keputusan dan batas bukti](HANDOFF.md), [register F1–F7](findings.tsv), [validasi](validation.json) dan [tindak lanjut](NEXT_ACTION.md). Mandat ada di [WO resmi](../../docs/work-orders/WO-ASU-CODEX-025-H09.md). [Draft PR #1](https://github.com/zuk82/misc-dat-731/pull/1) tetap terbuka.

| Pemeriksaan | Bukti |
| --- | --- |
| Harapan sebelum perubahan dan reproduksi | [Protokol](protocol.md), [prosedur](reproduce.md), [kontrol](targeted.txt), [pembungkus dan event](compare.txt), [bootstrap](bootstrap.txt) |
| Lapisan lokal tambahan, di luar hitungan CI | [Penerimaan operasi](admission.txt), [tujuan](goals.txt), [pemulihan](recovery.txt), tiga berkas Probe.kt |
| Regresi | [Lokal](local-summary.txt), [CI](ci74-build.txt), [jumlah suite CI](ci-suites.json), [lint CI](ci-lint.tsv), [inventaris](inventory.txt) |
| Android | [Kegagalan #73](ci73.txt), [API 29](ci74-api29.txt), [Termux](provider.txt), [API 33](ci74-api33.txt) |
| Distribusi | [Identitas APK](apk.txt), [manifes artefak GitHub](evidence-manifest.json), [checksum bukti](SHA256SUMS.txt) |
| Perangkat fisik | [Protokol 24 jam, belum dijalankan](physical-24h.md) |

Dari direktori ini jalankan `sha256sum -c SHA256SUMS.txt`. ZIP berisi salinan direktori bukti tersanitasi. APK debug diberikan terpisah. Unduhan asli GitHub memiliki masa simpan terbatas. Paket bukti tidak menyertakan log mentah, tangkapan layar, perintah pengguna, korpus uji maupun kunci.
