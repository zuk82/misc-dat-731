# WO-ASU-CODEX-020 · aSu Android

[Handoff](HANDOFF.md) · [Langkah berikut](NEXT_ACTION.md) · [Pengukuran](validation.json) · [Protokol beku](protocol.md)

## Apa yang berubah

Timer Chat mengenali durasi informal, pertanyaan sisa waktu dan perpanjangan dalam tiket sesi yang sama. Tepat saat kedaluwarsa, timer lama tidak dapat dihidupkan lagi dengan perpanjangan. Dua klausa lengkap timer dan catatan dapat diproses bersama. Draf tetap ditampilkan saat timer baru tertahan oleh timer aktif. Timer hanya hidup di proses Chat dan draf tidak ditulis ke aplikasi lain.

Pemulihan kemarin sekarang dapat didahului pemeriksaan baterai Android. Frasa “cukup” memakai batas >20% sesuai perencana fokus, angka eksplisit menggantikannya. Daya hilang atau rendah menahan kelanjutan. Hanya pemeriksaan baca yang memenuhi syarat YesterdayWork dapat dilanjutkan. Identitas, tiket, batas waktu, Safe Mode, izin dan jurnal tetap diperiksa. Tindakan yang sudah dikirim tidak menjadi kandidat baru hanya karena hasil belum diketahui.

Contoh bahasa dengan satu kutipan tertutup dapat dipisahkan dari pemilihan penyedia. Pembatasan isi payload tetap dihitung dari teks lengkap. Hasil ini tidak mengesahkan layanan cloud nyata. Semua sembilan jalur diwarisi dari [matriks WO-019](../codex-019/route-matrix.tsv). Tidak ada perubahan instalasi awal OFF atau keputusan V12.

## Batas evaluasi

- [CH20](CH20.tsv) beku di 6564cd3. Kecocokan 48/60 → 60/60 pada percobaan pertama, termasuk 24/30 → 30/30 genap. Data publik, tanpa uji buta eksternal. Pencocokan slot yang diminta 23/32 → 32/32. Enam kontrol negatif mengukur parser lokal saja. Keputusan berkas 4/4 di kedua versi. Respons informasi benar 2/2 diterima dan klaim tanpa bukti 4/4 ditahan. Nol panggilan penyedia pada harness keputusan. Tidak tersedia pengukuran klarifikasi berlebihan atau keberhasilan tujuan lengkap pada populasi pengguna.
- Gradle awal gagal sebelum tes karena org.json belum tersedia di cache. Setelah dependensi dipenuhi, skor baseline menggunakan kode 19ca1f8 dan harness baru. Kandidat 70db500 juga menjalankan kontrol lama. Untuk membandingkan waktu dengan kondisi sama, kompilasi ulang tiga kelas yang berubah (Countdown, LocalGoal, Privacy) dari masing-masing revisi dengan kotlinc 1.9.24 pada classpath kandidat sebagai friend path. Jalankan JUnitCore Challenge20Test di JVM baru -Xms256m -Xmx256m dengan kelas tersebut di depan classpath. Semua hasil per baris sama dengan percobaan pertama Gradle. [Waktu berpasangan](CH20.json) mencakup inisialisasi kelas saat build paralel. [Empat pasangan tenang](CH20-quiet.tsv) membalik urutan tiap pasangan. Median dari empat p50 0,350 → 0,381 ms dan p95 6,371 → 3,401 ms. Delta heap kasar sebelum/sesudah sekitar 7,7 → 7,9 MB, bukan ukuran alokasi atau energi. PowerRecovery terpisah dari jalur CH20.
- [E0–9](task-completion.tsv) merupakan pengganti yang mengambil kasus dari ExternalBoardTest, check-external-board.sh dan ProviderDeviceTest. Ada skenario yang berbagi langkah. E0–5 melalui Chat dan otorisasi, E6–8 melalui perencana terkendali, E9 melalui Chat dan Termux. Bukti berasal dari penerima atau pemeriksaan terpisah. Jangan menafsirkan persentase ini sebagai kenaikan dari 0% WO-019 karena saat itu tidak ada kasus eligible.
- [Temuan](findings.tsv), [H09](H09.tsv), [pemulihan](recovery.tsv), [provider](provider-integrity.tsv), [strategi](strategic-capabilities.tsv) dan [register](acceptance-delta.tsv) mencatat batas cakupan. Teks privat Audit 003 tidak disertakan dalam snapshot. C5/C6/C9 dan X4/Z0 diuji melalui padanan baru saja.

## Termux

#56 dan #57 sama-sama mencatat cold launch. #57 berhenti sebelum bukti fokus atau widget. Penyebab historis tidak dapat dipastikan. #58 memperlihatkan tiga catatan resumed cocok, layar tidak terindikasi terkunci, fokus dialog, nol shell dan tanpa widget pada pembacaan pertama. Setelah bootstrap, satu shell dan satu widget aktif tanpa dialog. Operasi berkas dan reboot lulus. Pada start-late, skrip latar belakang menambah kandidat shell selama pembaca FIFO menunggu. Delapan pemeriksaan menolak input. Revoke juga tertahan, lalu provider mencatat DISPATCH_FAILED. Tidak ada klaim bahwa ini penyebab #57.

533bd4f memeriksa PID pembaca sebelum dan sesudah penghentian pemanggil, mengecualikan hanya induk sha256sum yang cocok, dan menolak pembaca sisa sebelum kasus berikutnya. Seluruh syarat fokus, Activity, pengguna, widget tunggal dan penolakan dialog dipertahankan. Tidak ada akses ke perangkat pribadi.
