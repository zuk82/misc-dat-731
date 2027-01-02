# Room 18

AppDatabase.ALL_MIGRATIONS menyambung hingga MIGRATION_16_17 dan MIGRATION_17_18. Tahap pertama membuat stage_chain_remediations dengan primary key (taskId, evidenceSha256) dan index taskId. Dua ALTER TABLE menambah latestIds TEXT NOT NULL DEFAULT '[]' dan transitionLog TEXT NOT NULL DEFAULT ''. Tidak ada penghapusan data atau fallback destruktif. Skema rescue dipertahankan.

RoomMigration16Test membangun file SQLite dari DDL v11 dan migrasi historis hingga user_version 16 dan 17, menyisipkan fixture lalu membukanya memakai AppDatabase.create. Room memvalidasi skema. path16To18AddsRemediationTableWithoutTouchingCheckpoints menguji checkpoint dan insert. path17To18KeepsExistingRemediationEvidenceAndAddsInventory menguji bukti mentah, status, daftar lama, dua default baru, index dan duplicate IGNORE (-1). Lihat XML kelas ini. Snapshot database pengguna dan ekspor skema lama tidak tersedia. Fixture tidak mengandung data perangkat.

Rescue masih mengizinkan fallbackToDestructiveMigrationOnDowngrade. Kandidat menghapus fallback tersebut. Uji newerSchemaRefusesDowngradeWithoutErasingEvidence membuat versi sintetis 19, memeriksa penolakan open dan membaca kembali sentinel lewat SQLite read-only. Konsekuensi operasionalnya, binary lama harus menolak skema yang lebih baru sampai tersedia migrasi yang aman.

Pada clean build 55cab3e, kompilasi tes gagal karena AppDatabase pada Room 2.6.1 tidak mengimplementasikan Closeable untuk ekstensi use. Commit 1aeb196 menggunakan try/finally untuk kedua koneksi dan menambah satu kasus Activity. Produksi dan skema identik. Lihat test2.log dan final.log.
