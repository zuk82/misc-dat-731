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
