package com.example.asu.core

import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.FileLock

/** Single process lifetime, no timeout takeover. The lock retains its channel.
 * Never open another descriptor for this inode in a live owner. */
internal object ProcessLease {
    @Volatile private var lease: FileLock? = null

    @Synchronized fun acquire(directory: File): Boolean {
        lease?.let { return it.isValid }
        return try {
            val channel = RandomAccessFile(File(directory, "chat-owner.lock"), "rw").channel
            try {
                lease = channel.tryLock()
                lease != null
            } finally {
                if (lease == null) channel.close()
            }
        } catch (_: Exception) { false }
    }
}
