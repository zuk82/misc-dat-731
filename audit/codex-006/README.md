# aSu · WO-ASU-CODEX-006

Cabang codex/asu-takeover-001, [Draft PR #1](https://github.com/zuk82/misc-dat-731/pull/1) ke development/executor2-stage-e. Mulai dari 094c144906b7f0d3c0d253bfb07aeb88ff4c8591. Baca main:AGENTS.md dan [status](status.tsv), [register](acceptance.tsv). Rilis tidak diizinkan.

## Rekonstruksi WO-005

Dari ee412aa hingga 30c72fd (38 berkas, +961/−122), 5924200 memvalidasi revisi draf, 2309879 mengikat tiket sesi, f2e6473 menambah target Accessibility eksternal dan 30c72fd memperbaiki referensi agenda. [CI #21](https://github.com/zuk82/misc-dat-731/actions/runs/52043312220) sukses di 30c72fd107b46903cb0710293f54b78fef2ac561. Angka warisan 2409 + 293. f9ac213 (+66/−9, 7 berkas) menampilkan penahanan tugas dan memperkecil ruang solver. 094c144 (+84/−15, 11 berkas) memeriksa ulang otorisasi peluncuran dan Web. Total 15 berkas unik setelah CI. Tidak ada perubahan lokal pendahulu yang tersedia.

Validasi ulang dengan JDK 17, SDK 34 dan ./gradlew :app:testDebugUnitTest :discovery:testDebugUnitTest :app:assembleDebug :app:compileReleaseKotlin :app:assembleDebugAndroidTest :testboard:assembleDebug :app:lintDebug lalu python3 tools/ci-summary.py. Gunakan workflow android-build.yml pada cabang kerja untuk emulator terisolasi.

## WO-006

Kandidat sumber d2ef9cef4fb209593e0eaacc8b1b26bc3754d958 · [CI #23](https://github.com/zuk82/misc-dat-731/actions/runs/52048134561). [CI #22](https://github.com/zuk82/misc-dat-731/actions/runs/52046124264) lulus di a8610b9 sebelum riwayat kontrol dan pemeriksaan ulang nilai tersimpan.

- 8f237bd, 81ee336 dan 7125480 mengikat izin sekali pakai ke proses serta tiket sesi. Mode OFF sebelumnya juga membersihkan izin, tetapi bergantung pada penyimpanan. ExecutionControl sekarang membersihkan langsung, menahan eksekusi jika penulisan gagal, dan mencoba menyimpan STOP dengan generasi baru. Jika semua penulisan gagal lalu proses mati, penahanan tugas lama belum terjamin. Callback planner dan Termux memeriksa tiket asal. Pembatalan pencarian tidak diteruskan ke penyedia kedua.
- 8e83070 mempertahankan satu revisi agenda dalam profil dan sesi yang sama selama maksimal 15 menit. “Pindahkan tugas paling ringan ke besok” memakai durasi, meminta klarifikasi jika seri atau wajib. “Gunakan rencana sebelumnya” memulihkan draf. Pembatalan satu langkah ini hanya berlaku untuk draf. Belum ada penjadwalan ulang efek eksternal.
- a8610b9 menghubungkan pertanyaan terbatas ke SituationEngine, Room dan ToolRegistry sebelum riwayat atau model. “Cek sisa baterai, jawab rinci dan beri saran” mengutamakan instruksi saat ini. “Langkah apa yang terakhir berhasil?” membaca proyeksi D yang masih sah dan memberi saran berdasarkan risiko pengulangan. BoardPipeline menguji keputusan sebelum dan sesudah pencabutan atau penghapusan. Tidak ada pelatihan atau pengiriman data ke model. Belum ada pemilihan aplikasi otomatis berdasarkan kebiasaan.
- 8035e6c dan d2ef9ce menampilkan status penahanan di Chat, riwayat anonim di Pengaturan → Mode Operasi dan pemeriksaan hasil tulis kontrol. Riwayat pengaturan perangkat berisi waktu dan jenis perubahan saja, maksimal 20 per kategori. Tidak merekam nama aplikasi, konten tugas, atau riwayat izin OS.
- c66d3c3 dan 9a5a9ed menjalankan target terpisah dan pengujian startup. Pada #22, API 33 mengonfirmasi MAIN dan VIEW /kenari sekali, label halaman tertunda, penolakan, pergantian sesi dan target terbatas. Sepuluh skenario Accessibility termasuk terminasi saat efek berlangsung. Penerima selesai satu kali dan pemulihan menghasilkan RESULT_UNKNOWN. Enam batas restart tambahan lulus. Bukti ini terbatas pada Android terisolasi. Tidak ada pengiriman publik.

## CP-11 dan CP-12

Teks 102 kriteria sama dengan audit/master-integration-001/04_CRITERIA_102_STATUS.tsv di b855838. Seluruh 142 kunci dan teks WO-004 dipertahankan. Dari 3 lokal, 125 parsial dan 14 belum diuji menjadi 3 lokal, 4 emulator, 127 parsial, 7 belum diuji dan 1 terhambat. Bukti emulator meliputi UAC-05, K11, K16 dan jalur Accessibility. ACC-01 terhambat karena default OFF bertentangan dengan Mandiri. Tetap OFF sampai ada keputusan pemilik. ACC-03, UAC-06, UAC-15, V12 dan tiga provider belum diuji. Tidak ditemukan jalur Vision atau pengambilan screenshot produksi. Foto layar CI diambil host AVD. Lihat batas tiap jalur pada delapan baris terakhir register.

Pada #22, am start -W TotalTime API 29 untuk 094c144 adalah 4005 ms, setelah upgrade 4102 ms dan kembali 15 ms. API 33 mencatat 3336 ms dan kembali 840 ms. Satu pengukuran per kondisi, tidak cukup menyimpulkan regresi. Lanskap API 29 masih terlihat terang pada #22 sesudah perintah night. API 33 terlihat gelap. Pemeriksaan marker data privat tidak membuktikan migrasi seluruh isi Room. Gunakan APK dari satu kunci untuk pengujian upgrade. Kunci lokal berbeda dari kunci sementara CI.

Untuk melanjutkan, uji klaim D sebelum peluncuran Intent dan URI serta proyeksi E1 hanya setelah bukti tujuan cocok. Matikan proses ketika halaman masih memuat, periksa jumlah penerimaan dan larang pengulangan otomatis. Untuk rollback, hentikan distribusi debug dan gunakan commit korektif. Pertahankan penanda retired, generasi tugas dan pengikatan izin.
