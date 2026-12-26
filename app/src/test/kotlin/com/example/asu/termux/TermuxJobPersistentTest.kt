package com.example.asu.termux

import com.example.asu.data.TermuxJobManager
import com.example.asu.memory.AppDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TermuxJobPersistentTest {

    @Test
    fun testTermuxJobEntityCreationAndMapping() {
        val job = TermuxJobEntity(
            jobId = "job_12345",
            token = "tok_12345",
            command = "ls -la",
            status = TermuxStatus.DISPATCHED.name,
            summary = "Pekerjaan dimulai..."
        )

        assertEquals("job_12345", job.jobId)
        assertEquals("tok_12345", job.token)
        assertEquals("ls -la", job.command)
        assertEquals(TermuxStatus.DISPATCHED.name, job.status)
        assertEquals("Pekerjaan dimulai...", job.summary)
        assertTrue(job.createdAt > 0)
        assertTrue(job.updatedAt >= job.createdAt)

        // Transisi status ke SUCCEEDED
        val completedJob = job.copy(
            status = TermuxStatus.SUCCEEDED.name,
            exitCode = 0,
            stdout = "file1.txt\nfile2.txt",
            summary = "file1.txt\nfile2.txt",
            updatedAt = System.currentTimeMillis()
        )

        assertEquals(TermuxStatus.SUCCEEDED.name, completedJob.status)
        assertEquals(0, completedJob.exitCode)
        assertEquals("file1.txt\nfile2.txt", completedJob.stdout)
    }

    @Test
    fun testFormatJobSummaryOutputsAccurateInformation() {
        val successJob = TermuxJobEntity(
            jobId = "job_succ",
            token = "tok_succ",
            command = "uname -a",
            status = TermuxStatus.SUCCEEDED.name,
            exitCode = 0,
            stdout = "Linux localhost 5.10.0",
            summary = "Linux localhost 5.10.0"
        )
        val successText = TermuxJobManager.formatJobSummary(successJob)
        assertTrue(successText.contains("Job ID: job_succ"))
        assertTrue(successText.contains("✅ Berhasil"))
        assertTrue(successText.contains("Perintah: uname -a"))
        assertTrue(successText.contains("Linux localhost 5.10.0"))

        val failedJob = TermuxJobEntity(
            jobId = "job_fail",
            token = "tok_fail",
            command = "cat /nonexistent",
            status = TermuxStatus.FAILED.name,
            exitCode = 1,
            stderr = "No such file or directory",
            summary = "Gagal dengan kode: 1"
        )
        val failedText = TermuxJobManager.formatJobSummary(failedJob)
        assertTrue(failedText.contains("❌ Gagal (Kode: 1)"))
        assertTrue(failedText.contains("No such file or directory"))

        val timeoutJob = TermuxJobEntity(
            jobId = "job_time",
            token = "tok_time",
            command = "ping 1.1.1.1",
            status = TermuxStatus.TIMED_OUT.name,
            summary = "Timeout: Termux tidak memberikan balasan dalam 30 detik."
        )
        val timeoutText = TermuxJobManager.formatJobSummary(timeoutJob)
        assertTrue(timeoutText.contains("⏳ Timeout"))

        val runningJob = TermuxJobEntity(
            jobId = "job_run",
            token = "tok_run",
            command = "sleep 10",
            status = TermuxStatus.DISPATCHED.name,
            summary = "Perintah berhasil dikirim ke Termux (sedang berjalan)..."
        )
        val runningText = TermuxJobManager.formatJobSummary(runningJob)
        assertTrue(runningText.contains("📤 Terkirim ke Termux (Menunggu respons)"))
    }

    @Test
    fun testDatabaseMigrationObjectConfigured() {
        val migration = AppDatabase.MIGRATION_1_2
        assertNotNull(migration)
        assertEquals(1, migration.startVersion)
        assertEquals(2, migration.endVersion)
    }
}
