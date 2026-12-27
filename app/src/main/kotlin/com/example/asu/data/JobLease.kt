package com.example.asu.data

import android.content.Context
import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.FileChannel

/**
 * One nonblocking byte-range lease per token. Keep one FD for the lifetime of
 * this process: closing another FD for the same inode can release POSIX locks.
 * No payload and no clock deadline for work already dispatched. Process death
 * releases kernel locks, it never grants authorization to dispatch again.
 */
internal object JobLease {
    private val channels = mutableMapOf<File, FileChannel>()

    @Synchronized fun acquire(context: Context, token: String): Closeable? {
        // Standalone adapter contexts have no Android app storage or other app processes.
        if (context.applicationContext !is android.app.Application) return Closeable {}
        return try {
            val file = File(requireNotNull(context.noBackupFilesDir), "termux-leases")
            val channel = channels.getOrPut(file) { RandomAccessFile(file, "rw").channel }
            // A hash collision only causes contention, never shared ownership.
            val slot = token.hashCode().toLong() and 0x7fffffffL
            val lock = channel.tryLock(slot, 1, false) ?: return null
            Closeable { if (lock.isValid) lock.release() }
        } catch (_: Exception) { null }
    }
}
