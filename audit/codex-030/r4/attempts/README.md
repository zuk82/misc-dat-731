# Percobaan instrumen pada ecf371e
Seluruh percobaan sebelum perubahan produksi. Jejak sintetis dikompresi tanpa log mentah.
SHA-256 instrumen setiap iterasi di fixtures.tsv. Oracle tetap PLAN.tsv dan FREEZE.md.
Flag fixture berasal dari pemeriksaan internal iterasi tersebut, sehingga percobaan di sini tidak diberi kredit.

* trial (Gradle) dan sample (JUnitCore), masing-masing tiga. READY B sempat diambil scheduler sebelum A. Selain itu verifikasi CAS ikut terhitung sebagai persiapan. Dua jadwal gagal prasyarat. Pindahkan antrean sesudah pekerjaan awal A, pisahkan pemeriksaan CAS.
* v2 lima jadwal. commit1 dan speechGap kehilangan isi. Penutupan administratif baris FAILED ikut dihitung dan cleanup menunggu barrier CAS lagi. Batasi hitungan sukses pada SUCCEEDED dan bedakan klaim baru dari cleanup.
* v3 56 metode, 27 gagal. Empat hitungan ganda karena pembaruan atas snapshot tertutup yang sama. Jam Robolectric tidak memajukan jam dinding aplikasi. Pakai transisi jurnal dan usia dari savedAt dengan barrier waktu nyata. Tambahkan atribusi bacaan bersamaan dan tahan pembacaan di callback SQL.
* v4 56 metode, 22 gagal. Konteks coroutine tidak menjangkau SELECT pembaca luar getTask. Barrier tidak tercapai. Gunakan query sinkron teratribusi di coroutine pembaca lain dan wajibkan kedua latch.
* base merupakan uji koreksi pencacah. Parser awal membaca digit pertama “0 atau 1” untuk commitUnknown. Injeksi terjadi setelah akhir fisik dengan commit, sehingga uji akhir mewajibkan satu entri setelah buka ulang dan exception perantara. Tidak ada retry.
* baseline dan pengukuran kandidat memakai berkas tes identik. Hasil per kanal, isi, batas, izin, urutan dan efek diperiksa lagi dengan penilai terpisah. Percobaan dan ulangan tidak menambah denominator.
