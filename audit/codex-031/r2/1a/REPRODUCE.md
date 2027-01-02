# Reproduksi · ASU-031-R21A-CP70

Gunakan git worktree add --detach untuk CP69 dan kandidat. JDK Temurin 17, Gradle 8.7, SDK Android 34, cache lokal, RUNNER_TEMP direktori kosong berbeda tiap checkout. D menunjuk absolut ke direktori ini dari checkout bukti. Jangan masukkan keystore atau kredensial. Seluruh input uji sintetis.

~~~bash
export PYTHONDONTWRITEBYTECODE=1 TMPDIR="$RUNNER_TEMP"
unzip -q "$D/A015-A.zip" -d "$RUNNER_TEMP/a015"
(cd "$RUNNER_TEMP/a015" && sha256sum -c --quiet CONTENTS.sha256 && python3 replay/check.py)
export ROBO="$RUNNER_TEMP/sdk" AUDIT_CP="$RUNNER_TEMP/d1-classpath"
# Siapkan org.json 20240303 dan android-all-instrumented 15-robolectric-12650502-i7 sesuai r2/0/prepare.sh.
# Tambahkan 13-robolectric-9030017-i7 dari Maven Central di sdk, cek dengan ../1/closure/sdk33.sha512.
tail -1 audit/codex-031/r2/0/prepare.sh | bash
# Tiga baris berikut khusus checkout CP69, sebelum modifikasi.
bash "$RUNNER_TEMP/a015/replay/run.sh"
bash audit/codex-031/r2/1/closure/recreate.sh
bash "$D/components.sh"
# Dari checkout bukti dengan riwayat lengkap
python3 "$D/mutations.py" --baseline | diff - "$D/mutations69.tsv"
(cd "$D/../1/closure" && sha256sum --quiet -c SHA256SUMS.txt && python3 intelligence.py | diff - ASU-WO031-R2-1-CLOSURE-INTELLIGENCE.tsv)
~~~

OK JUnit probe audit hanya menyatakan eksekusi selesai. Nilai PAIR kolom 12–15, BUTTON uiInput/uiAnswer, ACTIVITY audioAck serta MODEL dan WEB retry menentukan hasil. Mutasi direkonstruksi dari nama, kasus, ekspektasi dan uraian A015-A, tanpa akses ke generator privat. Masing-masing melalui penulisan, rehash dan pembacaan ulang delapan jejak. Status CP69 dalam tabel berasal dari eksekusi independen. Saksi waktu fixture memakai us relatif JVM. Jam O3 diuji terpisah.

CP73. Pilih Deadline21ATest dan SearchHandoffR21Test. Kompilasi terarah K2JVMCompiler 1.9.24, jvm-target 17, module-name app_debug, Xfriend-paths classes.jar D1, classpath D1. Jalankan JUnitCore dengan output sebelum D1. Dua kontrol JVM lama menerima jam uji konstan selama transaksi instan karena android.jar JVM tidak mengimplementasikan SystemClock. Tidak ada perubahan assertion. Factory produksi direplay terpisah dengan Robolectric.

CP74. Pada D1 kompilasi perubahan dan AsuApplication.kt bersama. Overlay pertama tanpa sumber AsuApplication hanya melihat tipe biner lama sehingga handleVoice tidak dikenali. Jalankan ClockPair, ButtonVoice dan VoiceAuthority21ATest dengan JUnitCore dan Robolectric offline. Izin dan data sintetis.

CP75. Pada overlay di atas sertakan SpeechQueue, PendingWorkResumer (NoopChatListener), Receipt21ATest dan LabSinks dari A015-A. Untuk permintaan suara aktual cek kode TextToSpeech.SUCCESS dengan ID unik. Callback hanya diterima sekali untuk ID aktif, mesin dan epoch yang sama. Receipt SYNTHETIC dari listener biasa berarti penerimaan observer, tidak pernah diinterpretasikan sebagai ENQUEUED. Uji integrasi perubahan ekspektasi Outer30Test melalui Actions. ORACLE.md mencatat alasan sebelum dispatch.

CP76. Claim21ATest dengan API 33. Overlay kompilasi awal menggunakan biner interface sebelum audioUncertain sehingga gagal. Gunakan interface dan NoopChatListener sesuai source CP75. Rekonstruksi lewat SearchHandoff.claimed, bukan constructor tanpa identitas. Dua klaim bersamaan harus mempunyai satu pemenang. Pada empat delta, token pertama tidak boleh dipakai selama offer kedua maupun setelahnya. Tombol waktu tetap 1500 ms. Jalur partial mengambil compareAndSet dahulu dan jalur full memerlukan clear(expectedTerminal) yang mengikat commitSearch. Kedua jalur memakai beginDelivery sebelum model, kanal dan history. Identitas dari digest owner, mandate, chain, task, stage dan jenis. Tidak menggunakan savedAt, penerima atau prioritas sebagai versi. Tidak ada pembuatan versi baru dalam satu snapshot tertutup. Umur 24 jam asli membatasi retensi. Setelah mati proses hanya pagar Room yang tersisa. Tidak ada replay status rancu.

CP77. Jalankan Operation21ATest bersama kelas produksi dalam overlay D1 atau Gradle. ModelOperation menyatukan parsing, proyeksi dan pemanggilan teks milik operasi yang sama. WebOperation meliputi dua engine dan disediakan saat dispatch sinkron berdasarkan pemilik, slot dan pilihan. Pemanggilan publik baru tanpa handle dan di luar dispatch adalah operasi baru. Uji ulang wrapper dengan menyertakan handle, dan pertahankan kontrol lama yang membuat operasi independen.
