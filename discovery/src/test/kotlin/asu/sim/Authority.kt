package asu.sim

import java.io.Closeable
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.nio.file.*
import java.nio.file.StandardOpenOption.*
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import java.util.UUID

private fun sha(data: ByteArray) = MessageDigest.getInstance("SHA-256").digest(data)

private fun syncDir(path: Path) = FileChannel.open(path, READ).use { it.force(true) }

internal fun replaceSync(destination: Path, bytes: ByteArray) {
    val dir = destination.parent
    // One bounded scratch slot per destination, protected by the external guard.
    val tmp = dir.resolve(".${destination.fileName}.part")
    try {
        FileChannel.open(tmp, CREATE, TRUNCATE_EXISTING, WRITE, LinkOption.NOFOLLOW_LINKS).use {
            val buffer = ByteBuffer.wrap(bytes)
            while (buffer.hasRemaining()) check(it.write(buffer) > 0)
            it.force(true)
        }
        Files.move(tmp, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        syncDir(dir)
    } finally { Files.deleteIfExists(tmp) }
}

/**
 * The caller owns a stable private parent and excludes this sibling from session restores.
 * Version 1 = magic/version, session UUID, positive generation, checkpoint, SHA-256.
 * The current image, including terminal state, is the commit point. No network or clock.
 */
internal class Authority private constructor(
    private val path: Path, private val id: UUID, private val channel: FileChannel,
    private val lock: FileLock, private val key: Any
) : Closeable {
    companion object {
        private const val VERSION = 0x41535501
        private const val HEADER = 28
        // Avoid opening a second descriptor that can release POSIX locks on close.
        private val active = mutableSetOf<Path>()
        private fun key(path: Path) = checkNotNull(Files.readAttributes(path,
            BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS).fileKey())
        fun acquire(directory: Path, id: UUID): Authority {
            val name = UUID.nameUUIDFromBytes(directory.fileName.toString().toByteArray())
            val root = directory.resolveSibling(".asu-authority-$name")
            if (Files.notExists(root)) {
                try { Files.createDirectory(root) } catch (_: FileAlreadyExistsException) { /* racing creator */ }
            }
            check(Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS))
            val path = root.resolve("$id.guard")
            synchronized(active) { if (!active.add(path)) throw OverlappingFileLockException() }
            try {
                val ch = FileChannel.open(path, CREATE, READ, WRITE, LinkOption.NOFOLLOW_LINKS)
                try {
                    val guard = checkNotNull(ch.tryLock()) { "Session already in use" }
                    return Authority(path, id, ch, guard, key(path))
                } catch (t: Throwable) { ch.close(); throw t }
            } catch (t: Throwable) {
                synchronized(active) { active.remove(path) }
                throw t
            }
        }
    }

    private val record = path.resolveSibling("$id.commit")
    private var token: ByteArray? = null
    var generation = 0L
        private set
    private fun owned() = check(lock.isValid && key(path) == key) { "Authority owner replaced" }
    fun absent(): Boolean {
        owned()
        return Files.notExists(record, LinkOption.NOFOLLOW_LINKS)
    }
    private fun current(): ByteArray {
        owned()
        check(Files.isRegularFile(record, LinkOption.NOFOLLOW_LINKS) &&
            Files.size(record) in (HEADER+65L)..(HEADER+Checkpoint.MAX+32L)) { "Authority unavailable" }
        val bytes = Files.readAllBytes(record)
        val body = bytes.copyOf(bytes.size - 32)
        check(sha(body).contentEquals(bytes.copyOfRange(body.size, bytes.size))) { "Corrupt authority" }
        return body
    }
    fun attach(epoch: Long, bytes: ByteArray) {
        val body = current()
        val input = ByteBuffer.wrap(body)
        check(input.int == VERSION && UUID(input.long, input.long) == id &&
            input.long == epoch && epoch > 0 && body.copyOfRange(HEADER, body.size).contentEquals(bytes)) {
            "Stale session generation"
        }
        generation = epoch
        token = sha(body)
    }
    fun fence() {
        val expected = token
        if (expected == null) check(absent()) { "Session exists" }
        else check(sha(current()).contentEquals(expected)) { "Authority changed" }
    }
    fun commit(bytes: ByteArray) {
        fence()
        if (generation == 0L) syncDir(path.parent.parent)
        val next = Math.addExact(generation, 1L)
        val body = ByteBuffer.allocate(HEADER + bytes.size).putInt(VERSION)
            .putLong(id.mostSignificantBits).putLong(id.leastSignificantBits).putLong(next).put(bytes).array()
        val digest = sha(body)
        replaceSync(record, body + digest)
        generation = next
        token = digest
    }
    override fun close() {
        try { channel.close() } finally { synchronized(active) { active.remove(path) } }
    }
}
