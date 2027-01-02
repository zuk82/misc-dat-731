# Handoff WO-018

Basis e792301d808acfcd1b4839ed3fbc66c936734f0a. Cabang codex/asu-takeover-001, Draft PR #1. Lihat NEXT_ACTION.md untuk SHA dan anggaran.

Dua layar Pengaturan menyimpan izin AI daring per profil, awalnya nonaktif termasuk setelah pembaruan. Izin mencakup konteks dan penyedia cadangan terkonfigurasi. Pengguna dapat menghapus pembatasan profil dan sesi. Instruksi percakapan hanya mempersempit akses. Periksa pemilihan di TurnPolicy, penyimpanan di UserPrefs, empat upaya di AiBrain, pemeriksaan koneksi serta mandat awal pada ringkasan dan perencanaan ulang. Respons pesan disaring sebelum publikasi. Saran aksi dan rencana memperoleh judul lokal netral. DynamicReplanner tetap membatasi pemulihan pada target yang diamati.

DeviceRequest memisahkan observasi daya dari urutan dan alternatif aplikasi. Pemilihan ulang dilakukan sebelum dispatch. Jika baterai tidak terbaca, cabang bersyarat ditahan. Tidak ada pengulangan efek yang tidak pasti dari parser.

Log CI #52 job 161406501642 menunjukkan hash, instalasi, peluncuran dingin lalu FAIL provider sekitar 32 detik sesudah peluncuran. Akar masalah belum diketahui. check-provider.sh memeriksa aktivitas, fokus dan XML baru sebelum input. Uji XML lokal tidak menjalankan Termux.

## Reproduksi

```sh
bash gradlew :app:testDebugUnitTest :discovery:testDebugUnitTest :app:assembleDebug :app:compileReleaseKotlin :app:assembleDebugAndroidTest :app:lintDebug
python3 tools/semantic17.py
python3 tools/ci-summary.py
python3 tools/test-terminal-ready.py
bash -n tools/check-provider.sh
(cd audit/codex-018 && sha256sum -c SHA256SUMS.txt)
```

Lokal memakai JDK 17, SDK 34, cache Gradle offline dan jar Robolectric lokal non-preinstrumented. CI memakai konfigurasi bawaan workflow. Pengujian provider Android hanya untuk AVD sekali pakai.

## Hasil dan pemulihan

[Status terkini](NEXT_ACTION.md) · [Batas uji](production-checks.tsv) · [Rincian job dan artefak](ci-52214513438.json) · [H09](h09-ci54.txt)

Regresi awal menemukan kebocoran penanda riwayat sintetis. Filter konteks dan pengujian payload menutup reproduksi tersebut. Lint saat sumber berubah mencatat tiga kesalahan indentasi. Pengulangan pada dua checkout stabil menghasilkan nol kesalahan. CI #53 membedakan aktivitas resumed dari kegagalan deteksi fokus. CI #54 memeriksa seluruh dumpsys window, termasuk bagian display dan kepemilikan token. Keberhasilan tidak menetapkan akar kegagalan #52 secara retroaktif.

Empat interupsi H09 mempertahankan RESULT_UNKNOWN tanpa replay. Usia checkpoint terkontrol tidak membuktikan kontinuitas perangkat fisik 24 jam. Tidak ada kredensial layanan berbayar yang digunakan. Tidak ada bukti untuk anggapan bahwa semua parafrasa, muatan atau jalur eksternal sudah terlindungi. Untuk menonaktifkan cloud, cabut izin di Pengaturan. Untuk rollback kode pada cabang perbaikan, tinjau lalu revert ccf982f, e47fe13, b86f29a dan c772653 dalam urutan itu. Pulihkan gerbang identitas bersama tesnya. Jangan menerapkan rollback yang membuka kembali transfer data.

Retensi GitHub untuk APK tiga hari dan artefak lain tujuh hari. Unduh via Actions dengan ID di JSON, cocokkan SHA-256 ZIP, lalu periksa APK dengan apksigner verify --verbose --print-certs. Kunci debug lokal dan CI berbeda. Target reproduksi adalah perilaku dan identitas pengujian, bukan kesamaan byte APK hasil build baru. Bukti ringkas disimpan di Git tanpa APK, kredensial atau arsip audit privat.
