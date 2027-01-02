package com.example.asu.core

/** Exact, read-only Termux protocol. The bridge and Chat use the same script
 * and path grammar. No subject can be inferred from arbitrary shell text. */
internal object WorkFileProbe {
    const val FILE = "(~/asu-[a-zA-Z0-9_-]{1,48}[.]txt)"
    private val filename = Regex(FILE)
    fun name(path: String): String {
        require(filename.matches(path))
        return path.drop(2)
    }
    // Keep utility diagnostics (which may contain paths) out of the callback and journal.
    // EXIT runs on both explicit precondition failures and errexit. Cleanup cannot mask either.
    val HEADER = """
        set -eu
        umask 077
        stage=home
        tmp=
        finish() {
          rc=${'$'}?
          trap - EXIT
          if [ -n "${'$'}tmp" ] && ! rm -f -- "${'$'}tmp"; then
            echo ASU_CLEANUP_FAILED >&3
            if [ "${'$'}rc" = 0 ]; then stage=cleanup; rc=47; fi
          fi
          if [ "${'$'}rc" != 0 ]; then echo "ASU_FILE_${'$'}stage" >&3; fi
          exit "${'$'}rc"
        }
        exec 3>&2 2>/dev/null
        trap finish EXIT
        cd "${'$'}HOME"
        [ -d . ] && [ -x . ] && [ -r . ] || exit 41
        stage=probe
    """.trimIndent() + "\n"
    fun script(path: String): String {
        val file = name(path)
        return HEADER + """
            [ ! -L $file ] || exit 42
            if [ -e $file ]; then
              [ -f $file ] && [ -r $file ] || exit 43
              sha256sum $file
            else
              printf '%s\n' 'absent  $file'
            fi
        """.trimIndent()
    }

    fun authentic(command: String, file: String): Boolean {
        val path = "~/$file"
        return filename.matches(path) && command == script(path)
    }
}
