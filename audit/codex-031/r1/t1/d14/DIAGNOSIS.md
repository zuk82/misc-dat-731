# D14 • diagnosis sebelum koreksi

A = 2831849. B = 993f517, diukur ulang melalui 0db6f4d dengan pohon aplikasi 01792198a6e3145472d308e1746919601042dc4e identik. Seluruh rangkaian memakai bank beku. Seri pertama dan kedua dari GitHub tetap di ../kirim. pair.tsv, cost.tsv dan kedua stages.tsv dihitung ulang identik. Lihat d14.tsv, 993f517.tsv dan profile/review.tsv untuk semua peringkat, batas, data kosong, dan jeda terbesar. Tidak ada perbedaan bentuk hasil, upaya teramati atau baca balik riwayat pada 720 pasangan terukur masing-masing.

## Jeda

Pada B lama, hot-main-reply-08 menunjukkan recovery di thread 36 lalu localOffer USER di 13 setelah 55.320 µs. Recorder31.read memanggil sink dalam finally setelah operasi. Stempel waktu sink mendekati akhir baca, durasi terukur seluruh episode 628 µs. Pencatatan dari beberapa thread tidak menjamin urutan kausal. Antara dua titik itu ada sisa validasi, arm, registrasi pembatalan, penjadwalan Main dan pelaksanaan listener. Tidak tersedia jam terpisah untuk mengatribusikan episode lama. Begitu pula jeda 15.362 µs antardua local di thread yang sama pada hot-worker-local-12 tidak membuktikan pemakaian CPU sepanjang jeda.

Profil baru memakai penanda withContext (tepat sebelum pemanggilan hingga awal invokeSuspend, termasuk perpindahan dan biaya masuk), penghitung thread, dan peristiwa pompa idle+sleep di atas 3 ms. Panggilan tanpa perpindahan tetap dihitung. Angka di bawah dalam µs. Tidak mengurangi waktu observer. A memvalidasi sebagian di Main, B secara mandiri di IO per kanal. Pada 720 episode, jumlah interval masuk Main sampai Chat akhir naik dari 746.680 ke 1.897.232. Interval dispatcher lain 227.883 ke 222.855. Beberapa interval dapat tumpang tindih dengan pekerjaan lain.

- Pada 120 reply, median panggilan masuk Main sebelum akhir 2 ke 5 dan median jumlah waktunya 149 ke 3.989. B hot-main-reply-17 (peringkat 29) 18.439, termasuk 8.674 masuk Main, 392 masuk dispatcher lain, maksimum sleep pompa 5.148. B cold-worker-failed-08 (peringkat 29) 27.833 termasuk 17.636 masuk Main dan 237 masuk dispatcher lain. Angka sleep dan interval masuk **tidak dijumlahkan**.
- P95 profil B melampaui batas akhir cold-worker-failed, cold-worker-project, hot-main-reply, hot-worker-hold. Keempatnya tanpa GC tercatat di episode, tanpa safepoint dekat interval hasil dan tanpa throttle tercatat di sekitar episode. Jeda CPU eksternal atau kernel tetap mungkin. Waktu GC teramati selama episode lain ada. Angka profil tidak mengganti hasil resmi.
- Lima panggilan Main pada reply meliputi USER dan CHAT tiap giliran serta SPEECH pertama. Penyatuan dapat menggunakan kembali validasi sebelum kanal lain diambil. Pertahankan pemisahan. Tidak mengubah looper Robolectric, prioritas atau polling.

## Biaya validasi

Kedua seri lama dan profil memiliki 78.600 → 82.800 operasi. Setiap snapshot stabil berisi dua pemeriksaan marker, exists, length dan readText untuk revisi. Tidak ada perubahan stempel teramati di tengah episode profil. Lihat profile/calls.tsv untuk tumpukan pada pemanasan pertama dan cost.tsv untuk total tiap kelompok.

- Project 120 × 6 × 5 = +3.600. Tiga batas live (sebelum pencarian, setelah respons dan setelah format) masing-masing menambahkan pemeriksaan stale milik planner dan currentTurn pemilik giliran di atas tiket adapter. Tiket tampak sama pada jalur stabil tetapi pemeriksaan mewakili kewenangan berbeda dan mengapit panggilan lain. Tetap periksa semua, terutama fallback dan pencabutan.
- Reply 120 × 1 × 5 = +600. Dua validChoice dalam resumeDraft dan satu sebelum Chat sudah ada. Sekarang USER juga memerlukan validasi sendiri, termasuk tiket asli. Local, mix, hold dan failed tidak berubah. D14 melarang penurunan keselamatan untuk mengejar latensi. Selisih positif pada worker sendiri bukan kegagalan p95.
- Pada B terdapat 16.560 interval dari awal validasi ke selesai baca stempel, total 729.855 µs dinding dan 697.125 µs CPU thread (bukan seluruh validasi). Tercatat 465.322.264 byte alokasi thread pada interval ini termasuk pengamat, sekitar 28 KB per pembacaan 36 byte. Biaya ini luas dan berulang, tidak menjelaskan sendiri ekor latensi.

## Percobaan terisolasi berikut

B lawan B dengan satu perubahan pada salinan ExecutionControl, 756 tiap lengan memakai jadwal dan profil identik. Ganti pembaca teks umum dengan pembacaan tepat 36 byte, periksa EOF dan UTF-8 ketat. Tidak melakukan cache, pertahankan pemeriksaan length/revisi dan kedua marker. Hipotesis yang dapat ditolak ialah penurunan alokasi per snapshot, bukan jaminan p95. Syarat pemakaian mencakup alokasi terukur turun, hitungan dan hasil setara, tidak ada pelemahan saat marker/stempel berubah. Konfirmasi p95 hanya dengan seri resmi A lawan kandidat terkunci.
