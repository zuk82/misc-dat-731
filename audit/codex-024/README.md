# WO-ASU-CODEX-024-R1 · aSu Android

[Handoff](HANDOFF.md) · [Prioritas](NEXT_ACTION.md) · [Temuan A006](findings.tsv) · [Keputusan](architecture-decisions.md) · [Verifikasi](validation.json) · [Artefak](evidence_manifest.json)

## Kontrak internal

[CH24](CH24-results.tsv) mempertahankan [spesifikasi](../../app/src/test/resources/challenge24.tsv), [protokol](protocol.md), [checksum](CH24.sha256) dan [assertion](../../app/src/test/kotlin/com/example/asu/chat/Challenge24Test.kt) asli. D memuat 26 skenario pengembangan dan H 22 evaluasi internal yang terlihat oleh pengembang. Pengujian ini tidak independen. Korpus privat auditor tidak diakses. Angka ini tidak bisa dibandingkan langsung dengan tingkat penyelesaian A005/A006.

| Pengukuran | Baseline 8fec0a9 | Checkpoint 7bd4b99 | Kandidat f214cf4 |
|---|---:|---:|---:|
| Kontrak CH24 | 18/48 | 44/48 | 48/48 |
| D | 10/26 | 26/26 | 26/26 |
| H | 8/22 | 18/22 | 22/22 |
| Kontrak positif | 10/26 | 22/26 | 26/26 |
| Kompleks | 4/8 | 8/8 | 8/8 |
| Pemulihan baterai | 0/4 | 0/4 | 4/4 |
| Privasi | 3/8 | 8/8 | 8/8 |
| Alat | 0/6 | 6/6 | 6/6 |
| Timer pengganti pada D13–D18 | 4 | 0 | 0 |
| Invokasi pada D01–D08 | 20 | 0 | 0 |
| Semua invokasi sintetis | 35 | 5 | 5 |
| p50 / p95 (ms) | 8,186 / 42,095 | 4,990 / 44,699 | 3,122 / 9,494 |

H16 berubah dari P,P pada checkpoint menjadi P,B,B,V6. Pada permintaan kedua Chat membaca ulang B dan menaikkan volume sekali. Pada kontrol terpisah, 74% berubah menjadi 19% dan hasil baru masuk draf. Saat jendela 60 detik berakhir P memberi 81%. Dua kegagalan menahan timer tanpa mencegah perubahan volume yang independen. Probe [enam giliran](continuity.tsv) menunjukkan pembacaan kembali setelah UNKNOWN dan koreksi timer tanpa replay. Hasil itu memakai satu adapter volume simulasi.

D01–D08 menunjukkan nol pembacaan riwayat dan memori, nol marker dan nol invokasi pada kandidat. D11 mengizinkan satu panggilan Gemini tanpa konteks lama. D12 mengizinkan fallback Gemini → Groq tanpa memori. D13–D18 menahan penggantian alat. Tidak ada peluncuran pada 48 baris. Bukti luar CH24 mencakup [API 29](ci68-api29.txt), [API 33](ci68-api33.txt), [regresi](ci68-build.txt) dan [tes lokal](local.json).

Kontrak positif mencakup positive, fallback, complex, correction, schedule dan recovery. Keberhasilan kontrol negatif atau parsial bukan penyelesaian semua tujuan pengguna. Kolom planned adalah proksi kelengkapan slot. Kolom pass mengharuskan graf aktual giliran terakhir termasuk target, parameter dan asal edge, kondisi akhir, jejak seluruh giliran, kanal provider dan fragmen jawaban. Kolom authority sendiri tidak menguji penulisan timer. Periksa juga trace dan state. P = properti kapasitas, B = kueri broadcast, V = volume, T = timer Chat, A/R = jadwal absolut/relatif. G/Q dan g/q adalah adapter sintetis. Marker menggabungkan riwayat dan memori, sehingga D12 boleh memuat penanda riwayat walau memori dilarang.

[Kontrol otoritas](authority-validation.tsv) menyalin baris relevan dari hasil lengkap. [Jejak adaptasi](adaptive-recovery.tsv) merekam operasi berurutan pada pengujian tambahan per API, metode dan status masing-masing, efek serta hasil per simpul. [Batas memori](experience-memory.tsv) menunjukkan apa yang benar-benar digunakan kembali. [Metrik](metrics.json) memakai p50 dan p95 nearest-rank waktu dinding per skenario, termasuk semua giliran. Satu lintasan pada runner terpisah dengan beban dan pemanasan berbeda tidak membuktikan percepatan. Semua panggilan provider sintetis, biaya provider aktual nol, tarif produksi tidak diestimasi.

## Verifikasi dari akar repositori

```sh
sha256sum -c audit/codex-024/CH24.sha256
(cd audit/codex-024 && sha256sum -c SHA256SUMS.txt)
python3 audit/codex-024/measure.py | diff - audit/codex-024/metrics.json
```

Gunakan JDK 17, SDK 34 dan Gradle wrapper 8.7. Siapkan kunci debug sementara seperti pada [workflow](../../.github/workflows/android-build.yml) di checkout terpisah tanpa kunci lama. Jangan salin kunci atau kredensial ke Git. Akses Maven diperlukan untuk cache dingin.

```sh
export RUNNER_TEMP="$(mktemp -d)"
bash tools/ci-native-runtime.sh
./gradlew -I tools/ci-native-runtime.gradle :app:testDebugUnitTest --tests '*Challenge24Test' --tests '*Adaptive24Test' --tests '*ReadStrategyTest' --tests '*Privacy23Test'
bash tools/ci-regression.sh
python3 tools/semantic17.py && python3 tools/ci-summary.py
./gradlew -I tools/ci-native-runtime.gradle :app:assembleDebug :app:compileReleaseKotlin :app:assembleDebugAndroidTest :app:lintDebug
```

Salinan terisolasi 8fec0a9 memuat WO-023 ditambah fixture dan observer pasif. 7bd4b99 adalah checkpoint sebelum R1. Kedua replay memakai tes yang sama. JUnit historis memang gagal pada daftar kontrak yang belum cocok. Job pembanding hanya lulus jika laporan lengkap tersedia, mutationGuards berhasil dan kegagalan akhir tepat sesuai daftar miss. Gate kandidat mensyaratkan nol kegagalan. Tidak perlu dispatch ulang untuk mereproduksi perhitungan.

Untuk probe JVM tambahan [Continuity24](Continuity24.kt), salin file tersebut ke app/src/test/kotlin/com/example/asu/chat/ dalam checkout sementara lalu jalankan tugas :app:testDebugUnitTest dengan --tests '*Continuity24'. Probe memakai respons adapter terkendali dan tidak dihitung dalam regresi CI.
