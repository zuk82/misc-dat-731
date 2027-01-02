# Serah terima WO-014

Cabang codex/asu-takeover-001 · [Draft #1](https://github.com/zuk82/misc-dat-731/pull/1) · basis ef2a597402f38ede03b6de2e0cb8a618b4f8b8ba. Buka [NEXT_ACTION](NEXT_ACTION.md) sebelum bekerja. [Penutupan WO-013](wo013-closure.md) memisahkan hasil historis.

## Reproduksi

Checkout SHA sumber teruji pada [validation.json](validation.json). Gunakan JDK 17, Android SDK 34 dan Gradle 8.7. Simpan keystore debug di luar Git mengikuti [petunjuk WO-012](../codex-012/HANDOFF.md). Jangan jalankan skrip host pada telepon pengguna.

```sh
./gradlew :app:testDebugUnitTest :discovery:testDebugUnitTest
python3 tools/ci-summary.py
./gradlew :app:assembleDebug :app:compileReleaseKotlin :app:assembleDebugAndroidTest :app:lintDebug
./gradlew :testboard:assembleDebug :secondboard:assembleDebug :thirdboard:assembleDebug
python3 tools/lint-index.py
apk=app/build/outputs/apk/debug/app-debug.apk
"$ANDROID_HOME/build-tools/34.0.0/apksigner" verify --verbose --print-certs "$apk"
sha256sum "$apk"
```

Gunakan workflow Android debug build hanya dengan kuota baru atau tersisa. AVD API 29 dan 33 bersifat sekali pakai. Skrip mengubah izin, menghentikan proses, menyalakan ulang emulator dan menghapus berkas uji. Periksa setiap hasil provider.txt meski job keseluruhan gagal. Satu kegagalan tetap menggagalkan job.

## Pemasangan dan pemulihan

Paket com.example.asu.qxpdjj versi 0.2 kode 2, minSdk 29 dan targetSdk 33. Cocokkan paket, kode versi, sidik sertifikat dan hash berkas. Gunakan adb install -r hanya dengan sertifikat yang sama dan versi yang kompatibel. CI memakai kunci sementara. Untuk identitas berbeda gunakan emulator kosong atau bangun dengan kunci debug sebelumnya yang sah. Jangan menghapus instalasi untuk memaksa pembaruan.

Untuk pemulihan sumber, buat cabang lokal dari SHA teruji atau tinjau pembalikan commit WO-014 dalam urutan terbalik tanpa mengubah riwayat remote. Room tetap v18. Biner lama tidak membaca indeks baru. Pertahankan salinan data uji sebelum rollback. Memulihkan biner tidak membatalkan efek eksternal. Jangan mengulang mutasi pada hasil yang belum pasti.

ACC-01 tetap OFF. CP-08 hingga CP-19 memerlukan bukti berurutan. V12 dan keputusan penerimaan akhir ada pada pemilik.
