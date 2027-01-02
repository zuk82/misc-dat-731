# NEXT_ACTION — setelah WO-ASU-CP-08D-OR1-R1-EXIT

## Status serah terima
| Item | Nilai |
|---|---|
| Base (branch pengembangan, tidak berubah) | `ff72f5430b54ae04cef0d6751fea69ad28ed83d6` |
| Branch penyelamatan | `archive/openhands-cp08d-or1-r1-wip` |
| Commit penyelamatan | `2e6b33599f50fe357ccb3acb5e82d2084d70f53b` |
| `main` | `6e002ff7252c6eb34ae775894c332a3ed2bac3cb` (tidak berubah) |
| CI untuk commit penyelamatan | **tidak dipicu** (label `[skip ci]`) |
| Tes lokal | 184 tes / 17 kelas / 0 gagal / 0 error / 0 skipped |
| Lint | 0 error, 322 warning (0 pada file yang diubah) |
| Skema Room | 18 (dari 17) |
| Paket serah terima | `ASU-CP08D-OR1-R1-OPENHANDS-EXIT.zip` (SHA-256 dicatat pada laporan akhir dan `PACKAGE_SHA256.txt`) |

## Tindakan berikutnya untuk Codex (berurutan)
1. `git fetch origin && git checkout -b codex/cp08d-or1-r1 2e6b33599f50fe357ccb3acb5e82d2084d70f53b`
   (atau `git apply --3way changes.patch` di atas `ff72f54`).
2. Jalankan lokal: `:app:compileDebugKotlin`, `:app:compileDebugUnitTestKotlin`,
   `:app:testDebugUnitTest` (harus 184/184), `:app:lintDebug`.
3. Tutup **F-06**: uji konkurensi multi-thread nyata + uji tutup/buka database fisik antar-fase
   (INTENT / REVOKED / pasca-finalize). Titik mulai: `StageChainRemediationTest` (seam `RemediationFaults`).
4. Tutup **F-07**: uji navigasi Activity end-to-end layar "Pemulihan checkpoint".
5. Pindahkan `RemediationFaults` ke source set debug/test bila disetujui.
6. Jalankan CI resmi **sekali** pada SHA final, catat run id, APK SHA-256, dan instrumentasi API29.
7. Baru setelah itu pertimbangkan integrasi ke `development/executor2-stage-e`. Jangan merge ke `main`.

## Larangan yang tetap berlaku
Tanpa perintah eksplisit Project Owner: jangan memicu CI berulang, jangan merge ke `main`,
jangan ubah branch protection, jangan hapus branch penyelamatan, jangan menulis ulang riwayat.
