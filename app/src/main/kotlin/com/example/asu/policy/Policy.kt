package com.example.asu.policy

import java.util.Locale

/**
 * Kebijakan keamanan aSu: hanya 3 kategori.
 *
 * 1. BLOKIR TOTAL (HARD_BLOCK): tidak pernah disentuh aSu.
 * 2. BLOKIR LUNAK (SOFT_BLOCK): butuh persetujuan; sekali disetujui berlaku 48 jam.
 * 3. IZIN PENUH (ALLOW): dikendalikan langsung tanpa persetujuan paket.
 *
 * Kontrak A11.2: aplikasi/paket yang TIDAK DIKENAL dimulai dari SOFT_PERMISSION
 * (SOFT_BLOCK), bukan ALLOW implisit. Hanya kapabilitas lokal yang dideklarasikan
 * eksplisit sebagai dikenal (mis. Termux) yang memakai ALLOW.
 *
 * Pengguna dapat memindahkan aplikasi antar kategori lewat Aturan Paket,
 * kecuali kategori inti (kredensial, 2FA, pengelola sandi, crypto) yang selalu Blokir Total.
 */
object Policy {
    private const val MAX_PACKAGE_LENGTH = 255
    private const val CACHE_SIZE = 64
    private val VALID_PACKAGE = Regex("^[a-z0-9_]+(?:\\.[a-z0-9_]+)+$")

    // ---- Inti: selalu Blokir Total, tidak bisa diubah pengguna ----
    private val CORE_HARD_BLOCK_EXACT: Set<String> = setOf(
        "com.paypal.android.p2pmobile", "com.google.android.apps.authenticator2", "com.authy.authy",
        "com.microsoft.authenticator", "com.azure.authenticator",
    )
    private val CORE_HARD_BLOCK_KEYWORDS: List<String> = listOf(
        "authenticator", "2fa", "twofactor", "otpapp", "bitwarden", "keepass", "lastpass",
        "1password", "passwordmanager", "crypto",
    )

    // ---- Bawaan Blokir Total (bisa diubah pengguna): alat hak istimewa, bank, dompet digital ----
    private val DEFAULT_HARD_EXACT: Set<String> = setOf(
        "moe.shizuku.privileged.api", "rikka.appops", "com.speedsoftware.rootexplorer",
    )
    private val DEFAULT_HARD_SEGMENTS: Set<String> = setOf(
        "bank", "banking", "mobilebanking", "internetbanking", "bankbsi", "bankmandiri", "bankbca",
        "bankbni", "bankbri", "bankbtn", "bca", "bni", "bri", "btn", "mandiri", "bsi", "jago",
        "seabank", "superbank", "neobank", "jenius", "blu", "dana", "ovo", "gopay", "linkaja",
        "shopeepay", "wallet", "payment", "payments", "paylater", "finance", "fintech",
        "merchantbanking", "mobilebank", "digitalbank",
    )

    // ---- Bawaan Blokir Lunak (bisa diubah pengguna): belanja/e-commerce, pesan, email, sistem ----
    private val DEFAULT_SOFT_EXACT: Set<String> = setOf(
        "com.whatsapp", "com.whatsapp.w4b", "org.telegram.messenger", "org.telegram.plus",
        "com.facebook.orca", "com.instagram.android", "com.samsung.android.messaging", "com.android.mms",
        "com.google.android.apps.messaging", "com.android.contacts", "com.samsung.android.app.contacts",
        "com.samsung.android.dialer", "com.android.dialer", "com.google.android.gm", "com.fsck.k9",
        "com.samsung.android.email.provider", "com.microsoft.office.outlook",
        "com.shopee.id", "com.shopee.seller", "com.tokopedia.tkpd", "com.tokopedia.tokoseller",
        "com.bbl.merchantapp",
        "com.android.settings", "com.android.systemui", "com.android.vending",
        "com.android.packageinstaller", "com.google.android.packageinstaller",
        "com.samsung.android.packageinstaller",
    )
    private val DEFAULT_SOFT_SEGMENTS: Set<String> = setOf(
        "tokopedia", "shopee", "lazada", "bukalapak", "blibli", "olx", "zalora", "aliexpress",
        "amazon", "ebay", "shein", "temu", "jdid", "traveloka", "tiketcom", "shopping",
        "ecommerce", "marketplace", "mshop",
    )

    // Kapabilitas lokal yang aSu dukung secara eksplisit (bukan paket "tidak dikenal").
    // Termux sengaja tidak memakai ApprovalStore, jadi harus tetap ALLOW agar alur
    // developer tidak berubah menjadi persetujuan per perintah.
    private val KNOWN_ALLOW_EXACT: Set<String> = setOf("com.termux", "com.termux.api")

    sealed class Decision {
        data class Allowed(val reason: String) : Decision()
        data class AllowedByApproval(val packageName: String) : Decision()
        data class NeedApproval(val packageName: String, val reason: String) : Decision()
        data class HardBlock(val packageName: String, val reason: String) : Decision()
    }

    private class Info(val hardReason: String?, val defaultTier: PackageRulesStore.Tier)

    private val cache = object : LinkedHashMap<String, Info>(CACHE_SIZE + 1, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Info>?): Boolean = size > CACHE_SIZE
    }

    private fun normalize(packageName: String?): String = packageName?.trim()?.lowercase(Locale.ROOT).orEmpty()

    private fun isValidNormalized(pkg: String): Boolean = pkg.length <= MAX_PACKAGE_LENGTH && VALID_PACKAGE.matches(pkg)

    private fun infoOf(pkg: String): Info {
        synchronized(cache) { cache[pkg] }?.let { return it }
        val info = Info(computeHardReason(pkg), computeDefaultTier(pkg))
        synchronized(cache) { cache[pkg] = info }
        return info
    }

    private fun computeHardReason(pkg: String): String? {
        if (pkg in CORE_HARD_BLOCK_EXACT) return "core hard-block exact"
        for (keyword in CORE_HARD_BLOCK_KEYWORDS) {
            if (pkg.contains(keyword)) return "nama package mengandung indikator autentikasi/credential '$keyword'"
        }
        return null
    }

    private fun hasSegment(pkg: String, segments: Set<String>): Boolean {
        var start = 0
        for (i in 0..pkg.length) {
            if (i == pkg.length || pkg[i] == '.' || pkg[i] == '_') {
                if (i > start && pkg.substring(start, i) in segments) return true
                start = i + 1
            }
        }
        return false
    }

    private fun computeDefaultTier(pkg: String): PackageRulesStore.Tier {
        if (pkg in KNOWN_ALLOW_EXACT) {
            return PackageRulesStore.Tier.ALLOW
        }
        if (pkg in DEFAULT_HARD_EXACT || hasSegment(pkg, DEFAULT_HARD_SEGMENTS)) {
            return PackageRulesStore.Tier.HARD_BLOCK
        }
        if (pkg in DEFAULT_SOFT_EXACT || hasSegment(pkg, DEFAULT_SOFT_SEGMENTS)) {
            return PackageRulesStore.Tier.SOFT_BLOCK
        }
        // Kontrak A11.2: paket tidak dikenal mulai dari SOFT_PERMISSION.
        // Tidak ada dispatch sebelum grant/persetujuan yang sesuai.
        return PackageRulesStore.Tier.SOFT_BLOCK
    }

    fun isValidPackageName(packageName: String?): Boolean = isValidNormalized(normalize(packageName))

    /** Kategori bawaan sebelum aturan pengguna. Package tidak valid dianggap Blokir Total. */
    fun defaultTier(packageName: String?): PackageRulesStore.Tier {
        val pkg = normalize(packageName)
        if (!isValidNormalized(pkg)) return PackageRulesStore.Tier.HARD_BLOCK
        val info = infoOf(pkg)
        return if (info.hardReason != null) PackageRulesStore.Tier.HARD_BLOCK else info.defaultTier
    }

    /** Dipertahankan agar kode lama tetap berjalan: tidak ada lagi kategori "sensitif khusus". */
    fun isCoreSoftMin(packageName: String?): Boolean = false

    fun isCoreHardBlocked(packageName: String?): Boolean {
        val pkg = normalize(packageName)
        if (!isValidNormalized(pkg)) return true
        return infoOf(pkg).hardReason != null
    }

    fun decide(packageName: String?, approvalStore: ApprovalStore?, rulesStore: PackageRulesStore? = null): Decision {
        val pkg = normalize(packageName)
        if (!isValidNormalized(pkg)) {
            return Decision.HardBlock(pkg.take(64).ifEmpty { "(kosong)" }, "package tidak valid / tidak diketahui")
        }
        return decidePureNormalized(pkg, rulesStore?.tierOf(pkg), approvalStore?.isApproved(pkg) == true)
    }

    internal fun decidePure(pkg: String, userTier: PackageRulesStore.Tier?, approved: Boolean): Decision {
        val normalized = normalize(pkg)
        if (!isValidNormalized(normalized)) {
            return Decision.HardBlock(normalized.take(64).ifEmpty { "(kosong)" }, "package tidak valid / tidak diketahui")
        }
        return decidePureNormalized(normalized, userTier, approved)
    }

    private fun decidePureNormalized(pkg: String, userTier: PackageRulesStore.Tier?, approved: Boolean): Decision {
        val info = infoOf(pkg)
        info.hardReason?.let { return Decision.HardBlock(pkg, it) }

        val tier = userTier ?: info.defaultTier
        return when (tier) {
            PackageRulesStore.Tier.HARD_BLOCK -> Decision.HardBlock(
                pkg,
                if (userTier != null) "user menetapkan BLOKIR TOTAL" else "kategori Blokir Total (bawaan)"
            )
            PackageRulesStore.Tier.SOFT_BLOCK ->
                if (approved) {
                    Decision.AllowedByApproval(pkg)
                } else {
                    Decision.NeedApproval(pkg, "Blokir Lunak: butuh persetujuan (berlaku 48 jam)")
                }
            PackageRulesStore.Tier.ALLOW -> Decision.Allowed("Izin Penuh")
        }
    }

    fun isSensitivePackage(packageName: String?): Boolean = false

    private val SAFE_READ_ONLY_COMMANDS = setOf(
        "ls", "pwd", "echo", "date", "whoami", "uptime", "termux-battery-status",
        "df", "du", "ps", "uname", "which", "id", "hostname"
    )
    private val SAFE_GIT_SUBCOMMANDS = setOf("status", "log", "diff", "branch", "remote")

    /** Safe Mode = hanya perintah baca (read-only). Mode Otonom (Safe Mode mati) memakai pemeriksaan bahaya. */
    fun isSafeTermuxCommand(command: String): Boolean {
        val tokens = command.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val base = tokens.firstOrNull() ?: return false
        if (base == "git") {
            if (tokens.size == 5 && tokens[1] == "-C" && tokens[3] == "rev-parse" && tokens[4] == "HEAD") {
                return com.example.asu.executor.ReadPathPolicy.validateProbePath(tokens[2]).valid
            }
            return tokens.getOrNull(1) in SAFE_GIT_SUBCOMMANDS
        }
        if (base == "sha256sum") {
            return tokens.size == 2 && com.example.asu.executor.ReadPathPolicy.validateProbePath(tokens[1]).valid
        }
        if (base == "test") {
            return tokens.size == 3 &&
                tokens[1] in setOf("-e", "-d", "-x") &&
                com.example.asu.executor.ReadPathPolicy.validateProbePath(tokens[2]).valid
        }
        if (base == "dd") return com.example.asu.executor.ReadPathPolicy.isSafeReadDd(command)
        // cat hanya boleh membaca jalur kerja/penyimpanan bersama yang lolos filter rahasia.
        if (base == "cat") {
            return tokens.size == 2 && com.example.asu.executor.ReadPathPolicy.validate(tokens[1]).valid
        }
        return base in SAFE_READ_ONLY_COMMANDS
    }

}
