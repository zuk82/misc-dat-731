# Penelusuran sebelum produksi · CI #86

Hasil berikut berasal dari kode acuan. Jejak listener E1–E4 menguji diagnosis secara terpisah. Keberhasilan aktual ditentukan oleh jejak.

| Masukan sintetis | Pemisahan dan maksud | Cakupan, ketergantungan dan konsekuensi pada acuan |
|---|---|---|
| E1 · hitung dan web | GoalClauses mengenali hitungan. “cari di web cara merawat anggrek” panjang, menjadi OTHER. | MethodScope.externalTask membatasi jumlah kata. UNRESOLVED mengunci CALC. Pengecualian separateArithmetic hanya untuk objek fisik. Countdown menahan web, lalu handleMessage keluar dari localPlan sebelum rute pencarian. |
| E2 · harga dan hitungan | Harga menjadi OTHER. “hitung dua kali harga itu” bukan dua operand desimal literal. | Tidak ada nilai angka terikat. SearchObligations.scope melihat seluruh kalimat dengan lalu, tidak bisa memetakan kueri tunggal. Klarifikasi generik tidak menghasilkan tautan dan tidak menyebut kebutuhan harga. |
| E3 · dua hitungan, satu rujukan | Ekspresi kedua tak memiliki verba. Pemisah koma diikuti terus juga perlu mempertahankan asal urutan. | OTHER membatasi hitungan. NoteReference melihat satu CALC ketika sebenarnya ada dua. Tidak boleh menyimpulkan hanya dari kandidat terakhir. Belum ada kelanjutan jawaban untuk pilihan draf ini. |
| E4 · hitungan dan draf dikutip | Kutipan melindungi penghubung. CALC serta NOTE tertutup sudah diterima. | Kontrol positif. Countdown memakai LocalProjection dan menyebut draf hanya di Chat. Pertahankan. Normalisasi spasi sebelum pemulihan payload masih berisiko untuk literal dengan spasi ganda. |

## Batas rancangan

GoalFrame.Task, graph dan LocalProjection mengikat langkah, bukti, ID sumber dan konsumsi. Metode tidak dikenal masih bisa mengikat seluruh permintaan. Hindari pengecualian umum pada OTHER. Lindungi kondisi, koreksi, larangan, urutan dan kueri yang tampak seperti instruksi. Pertahankan lebih dari tiga perintah yang telah terlayani. CH30 C6 tidak mengizinkan ekspor implisit. Hanya rute eksplisit dapat diproyeksikan ke satu kueri literal.

Pada jalur biasa, buildConversationContext dapat mengubah teks dan menyertakan riwayat sebelum pemeriksaan teks efektif. Perintah campuran memerlukan teks turunan minimal, pemeriksaan seluruh mandat sebelum dispatch, dan pemisahan bukti lokal dari tujuan planner. Kueri harus cocok dengan rentang asli dan lolos SearchObligations.scope, accepts, permits dan pemeriksaan planner. Jangan terbitkan pesan penuh dari status cabang web. SearchDelivery hanya menerima label asli dan URL aman. Ambil hak publikasi melalui clear(expectedTerminal) atau compareAndSet partialOffered, lalu serahkan ke SearchHandoff dengan pemeriksaan ulang snapshot Room untuk tiap kanal. Tidak ada pengambilan kedua setelah ack ambigu. SearchPublication, SearchWrites dan batas R4 1500 ms serta maksimal satu validasi ulang tidak boleh diubah.
