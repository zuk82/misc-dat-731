# WO-ASU-CODEX-031-R2-1
Gunakan checkout bersih codex/asu-takeover-001. Dari akar repo jalankan
```bash
d=audit/codex-031/r2/1
(cd "$d" && sha256sum --quiet -c SHA256SUMS.txt)
git worktree add --detach ../cp47 a5a945de8c9d88d0a9bc6b06c655b85309128d1a
```
Dalam ../cp47 ikuti bagian checkout Git bersih di audit/codex-031/r2/0/REPRODUCE.md. Gunakan JDK 17, SDK 34, Gradle 8.7, runtime sintetis API 35 sesuai closure/cp41/REPRODUCE.md. Hindari kredensial produksi. Gunakan bank.tsv (28 episode, 34 subtujuan), publicB.tsv dan ASU-WO031-R2-0-ORACLE-DELTA.tsv dari CP47 terpisah dari oracle.tsv. Pembanding Probe39/41, DL02 dan riwayat twice/second 000 tetap beku. partialRace lama HISTORICAL_UNRESOLVED.

PR 1 diverifikasi terbuka Draft menuju development/executor2-stage-e. main 16182d3eb13f8f624b888010059ce021ef139f11. Workflow android-build.yml manual, compare_ch24 false, ubuntu-latest, konkurensi per ref membatalkan run aktif. Periksa ledger dan run aktif sebelum dispatch. Batas tiga termasuk rerun. Tidak ada merge, rilis atau migrasi.
CP49 memakai RowAuthorityTest. Jalankan ./gradlew :app:testDebugUnitTest --tests "*RowAuthorityTest". Untuk V4 tambahkan hanya tes dari 6f19a49. Pengukuran lokal memakai K2JVMCompiler 1.9.24 -module-name app_debug dan RunR4 di atas classpath debug prepare.sh. Dahulukan kelas perubahan sebelum JAR V4.

CP50–52. Jalankan unit test TurnModalityTest, ProjectionR21Test, DiagnosticsR21Test, TransportBudgetR21Test, CrashLoggerTest dan AiBrainFallbackMessageTest. Perbandingan V4 baris asli di b14/relay.txt. Dua oracle lama tetap di Git V4. I05 menggantikan harapan isi stack dan perangkat dengan larangan atribut mentah. I06 menggantikan keberhasilan upaya keempat dengan kegagalan setelah dua provider. Nama metode tetap. CP51-post dan CP51-b dari post.sh dan b.sh pada kelas kandidat 90af751 kemudian sanitize.py. Percobaan pertama harness gagal akses internal, diulang dengan kelas dalam runtime JAR. Percobaan awal kompilasi logger gagal pada alias sendiri, diselesaikan sebelum tes. Log mentah tidak dipublikasikan.

CI pertama direncanakan pada CP52 untuk menilai integrasi profil, privasi, log dan transport. Workflow manual Android debug build. Input compare_ch24 false. Tidak menyertakan data atau kunci pengguna. Ledger diperbarui setelah service mengonfirmasi.

## CP54
Pada 35ba9b6, jalankan tugas Gradle di prepare.sh CP47 tanpa pemeriksaan diff V4. Jalankan bash audit/codex-031/r2/1/dl02.sh dengan RUNNER_TEMP berisi d1-classpath dan sdk. Ambil results.jsonl dari observer.*. Dalam salinan bukti, taruh hasil baru sebagai dl02.jsonl dan jalankan python3 -B race.py. Tanda waktu ns relatif, t0 dari observer sebelum invalidated, tSettle mengamati jumlah chat saat kontrol kembali ke harness. Tidak membuktikan settlement durabel. Putaran nol pemanasan. Implementasi pertama pemeriksa mengira ACK string, diperbaiki sesuai boolean JSON.

Jalankan bash audit/codex-031/r2/1/schedules.sh untuk 11 jadwal JVM tiga kali. h-first.tsv adalah percobaan awal dengan delegasi Noop, tidak siap dan barrier menunggu tanpa callback. Fixture baru menyatakan kesiapan eksplisit. Implementasi H1 mengatur timeout hanya saat menunggu writer. H2 dibuktikan terpisah untuk dua CAS prioritas melalui Outer30Test.typedPriorities. Kasus blocked lama menginjeksi tambahan UPDATE mentah yang tidak terklasifikasi agar tetap mencapai batas kedua setelah independensi CAS dibuktikan. twice/second 000 asli ada di CP47. Pada f73458e, ulang 16 metode di outer.txt dengan SDK uji 35 sesuai CP47, termasuk regrant, perubahan sumber, cancel dan dua konflik. CI memakai SDK asli 33. Tidak ada perubahan terhadap kasus CP47 tersimpan.

## CP55
CI kedua direncanakan pada HEAD CP55 untuk integrasi AC04–AC09, verifikasi 3.172 identitas historis ditambah 21 pada R21-tests.tsv, build, instrumentation, lint dan tanda tangan. Input compare_ch24=false, runner standar. Tidak ada kunci nyata atau workflow baru. Gunakan perintah CLI hanya setelah memeriksa sisa jatah, SHA remote dan tidak ada run aktif.

Tes lokal CP55 menggunakan SDK 35 pada salinan empat fixture Chat SDK 33, runtime sesuai CP47. Ulang dengan JUnitCore untuk LlmProviderHttpTest, P4E1BRoutingFallbackTest, Challenge21Test, Consent19Test, Router26Test, Challenge24Test, Phase4CoreFunctionalityTest, RowAuthorityTest, ProjectionWireR21Test. Pada kelas akhir gunakan Gradle SDK asli untuk hasil CI. Pengujian awal 58 berhasil sebelum penguatan kutipan. wire-first mencatat loop negatif yang bocor pada ekspresi. withheld-first menunjukkan empat transformasi teks sah sempat terblokir. Transformasi sekarang membutuhkan satu kutipan tertutup tanpa fragmen privat atau angka, jenis operasi dan akhiran terbatas. Kutipan tidak boleh menjadi topik lintas giliran.

Oracle V4 tersedia melalui git show a5a945d:<path>. Di samping delta CP52, empat endpoint palsu Gemini sekarang meniru path produksi dengan kontrol pergantian tujuan. Consent19 dan P4E1B mengukur penarikan dan kegagalan hingga upaya kedua, mempertahankan positif kedua. Router26 melarang observasi tanpa label dan menuntut tujuan asli. P4E1B menolak web yang diciptakan oleh observasi file dan menerima pencarian eksplisit. Tidak ada perubahan pada tuple lama CH21, CH24, CH26 maupun workflow. tools/ci-summary.py memeriksa 21 identitas baru dengan digest terpisah dan menguji ulang tepat 3.172 identitas CP47 sebelum seluruh gerbang lama.

## Integrasi lanjutan
CP55 dipantau pada run 53216428121. cp55.jsonl berasal dari bank terbuka dengan empat harness b, post, web, urlcontrol dan extra. Reproduksi di root checkout, classpath debug sesuai CP54 dengan JDK 17, android.jar dan SDK uji 35. RUNNER_TEMP harus memakai direktori baru berisi d1-classpath dan tautan sdk tiap putaran.

```bash
a=audit/codex-031/r2/1
b=audit/codex-031/r2/0
for k in b post web urlcontrol; do bash "$b/$k.sh" > "$RUNNER_TEMP/$k.out"; done
bash "$a/extra.sh" > "$RUNNER_TEMP/extra.out"
python3 -B "$a/collect.py" "$RUNNER_TEMP" > "$RUNNER_TEMP/measured.jsonl"
bash "$a/recheck.sh"
```

Pertahankan log hasil sintetis di luar repository. Empat harness lama menulis konstanta R1_SHA historis. Nilai ini tidak dipakai oleh kolektor. Verifikasi JAR lewat build dari commit dan periksa classpath. Kolektor membandingkan ukuran serta digest byte sebelum menyimpan hanya prompt terbuka, hash sistem, event terpilih dan ukuran. Kolom packets.kind=double mengukur input antarmuka tiruan, serialized mengukur isi UTF-8 Gemini atau Groq setelah serialisasi. URL pada fetcher sintetis didekode untuk dinilai. Berkas mentah tidak dibagikan.

Percobaan pertama instrumentasi gagal karena ASM internal JDK belum mendukung sealed class. Gunakan ASM 9.7.1 dari cache build, hanya salinan kelas di RUNNER_TEMP. Observer menghitung panggilan langsung yang tercantum di ObserveFiles.java, termasuk File.exists dan length. Tidak mencakup seluruh kernel, transitive I/O, penyimpanan native, opening framework atau alokasi. SQL dari Room QueryCallback sinkron. Hitung fase send dan click tanpa readback. first_us dari turn/click ke teks pertama nonkosong atau snapshot list. final_us ke settled/list. Uji perf menggunakan indeks nol pemanasan dan 30 ulangan hangat. Jalur UI hanya snapshot akhir. Pengukuran JVM tidak setara perangkat fisik.

Percobaan overlay awal CP56 bertemu NoSuchMethodError dari router yang belum dikompilasi ulang setelah penghapusan argumen retry. Kompilasi ulang bersama router mengembalikan 12 tes. target56.txt mencakup ProjectionR21Test, ProjectionWireR21Test, TransportBudgetR21Test dan WebPageReaderTest. recheck55.txt berasal dari Probe39 adaptasi pada CP55. Reproduksi cp55.jsonl menggunakan extra.py versi sebelum unit rupiah, recover berupa hitungan lokal tanpa retensi. Kandidat tambahan mengulang kondisi dan menambah pasangan kontrol v1 di luar grammar dan hitungan setelah web kosong, serta kontrol review dengan bukti history sah.

## CP57
Alasan dispatch terakhir ialah kegagalan arsitektur #91 dan penahanan hitungan berunit yang terukur pada CP55. Periksa HEAD, ketiadaan run aktif, ledger dan remote sebelum menjalankan workflow manual yang sama. Tidak ada jatah lain sesudahnya. Jangan ulangi dispatch mengikuti petunjuk ini.

Pada e6d10ec, measured.jsonl merekam CP56 (181 baris). Jalankan python3 -B audit/codex-031/r2/1/metrics.py untuk menghitung ulang tiga tabel. Pengamatan 24 tunggal berpasangan dengan 4 multi. Jawaban publik tambahan memakai prompt sama dengan fixture chat yang selalu menyarankan tindakan. P1b-control dan v1-guard adalah pasangan baru. Jangan mengatribusikan masukan rekonstruksi kepada arsip lama. Pengecekan CH31 lokal terbatas development dan controls. Keduanya memakai RunR4 dengan classpath challenge31.jsonl dari sumber tes dan SDK uji 35. Tidak membuka pasangan privat.

#91 gagal pada PackageDependencyArchitectureTest. Local cycle-first mereproduksi planner → llm → planner. Ekstraksi LiteralSearch mengembalikan arah tunggal, memakai RecoveryPolicy.queryKey lama di planner. cycle-final menguji dua metode tanpa perubahan tes. guard57 menguji kedua metode itu, ProposalAuthorityR21Test, ProjectionR21Test dan Guard30Test dengan salinan SDK uji 35. Tidak mengubah workflow ataupun grammar receipt v1. Ringkasan suite #90 dan #91 diekstrak dari ZIP test-summary setelah pencocokan digest API.

Untuk biaya berpasangan, siapkan d1-classpath di dua checkout a5a945d dan 057a52e. Ekspor R21_AUDIT absolut mengarah ke direktori audit terbaru. Dari masing-masing root jalankan bash "$R21_AUDIT/paired.sh" lalu python3 -B "$R21_AUDIT/measure.py" satu kali pada RUNNER_TEMP baru tiap checkout. Bandingkan hanya pekerjaan yang keluaran akhirnya sama. Proses pengukuran terpisah mengulang JVM uji yang sudah dikompilasi, termasuk startup dan framework. RSS proses dan CPU gabungan tidak setara alokasi aplikasi.

## CP58 · bukti akhir pada produksi 057a52e

Tidak ada jatah CI tersisa. Jangan dispatch. #92 selesai gagal di pemeriksa R3 setelah suite dan gerbang sampai R2. Sumber produksi, tes dan fixture R3 identik sejak CP57. Pada root checkout bersih, siapkan classpath dan SDK sekali per RUNNER_TEMP sesuai CP54, jalankan blok integrasi dengan produksi akhir. Simpan hasil collect sebagai wire57.jsonl dan hasil raw.py "$RUNNER_TEMP" sebagai public-bodies.json. Hanya JSON POST sintetis, tanpa header. Jangan menimpa pengukuran asli dengan waktu baru. measurements CP56 dan CP55 disimpan sebagai pembanding. Gunakan measure.py tanpa argumen, lalu argumen 2 dan 3 untuk dua proses lagi pada tiap checkout. Pada 2 dan 3 terdapat beban lain. Tidak menafsirkan selisih kecil sebagai efek kausal.

```bash
a=audit/codex-031/r2/1
bash "$a/network.sh"
bash "$a/recheck.sh"
bash "$a/historical.sh"
bash "$a/schedules.sh"
bash "$a/dl02.sh"
bash "$a/r3-replay.sh"
sha256sum --quiet -c audit/codex-030/r3/FIXTURE2.sha256
python3 -B "$a/r3_candidate.py" "$RUNNER_TEMP/r3.jsonl"
python3 -B "$a/validate.py"
python3 -B "$a/source.py" | diff "$a/ASU-WO031-R2-1-PRODUCTION-DIFF.tsv" -
python3 -B "$a/rollback.py" | diff "$a/rollback.tsv" -
```

Gunakan direktori terpisah bila nama probe bertabrakan. network.sh memperluas driver publik di ruang sementara dengan SocketTimeoutException dan perubahan ExecutionControl ACTIVE ke STOPPED. historical.sh mengulang sembilan transport, 22 jeda dan 31 kasus bank open lama pada SDK uji 35. P1b dan P2b asli diperiksa selain kontrol baru. P1b masih order. Reproduksi race akhir dengan race.render pada dl57.jsonl, awal pada dl02.jsonl. RunR4 CP57 menghasilkan r3.jsonl dari baris CONT30 di replay57.log. r3-xml.txt memakai log lokal ini sebagai teks elemen system-out dalam pembungkus XML uji pembaca, tanpa pengakuan sebagai hasil CI.

Perbandingan R3 berkas asli SHA-256 fc02bd7022a2a6328a088e074c8decac1cb58f22729072d4e59c6a323563af54 disimpan di baseline/r3_old.py. Fixture asli dan checksum tidak berubah. Empat sel A1 C0 D0 D1 kini wajib menerima pada penawaran pertama untuk priority CAS independen. Putaran berkurang satu, D menguji token lama sesudah satu return. Percobaan pertama pemeriksa kandidat masih meminta during pada D0. Fixture hanya dapat mengamati during pada penawaran kedua. Pemeriksa kini mengharuskan satu after, dan bukti dua penawaran serta token lama tetap diuji pada Outer30Test dan DL02. C1 harus tetap kosong dengan 3 putaran, B1 wajib revalidasi setelah rollback. Tidak ada pilihan menerima dua ekspektasi sekaligus. Perubahan pemeriksa pasca-CI di 9fa3c05 belum diuji di GitHub.

Untuk build lokal, siapkan JDK 17, SDK 34, cache gradle, runtime lokal CP47 dan keystore debug sekali pakai di luar repo menggunakan variabel debug yang dibaca build.gradle.kts. Jangan gunakan identitas Owner. Tidak perlu modifikasi konfigurasi repo. Percobaan pertama tanpa identitas gagal validateSigningDebug. Setelah itu pakai
```bash
./gradlew --offline --daemon --max-workers=3 -Pkotlin.compiler.execution.strategy=in-process -Dorg.gradle.jvmargs=-Xmx5g -I audit/codex-030/r4/local.gradle --continue :app:assembleDebug :app:compileReleaseKotlin :app:compileDebugAndroidTestKotlin :app:lintDebug
"$ANDROID_HOME/build-tools/34.0.0/apksigner" verify --verbose --print-certs app/build/outputs/apk/debug/app-debug.apk
python3 -B tools/lint-index.py
```
Build lokal dan sertifikat sekali pakai dicatat pada build-local.txt. Kunci sementara dimusnahkan, digest APK baru akan berbeda. APK CI kandidat tidak tersedia. Perbandingan warning kompilasi membatasi bagian Debug sebelum tugas release, menghapus path mesin dan nomor baris. Lint membandingkan rule, severity dan path, termasuk jumlah duplikat.

## Verifikasi estafet CP59

Gunakan Python 3.10+ tanpa optimisasi. Tidak memerlukan layanan daring untuk memeriksa bukti. Dari root repo atau root ekstraksi EXECUTOR gunakan blok berikut. Dalam EVIDENCE gunakan d=. dari root ekstraksi. Jangan menyalin berkas lain ke direktori bukti karena inventaris bersifat tertutup.

~~~bash
d=audit/codex-031/r2/1
(cd "$d" && sha256sum --quiet -c SHA256SUMS.txt && python3 -B verify.py && python3 -B mutations.py)
~~~

Untuk EXECUTOR jalankan juga sha256sum --quiet -c SHA256SUMS.txt di root arsip. Di luar kedua ZIP gunakan sha256sum --quiet -c ASU-WO031-R2-1-SHA256SUMS.txt dari direktori serah terima. DELIVERY.txt berisi SHA final dan verifikasi pascapush. Lihat START.md pada EXECUTOR untuk patch CP47. Pemeriksa memvalidasi bukti terukur, tanpa memutuskan penerimaan produk otomatis.

Di checkout bersih cocokkan tree, 78 baris diff dan rollback menggunakan perintah CP58. Untuk batas tepat di titik konsumsi gunakan bash audit/codex-031/r2/1/take.sh sesudah persiapan d1-classpath. Uji JVM memakai dispatcher dari Boundary20 dan mengganti main harness sementara, tanpa mengubah produksi. Menggeser jam di dalam penerima, termasuk lintas kanal dan penggunaan ulang token. Bandingkan dengan take.tsv.

Uji mutations.py menggunakan salinan sementara dan memperbarui kedua checksum sebelum menilai setiap mutasi. negative.txt menyimpan hasil. Jalankan python3 -B reconcile.py dan python3 -B metrics.py untuk memeriksa matriks yang diturunkan dari observasi. Distribusi tidak menyertakan key, APK lokal atau bahan privat. Arsip EVIDENCE tidak menggantikan checkout Android untuk mengulang eksperimen runtime. Jangan mengeksekusi kembali instruksi dispatch lampau. Jatah sudah habis.
