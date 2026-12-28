# WO-020 · kelanjutan

Cabang codex/asu-takeover-001, PR #1 tetap draft. Awal 19ca1f84ae493d903f275a8fb0ce1ac6ab091490, produksi WO-019 28c2c21389c0afbc02102381e3de2b0b7f4d1426. Sumber awal [#58](https://github.com/zuk82/misc-dat-731/actions/runs/52234485687) 70db5000d493e41cb188f64732fac453e89055b9. [#59](https://github.com/zuk82/misc-dat-731/actions/runs/52236563653) 533bd4ffc194aa69fc8479bbf032715c87c959e5. Lihat validation.json untuk putusan, bukti dan anggaran. Semua tabel merujuk revisi terkait.

## Reproduksi

Checkout SHA uji di direktori bersih. Gunakan Temurin 17, SDK 34, Gradle wrapper 8.7 dan kunci debug sementara seperti .github/workflows/android-build.yml. Tanpa kredensial AI. Jalankan dari root.

```sh
python3 tools/test-terminal-ready.py
bash -n tools/check-provider.sh
./gradlew :app:testDebugUnitTest :discovery:testDebugUnitTest
python3 tools/semantic17.py && python3 tools/ci-summary.py
./gradlew :app:assembleDebug :app:compileReleaseKotlin :app:assembleDebugAndroidTest :app:lintDebug
"$ANDROID_HOME/build-tools/34.0.0/apksigner" verify --verbose --print-certs app/build/outputs/apk/debug/app-debug.apk
(cd audit/codex-020 && sha256sum -c SHA256SUMS.txt)
```

Cloud lokal memakai cache Gradle dan Maven lokal untuk paket yang belum ada, empat worker, heap 4 GiB, Kotlin in-process. Lint awal terhenti karena httpclient 4.5.6 dan commons-codec 1.10 belum lengkap. Build ulang lulus setelah cache dilengkapi. Untuk CI gunakan langkah runtime Robolectric tersemat workflow termasuk pemeriksaan SHA. AVD khusus GitHub Actions diperlukan untuk tools/hosted-emulator.sh. Jangan menjalankan fixture pada telepon pribadi.

Sumber produksi lokal 7e2ba91, tambahan instrumentation cbaf7c7, koreksi host 533bd4f. Perubahan bukti berikutnya tidak mengubah APK. Untuk membatalkan, gunakan cabang tinjauan terpisah dari SHA bukti lalu revert commit kode dari terbaru ke terlama. Pertahankan register bukti, jangan reset remote atau putar ulang jurnal.

## Probe tambahan di luar 2.870 tes

Salin Transport20.kt ke app/src/test/kotlin/com/example/asu/chat/ pada checkout sementara. Jalankan ./gradlew :app:testDebugUnitTest --tests '*Transport20' terpisah dari pemeriksaan identitas. Pengukuran lokal memakai kotlinc 1.9.24 dengan kelas debug sebagai friend path, classpath runtime test Gradle dan JUnitCore dari direktori app. Robolectric 33, potongan empat karakter. G dan Q adalah transport sintetis pengganti Gemini dan Groq. Periksa transport.tsv. Kasus withdraw dan session memutus fallback sesudah satu kegagalan 429. Kasus fallback mengizinkan dua panggilan. Pemeriksaan hanya berlaku sampai hasil router.

Koreksi terakhir hanya pada pemeriksaan host dan bukti. [#60](https://github.com/zuk82/misc-dat-731/actions/runs/52238728858) menguji c518bc98f58ee76e089fba3d3f25e0fed4393104. Ketiga dispatch WO-020 telah dipakai. Jangan dispatch lagi dengan anggaran ini. Periksa git diff c518bc9 HEAD -- . ':!audit/codex-020' ':!docs/NEXT_ACTION.md' untuk memastikan penyerahan tanpa perubahan sumber.

## Hasil final

#60 lulus build, API 29 dan API 33. 2.870 tes, 281 suite, nol gagal, error dan skip. Lint CI 0/277, lokal 0/266. [Validasi](validation.json) · [Manifest #60](evidence-manifest.json) · [Ringkasan CI](60-build.txt) · [H09](H09.tsv) · [Langkah berikut](NEXT_ACTION.md).

APK debug CI 18028405719, SHA-256 357457442aac0f25204fb40bb1351432acae5854ab60400512f9d36980c7556a. Ambil dengan gh run download 52238728858 -n misc-dat-731-debug-apk sebelum masa retensi habis. Lima arsip dicocokkan dengan digest GitHub dan CRC ZIP. Ringkasan suite sama dengan lokal. Paket bukti chat menyertakan arsip asli CI dan register lama agar bukti tetap dapat diperiksa setelah kedaluwarsa. Jangan menghapus data instalasi yang memakai kunci debug lain.
