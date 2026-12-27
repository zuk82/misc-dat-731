# Penutupan WO-011

Basis 0ac68c3 → d0e9d55c4a399df7256144b0d6975657cfaf962a mencakup 19 commit dan 42 berkas. Satu-satunya delta setelah 4de32b437fa4605e4a0f4a92406e357f8238cb97 adalah audit/codex-011/NEXT_ACTION.md. Run [38](https://github.com/zuk82/misc-dat-731/actions/runs/52102089185) sukses pada sumber itu, sesudah perbaikan konflik ledger D, batas waktu probe startup dan pemisahan snapshot T40 dari pembersihan CANCELLED. Tidak didispatch ulang.

Audit independen pemilik mencatat 2486 app + 293 discovery, 254 suite tanpa kegagalan, error atau skip, seluruh 247 suite sebelumnya dipertahankan. Lint 0/283. Emulator 29 mencakup Termux 0.118.3 dan interupsi, emulator 33 mencakup pemulihan. Pemilik memverifikasi lima ZIP. Identitas dan digest berikut dari API GitHub.
- 17974185261 lint-index sha256:0dc832bc61a550b0ea9dde0e664c0b851506c11e0fd9bd2ee53d1645c9eda5eb
- 17973956360 device-proof-29 sha256:2ba9e555edaa1c07afffec33df5e3d802b66c2a1110388201a40ea9110478555
- 17973885221 device-proof-33 sha256:67204bb5a2e837fd27c77334bdf4bd79ac6f1b62b8a11262457d905345af8e51
- 17973483380 test-summary sha256:4933cf7dcf294beecb8f306a411db5676049f78216febb84cc488559b626f405
- 17972704665 misc-dat-731-debug-apk sha256:0635dce486a97c1647eda63d3f295229808a24216662272fc39f567c411d560d

APK pemilik 62262d6d8380109d1abc73fb7e8422e114b9250a1140321392deb78f2fc03df4. Sertifikat 8793423f3a2bd22b0d304f051961ec6d92d639469b6d442f6552967d828100d3. Verifikasi identitas sebelum upgrade.

Korpus a52a4aa dan instrumen 4e94261 memberi 49/100 awal, 93/100 evaluasi pertama, 96/100 setelah paparan. JUnit lama hanya mengunci integritas dan inaktivitas shell. Kasus 31/37/42/60 dibawa ke WO-012. PSS median lama/baru 72573/69330 KB dan startup 1579,5/1638 ms pada empat sampel masing-masing menurut pemilik. Belum ada bukti perangkat fisik. ACC-01 OFF dan V12 milik pemilik.

## Verifikasi ulang WO-012

Kelima ZIP diperoleh lewat konektor GitHub, dihitung SHA-256 lokal dan diuji CRC per entri. Semua cocok. APK hasil ekstraksi lulus apksigner v2, applicationId com.example.asu.qxpdjj, kode 2, minimum 29, target 33, SHA-256 dan sertifikat identik dengan laporan pemilik. Bukti 29 mencatat proses sha256sum saat pencabutan izin dan penghentian provider. Keduanya kembali RESULT_UNKNOWN tanpa replay. Pengukuran ulang sumber sebelum perubahan mengonfirmasi 96/100, dengan data per kasus di behavioral-evaluation.tsv. Skor 49 dan 93 berasal dari catatan WO-011. Kasus gagal pertama yang terdokumentasi adalah 31, 37, 42, 60, 69, 75 dan 77.

| Cakupan WO-011 | Sumber utama | Verifikasi terkait |
|---|---|---|
| Fokus percakapan, batas negatif, koreksi durasi, pengalaman bertanggal | f567cbd, b716071, 8fb569e | ReviewScopeTest, ChallengeChatTest, skor dipisahkan dari integritas |
| Prioritas dan FIFO pemulihan, otorisasi | 8fb569e | ReviewScopeTest, LinkSequenceControlTest |
| SHA-256 kedua berkas, izin per langkah dan interupsi | 91eeb64, b716071 | ShellComparisonTest, ProviderDeviceTest, API 29 |
| Tiga APK, urutan URI dan bukti D/E1 | b3dca4f, 51d49bb | ExternalBoardTest, API 33 |
| Range Android dan crop horizontal | ddc9571 | ProgressVisionTest, VisionDeviceTest |
| Dua koneksi Room, socket, rollback dan waktu startup | 1579fb8, a8f8c95, e6e65f8, 4de32b4 | TransportRecoveryTest, RollbackRowsTest, delapan sampel |
