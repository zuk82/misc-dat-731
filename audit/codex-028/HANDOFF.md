# WO-028 · Serah terima untuk audit independen

Branch codex/asu-takeover-001 · [Draft PR #1](https://github.com/zuk82/misc-dat-731/pull/1) · [CI #81](https://github.com/zuk82/misc-dat-731/actions/runs/52601247415). Kuota terpakai 3/3. Jangan dispatch lagi pada mandat ini. Instalasi baru ACC-01 tetap OFF. V12 dan kebijakan F-10 milik Owner. Tidak ada merge, rilis produksi atau pelaksanaan WO-029.

| Tahap | SHA dan hasil |
|---|---|
| Referensi | 1e2ea08, sumber WO-027 teruji 320b10e252d2b12e2b903644ca8e23ace450519b, CI #78 |
| Pembekuan | 38c69f6, penyesuaian fixture 148e5ea dan hasil 4712796 sebelum produksi |
| Implementasi awal | c5bd6cf, 4044fa5 dan b6618a8. CI #79 gagal pada fixture terminal-r1 |
| R1 | ed1ad9ea9a6cd11dfeeb0a347e2bc3e284e9eb34, CI #80 lulus. [Detail historis](HANDOFF_R1.md) |
| Awal rekonsiliasi GitHub | b6c8218687fd2b8283bd66658f0c6a0e3b09da5e. Matriks R1 memakai nomor AC yang berbeda |
| Kontrol dan baseline R1 | 5a36023 dan 4bc6d69. Lima dari enam kontrol tambahan gagal |
| Implementasi dan sumber teruji | abba947f9369e9699afb62a9cae85e1771df66f1. Uji terarah 51/51 dan regresi 2.997/2.997 |
| Bukti lokal | 766397d. CI #81 dikirim satu kali pada abba947 |
| Penyerahan | HEAD dokumen dicatat pada Draft PR dan DISTRIBUTION.txt di ZIP. Perubahan sesudah sumber CI terbatas pada audit/codex-028 dan docs/NEXT_ACTION.md |

Gunakan [pemeriksaan klon](README.md), [matriks AC asli](ACCEPTANCE_MATRIX.tsv), [regresi](REGRESSION_SUMMARY.md), [manifest](evidence-manifest.json) dan [identitas APK](apk.txt). Simpan salinan distribusi sebelum retensi artefak GitHub habis. Tidak ada kunci dalam paket bukti.

Langkah berikutnya adalah audit independen terhadap izin alternatif, sisa pencarian yang ditahan, pemulihan setelah pembukaan ulang dan kehilangan notifikasi setelah CAS. Lihat [batas](LIMITATIONS.md). Jika Owner memerlukan rollback, bandingkan abba947 dengan b6c8218 dan siapkan revert biasa atas perubahan terkait di branch kerja. Uji lagi sebelum pemakaian. Kembali ke R1 juga memunculkan kembali lima kegagalan kontrol.
