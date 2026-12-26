# FAILED AND PENDING — CP-08D-OR1-R1

## Kegagalan yang terjadi dan sudah diperbaiki (dipertahankan sebagai bukti)

| Run | Gagal | Akar masalah | Perbaikan |
|---|---|---|---|
| 1 | 21 | Tiket terbit dengan `scope=null`; verifikasi membandingkan dengan scope aktif sehingga semua tiket ditolak | Default scope pada helper uji = scope aktif |
| 2 | 13 | Perbaikan scope hanya di helper tiket, tidak diteruskan dari helper `remediate` | `ticketFor` memakai `scope ?: currentChatHistoryScope()` |
| 3 | 5 | (a) kegagalan seam arsip menyebar sebagai exception; (b) retry pada baris yang sudah diremediasi dianggap `NOT_APPLICABLE`; (c) ekspektasi aktor belum pseudonim; (d) tiket digest-beda sudah ditolak otorisasi | (a) **produksi**: seam arsip dibungkus → `FAILED` gagal-tertutup; (b) **produksi**: marker `remediationEvidenceSha256` dikenali lebih dulu → `RESOLVED`; (c)(d) ekspektasi uji diperbaiki |
| 4 | 2 | Seam `beforeIntentWrite` belum dibungkus; ekspektasi uji race terlalu sempit | **produksi**: seam niat dibungkus → `FAILED`; ekspektasi race diubah ke "bukan RESOLVED" |
| 5 | 1 | Asersi uji race masih mengasumsikan rollback, padahal transaksi commit lalu dilaporkan `UNKNOWN` | Asersi diperbaiki menjadi `assertNotEquals(RESOLVED, ...)` |
| 6 | **0** | — | — |

Catatan kejujuran: pada run 3–5 ada **dua** perubahan perilaku produksi, keduanya menguatkan
kegagalan-tertutup, bukan melemahkan pengaman. Tidak ada asersi keamanan yang dilonggarkan.

## Pending (belum dikerjakan)

| Item | Status | Alasan |
|---|---|---|
| Uji konkurensi multi-thread nyata (dua coroutine paralel) | NOT_STARTED | WO menghentikan implementasi |
| Uji tutup/buka database fisik antar-fase (intent/REVOKED/pasca-finalize) | NOT_STARTED | idem |
| Uji navigasi Activity end-to-end layar Pemulihan | NOT_STARTED | idem |
| GitHub Actions pada SHA R1 | BLOCKED | dilarang WO; CI tidak boleh dipicu |
| Build APK + digest | BLOCKED | tidak ada CI dan tidak diminta |
| Uji pembunuhan proses nyata (kill -9) pada fence | NOT_STARTED | digantikan seam |
| CP-09/CP-10/CP-11/CP-12 | BLOCKED | dilarang WO |

## Risiko perubahan yang belum selesai

1. Skema naik ke 18. Bila branch ini digabung tanpa menjalankan migrasi pada perangkat yang sudah
   memiliki DB v17, kegagalan migrasi akan memblokir aplikasi. Migrasi sudah diuji dengan fixture
   v17 nyata, tetapi belum diuji pada data nyata perangkat.
2. UI mengasumsikan `UserPrefs.currentChatHistoryScope()` tersedia; bila fitur riwayat dimatikan
   (`chat_history_context_enabled=false`), tiket tetap diterbitkan dengan `scope=null` dan
   diverifikasi terhadap "absen" yang sama. Perilaku ini konsisten, tetapi belum diuji pada perangkat.
3. `RemediationFaults` adalah titik injeksi yang dapat dipanggil kode produksi; default no-op,
   namun jika ada kode yang menyetelnya di produksi, perilaku dapat berubah. Saat ini hanya uji
   yang menyetelnya.
