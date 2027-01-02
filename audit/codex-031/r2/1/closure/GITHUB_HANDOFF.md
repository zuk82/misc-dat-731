# Estafet GitHub R2-1 Closure

**Tahan penutupan dan promosi.** Mulai dengan [mandat Owner](https://github.com/zuk82/misc-dat-731/blob/f94537d98ae9576179e13a30823fe5e86241fb06/audit/codex-031/r2/mandates/WO-ASU-CODEX-031-R2-1-CLOSURE.md). Kode ASU-031-R21-CLOSURE-A347E25.

- [CP59 asli](https://github.com/zuk82/misc-dat-731/tree/a347e25f32d6a17b643895ec507290a81b6e79d3/audit/codex-031/r2/1) memerlukan checkout terpisah untuk pemeriksa rekursif.
- [Perubahan produksi CP63](https://github.com/zuk82/misc-dat-731/commit/1a5459249483b82e04b47351abe2a91aea4c96aa) dan [kandidat CP65](https://github.com/zuk82/misc-dat-731/tree/988e45ba7129433d7da93eb48bcad2978b20f62c).
- [Bukti CP66](https://github.com/zuk82/misc-dat-731/tree/ccc731ae999ea07c445c395f808e88f0cd0bfa3c/audit/codex-031/r2/1/closure), [CI awal](https://github.com/zuk82/misc-dat-731/actions/runs/53253095006) dan [CI #94](https://github.com/zuk82/misc-dat-731/actions/runs/53254540211), [CI diagnostik kandidat](https://github.com/zuk82/misc-dat-731/actions/runs/53255992346).
- Gunakan [daftar prerelease](https://github.com/zuk82/misc-dat-731/releases) atau indeks pengiriman di [branch kerja](https://github.com/zuk82/misc-dat-731/tree/codex/asu-takeover-001/audit/codex-031/r2/1/closure). Cocokkan SHA tag dengan CP70 yang dicatat pada indeks pascapublikasi.
- [Ledger](CI_LEDGER.tsv), [checkpoint](CHECKPOINTS.tsv), [panduan](REPRODUCE.md), [status](STATUS.tsv) dan [pekerjaan tersisa](NEXT_ACTION.md). Verifikasi sha256sum --quiet -c SHA256SUMS.txt pada checkout CP70 bersih. Untuk data setelahnya gunakan indeks pengiriman.

Status PR [#1](https://github.com/zuk82/misc-dat-731/pull/1) tetap Draft. Tidak ada pengesahan T1 atau izin R2-2. Jangan gunakan APK debug sebagai rilis.

Kandidat diagnostik [CP68](https://github.com/zuk82/misc-dat-731/commit/a6ebe6af97e84f6e265d06412dc97f158c2348e4) mempertahankan produksi CP63. [CP67](https://github.com/zuk82/misc-dat-731/tree/c6106b64b5d2e642fcd99bbdd8b9b7e6309b4f2d/audit/codex-031/r2/1/closure) memuat seluruh pengukuran. CI #94 gagal pada ringkasan R3 setelah JUnit lulus. Lihat ci94.txt sebelum menyimpulkan stabilitas.
Produksi dan integrasi [CP69](https://github.com/zuk82/misc-dat-731/commit/96ef1bf413cfea779e490b069dab9a8a64804d50) menambahkan pelacakan ID prioritas tepat. Gunakan checkout ini untuk menguji balik patch EXECUTOR.

[Run final #96](https://github.com/zuk82/misc-dat-731/actions/runs/53257566152) · [APK debug sementara](https://github.com/zuk82/misc-dat-731/actions/runs/53257566152/artifacts/18449801661) · [PR Draft](https://github.com/zuk82/misc-dat-731/pull/1). Retensi APK sampai 2027-01-05 06:17:37 UTC menurut metadata Actions. Lihat ci96.txt untuk hash APK dan sertifikat.
