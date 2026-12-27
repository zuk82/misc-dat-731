# Hasil WO-ASU-CODEX-002

Kandidat sumber `0bed234fd5937be2818da4c99be1c449e6e9dab1`. Status PARTIAL dan HOLD untuk integrasi. Rilis NOT_AUTHORIZED. [Petunjuk penerus](README.md).

## VERIFIED_LOCALLY

JDK 17, Gradle 8.7 offline, SDK 34. Perintah di README lulus. XML JUnit menunjukkan 2.371 kasus app dan 293 discovery, seluruhnya lulus dalam 227 kelas. Tidak ada skip. Dibanding 199 kasus app dalam 17 kelas, seluruh pasangan kelas dan nama kasus lama tetap muncul. Penambahan app 2.172 kasus, termasuk lima kasus baru remediasi. Discovery dijalankan sebelumnya dan Gradle menyatakan UP-TO-DATE pada putaran akhir. Tiga pengulangan terarah (52, 37, 52) mencakup dua penulis untuk snapshot sama serta tugas berbeda dan uji Activity. Pengulangan tidak ditambahkan ke total. Hanya jalur laporan diagnostik tes yang berubah selama pengulangan.

Lint debug tanpa error dan 311 peringatan seperti baseline. Kotlin release dan androidTest berhasil dikompilasi. NOT_EXECUTED untuk emulator, perangkat fisik, kill OS dan build APK rilis. Tidak ada KVM atau adb. APK debug lokal `asu-0bed234-debug.apk` dibuat pada 47c73bf dan tetap UP-TO-DATE pada kandidat karena selisih hanya empat sumber pengujian. ID com.example.asu.qxpdjj, 0.2 (2), min 29, target 33, compile 34, 32.986.772 byte, tanda tangan v2 terverifikasi. SHA-256 `a3b429b9ca1d8e9d2251d0b2d2583c44376695926cb6bc96ac17d0b9f788ca8c`.

## Restorasi

R4 `b8558389f1f1722a560e249996ba7b3378e818f6`. Semua 225 path dipulihkan, 210 identik dan 15 diadaptasi, ditambah empat sumber daya fixture. Dari 208 berkas dengan hasil JUnit ada 2.460 kasus historis lintas modul. Enam belas berkas pendukung tidak memiliki hasil mandiri. MonitorServiceLivenessInstrumentedTest masih perlu dijalankan. Tidak ada berkas yang hanya ditandai sudah tercakup atau diganti seluruhnya.

Lima berkas yang sebelumnya tidak kompatibel kembali dijalankan. Phase4CoreFunctionalityTest memakai FakeFactDao dengan kontrak sekarang. Fake database Phase4 dan dua uji Termux mengenali DAO remediasi. PlannerDAttestationCancellationTest membaca hasil scan terstruktur. RoomOpenCompatibilityTest mempertahankan lima kasus. Tiga kasus R4 tidak dibawa secara harfiah. Downgrade destruktif diganti kontrak penolakan tanpa kehilangan data. Uji hash usang dan v7 ke v12 memakai asumsi skema lama. Migrasi nyata v3/v4 menuju v18 dan rangkaian RoomMigration16Test menguji pelestarian data, tetapi fixture hash usang dan v7 khusus masih memerlukan tinjauan.

Fixture lain diperbarui untuk profil memori, savedAt, versi skema dan jalur keluaran. AuditIndependentTestR2A memakai pengamat ThreadLocal debug untuk 54 kombinasi karena agen Probe lama tidak tersedia. Release memakai fungsi kosong. Hasil diagnostik 41 kasus generalisasi dan 36 kasus semantik lulus pada set tetap. Tidak ada evaluasi buta atau klaim peningkatan kualitas model dari angka tersebut.

## GitHub Actions · Android debug build

1. [52027916825](https://github.com/zuk82/misc-dat-731/actions/runs/52027916825) pada `47c73bf416d864bcb06353d1c75ea36438240a50` gagal pada sembilan dari 2.371 kasus app. FileNotFoundException saat menulis laporan ke /workspace. Build dan unggah dilewati. Perbaikan memakai build/reports/asu-diagnostics dengan opsi asu.evidence.root tetap didukung.
2. [52029378295](https://github.com/zuk82/misc-dat-731/actions/runs/52029378295) pada kandidat sumber lulus. VERIFIED_CI untuk unit dan Robolectric app, pembuatan kunci debug sementara, assemble dan unggah. Workflow tidak menyimpan XML. [Artefak 17943559574](https://github.com/zuk82/misc-dat-731/actions/runs/52029378295/artifacts/17943559574) misc-dat-731-debug-apk, ZIP 16.137.381 byte, hingga 2026-12-30 00:14:25 UTC. SHA-256 unduhan sesuai API `5d5ffe487d6b252ec489553f8d4a42c72d6d9a61dddc5d19e9eed0fefeb42256`. APK CI 31.641.916 byte, tanda tangan v2 valid, SHA-256 `956c01ee3751908169c68e07e1aae33c06b1f6a894b049366ae990d7b3f4aae9`. Paket lokal dan CI berbeda secara biner. Jangan mengasumsikan kunci instalasi sama.

Commit setelah kandidat hanya memuat audit dan docs/NEXT_ACTION.md. Verifikasi dengan `git diff --exit-code 0bed234 HEAD -- . ':!audit/codex-002' ':!docs/NEXT_ACTION.md'`. Setelah retensi berakhir gunakan checkout kandidat untuk membangun ulang. Kunci debug baru mengubah checksum.
