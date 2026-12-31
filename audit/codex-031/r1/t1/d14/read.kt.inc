    // A revision is a 36-byte UUID. Read it afresh without a general-purpose
    // text reader. Check EOF too, in case the stamp changed after length().
    private fun readRevision(file: java.io.File): String =
        java.io.DataInputStream(file.inputStream()).use { input ->
            val bytes = ByteArray(36)
            input.readFully(bytes)
            check(input.read() == -1)
            bytes.decodeToString(throwOnInvalidSequence = true)
        }
