# Handoff WO-017-R1

Cabang codex/asu-takeover-001 di [Draft #1](https://github.com/zuk82/misc-dat-731/pull/1) menuju development/executor2-stage-e. Basis WO-016 b08835bf355bdb3eaaaf8b0f27eefea46925d98e. Basis lanjutan a7ce20ba2eea15723661590d4d081c0b63081d61. Sumber R1 291e32e071baeee7c6e74430197fce61d0d9716d. Perubahan sesudahnya hanya laporan dan bukti. Jangan mengatribusikan hasil CI ke HEAD dokumentasi.

## IMPLEMENTED

| Keputusan | Perilaku dan sumber | Verifikasi terkait |
|---|---|---|
| INSPECT | YesterdayWork.priorReceipt menilai identitas langkah, umur dan perintah pada jurnal sebelum melanjutkan. Exit nol sendiri belum membuktikan tujuan. | JournalRecoveryTest, JVM |
| RESUME | LocalInquiry menyimpan draf saat pengguna memeriksa daya. FocusSession mengikat pilihan akhir ke giliran berikut dalam lima menit dan sesi yang sama. | RecoveryBoundaryTest, RecoveryR1Test 1–2, Robolectric 33 |
| REPLAN | TimeBudget menyisihkan cadangan pada rentang lintas tengah malam. FocusSession menghitung ulang tanpa menulis kalender. | RecoveryR1Test 9, TransferR1Test, Robolectric 33 |
| SELECT_AUTHORIZED_ALTERNATIVE | LaunchPlan, DeviceRequest dan LinkSequence mempertahankan URI, mencoba alternatif bernama sebelum dispatch dan membatasi pengulangan target. | RecoveryR1Test 3–4, ExternalBoardTest pada AVD 33 |
| CONTINUE_INDEPENDENT_WORK | RecoveryTurn hanya menerima klausa pemeriksaan independen setelah interupsi. BriefPlan menjalankan maksimal lima topik baca berbeda, timeout per topik, pembatalan induk tetap berlaku. | Integrated17Test, RecoveryR1Test 7–8, TransferR1Test |
| REQUEST_MATERIAL_CLARIFICATION | FileGoal mengenali satu tindakan dan pemeriksaan yang sesuai. AsuChatOrchestrator menawarkan Termux tanpa membuka izin. Kontrol persetujuan sekali pakai dan verifikasi keadaan yang sudah cocok. | JournalRecoveryTest, RecoveryBoundaryTest, ProviderDeviceTest pada AVD 29 |
| ABORT_WITH_REASON | Perintah tambahan dan nama di luar batas ditahan. AttestationLedger mengecek paket aktif, versi dan waktu instalasi bila terikat serta izin RUN_COMMAND untuk berkas Termux. | RecoveryBoundaryTest, DAttestationMemoryIntegrationTest, G36–37 |
| PRESERVE_UNKNOWN | AsuChatOrchestrator mengoordinasi peluncuran dengan mutex. LaunchHistory menjaga tanda hasil sebelumnya yang belum pasti dan menolak callback usang. | RecoveryR1Test 5–6, G16 G40 G51–54 |

Perubahan sebelum R1 termasuk pengukuran ProviderMeter, prioritas UNKNOWN, pengingat dalam sesi, pemisahan instruksi Termux, penguraian agenda dan observasi asinkron. Lihat [temuan](findings.tsv). Tata bahasa dan kontrak masih terbatas. Pengalaman valid yang telah dicabut tidak dipromosikan kembali otomatis. Seleksi pengganti tidak memastikan efek. Sistem tidak mempunyai eksekutor umum untuk setiap aplikasi.

## Reproduksi lokal

Gunakan checkout terpisah, Linux, JDK 17 (lokal Temurin 17.0.19), SDK Android 34, build-tools 34.0.0. Siapkan dependensi Gradle dan Robolectric terlebih dahulu atau hilangkan --offline saat cache kosong. Jalankan dari akar checkout sumber.

```sh
export RUNNER_TEMP="$(mktemp -d)"
bash tools/ci-native-runtime.sh
bash gradlew -I tools/ci-native-runtime.gradle --offline --daemon --max-workers=4 --continue :app:testDebugUnitTest :discovery:testDebugUnitTest :app:assembleDebug :app:compileReleaseKotlin :app:assembleDebugAndroidTest :testboard:assembleDebug :secondboard:assembleDebug :thirdboard:assembleDebug :app:lintDebug
python3 tools/semantic17.py
python3 tools/ci-summary.py
python3 tools/lint-index.py
```

Untuk evaluasi sebelum perubahan, overlay hanya TransferR1Test.kt, RecoveryR1Test.kt dan r1.tsv dari 7f003d6 pada checkout B terpisah. Jalankan tiga filter --tests '*TransferR1Test' --tests '*RecoveryR1Test' --tests '*Challenge17Test' pada :app:testDebugUnitTest. Baca keluaran R1, RREC, CH17 dan REC17 dari XML. Pengukuran ulang menggunakan bukti ZIP terurai di direktori terpisah dapat memakai perintah berikut dari checkout R1 dengan E menunjuk akar bukti.

```sh
python3 tools/evaluate-strategy.py a7ce20ba2eea15723661590d4d081c0b63081d61 291e32e071baeee7c6e74430197fce61d0d9716d "$E/before-challenge.xml" "$E/final-challenge.xml"
git diff --exit-code 291e32e071baeee7c6e74430197fce61d0d9716d HEAD -- app discovery tools .github
(cd audit/codex-017 && sha256sum -c SHA256SUMS.txt)
```

Dua perintah terakhir memerlukan checkout dokumentasi terbaru. Untuk membatalkan perubahan R1, evaluasi revert terpisah di cabang kerja dari 291e32e lalu f3a5ccf. Pertahankan tes dan gate, laporkan kembali kegagalan sebelum mengusulkan rollback. Jangan ulangi aksi jurnal atau menghapus data untuk memaksa pemulihan.

## Bukti versi

- [#50](https://github.com/zuk82/misc-dat-731/actions/runs/52186974920) pada 9c42126 gagal pada ChallengeChatTest.independentDecisions, ChallengeChatTest.localOutcomes dan FieldChatTest.localOutcomes. Kedua emulator lulus. Prioritas pemeriksaan independen diperbaiki di B.
- [#51](https://github.com/zuk82/misc-dat-731/actions/runs/52188493950) pada a7ce20b lulus tiga job. Sebanyak 2847 kasus dalam 271 suite. Lint 0 error, 278 peringatan. Metadata artefak, SHA APK dan sertifikat cocok dengan mandat.
- VERIFIED_LOCALLY pada 291e32e. App 2561/261 dan discovery 293/14 dalam format kasus/suite. Total 2854/275, gagal 0, error 0, dilewati 0. Semua 2847 identitas lama cocok, tambahan tujuh metode pada empat kelas. Lint 0 error, 266 peringatan. Kompilasi release Kotlin, APK debug, APK instrumentasi dan tiga aplikasi fixture berhasil. Tidak ada rilis.
- [#52](https://github.com/zuk82/misc-dat-731/actions/runs/52196002227) pada 291e32e memakai dispatch terakhir. Tidak ada jatah ulang.

## Instalasi terisolasi

Paket com.example.asu.qxpdjj versi 0.2 kode 2, min API 29, target 33. Mode awal OFF. Periksa sha256sum dan apksigner verify --verbose --print-certs sebelum memasang satu APK debug pada profil uji kosong. Identitas debug CN=Android Debug, O=Android, C=US tidak unik. Cocokkan fingerprint SHA-256. Kunci debug mesin lokal, job build dan job emulator dapat berbeda. Gunakan adb install -r hanya dengan tanda tangan cocok. Jika berbeda gunakan AVD kosong dan pertahankan data lama. Tidak ada perubahan pada perangkat pengguna.

- APK lokal 6206f79d34df8d876b8b74077bbc4d30e6727a11a3356b43c44fd01392a17300
- Sertifikat lokal 100f6482d4f6b7df415247b2233286faa798b9933a846b4457f516fa65717960
- [APK CI #52](https://github.com/zuk82/misc-dat-731/actions/runs/52196002227/artifacts/18009744047) f650113992b1afbfbe2ca0193cd42e025283cdbf0ebb125132f51ebb0bf3ba20
- Sertifikat CI #52 e7a78f09656a40aed0cbf8ee77f0e704ee805ce50a7006e53d9b241de838a095

Kedua APK lolos apksigner v2, zipalign dan pemeriksaan ZIP. Retensi GitHub APK #52 sampai 31 Desember 2026 pukul 00.49 UTC, bukti lain sampai 4 Januari 2027 UTC sesuai API saat pengunduhan. Seluruh 13 artefak #50–52 diperiksa melalui digest SHA-256 dan CRC ZIP. Lihat [metadata](validation.json) dan [manifest](evidence-manifest.json). Simpan APK serta ZIP bukti yang diserahkan terpisah. Git hanya memuat catatan tersaring.

## Putusan #52 · FAILED 2/3 job lulus

- VERIFIED_CI untuk [build](https://github.com/zuk82/misc-dat-731/actions/runs/52196002227/job/161406501963). [275 suite](suites.tsv) dan 2854 identitas sama dengan lokal. Semua gate CH dan R1 lulus. Lint 0 error dan 277 peringatan. Selisih dari lokal adalah 11 GradleDependency. Dibanding #51 jumlah StaticFieldLeak turun satu.
- VERIFIED_EMULATOR untuk [API 33](https://github.com/zuk82/misc-dat-731/actions/runs/52196002227/job/161406501905). Pengganti terotorisasi, perubahan tujuan, penerimaan URI, penolakan rangkaian, restart, reboot dan verifikasi negatif. Bukti hanya untuk aplikasi fixture.
- PARTIAL untuk [API 29](https://github.com/zuk82/misc-dat-731/actions/runs/52196002227/job/161406501642). Upgrade, navigasi dan T40 lulus. BLOCKED saat persiapan penyedia. APK Termux lolos hash dan instalasi. Start dingin berhasil. Tidak muncul baris ResumedActivity Termux atau Termux view count sebelum FAIL provider. Di tools/check-provider.sh fungsi ready menuntut aktivitas aktif sebelum memeriksa widget dan memasukkan perintah. Tidak ada provider.txt atau bukti H09 dari job ini. Gejala sesuai kegagalan pemeriksaan awal foreground. Penyebab spesifik tidak terbukti. Lima kontrol XML lokal untuk tools/terminal-ready.py lulus, tanpa menguji AVD. Workspace lokal tidak memiliki /dev/kvm atau emulator SDK.
- VERIFIED_REAL_PROVIDER hanya pada versi terdahulu #51 di AVD 29, Termux 0.118.3. Ada bukti perbandingan digest, efek berkas, pencabutan akses, proses terputus, hasil terlambat dan larangan replay. Diagnostik hard link lama melaporkan link_denied, bukan bukti bahwa hard link berhasil. Pada #52 ProviderDeviceTest termasuk usulan implisit dan persetujuan sekali pakai NOT_EXECUTED. VERIFIED_PHYSICAL_DEVICE tidak diklaim. Pengujian 24 jam nyata belum dilakukan.

Lihat [ringkasan log](ci52.txt). Dukungan perangkat pengguna tetap belum dinilai. Seluruh tiga dispatch telah digunakan.
