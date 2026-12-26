# Regresi lokal

SHA sumber 1aeb1969ba41f794be51b539c0e5ad24b1360ea9. BUILD SUCCESSFUL in 1m 27s. Gate 01–12 diperiksa dengan Git, compilers, JUnit XML, Room, Activity, lint dan APK. Baseline 184, kandidat 199 pada 17 kelas. Tambahan 15, hilang 0. Tidak ada failure, error atau skipped. Lihat test_inventory.tsv untuk perbandingan nama per metode. discovery tidak memiliki source tes pada kandidat. Probe R4 terisolasi dari hitungan ini.

Tiga pengulangan testDebugUnitTest --rerun dengan filter simultaneous*, competingWriter*, concurrencyGuard* dan SettingsPageRecoveryTest menghasilkan [9, 9, 9] tes lulus. Angka pengulangan tidak ditambahkan ke suite penuh. Kompilasi release diperiksa terpisah tanpa membuat binary release.

Lint debug 0 error. Baseline 311 warning, kandidat 311. Tambahan berdasarkan pasangan issue dan path 0, berkurang 0. Lihat kedua lint.tsv. Warning lama termasuk TrustAllX509TrustManager memerlukan triase terpisah. Tidak ada perubahan lint policy.

Gate 13 tidak dijalankan karena tanpa perangkat atau emulator. Gate 14 dicatat dalam laporan CI.

## Kegagalan pengembangan

Run antara 197 tes menghasilkan dua kegagalan. ID operasi yang sama pada task berbeda masih menghasilkan RESOLVED dan audit UI sebelumnya bertahan di singleton. Kelas tes dan produksi sedang berubah pada iterasi tersebut sehingga hasil tidak dikaitkan ke SHA rilis. Koreksi memakai pembacaan pemilik lintas tabel, pemeriksaan di transaksi D dan file unik per tes UI. XML iteration1 dipertahankan. Build bersih kandidat menjadi acuan.
