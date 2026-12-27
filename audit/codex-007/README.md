# WO-ASU-CODEX-007

Cabang codex/asu-takeover-001, Draft PR #1, basis b29a216. Lihat [baseline](../codex-006/README.md).

## H09

TermuxActivity dan TermuxActionExecutor memakai TermuxBridge. Pertahankan otorisasi, Safe Mode, tiket ExecutionControl dan pemeriksaan penyimpanan. Job Room bukan bukti efek. TermuxOutcomeObserver memeriksa keadaan secara terpisah untuk operasi yang didukung. Jangan ulangi pekerjaan dengan hasil tak diketahui.

Bash lokal mereproduksi kode 7 menjadi 0 setelah rm. ScriptExitTest menjalankan argumen pembungkus produksi dengan HOME sementara. Kegagalan rm menulis ASU_CLEANUP_FAILED ke stderr tanpa mengganti status skrip. Periksa status dan bukti target secara terpisah. Pembatalan pemantauan tidak menghentikan proses Termux.
