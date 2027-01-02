# aSu · WO-ASU-CODEX-003

Cabang `codex/asu-takeover-001` · [Draft PR #1](https://github.com/zuk82/misc-dat-731/pull/1) · awal `6852e9ca5ffa597f2971a3b8ab365b8abeb83a16`. [Register penerimaan](status.tsv). Pemilik tetap memegang keputusan akhir, integrasi dan rilis.

## CP-08 · Kepemilikan dan bukti

Orkestrator sebelumnya menerbitkan tugas Room lalu mengabaikan kegagalan pengikatan D. ManagedPlan.publish kini menyisipkan rencana atau mengganti tahap dalam transaksi Room, memeriksa pemilik dan rantai, menyimpan pengikatan D lalu memeriksa ulang sebelum commit. Penolakan membatalkan perubahan Room termasuk pembersihan pendahulu. Grant baru diberikan sesudah publikasi. Jika proses mati sesudah commit D, reservasi D tanpa baris Room tidak dapat menjalankan tugas. ID sama dengan waktu pembuatan, profil atau rantai berbeda ditolak. Tidak ada klaim transaksi atomik lintas dua basis atau pemindahan tugas lama ke profil aktif.

Planner memeriksa kepemilikan saat masuk, sebelum mengambil pekerjaan antrean, saat resume dan sebelum dispatch termasuk retry. Callback asinkron untuk checkpoint tanpa bukti tidak menaikkan status ke READY. Penggunaan ulang bukti SUCCEEDED yang ditutup hanya dapat masuk jalur validasi terminal. Tugas mandiri tanpa checkpoint mempertahankan jalur lama. Stop darurat tetap tersedia untuk tugas lama. Profil lain tidak boleh membatalkan tugas bertahap dengan pemilik yang diketahui. Masih perlu audit terpisah untuk ID dengan metadata tahap yang sudah dikosongkan serta perubahan profil tepat di sela pemeriksaan dan efek eksternal.

Matriks D × E1 R4 dipakai bersama register WO-002. D memeriksa status attempt, konsumen, bukti, waktu verifikasi, profil dan kunci proyeksi sebelum pengalaman dipakai. ActiveMemoryManager memvalidasi ulang atribut dan generasi otorisasi saat membaca pengalaman serta menyusun prompt. Baris Room historis tetap ada setelah pencabutan. Jika bukti D hilang atau melewati retensi, baris tersebut tidak lagi dipercaya. Proyeksi mentah di layar audit tidak sama dengan konteks tepercaya. Room v18 dan D v7 tetap. D membuka indeks bukti secara aditif.

Kueri inventaris kini mengambil operasi satu tugas melalui indeks lalu memeriksa pemilik lain dalam snapshot yang sama. [Pengukuran](performance.txt) memakai SQLite host, delapan operasi per tugas, tiga tabel, median 15 pembacaan. Bukan pengukuran latensi perangkat atau seluruh layar. Uji 250 retry identik tetap menjaga log dan bukti.

## CP-09 dan CP-10 · Draf agenda lokal

Ketik `/agenda 60; !Rapat|20|5; Laporan|40|5; Email|20|2; Arsip|20|1` di chat. Tugas wajib memakai 20 menit. Dalam sisa 40 menit mode standar memilih Laporan. Ganti awal dengan `/agenda 60 jumlah` untuk memilih Email dan Arsip. Ketik `/agenda` untuk petunjuk.

Jalur produksi melalui ChatFragment → AsuChatOrchestrator → TwoBrainRouter → LocalTextReview → DBackedSpecialistRuntime → ConsultationEngine. Agenda mempertahankan label di koordinator. Hanya waktu tersisa dan pasangan durasi serta bobot dikirim ke dua pemecah lokal. Jika semua muat, perhitungan langsung cukup. Jika harus memilih, dua optimasi knapsack mencari total prioritas atau jumlah terbesar. Koordinator menghitung ulang biaya dan skor dari subset, menolak jawaban di luar batas dan menjelaskan perbedaan. Satu jawaban sah ditandai terbatas. Tidak ada jawaban sah menghasilkan petunjuk mencoba ulang.

Batas 24 tugas, 1.440 menit, 4.096 karakter dan empat detik untuk jalur konsultasi. Tidak ada model baru, akses jaringan spesialis, izin kalender atau klaim pelaksanaan. Input eksplisit tidak melewati riwayat dan pemanggilan model umum. Chat menampilkan proses dan menyediakan pembatalan melalui tombol kirim. Perubahan sesi membuang hasil terlambat. Kontrol ini berlaku untuk konsultasi lokal, bukan penghentian universal terhadap tindakan eksternal. Perutean otomatis permintaan bebas ke agen perencana belum dicakup.

## Reproduksi dan penerus

Baca AGENTS.md di main dan periksa SHA Draft PR sebelum mengubah cabang. Gunakan JDK 17, SDK 34, kunci debug sementara dengan konfigurasi workflow. Jalankan dari akar checkout.

```sh
./gradlew :app:testDebugUnitTest :discovery:testDebugUnitTest :app:compileReleaseKotlin :app:compileDebugAndroidTestKotlin :app:lintDebug :app:assembleDebug
python3 tools/ci-summary.py
# Pada satu emulator kosong dengan layar tidak terkunci
./gradlew :app:installDebug :app:installDebugAndroidTest
tools/check-seal-restart.sh
```

Driver menghentikan proses dari luar pada enam batas. Marker PID ditulis setelah bind sebelum publikasi, sebelum INTENT, setelah INTENT, di antara dua pencabutan, setelah seal sebelum commit Room, atau setelah commit sebelum hasil dikirim. Peluncuran berikutnya memeriksa PID, status durable dan retry dengan persetujuan baru. Fixture memakai basis Room terisolasi dan dua attempt tanpa mengirim aksi eksternal. Ini tidak menguji pengiriman efek ke aplikasi pihak ketiga atau semua jalur UI.

Jika perlu rollback, hentikan distribusi debug dan buat commit revert terarah pada cabang kerja setelah menilai dampak keamanan. Jangan hapus data atau turunkan versi skema. Tidak ada perubahan pada main atau arsip.

## Hasil verifikasi

Kandidat `87b7bedc527185d8d38d58dbd8fffc70e4546d3c`. Commit setelahnya hanya audit dan docs/NEXT_ACTION.md. Untuk SHA akhir gunakan `git rev-parse origin/codex/asu-takeover-001` setelah fetch dan bandingkan dengan kandidat melalui `git diff --exit-code 87b7bed HEAD -- . ':!audit/codex-003' ':!docs/NEXT_ACTION.md'`.

- Lokal 54 uji terarah D × E1 dan remediasi lulus. Build akhir 10m23s, 2.378 app, 293 discovery, total 2.671 dari 229 kelas, 0 gagal, 0 skip. Discovery menggunakan cache valid lokal. CI menjalankan kedua modul. [Ringkasan per kelas](ci-summary.json) cocok byte demi byte dengan hasil lokal. Lint 311 peringatan, 0 error. Kotlin release dan instrumentasi terkompilasi.
- Sebelumnya 2.664 kasus. Tujuh tambahan mencakup dua uji kepemilikan, satu pencabutan setelah proyeksi, empat agenda. Semua nama kasus lama tetap ada. Tiga kasus MultiStepPlannerTest berpindah ke ManagedPlannerDispatchTest untuk SQLite Android melalui Robolectric. Fixture positif sekarang mengikat pemilik, termasuk kasus bukti invalid. Guard sempat menolak pembacaan bukti sukses yang ditutup. roomHandoffAndBothCrashWindows membuktikan perbaikan.
- [CI pertama](https://github.com/zuk82/misc-dat-731/actions/runs/52033500590) pada 335d1db gagal pada 22 uji app dan startup emulator timeout sebelum ADB. [CI kedua](https://github.com/zuk82/misc-dat-731/actions/runs/52035260302) pada 87b7bed lulus kedua job. Emulator API 33 x86_64 menjalankan [enam restart](restart.txt). Process crashed pada fase tulis adalah akibat force-stop yang disengaja. OK tercetak dua kali karena tee dan grep. Hanya enam skenario, bukan dua belas. PID baru diverifikasi oleh pengujian. Tidak ada perangkat fisik.
- [Artefak CI](artifacts.json) diverifikasi setelah diunduh. [APK debug](https://github.com/zuk82/misc-dat-731/actions/runs/52035260302/artifacts/17945354450) ZIP 16.158.192 byte hingga 2026-12-30 01:10:36 UTC. APK 31.690.360 byte, SHA-256 `bc3de84254ab4363c873c8500121a320a9c641e0ca25032a8bdba630f69ad282`. APK lokal 33.102.540 byte, SHA-256 `71321636cd10635b2c4790283b663667088dbec6c7f4db37f8abe96bd1aa8e7c`. ID com.example.asu.qxpdjj, versi 0.2 (2), min 29, target 33, compile 34. Keduanya lulus apksigner v2, biner berbeda. Ringkasan CI 17946625741 hingga 2027-01-03 01:07:49 UTC. Salinan permanen ringkasan tersedia di sini.

## Langkah berikutnya

Lakukan audit independen pada jalur tugas yang metadata rantainya telah dibersihkan. Uji perubahan profil ketika dispatch sudah berjalan dan uji tombol batal saat rotasi layar pada perangkat uji yang diotorisasi. Lengkapi verifikasi nyata planner → D → E1 dengan aplikasi target terkendali dan bukti layar. Verifikasi saat ini menggabungkan pengujian komponen dengan Room nyata, Robolectric dan restart terinstrumentasi. Belum ada bukti satu alur aplikasi eksternal lengkap pada perangkat fisik. CP-08 PARTIAL, CP-09 tersedia untuk agenda eksplisit, CP-10 terbatas pada kontrol terkait. Siap untuk audit independen. Tidak ada persetujuan merge atau rilis.
