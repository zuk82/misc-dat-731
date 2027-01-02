# Implementasi

- GoalAttestation.kt membedakan bukti fence dari ketiadaan baris, menolak klaim baru atas operasi yang dibatalkan, membaca pemilik lintas tiga tabel dan memeriksa lagi dalam transaksi pencabutan.
- StageChainRemediationRepository.kt menggabungkan semua daftar historis, menolak data tidak valid, membaca ulang closure, memeriksa konsistensi marker dan menghindari pemotongan log 4.000 karakter. StageChainRemediationEntity.kt memperkuat WHERE tanpa perubahan skema.
- OwnerRemediationApproval.kt dan SettingsPageActivity.kt mengikat persetujuan ke Activity dan snapshot yang ditampilkan. Saat profil tidak tersedia tindakan ditahan, termasuk bila izin konteks nonaktif. Ini keputusan konservatif karena null juga dapat berarti data rusak.
- RemediationFaults.kt di debug menyediakan hook yang dapat diatur oleh tes. Implementasi release hanya metode final tanpa setter atau callback. Tidak ada kontrol UI untuk injeksi.
- Tes tambahan ada di StageChainRemediationTest, OwnerRemediationApprovalTest, SettingsPageRecoveryTest dan RoomMigration16Test. Source patch bertolak dari rescue, tidak memuat APK atau konfigurasi privat.
- AppDatabase.kt menolak downgrade yang tidak dikenal untuk mempertahankan data. RoomMigration16Test menguji sentinel versi lebih tinggi, duplicate IGNORE dan index.
