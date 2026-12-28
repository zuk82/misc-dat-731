# WO-025-R3 · Verifikasi Termux selesai

[CI #72 lulus](https://github.com/zuk82/misc-dat-731/actions/runs/52349563277) · [Handoff R3](r3/HANDOFF.md) · [Audit](r3/AUDIT.md) · [Validasi R3](r3/validation.json) · [Status](r3/NEXT_ACTION.md)

Build, API 29 dan API 33 lulus pada eefd4d7. Termux 0.118.3 berhasil melalui H09 termasuk empat interupsi tanpa replay. Kuota tambahan terpakai 1/1. Tidak ada dispatch tersisa. Dokumen di bawah ini dan validation.json di direktori induk adalah catatan historis R2. Bukti terbaru ada di r3/.

---

# Handoff WO-ASU-CODEX-025-R2

[Draft PR #1](https://github.com/zuk82/misc-dat-731/pull/1) dari codex/asu-takeover-001 menuju development/executor2-stage-e. [Ringkasan](README.md) · [Tindak lanjut](NEXT_ACTION.md) · [Verifikasi](validation.json) · [SHA-256](SHA256SUMS.txt)

## Silsilah dan status

| Tahap | Bukti | Hasil |
|---|---|---|
| WO-024-R1 | f214cf43c80e5d04717dc36b4c4dc7d4681fcb46, HEAD bukti 421c2044eac5c4de682dfc3ba977985bd6e6560a | [#68](https://github.com/zuk82/misc-dat-731/actions/runs/52307383435) lulus 2919 kasus, acuan identitas |
| WO-025 | 98e234a5158d36fdb70278aaeb7efde889bdbd1a | [#69](https://github.com/zuk82/misc-dat-731/actions/runs/52323792984) gagal pada siklus paket dan fixture H09. API 33 lulus |
| WO-025 | 7568cdc78f248a71494f173dd20ed963c8660e6b | [#70](https://github.com/zuk82/misc-dat-731/actions/runs/52326571691) kedua emulator dan Termux asli lulus. Build gagal akibat callback suara di BriefOutcomeTest |
| WO-025-R1 | 1a02e5dac7aedb56b9fc568053feef9f5c981626 | IMPLEMENTED dan VERIFIED_LOCALLY. Reproduksi 16 metode pada delapan suite lulus, Brief 78/80. Tidak ada dispatch R1 tambahan |
| WO-025-R2 | bcd3406a4c63b07f87f55057f0c4c7e51b0a97e1 | VERIFIED_LOCALLY. 26 metode terarah termasuk probe Matrix25 sementara. Regresi tanpa probe 2926/2926, 297 suite. Brief 80/80 |
| Kandidat CI | 016eeb071fb22276e2ddd597d9696745d20d009a | [#71](https://github.com/zuk82/misc-dat-731/actions/runs/52344603432) identik dengan R2 untuk seluruh kode, tes dan workflow. Hanya audit berubah |

[Analisis defect](ROOT_CAUSE_ANALYSIS.md) · [Pemetaan A007 dan rollback](architecture-decisions.md) · [Kontrak](goal-contract.md). Perubahan setelah kandidat CI terbatas pada dokumentasi, bukti dan tiga skrip pengujian emulator di 6f2306f. Source aplikasi tetap sama. Tidak ada kuota tersisa. Jangan mengirim workflow keempat.

## Reproduksi lokal

Gunakan checkout terpisah dan bersih. Linux x86_64, Temurin 17.0.19, Gradle wrapper 8.7, SDK Android 34, build-tools 34.0.0. Atur JAVA_HOME dan ANDROID_HOME. Dependensi harus tersedia di cache untuk mode offline. Di host baru siapkan cache terlebih dahulu atau gunakan perintah Gradle tanpa --offline. Dari akar checkout bcd3406 atau kandidat CI berikut cara menjalankan dua partisi identik. Gunakan berkas skrip untuk menjaga stdin Gradle terpisah.

```bash
set -eu
export RUNNER_TEMP="$(mktemp -d)"
bash tools/ci-native-runtime.sh
sed 's/args=(-I/args=(--offline --max-workers=4 -I/' tools/ci-regression.sh > "$RUNNER_TEMP/regression.sh"
bash "$RUNNER_TEMP/regression.sh"
python3 tools/semantic17.py
python3 tools/ci-summary.py
./gradlew --daemon --offline --max-workers=4 -I tools/ci-native-runtime.gradle :app:assembleDebug :app:compileReleaseKotlin :app:assembleDebugAndroidTest :testboard:assembleDebug :secondboard:assembleDebug :thirdboard:assembleDebug :app:lintDebug
python3 tools/lint-index.py
apk=app/build/outputs/apk/debug/app-debug.apk
"$ANDROID_HOME/build-tools/34.0.0/apksigner" verify --verbose --print-certs "$apk"
"$ANDROID_HOME/build-tools/34.0.0/zipalign" -c 4 "$apk"
unzip -tq "$apk"
```

Pemanggilan awal lewat pipe berhenti setelah tiga suite SQLite. Gerbang kelengkapan menolak hasil parsial. Pemanggilan skrip dari berkas menggunakan kembali tiga suite yang sudah berhasil pada sumber sama dan menjalankan partisi sisanya. ChatProbe22Test, BriefIntegrationTest, TermuxProtocolTest diisolasi satu worker per kelas. Tidak ada retry atas tes gagal atau perubahan matriks SDK. Jeda sesi terjadi saat partisi kedua berjalan. Verifikasi dilanjutkan dari hasil yang selesai.

XML lokal diperiksa per metode. [Ringkasan suite](suites.tsv) dan [digest identitas](identities.json) mengikat modul, kelas dan nama metode dengan tab, urutan leksikografis dan pemisah LF tanpa LF akhir. Dua tes arsitektur dan BriefOutcomeTest termasuk di dalamnya. Hasil lokal 2633 app dalam 283 suite dan 293 discovery dalam 14 suite. Nol gagal, error atau skip. Ada 7 metode tambahan. Debug, instrumentasi, tiga aplikasi fixture dan kompilasi Kotlin release lulus. Lint lokal 0 error, 267 peringatan. Workflow mengolah XML di runner dan hanya mengunggah ringkasan. XML yang disanitasi dalam ZIP berasal dari lokal. Log gate CI dan artefak test-summary menjadi pembanding.

Untuk pengukuran terisolasi jalankan bash audit/codex-025/measure-isolated.sh dari checkout dokumentasi terbaru sesudah menyiapkan runtime. Gunakan median pada baris COST25 dan WHOLE25 setelah mengabaikan satu pasangan pertama per proses. Hasil lama pada metrics.json dipertahankan. performance.json berisi hasil komparatif terpisah. Jangan menjalankan probe Matrix25 di source set regresi.

## Verifikasi dari checkout dokumentasi

```bash
git diff --exit-code bcd3406 016eeb0 -- . ':!audit/codex-025'
git diff --exit-code 016eeb0 HEAD -- app discovery .github
git diff --name-only 016eeb0 HEAD -- tools
bash tools/test-terminal-bootstrap.sh
python3 tools/test-terminal-ready.py
sha256sum -c audit/codex-025/CH25.sha256
(cd audit/codex-025 && sha256sum -c SHA256SUMS.txt)
```

## Distribusi debug

Paket com.example.asu.qxpdjj, versi 0.2 kode 2, min API 29, target 33. Instalasi baru OFF. APK lokal dan runner memakai sertifikat debug sementara dengan nama yang bisa sama. Verifikasi fingerprint sebelum pemasangan. Gunakan AVD uji kosong bila tanda tangan berbeda. Pembaruan dengan adb install -r hanya jika tanda tangan cocok. Jangan hapus data pengguna. Hasil emulator berlaku pada build dari job emulator dengan sumber sama, bukan pengujian byte APK unduhan.

- SHA-256 APK lokal f9d990de5a9b1c550801bee6e2150e91651d4be5b14da92bcf16653aabeb6edd
- SHA-256 sertifikat lokal 100f6482d4f6b7df415247b2233286faa798b9933a846b4457f516fa65717960
- [APK CI #71](https://github.com/zuk82/misc-dat-731/actions/runs/52344603432/artifacts/18070573848) fe8b4930d1bf81e1f86630bb658fb937b9fb2b4de1f46e150aae2e7a9436b26c
- SHA-256 sertifikat CI 7c5c1ba71ea79d9d885e09ed7077da81de5fb9279dc7ec91793743b682eafa34

Kedua APK lolos skema v2, zipalign dan uji ZIP. Artefak APK CI dijadwalkan kedaluwarsa 31 Desember 2026 pukul 17.26 UTC. Lima artefak lainnya pada 4 Januari 2027 UTC. Seluruh 14 arsip #69–71 lolos verifikasi digest GitHub dan CRC. Metadata lengkap di validation.json. ZIP bukti menyertakan hasil terpilih, inventaris internal dan patch tanpa kunci. Simpan kedua APK, ZIP dan checksum distribusi yang terpisah. GitHub memuat bukti tersaring dan identitas, tanpa berkas APK besar.

## Putusan akhir · PARTIAL

- VERIFIED_CI pada [build](https://github.com/zuk82/misc-dat-731/actions/runs/52344603432/job/161896359842). 2926/2926, nol error, gagal dan skip JUnit. Ringkasan 297 suite identik dengan lokal. Digest seluruh kasus serta subset warisan cocok. CH24 48/48, CH25 32/32. Lint 0 error, 278 peringatan. Selisih 11 GradleDependency dari lokal. [Gate](ci71-build.txt).
- VERIFIED_EMULATOR pada [API 33](https://github.com/zuk82/misc-dat-731/actions/runs/52344603432/job/161896360157). Navigasi, vision, restart, reboot, penerima uji, penolakan, penggantian disetujui, hasil salah, terlambat dan kematian pemanggil tanpa replay. [Bukti](ci71-api33.txt).
- PARTIAL pada [API 29](https://github.com/zuk82/misc-dat-731/actions/runs/52344603432/job/161896360698). Upgrade, navigasi dan T40 berhasil. Persiapan Termux gagal sebelum instrumentasi. H09 pada #71 NOT_EXECUTED. VERIFIED_REAL_PROVIDER terbatas pada #70 untuk Termux 0.118.3 termasuk empat interupsi tanpa replay. Diagnostik hard link lama link_denied. Tidak ada klaim hard link berhasil. [Diagnosis dan perbaikan lokal](ROOT_CAUSE_ANALYSIS.md).
- Run #71 berstatus failure. Dua dari tiga job wajib lulus. Replay historical opsional tidak diaktifkan. Tidak ada dispatch keempat. Perbaikan harness 6f2306f hanya VERIFIED_LOCALLY, [50 kontrol](bootstrap-controls.txt). Verifikasi ulang di emulator BLOCKED pada mandat ini.
- VERIFIED_PHYSICAL_DEVICE tidak diklaim. Uji ponsel fisik, Termux 24 jam nyata, layanan berbayar, rilis dan V12 NOT_EXECUTED. [Prioritas selanjutnya](NEXT_ACTION.md).
