# Pemulihan aman

Tahan integrasi dan hentikan permintaan baru bila audit dan marker tidak cocok. Simpan salinan konsisten database Room dan ledger D beserta WAL melalui mekanisme backup berizin. Batasi akses dan jangan masukkan data itu ke paket publik. Bandingkan task, digest, state, inventory dan penanda terhadap ledger sebelum retry dengan persetujuan baru.

Pada cabang kerja, gunakan commit koreksi maju atau revert biasa atas perubahan kandidat setelah review. Pertahankan schema 18, audit dan penanda pencabutan. Jangan downgrade pengguna v18 ke binary v17, hapus tabel, atau membatalkan fence untuk menyamakan hasil. Ulangi migrasi fixture dan buka ulang salinan, tes konkurensi, UI, lint dan build. Rollback Room tidak memulihkan efek D maupun efek eksternal. Jika status tidak pasti pertahankan UNKNOWN dan investigasi. Tidak ada perubahan pada main, development atau arsip.
