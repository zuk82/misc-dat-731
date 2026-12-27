# Evaluasi lokal bahasa Indonesia

Korpus 20 kalimat lama tetap menjadi regresi. [110 masukan terpisah](../../app/src/test/resources/brief-held-id.tsv) dibekukan pada 951331a sebelum perubahan parser. Tidak ada pelatihan model, akses jaringan atau pemanggilan penyedia shell untuk penilaian ini. Kasus disusun dan diperiksa oleh pelaksana yang sama. Ini uji internal, bukan penilaian buta oleh pengguna independen.

**Cara membaca hasil.** Bandingkan himpunan topik tanpa memperhitungkan urutan dan cocokkan menit persis. Kolom full memerlukan seluruh komponen jawaban melalui AsuChatOrchestrator.handleMessage. Untuk 30 negatif, full bernilai false karena tidak dikirim ke Chat. Negatif dinilai dari penolakan rute ringkasan saja. Tanda false pada input positif yang tidak terpilih mencatat luputnya jalur lokal. Jalur model atau fallback umum tidak dijalankan. [Data per masukan](behavioral-evaluation.tsv) mencantumkan keluaran parser, sinyal yang benar-benar teramati, dan waktu dinding.

| Metrik | WO-008 | WO-009 |
|---|---:|---:|
| Himpunan topik cocok | 50/110 | 110/110 |
| Topik dan anggaran waktu cocok | 50/110 | 110/110 |
| Jawaban positif lengkap | 20/80 | 80/80 |
| Lebih dari satu topik | 12/45 | 45/45 |
| Memakai agenda dari giliran sebelumnya | 7/28 | 28/28 |
| Memuat status shell sesi kosong | 11/23 | 23/23 |
| Positif yang terlewat di jalur lokal | 60/80 | 0/80 |
| Negatif yang salah masuk ringkasan | 0/30 | 0/30 |
| Jawaban dengan tanda tanya, proksi klarifikasi | 0/20 | 0/80 |
| Median waktu parser | 112,9 µs | 97,1 µs |
| Persentil 95 waktu parser | 682,1 µs | 497,1 µs |
| Median waktu respons dari 20 masukan yang tuntas pada keduanya | 6,28 ms | 8,05 ms |

**Batas bukti.** Satu rangkaian Robolectric API 33 per versi, termasuk penjadwalan looper uji. Angka latensi tidak stabil untuk prediksi perangkat. Biaya token eksternal nol. Tidak ada pengukuran daya atau jaringan fisik. Kondisi tetap berupa baterai sintetis 37%, basis tugas kosong, tanpa job Termux, agenda berisi belajar wajib 20 menit dan lari 25 menit. Pemeriksaan mencakup identitas topik, hasil baterai, jumlah tugas, ketiadaan job terkait, anggaran parser dan pemilihan slot. Ketepatan semua kalimat penjelasan belum dinilai. Tidak ada klaim keberhasilan aksi pada jawaban yang diperiksa, tidak ada permintaan persetujuan tertunda, penulisan planner atau riwayat Chat. Uji baca lokal tidak memiliki denominator aksi konsekuensial. Efek ganda, penggunaan izin, penolakan pengguna, pembatalan dan pemulihan diuji terpisah pada fixture, tanpa mengekstrapolasi ke penyedia nyata.

**Uji konteks lanjutan.** Setelah 110 kasus, kandidat diuji pada pemeriksaan kemampuan tanpa pengiriman, penyusutan menjadi 30 menit dengan mempertahankan belajar, pemulihan alokasi awal dan gabungan baterai dengan pengalaman yang tidak tersedia. AdaptiveDraftTest memeriksa juga waktu yang tidak muat, negasi dan penundaan tanpa menetapkan tanggal. Tidak ada skor sebelum yang sebanding untuk tambahan ini.

**Reproduksi.** Jalankan perintah di bawah pada checkout terpisah 951331a dan sumber kandidat yang tercatat di validation.json. Ambil baris HELD dalam XML BriefOutcomeTest dari app/build/test-results/testDebugUnitTest. Bandingkan dengan TSV berdasarkan nomor urut satu hingga 110. Waktu di TSV berasal dari run terarah pada 951331a dan 7556a32. Perubahan sesudah pengukuran diperiksa ulang lewat regresi penuh.

```sh
./gradlew :app:testDebugUnitTest --tests '*BriefOutcomeTest' --tests '*BriefPlanTest'
```
