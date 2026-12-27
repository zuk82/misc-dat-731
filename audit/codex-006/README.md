# aSu · WO-ASU-CODEX-006

Cabang codex/asu-takeover-001, [Draft PR #1](https://github.com/zuk82/misc-dat-731/pull/1) ke development/executor2-stage-e. Mulai dari 094c144906b7f0d3c0d253bfb07aeb88ff4c8591. Baca main:AGENTS.md dan [status](status.tsv), [register](acceptance.tsv). Rilis tidak diizinkan.

## Rekonstruksi WO-005

Dari ee412aa hingga 30c72fd (38 berkas, +961/−122), 5924200 memvalidasi revisi draf, 2309879 mengikat tiket sesi, f2e6473 menambah target Accessibility eksternal dan 30c72fd memperbaiki referensi agenda. [CI #21](https://github.com/zuk82/misc-dat-731/actions/runs/52043312220) sukses di 30c72fd107b46903cb0710293f54b78fef2ac561. Angka warisan 2409 + 293. f9ac213 (+66/−9, 7 berkas) menampilkan penahanan tugas dan memperkecil ruang solver. 094c144 (+84/−15, 11 berkas) memeriksa ulang otorisasi peluncuran dan Web. Total 15 berkas unik setelah CI. Tidak ada perubahan lokal pendahulu yang tersedia.

Validasi ulang dengan JDK 17, SDK 34 dan ./gradlew :app:testDebugUnitTest :discovery:testDebugUnitTest :app:assembleDebug :app:compileReleaseKotlin :app:assembleDebugAndroidTest :testboard:assembleDebug :app:lintDebug lalu python3 tools/ci-summary.py. Gunakan workflow android-build.yml pada cabang kerja untuk emulator terisolasi.

## WO-006

Kandidat sumber 938f1d7f6e2825d58bf096e72c2a8e044b2488e8 · [CI #24](https://github.com/zuk82/misc-dat-731/actions/runs/52048902689) · [CI #23](https://github.com/zuk82/misc-dat-731/actions/runs/52048134561). [CI #22](https://github.com/zuk82/misc-dat-731/actions/runs/52046124264) lulus di a8610b9 sebelum riwayat kontrol dan pemeriksaan ulang nilai tersimpan.

- 8f237bd, 81ee336 dan 7125480 mengikat izin sekali pakai ke proses serta tiket sesi. Mode OFF sebelumnya juga membersihkan izin, tetapi bergantung pada penyimpanan. ExecutionControl sekarang membersihkan langsung, menahan eksekusi jika penulisan gagal, dan mencoba menyimpan STOP dengan generasi baru. Jika semua penulisan gagal lalu proses mati, penahanan tugas lama belum terjamin. Callback planner dan Termux memeriksa tiket asal. Pembatalan pencarian tidak diteruskan ke penyedia kedua.
- 8e83070 mempertahankan satu revisi agenda dalam profil dan sesi yang sama selama maksimal 15 menit. “Pindahkan tugas paling ringan ke besok” memakai durasi, meminta klarifikasi jika seri atau wajib. “Gunakan rencana sebelumnya” memulihkan draf. Pembatalan satu langkah ini hanya berlaku untuk draf. Belum ada penjadwalan ulang efek eksternal.
- a8610b9 menghubungkan pertanyaan terbatas ke SituationEngine, Room dan ToolRegistry sebelum riwayat atau model. “Cek sisa baterai, jawab rinci dan beri saran” mengutamakan instruksi saat ini. “Langkah apa yang terakhir berhasil?” membaca proyeksi D yang masih sah dan memberi saran berdasarkan risiko pengulangan. BoardPipeline menguji keputusan sebelum dan sesudah pencabutan atau penghapusan. Tidak ada pelatihan atau pengiriman data ke model. Belum ada pemilihan aplikasi otomatis berdasarkan kebiasaan.
- 8035e6c dan d2ef9ce menampilkan status penahanan di Chat, riwayat anonim di Pengaturan → Mode Operasi dan pemeriksaan hasil tulis kontrol. Riwayat pengaturan perangkat berisi waktu dan jenis perubahan saja, maksimal 20 per kategori. Tidak merekam nama aplikasi, konten tugas, atau riwayat izin OS.
- c66d3c3 dan 9a5a9ed menjalankan target terpisah dan pengujian startup. Pada #22, API 33 mengonfirmasi MAIN dan VIEW /kenari sekali, label halaman tertunda, penolakan, pergantian sesi dan target terbatas. Sepuluh skenario Accessibility termasuk terminasi saat efek berlangsung. Penerima selesai satu kali dan pemulihan menghasilkan RESULT_UNKNOWN. Enam batas restart tambahan lulus. Bukti ini terbatas pada Android terisolasi. Tidak ada pengiriman publik.

## CP-11 dan CP-12

Teks 102 kriteria sama dengan audit/master-integration-001/04_CRITERIA_102_STATUS.tsv di b855838. Seluruh 142 kunci dan teks WO-004 dipertahankan. Dari 3 lokal, 125 parsial dan 14 belum diuji menjadi 3 lokal, 4 emulator, 128 parsial, 6 belum diuji dan 1 terhambat. Bukti emulator meliputi UAC-05, K11, K16 dan jalur Accessibility. ACC-01 terhambat karena default OFF bertentangan dengan Mandiri. Tetap OFF sampai ada keputusan pemilik. UAC-06, UAC-15, V12 dan tiga provider belum diuji. Tidak ditemukan jalur Vision atau pengambilan screenshot produksi. Foto layar CI diambil host AVD. Lihat batas tiap jalur pada delapan baris terakhir register.

Pada #22, am start -W TotalTime API 29 untuk 094c144 adalah 4005 ms, setelah upgrade 4102 ms dan kembali 15 ms. API 33 mencatat 3336 ms dan kembali 840 ms. Satu pengukuran per kondisi, tidak cukup menyimpulkan regresi. Lanskap API 29 masih terlihat terang pada #22 sesudah perintah night. API 33 terlihat gelap. Pemeriksaan marker data privat tidak membuktikan migrasi seluruh isi Room. Gunakan APK dari satu kunci untuk pengujian upgrade. Kunci lokal berbeda dari kunci sementara CI.

Untuk melanjutkan, uji klaim D sebelum peluncuran Intent dan URI serta proyeksi E1 hanya setelah bukti tujuan cocok. Matikan proses ketika halaman masih memuat, periksa jumlah penerimaan dan larang pengulangan otomatis. Untuk rollback, hentikan distribusi debug dan gunakan commit korektif. Pertahankan penanda retired, generasi tugas dan pengikatan izin.

## Pemulihan validasi

Pada d2ef9ce kedua job emulator #23 sukses. Satu uji Rev7CoreVerificationTest gagal pada build dan lokal. Pemeriksaan nilai sesudah commit memakai contains yang tidak disediakan simulasi SharedPreferences tersebut. 938f1d7 membaca nilai string ID izin langsung untuk memastikan penghapusan. Tidak ada asersi yang dihapus. Uji terarah terpisah menjalankan empat kasus Rev7 dan satu ModeReasoningTest. Semua lulus. Uji yang baru membandingkan empat respons chat produksi di tiga mode, tanpa riwayat tertulis atau tugas baru.

Lingkungan lokal memakai Temurin 17.0.19, Gradle 8.7, SDK 34, Robolectric dan JAR instrumentasi Android 10, 13, 14, 15 yang diverifikasi SHA-256. Cache awal tidak memuat org.json 20240303 dan JAR API 29. Percobaan terarah awal juga membaca kompilasi sebelum PolicyHistory tersedia. Gunakan satu proses Gradle per direktori keluaran dan jalankan ulang setelah semua sumber siap. Daftar nama untuk 116 kasus terarah WO-005 tidak tersedia. Bukti yang dapat dicocokkan adalah seluruh suite dan AuditIndependentTestR2A.boundaryGrid dengan enam titik perubahan dikalikan dua belas kondisi, dihitung sebagai satu kasus JUnit.

## Hasil akhir WO-006

[Ringkasan mesin dan retensi](validation.json) · [Bukti penerima dan restart](emulator.txt) · [API 29](https://github.com/zuk82/misc-dat-731/actions/runs/52048902689/job/160934998666) · [API 33](https://github.com/zuk82/misc-dat-731/actions/runs/52048902689/job/160934998271) · [Build](https://github.com/zuk82/misc-dat-731/actions/runs/52048902689/job/160934998648).

#24 memuat 2.429 kasus aplikasi dan 293 discovery, 239 kelas. Tambahan 20 kasus terhadap #21, termasuk empat kasus WO-005 pasca-CI. Semua kelas #21 dipertahankan. Register mempertahankan ruang lingkup bukti #22. Pengulangan #24 mencakup keenam restart, MAIN, VIEW dan sepuluh skenario target. Kontrol, rekomendasi dan draf masih memiliki batas yang dijelaskan di atas.

| CP-12 | Hasil pada #24 | Batas |
|---|---|---|
| API 29 | Pembukaan dingin 4345 ms sebelum upgrade, 2409 ms sesudahnya. Kembali ke aplikasi 493 ms | Kunci sama untuk dua build di runner, marker privat bertahan |
| API 33 | Instalasi baru, pembukaan dingin 2138 ms, kembali 329 ms | Satu sampel emulator, bukan uji ANR atau beban |
| UI | Dashboard potret, rotasi lanskap, tema gelap API 33 | API 29 tetap terang. Gambar restored API 33 masih 1920×1080. Geser tidak membuktikan perpindahan halaman. Belum TalkBack |
| Penyimpanan | RoomMigration16Test dan rangkaian migrasi lama | Tidak ada migrasi baru. Upgrade data pengguna nyata tidak diuji |
| Isolasi | compileReleaseKotlin, tidak ada kelas BoardFixture di keluaran release. LaunchBoundary dan RemediationFaults tanpa injeksi di bytecode release | Tidak menandatangani atau menerbitkan release |

Bukti lengkap diserahkan sebagai ASU-WO-CODEX-006-EVIDENCE.zip di workspace beserta APK debug lokal dan SHA256SUMS.txt. Bukti ringkas GitHub tetap tersedia setelah artefak Actions kedaluwarsa. Simpan arsip lengkap sebelum workspace berakhir. Gunakan git diff --exit-code 938f1d7 HEAD -- . ':!audit/codex-006' ':!docs/NEXT_ACTION.md' untuk mengecek kesetaraan sumber.

Hasil lokal 938f1d7 cocok byte demi byte dengan ringkasan kelas #24. Gradle memakai kembali hasil 293 discovery sesudah pengujian ulang API 29. CI menguji kedua modul dari checkout runner. Tidak ada gagal, error, atau skip JUnit. Lint lokal 0 error dan 304 peringatan dibanding 309 yang dilaporkan WO-005 dan 317 pada WO-004. Angka tepat 309 tidak diukur ulang di checkout lama. Tiga run dipakai. #22 sukses, #23 gagal pada satu kasus, #24 sukses pada ketiga job.

APK lokal aSu-WO-006-debug.apk 32.347.184 byte lulus apksigner v2, zipalign dan pemeriksaan arsip. [APK CI](https://github.com/zuk82/misc-dat-731/actions/runs/52048902689/artifacts/17952037726) diunduh dan diverifikasi terpisah. SHA-256 APK di dalam ZIP CI adalah 1ec0ab181d612c29a22cc270e4b612b84a3e9580818dd2f172c9ea0841e6e512. Seluruh digest ZIP #24 cocok dengan GitHub. Bukti emulator dan ringkasan uji disimpan dalam paket bukti. APK CI kedaluwarsa 30 Desember 2026, bukti emulator 3 Januari 2027 UTC. Kunci debug bukan kunci rilis.
