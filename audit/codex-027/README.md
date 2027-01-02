# WO-027 · Verifikasi hasil dan izin per profil

Gunakan HANDOFF.md untuk keputusan, validation.json untuk identitas sumber, NEXT_ACTION.md untuk kelanjutan. Bukti ini menggunakan fixture publik sintetis. Tidak ada materi audit privat, kunci produksi, model jarak jauh atau data perangkat pribadi.

## Jejak perubahan

- 0e5e9982fbba4a1197d263d5ed212ce50757b7ba adalah HEAD penyerahan WO-026. CI #77 menguji 9b656509b21fdedebdacf0600d89c2339255b22f.
- b4a86d2 membekukan CH27 sebelum perubahan produksi. 0143c47 menyimpan kegagalan pertama. Baca CH27.tsv, protocol.md dan baseline.txt. Kolom baseline berurutan adalah penanda, ID, tujuan, rencana, adapter, probe, status, draf tampak, menit yang terbaca ulang, jumlah mutasi dan pertanyaan, kecocokan. V terverifikasi, H ditahan. I dan H memakai format khusus. Ketiga metode awal gagal.
- c2d8d33 memisahkan pilihan strategi dari updated_at dan status memori umum. Versi berkas 2 memakai jalur privat per profil yang sama. Format 1 tidak membuktikan pilihan eksplisit sehingga hint lama diabaikan. Versi angka dipertahankan sebagai pagar. Tidak ada migrasi Room, rotasi generasi D/E1 tetap berjalan. Snapshot tanpa opt-in hanya bisa memakai pendinginan sementara per Chat pada kondisi awal.
- 45f41db mengikat nilai draf pada identitas produsen, versi objek, operasi, jenis, ID observasi dan waktu. Validasi membandingkan masukan adapter dengan nilai lokal. Konten tidak ditambahkan ke receipt. Perintah literal yang dikutip tetap literal. 0222a9a membandingkan ID hint yang gagal ketika keluarga lain sudah mengubah buku. Satu baca di bawah lock saat invalidasi, tanpa retry perangkat.
- 639bd92 menambah pagar regresi, menjaga literal seperti nama barang dan memungkinkan perhitungan terminal tanpa efek. Regresi pertama menemukan empat kegagalan Adaptive24Test, dua metode pada API 29 dan 33. Sensor dan jam uji Countdown berbeda titik nol. cf779d7 memeriksa usia pengamatan pada jam sensor dan usia pengiriman pada jam proyeksi. Uji terarah berikutnya 28/28.
- Fixture positif 26 kini mengaktifkan strategi sebelum belajar, termasuk setelah pindah profil. Strategy26Test mengukur selisih versi dari opt-in. StrategyRestart26Test memberi persetujuan hanya pada proses pertama. tools/ci-summary.py mensyaratkan tepat satu baris opt-in di Challenge26Test dan mencocokkan byte sisanya dengan digest awal. File CH26.sha256 tetap historis, gunakan pemeriksaan terintegrasi tersebut. Semua identitas dan assertion perilaku dipertahankan.

## Interpretasi dan batas

A/B mengikat produsen pertama walau adapter lain membaca di antaranya. C melindungi kutipan. G memakai rujukan berdekatan. D/E memerlukan klarifikasi tunggal, F menahan ketergantungan saat pembagian gagal. D/F mempertahankan hasil perhitungan independen 45. Timer diperiksa kembali dengan perintah baca terpisah. Tidak ada klaim alarm Android. Nilai draf adalah yang tampil di Chat. Pengujian mutasi J memeriksa tujuh ketidakcocokan dan satu kontrol sukses dengan prasyarat sama. K memperluas kontrol umur, boot, pemulihan, konkurensi dan biaya. J/K tidak dinilai sebagai baseline hijau.

Perintah /strategi aktif berlaku pada profil saat ini. Hapus mengosongkan isi tanpa memberikan izin. Cabut dan nonaktif mengosongkan kedua slot. Bila kontrol umum tidak tersedia, hanya cabut, nonaktif dan hapus yang boleh mengubah berkas. Simulasi batas izin memanggil kontrol secara sinkron di titik baca dan sebelum transaksi commit, tanpa bergantung pada sleep. Pemeriksaan versi di bawah lock mencegah penulis lama. Masa berlaku tidak diperpanjang.

Pengukuran AC8 memakai baterai sintetis dan layanan lokal. Untuk tiap kondisi ada dua pasangan pemanasan dan sepuluh pasangan terukur dengan urutan bergantian. Pembanding melewati strategi. Hitungan izin mencakup pemeriksaan current milik AdaptiveReads. Pembacaan berkas adalah panggilan pembacaan buku, tulisan adalah publikasi sukses, Room menghitung kueri kontrol strategi. Angka ini tidak meliputi operasi internal OS atau semua pemeriksaan ExecutionControl di lapisan lain. Tidak ada jaringan pada jalur ini. Jangan menyimpulkan p95, konsumsi daya atau performa perangkat fisik.

## Reproduksi

Gunakan worktree bersih di SHA sumber yang tertera pada validation.json. JDK 17, SDK 34 dan build-tools 34.0.0. Gunakan kunci debug sekali pakai. Jangan gunakan kredensial produksi. Untuk baseline gunakan b4a86d2 dan jalankan ./gradlew :app:testDebugUnitTest --tests '*Challenge27Test'. Harapkan tiga metode merah. Untuk kandidat gunakan perintah berikut pada Bash.

```bash
export RUNNER_TEMP="$(mktemp -d)"
sha256sum -c audit/codex-027/CH27.sha256
bash tools/ci-native-runtime.sh
./gradlew -I tools/ci-native-runtime.gradle :app:testDebugUnitTest --tests '*27Test' --tests '*Adaptive24Test' --tests '*Challenge26Test' --tests '*Contract25Test'
bash tools/ci-regression.sh
python3 tools/semantic17.py
python3 tools/ci-summary.py
./gradlew -I tools/ci-native-runtime.gradle :app:assembleDebug :app:compileReleaseKotlin :app:assembleDebugAndroidTest :app:lintDebug
(cd audit/codex-027 && sha256sum -c SHA256SUMS.txt)
```

Eksekusi lokal memakai cache offline, tiga worker, Kotlin dalam proses dan heap Gradle 6 GiB. Pembagian pengujian sama dengan CI.

## Kebijakan keluaran

Draf lokal berada di balasan Chat. Jalur ini tidak menambah penulisan isi ke buku strategi atau receipt. Chat meneruskan ucapan hanya jika laporan tidak ditandai privat atau laporan daya. Android25Test menguji penahanan ucapan dan batas jurnal. CH27 memasang observer yang menolak pengambilan riwayat tak terduga. Router26Test memeriksa marker riwayat dan payload hibrida dengan provider sintetis. routes.txt memisahkan jalur lokal, cloud simulasi, hibrida, pencabutan dan fallback. CH25 memeriksa byte terlarang dan yang diizinkan. Tidak ada penambahan ekspor, penulisan pengalaman D/E1 atau perubahan masa simpan. Pengujian ini tidak membuktikan seluruh kombinasi antarmuka dan data pribadi.
