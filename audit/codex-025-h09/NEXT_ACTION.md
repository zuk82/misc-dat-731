# WO-025-H09 · PARTIAL

**Keputusan terakhir** — tunggu audit independen mengikuti [handoff](HANDOFF.md). Dua dispatch terpakai, nol tersisa. CI #74 lulus pada 1e2fa9c. Perubahan teardown 78c43fb diverifikasi lokal. Audit harus membedakan pengukuran provider, simulasi lokal, pemulihan lintas proses dan uji fisik. Jangan memulai WO-026.

## Riwayat checkpoint, dari awal ke akhir
Remote 303a7f6, audit 35f590a, CI #72 eefd4d7 verified successful, no runs active. Two new dispatches remain. Next reproduce F2 and F1 then integrate recovery and provider diagnostics. No baseline CI.

Checkpoint after 1a179ab. Baseline two targeted failures on unmodified app via Gradle. Two claims accepted after rollback. Unrelated read cleared verification. API 29 brief fixture counted zero for one matching death. Corrections in review, local regression started, CI 0/2 used.

Candidate c6b1230 with fixture correction to v20 and separate lifecycle fixture output. Six targeted tests pass. 20 migration/script checks and 145 related checks pass after correcting the future-version fixture. Integrated local regression started. Reserve first H09 dispatch on this checkpoint. One correction dispatch remains after launch.

CI #73 on 803aba9. API 33 passed. API 29 first upgrade preserved 19+19 rows. Rollback to 0ac68c3 failed to regain foreground after schema version bump. Later provider steps reported REJECTED and no baseline journal for revocation. Lifecycle summary unreadable. No inference about #71. Preserve v18 identity and assign admission metadata in an additive table on the same SQLite transaction. Filter lifecycle logcat at source. Recheck local partitions, probes and real rollback before verdict. One dispatch remaining.

CI #74 launched once at 1e2fa9c9656f5574629c21e393a4dd53e328e264, run 52368864064. Two dispatches used, zero remaining. No retry. Targeted v18 tests passed including fresh Room connection and a masked callback. Finish local partitions, capture both CI outcomes and verify distribution.

Checkpoint 1e2fa9c · API 33 lulus restart, rute eksternal dan reboot. AdmissionProbe lokal lulus 8 pasang, dua kegagalan penyimpanan dan retry setelah penolakan. Regresi lokal menemukan Phase4 test13 sekali, lulus tiga kali terpisah. Tunggu regresi terpadu ulang, API 29 dan build. Kuota tetap 0.

Sesudah dispatch terakhir, koreksi hanya teardown Phase4CoreFunctionalityTest. Sebelum dan setelah, pengukuran 100 pengulangan menunjukkan 141 lalu 0 pelepasan fixture saat callback masih aktif. Periksa ulang lokal. Tidak ada perubahan aplikasi atau dispatch tambahan.

CI #74 selesai 3/3 job wajib lulus. API 29 Termux 0.118.3, 4/4 interupsi tanpa replay. Enam artefak diambil, CRC dan SHA-256 cocok. APK v2 terverifikasi. Regresi lokal pada 78c43fb (teardown saja di luar audit) sedang berlangsung. Tidak ada sisa dispatch.

Checkpoint akhir. Hasil 2.935 uji lokal sama dengan CI, lint lokal selesai terpisah setelah interupsi lingkungan. Lihat validation.json, SHA256SUMS.txt dan HANDOFF.md. Menunggu audit independen.
