# Kontrak lokal GoalFrame v2

## Dari klausa ke bukti

Satu pemanggilan parser menghasilkan batas payload untuk seluruh permintaan, ID giliran acak dan daftar tugas. Salinan yang mempersempit izin berbagi klaim giliran. Untuk tata bahasa lokal, setiap klausa memiliki rentang UTF-16 pada teks asal, operasi, nilai, kualifikasi seperti menit atau kanal, penerima, larangan, kondisi, pengecualian, referensi, slot kosong dan kriteria selesai. Kata sambung menyatakan hubungan. Teks kutipan tetap data. Klausa tak dikenal dalam bingkai lokal menjadi OTHER. Format yang tidak dimiliki bingkai lokal seperti agenda lengkap tetap memakai jalur khusus.

Posisi satu-berbasis hanya menunjuk klausa dalam giliran. Untuk ralat timer lintas giliran, identitas tujuan, simpul awal dan objek berasal dari jam yang masih hidup. Waktu akhir, tiket pemilik dan versi dibandingkan di bawah kunci sebelum perubahan. Versi bertambah sesudah revisi. ID operasi memakai giliran baru dan posisi. Bukti memiliki ID observasi tersendiri. Identitas media mengacu pada kanal lokal. Versi lintas giliran yang dapat diubah tersedia untuk timer Chat. Jadwal persisten tetap memiliki identitas dan jurnal sendiri.

| Hubungan | Arti operasional |
|---|---|
| ORDER | Urutan eksplisit seperti “lalu” atau “kemudian”. Kebijakan lama mensyaratkan langkah awal berhasil. |
| DATA | “Hasilnya” mengikat produsen bersebelahan. Hasil hitungan, baterai atau volume yang disebut namanya harus punya tepat satu produsen sebelumnya. |
| EVIDENCE | Setiap sumber data dan urutan harus mempunyai bukti terverifikasi dari operasi yang ditunjuk pada pemanggilan ini. Nilai draf diambil dari kolom nilai hasil. |
| AUTHORIZATION | Sumber 0 mewakili tiket aktif. Sumber lain menunjuk batas metode yang belum terpenuhi. Metode wajib, alternatif dan larangan berasal dari MethodScope. |

Contoh sintetis “Hitung 13 + 7 dan cek baterai lalu catat hasil hitungan” mengikat data dari 1 dan urutan dari 2. Bila baterai tidak tersedia, draf menunggu. Bila konjungsi terakhir diganti “dan”, hanya hasil hitungan yang diperlukan.

## Batas eksekusi

LocalProjection memproyeksikan graf ke PlanStep sementara dan memeriksa bukti prasyarat. Nama local.* hanya untuk proyeksi dalam proses. Countdown memegang mutex, jam, resolusi referensi dan pengiriman berurutan. Dua pembacaan berbeda yang independen dapat berjalan bersamaan. Hanya adapter yang dipilih memanggil perangkat. Pemeriksaan pekerjaan memakai WorkReview dan kueri tersaring ManagedPlan. Jalur konsultasi OFF hanya mengizinkan baca baterai, inspeksi pekerjaan, hitung dan draf dalam bingkai ini. Jalur saran tunggal tetap tersedia.

Klaim simpul dan penguncian sumber daya mengikuti giliran termasuk salinan yang dipersempit. UNKNOWN mempertahankan kunci perubahan pada sumber daya itu, termasuk saat masuk kembali. Pembacaan memiliki bukti baru dan tidak menghabiskan klaim perubahan. Mutasi media memeriksa arah, kanal, rentang, volume tetap, pembacaan ulang sebelum tulis, otorisasi dan pembacaan sesudah tulis. Hasil yang tidak cocok tetap UNKNOWN. Pengulangan instruksi eksplisit sebagai giliran baru memiliki ID baru. Tidak ada deduplikasi lintas proses yang baru.

## Observasi dan privasi

DeviceObservation membawa sumber, validitas, nilai bertipe dan waktu akuisisi monoton. Batas umur laporan 30 detik dan keputusan 3 detik berlaku ketika nilai digunakan. Ini batas lokal, umur sampel internal OEM tidak diketahui. PROPERTY menerima 0 sampai 100. BATTERY_CHANGED memerlukan aksi benar, kehadiran tidak ditolak, skala positif dan level dalam rentang. Persentase memakai aritmetika Long. Status pengisian dan level pada laporan diambil dari satu broadcast. Pembacaan Chat memakai ReadStrategy dengan fallback dan evaluasi ulang setelah 60 detik. Saran dan pemulihan berbasis broadcast mempertahankan sumber lama.

GoalEvent hanya membawa tahap logis, versi, ID internal, posisi, operasi, hubungan, status, alasan dan jumlah efek yang dilaporkan adapter. Tiga tahap pertama diproyeksikan dari graf yang sama. Tidak ada evaluasi bayangan atau pengulangan I/O. Jejak opsional dalam proses tidak menulis prompt atau identitas profil ke disk. Observer lama pada pengujian CH24 masih dapat memeriksa frame dalam memori. Jumlah efek di luar media dan timer mengikuti laporan adapter dan tidak menggantikan bukti penerima.
