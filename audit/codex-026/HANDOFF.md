# WO-ASU-CODEX-026 · PARTIAL

Perubahan produksi dan validasi kandidat selesai pada cabang `codex/asu-takeover-001` di [Draft PR #1](https://github.com/zuk82/misc-dat-731/pull/1). Start dingin Termux dan kondisi setelah force-stop belum membuktikan penyelesaian perintah. Uji mati proses Android membuktikan lapisan strategi dengan masukan sintetis. Jalur Chat penuh diuji terpisah. Jangan menyimpulkan kemampuan umum dari CH26.

## Titik acuan

- Dasar 177086c571da696aa1c40ea4877edbc106c7fe10. H09-R1 0b8fe91d9372dcbfd1345c7625e9c6b9379dbb21 diterima dalam cakupan teruji. Produksi dasar sama dengan CI #76 di 4b4840a6ed641b9a1523b910eedde84de1e2668c.
- CH26 dibekukan di 6d8143f, baseline di 1121e21. Implementasi awal 7fcde11 dan pembanding restart 1eb4f8e. Regresi pertama menemukan H16–H18 di satu metode CH24. Nilai awal memori memungkinkan pemakaian petunjuk antar-Chat. Koreksi pada b2e668d9b1aafd5148cd1ad36829764ffc5ccc6a mensyaratkan pilihan eksplisit untuk persistensi. Oracle tetap sama.
- [CI #77](https://github.com/zuk82/misc-dat-731/actions/runs/52439440423) menguji 9b656509b21fdedebdacf0600d89c2339255b22f. Satu dispatch dari dua, tanpa rerun. Perbedaan sesudahnya hanya audit dan docs/NEXT_ACTION.md. SHA penyerahan ada di Draft PR serta DISTRIBUTION.txt dalam ZIP. Jalankan `git rev-parse HEAD` dari checkout saat penyerahan.

## Perubahan dan bukti

Gunakan [panduan Chat](README.md), [keputusan desain](decisions.md), [hasil per kasus](measurement.md), [batas klaim](limits.md), [validasi terstruktur](validation.json) dan [reproduksi](reproduce.md). Dua keluarga pembacaan lokal mengurangi upaya dari dua ke satu saat metode primer masih gagal. Waktu JVM meningkat pada pasangan terukur. Tidak ada cache jawaban atau pemberian izin lewat preferensi.

- Lokal dan CI masing-masing 2.944 uji lulus, nol gagal, error atau dilewati. Ringkasan suite identik per byte. Seluruh 2.938 identitas lama dipertahankan. Partisi SQLite, arsitektur paket, CH24 48/48, CH25 32/32, CH26 11/11 dan Brief lokal 80/80 positif serta 30/30 negatif lulus. Register 142 + 147, 28 skenario dan sembilan rute adalah inventaris. [Jejak lokal](local-regression.txt) dan [build CI](ci77-build.txt).
- Tiga job wajib lulus. Job opsional historical dilewati. APK debug, kompilasi Kotlin release dan instrumentasi lulus. Lint lokal 0 error dan 268 peringatan. CI 0 dan 279, naik satu dari #76. UsableSpace pada File.usableSpace dipertahankan karena pertanyaan menyasar ruang tersedia sekarang. Perkiraan alokasi setelah pembersihan cache menjawab pertanyaan lain.
- [API 29](ci77-api29.txt) memakai Termux asli 0.118.3. Empat interupsi tanpa replay. PASS cold26 dan stopped26 berarti observasi tercatat. Keduanya RESULT_UNKNOWN. Pembukaan aplikasi kemudian diikuti pembacaan terotorisasi yang sukses secara terpisah. Tidak mengubah API service atau memperluas izin shell. Append Android tetap ditolak sebelum jurnal.
- [API 33](ci77-api33.txt) lulus uji ganti proses strategi, penghapusan, perubahan tujuan lintas aplikasi, penerimaan target independen, restart dan reboot. Keberhasilan layar terbatas pada tujuan layar. Durasi 24 jam riil dan perangkat fisik NOT_EXECUTED.

## Distribusi dan pemulihan

Enam [artefak](artifacts77.json) diunduh, hash dan CRC diverifikasi. Arsip APK GitHub 18111071983 kedaluwarsa 1 Januari 2027 UTC. Lima artefak lain kedaluwarsa 5 Januari 2027 UTC. [APK dan sertifikat](apk.txt) untuk build debug yang didistribusikan. Kunci debug sementara berbeda antarjob. Jangan hapus data instalasi lama jika tanda tangan tidak cocok. APK terpisah diserahkan di Cloud, di luar Git dan ZIP bukti. Tidak ada publikasi release.

Untuk pemulihan operasional, gunakan `/strategi nonaktif` pada profil terkait. Untuk pemulihan kode, buat cabang evaluasi terpisah dari 177086c atau revert perubahan WO-026 melalui tinjauan. Room v18 dan shell_attempt_v1 tidak berubah. Versi lama mengabaikan berkas strategi. Nonaktifkan sebelum downgrade jika preferensi harus dikosongkan. Jangan memutar ulang jurnal lama atau menyalin kunci. Instalasi baru tetap OFF. ExecutionControl dan Emergency Stop tetap berlaku.

Langkah berikutnya adalah audit independen Owner atas izin bawaan, penyimpanan saat kontensi, hasil dingin Termux dan batas bukti lintas proses. V12 milik Owner. A008 menunggu mandat terpisah. Tidak ada merge, persetujuan sendiri atau release.
