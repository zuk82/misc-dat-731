# WO-ASU-CODEX-022 · handoff

Cabang codex/asu-takeover-001 di [Draft PR #1](https://github.com/zuk82/misc-dat-731/pull/1). Mulai dari [ringkasan](README.md), [hasil mesin](validation.json), [manifest](evidence_manifest.json) dan [langkah penerus](NEXT_ACTION.md). Basis 2e2e67c699ad7c24f869410f674f72671334ccaa. Rekonsiliasi 0414384, protokol ef8eaf6, penghubung 7cf59c9, scheduler 0f65c70, fixture 7908ef1, koreksi dan pengujian tambahan e46c19f. [Keputusan](architecture-decisions.md) dan [temuan](findings.tsv).

## Reproduksi

Gunakan JDK 17, SDK 34, build-tools 34.0.0 dan wrapper Gradle 8.7. Siapkan debug.keystore sementara sesuai .github/workflows/android-build.yml pada checkout baru. Jangan masukkan kunci ke Git. Untuk jalur CI gunakan RUNNER_TEMP kosong dan jaringan Maven yang diizinkan.

```sh
git switch --detach e46c19f1a9325f8063e84d251fd199f62a7bb4f9
sha256sum -c audit/codex-022/CH22.sha256
export RUNNER_TEMP=$(mktemp -d)
bash tools/ci-native-runtime.sh
./gradlew -I tools/ci-native-runtime.gradle :app:testDebugUnitTest :discovery:testDebugUnitTest
python3 tools/semantic17.py && python3 tools/ci-summary.py
./gradlew -I tools/ci-native-runtime.gradle :app:assembleDebug :app:compileReleaseKotlin :app:compileDebugAndroidTestKotlin :app:lintDebug
"$ANDROID_HOME/build-tools/34.0.0/apksigner" verify --verbose app/build/outputs/apk/debug/app-debug.apk
```

Lihat [perbandingan](reproduce.md) untuk kontrol sebelum perubahan. Lokal memakai Temurin 17.0.19, Gradle offline, repositori Maven sementara untuk dependensi yang hilang, SDK Robolectric non-prainstrumentasi 29/33/34/35 dan maksimum empat worker. JAR commons-codec 1.10 ber-SHA-256 4241dfa94e711d435f29a4604a3e2de5c4aa3c165e23bd066be6fc1fc4309569 dipilih eksklusif melalui init script lokal. Tidak ada perubahan versi. APK CI dan lokal mempunyai kunci debug berbeda. Jangan memasang di atas data penting.

Rollback melalui revert terpilih dalam urutan terbalik pada cabang baru. Batalkan pengingat dan timer persisten sebelum downgrade. Tidak ada migrasi Room. Tidak ada merge, release, perubahan main, arsip atau kewenangan V12. Gunakan [register WO-020](../codex-020/HANDOFF.md) dan [WO-021](../codex-021/HANDOFF.md) sebagai dasar tanpa menyalin daftar acceptance, sembilan rute, blueprint dan H09.
