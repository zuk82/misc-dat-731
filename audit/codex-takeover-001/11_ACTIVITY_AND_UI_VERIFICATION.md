# Antarmuka pemulihan

SettingsPageRecoveryTest menjalankan Activity Android di Robolectric API 33. settingsNavigationConfirmationAndRecreationUseRoom menekan catRecovery, memakai Intent yang dihasilkan, membuka dialog dua kali, memeriksa identitas dialog, mengetik task ID, menekan tombol positif dan memeriksa satu audit RESOLVED serta marker closed setelah Activity dibuat ulang. changedProfileRejectsOpenDialogAndPauseDismissesIt mengganti profil sebelum konfirmasi, memeriksa pesan penolakan, pause/resume dan ketiadaan audit. Dua kasus lama memeriksa tampilan sehat dan bukti baris rusak tanpa write.

Percobaan pengembangan pertama mewarisi audit dari tes navigasi. deleteDatabase pada singleton yang masih terbuka tidak mengisolasi koneksi. Setiap tes kini menginstal file unik melalui AppDatabase.setInstanceForTest, menutup koneksi dan melepas instance sebelum menghapus fixture. Tidak ada pemalsuan status repository.

Kedaluwarsa, lock, kesalahan inventory dan rollback diuji di lapisan approval/repository. Tidak setiap pesan UNKNOWN atau PARTIAL dipicu melalui dialog. Perangkat nyata, rotasi OEM dan pemulihan setelah penghentian proses masih memerlukan bukti.

pendingInventoryAndConflictingAuditNeverDisplaySuccess menggunakan dua digest pada task yang sama. Layar harus memilih baris REVOKING yang cocok, menampilkan jumlah tertunda dan Lanjutkan pemulihan. Setelah konflik RESOLVED dipasang melalui fixture dan Activity dibuat ulang, status harus belum pasti dan pesan selesai tidak boleh muncul.
