# Penyerahan GitHub CP70 · R2_1_PARTIAL

- [Produksi dan CI CP69](https://github.com/zuk82/misc-dat-731/commit/96ef1bf413cfea779e490b069dab9a8a64804d50) dan [Actions #96](https://github.com/zuk82/misc-dat-731/actions/runs/53257566152).
- [Bukti beku CP70 dan panduan](https://github.com/zuk82/misc-dat-731/tree/264bd8fa314370b119862e8fdafc109f8dfe9158/audit/codex-031/r2/1/closure) serta [ledger](https://github.com/zuk82/misc-dat-731/blob/264bd8fa314370b119862e8fdafc109f8dfe9158/audit/codex-031/r2/1/closure/CI_LEDGER.tsv).
- [Paket publik](https://github.com/zuk82/misc-dat-731/tree/0501189e7f8a491690438547add9fa738aaec02d/audit/codex-031/r2/1/closure-delivery) merupakan fallback bagian 15.2. Dua percobaan unggah aset melalui gh ditolak Forbidden. Daftar release dan tag Closure kosong setelah pemeriksaan. Tidak ada prerelease atau deployment.

## Hasil sesudah publikasi

RC24 dan RC25 IMPLEMENTED_VERIFIED melalui fallback. Ketujuh unduhan HTTPS publik tanpa autentikasi cocok byte demi byte dengan sumber. Verifikasi hash luar, ekstraksi, kedua CONTENTS.sha256, kesetaraan isi, patch balik, SHA256SUMS dan verify_closure.py berhasil pada checkout terpisah. Jalankan bash verify_delivery.sh DIR_UNDUHAN dari direktori bukti CP70 untuk mengulang. Matriks beku mencatat status sebelum unggah. Setelah verifikasi pengiriman, 17 RC terverifikasi dan 8 parsial. Tidak ada perubahan putusan produk.

|Berkas|Byte|SHA-256|
|---|---:|---|
|[ASU-WO031-R2-1-CLOSURE-ACCEPTANCE.tsv](https://raw.githubusercontent.com/zuk82/misc-dat-731/0501189e7f8a491690438547add9fa738aaec02d/audit/codex-031/r2/1/closure-delivery/ASU-WO031-R2-1-CLOSURE-ACCEPTANCE.tsv)|11058|8080b0af4adff79489b6e00ca9828685620daefb66c7c642b28a262bc3497b0a|
|[ASU-WO031-R2-1-CLOSURE-DELIVERY.md](https://raw.githubusercontent.com/zuk82/misc-dat-731/0501189e7f8a491690438547add9fa738aaec02d/audit/codex-031/r2/1/closure-delivery/ASU-WO031-R2-1-CLOSURE-DELIVERY.md)|1185|d8e9d6b277e769329e7ae44501b4f39f4af9e17b618dabef8cdfab9c6451c4df|
|[ASU-WO031-R2-1-CLOSURE-ENGINEERING.md](https://raw.githubusercontent.com/zuk82/misc-dat-731/0501189e7f8a491690438547add9fa738aaec02d/audit/codex-031/r2/1/closure-delivery/ASU-WO031-R2-1-CLOSURE-ENGINEERING.md)|12515|692e2f8bc8ee5183a333659a90df90e809d7a0de614ac3b30896d5fcc2791584|
|[ASU-WO031-R2-1-CLOSURE-EVIDENCE.zip](https://raw.githubusercontent.com/zuk82/misc-dat-731/0501189e7f8a491690438547add9fa738aaec02d/audit/codex-031/r2/1/closure-delivery/ASU-WO031-R2-1-CLOSURE-EVIDENCE.zip)|315773|95efdccfba7c9677b10bb01dae094f88dadee3c5b8bf1c32bc238023772a52d6|
|[ASU-WO031-R2-1-CLOSURE-EXECUTOR.zip](https://raw.githubusercontent.com/zuk82/misc-dat-731/0501189e7f8a491690438547add9fa738aaec02d/audit/codex-031/r2/1/closure-delivery/ASU-WO031-R2-1-CLOSURE-EXECUTOR.zip)|325607|8377b182879f2995e9623e0821f66faedb335f1df7ba03f672d39118fb2e70fc|
|[ASU-WO031-R2-1-CLOSURE-OWNER.md](https://raw.githubusercontent.com/zuk82/misc-dat-731/0501189e7f8a491690438547add9fa738aaec02d/audit/codex-031/r2/1/closure-delivery/ASU-WO031-R2-1-CLOSURE-OWNER.md)|6290|ecfce731d41db5e395f4569e869949fa0e6b35955d5088384385259c86f35f28|
|[ASU-WO031-R2-1-CLOSURE-SHA256SUMS.txt](https://raw.githubusercontent.com/zuk82/misc-dat-731/0501189e7f8a491690438547add9fa738aaec02d/audit/codex-031/r2/1/closure-delivery/ASU-WO031-R2-1-CLOSURE-SHA256SUMS.txt)|611|05e31cf5b416ec08838898008a98aedbd6475c2808ef6a22b0fa319371a50d4c|
