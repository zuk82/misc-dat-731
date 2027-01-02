# WO-ASU-CODEX-008

Basis 69f7abc, cabang codex/asu-takeover-001, Draft PR #1. ACC-01 tetap OFF.

## Integrasi

H09 mengikuti TermuxConstants.EXTRA_PLUGIN_RESULT_BUNDLE dan Errno.ERRNO_SUCCESS pada termux/termux-app. Kunci resmi adalah result dan kode sukses penyedia adalah Activity.RESULT_OK. Kode keluar proses diperiksa terpisah. Callback lama tetap kompatibel. Status sesi hanya mengungkap hasil terkait dan tidak mengklaim efek eksternal.
