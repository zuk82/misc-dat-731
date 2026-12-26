package com.example.asu.executor

/**
 * Kebijaksanaan murni (tanpa dependensi Android) untuk memilih target aplikasi
 * musik pada permintaan generik ("putar lagu", "buka musik").
 *
 * Diekstrak dari AppLaunchActionExecutor agar ketiga ketidaktersediaan aplikasi
 * target dapat diuji unit: tidak ada aplikasi musik terpasang, lebih dari satu
 * aplikasi musik tanpa pilihan default, dan satu aplikasi/default yang valid.
 *
 * Fail-closed: kata seperti "musik" tidak pernah di-fuzzy-match ke aplikasi
 * arbitrer. Jika pemutar musik tidak dapat dipastikan, pengguna diminta
 * menyebutkan nama aplikasinya dan tidak ada aplikasi lain yang dibuka.
 */
internal object MusicPlaybackTargetPolicy {

    sealed interface Result {
        /** Satu paket pemutar musik yang dipastikan dapat dituju. */
        data class Resolved(val packageName: String) : Result

        /** Tidak ada satu pun aplikasi musik yang terpasang. */
        data object NoMusicAppInstalled : Result

        /** Beberapa aplikasi musik terpasang tetapi belum ada pilihan default. */
        data object AmbiguousNoDefault : Result
    }

    /**
     * [defaultPackage]: hasil resolveActivity kategori APP_MUSIC dengan
     * MATCH_DEFAULT_ONLY (null bila pengguna belum menetapkan default).
     * [candidates]: daftar packageName handler APP_MUSIC (boleh kosong; duplikat
     * dihilangkan).
     */
    fun resolve(defaultPackage: String?, candidates: List<String>): Result {
        if (!defaultPackage.isNullOrBlank() && !isSystemResolverPackage(defaultPackage)) {
            return Result.Resolved(defaultPackage)
        }
        val distinct = candidates
            .filter { it.isNotBlank() && !isSystemResolverPackage(it) }
            .distinct()
        return when (distinct.size) {
            0 -> Result.NoMusicAppInstalled
            1 -> Result.Resolved(distinct.single())
            else -> Result.AmbiguousNoDefault
        }
    }

    /**
     * True bila [packageName] adalah pemilih aplikasi sistem (ResolverActivity / intent
     * resolver Android), bukan pemutar musik sungguhan. Kategori APP_MUSIC dapat memuat
     * resolver bila pengguna belum menetapkan default; resolver TIDAK boleh pernah
     * diterima sebagai target pemutaran.
     */
    fun isSystemResolverPackage(packageName: String): Boolean {
        val pkg = packageName.trim().lowercase(java.util.Locale.ROOT)
        if (pkg.isEmpty()) return true
        return pkg == "android" ||
            pkg == "com.android.intentresolver" ||
            pkg.contains("intentresolver") ||
            pkg.contains("resolveractivity") ||
            pkg.endsWith(".resolver")
    }

    /** Pesan kegagalan yang jujur; string kosong untuk [Result.Resolved]. */
    fun failureMessage(result: Result): String = when (result) {
        Result.NoMusicAppInstalled ->
            "Aplikasi musik default tidak ditemukan. Sebutkan nama aplikasi musik yang ingin digunakan."
        Result.AmbiguousNoDefault ->
            "Ada beberapa aplikasi musik dan belum ada pilihan default. Sebutkan nama aplikasi musik yang ingin digunakan."
        is Result.Resolved -> ""
    }
}
