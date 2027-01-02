package com.example.asu.planner

import com.example.asu.TaskUiActions
import com.example.asu.memory.AppDatabase
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Independent loopback receiver. It deliberately does NOT deduplicate POSTs. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class TransportRecoveryTest {
    private fun row(id: String, dispatched: Boolean) = PlannerEntity(id,"uji jaringan",PlannerStatus.RUNNING,
        PlannerEntity.serializeSteps(listOf(
            PlanStep("prior","siap","openApp","dev.fixture",status=PlannerStatus.SUCCEEDED),
            PlanStep("effect","kirim","clickText","Kirim",dependencies=listOf("prior"),
                status=PlannerStatus.RUNNING,dispatchStarted=dispatched)
        )),currentStepIndex=1)

    @Test fun disconnectsAndRecoveryNeverDuplicateAnEffect() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val db = AppDatabase.create(app,"loopback.db",true)
        val pool = Executors.newSingleThreadExecutor()
        val dao = db.plannerDao()
        val coordinator = PlannerTaskRecoveryCoordinator(dao) { 0 }
        try {
            ServerSocket(0,8,InetAddress.getLoopbackAddress()).use { server ->
                server.soTimeout = 5000
                val received = mutableListOf<String>()
                val ledger = java.io.File.createTempFile("receiver", ".txt", app.cacheDir)
                // Reopen the service's own durable log on each read, independent of Room.
                fun effects() = ledger.readLines()
                fun record(path: String) = java.io.FileOutputStream(ledger, true).use {
                    it.write((path + "\n").toByteArray())
                    it.fd.sync()
                }
                fun exchange(key: String, point: String, lookup: Boolean = false): String? {
                    val task = pool.submit<Unit> {
                        server.accept().use { socket ->
                            socket.soTimeout = 4000
                            val line = socket.getInputStream().bufferedReader().readLine() ?: return@submit
                            val (method, path) = line.split(' ')
                            if (method == "POST") {
                                received.add(path)
                                if (point == "receipt") return@submit
                                record(path)
                            }
                            if (point in setOf("after","lookup","recovery")) return@submit
                            if (point == "truncated") {
                                socket.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 1\r\n\r\n".toByteArray())
                                return@submit
                            }
                            val count = effects().count { it == path }
                            socket.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 1\r\n\r\n$count".toByteArray())
                        }
                    }
                    val response = Socket(server.inetAddress,server.localPort).use { client ->
                        client.soTimeout = 4000
                        if (point != "before") {
                            val method = if (lookup) "GET" else "POST"
                            client.getOutputStream().write("$method /$key HTTP/1.1\r\nHost: localhost\r\nContent-Length: 0\r\n\r\n".toByteArray())
                        }
                        client.shutdownOutput()
                        client.getInputStream().bufferedReader().readText().substringAfter("\r\n\r\n","").ifBlank { null }
                    }
                    task.get(6,TimeUnit.SECONDS)
                    return response
                }
                for (point in listOf("before","receipt","after","truncated")) {
                    val current = row(point,point != "before")
                    check(dao.insertTaskIfAbsent(current) >= 0)
                    check(exchange(point,point) == null)
                    val recovered = coordinator.recoverInterruptedTasks().single()
                    check(recovered.parseSteps().first().status == PlannerStatus.SUCCEEDED)
                    check(coordinator.recoverInterruptedTasks().isEmpty())
                    if (point == "before") {
                        check(TaskUiActions.resumable(recovered))
                        check("/before" !in received)
                        // A separately authorized retry loses its response after the effect.
                        val retry = current.copy(stepsJson=row(point,true).stepsJson)
                        val contenders = List(8) { async(Dispatchers.IO) { dao.compareAndSet(recovered,retry) } }
                        check(contenders.awaitAll().sum() == 1)
                        check(exchange(point,"recovery") == null)
                        check(coordinator.recoverInterruptedTasks().single().status == PlannerStatus.RESULT_UNKNOWN)
                    }
                    check(exchange(point,"lookup",true) == null)
                    val held = requireNotNull(dao.getTask(point))
                    check(held.status == PlannerStatus.RESULT_UNKNOWN && !TaskUiActions.resumable(held))
                    check(exchange(point,"read",true) == if (point == "receipt") "0" else "1")
                    check(coordinator.recoverInterruptedTasks().isEmpty())
                    check(dao.getTask(point) == held && held.parseSteps().first().status == PlannerStatus.SUCCEEDED)
                    check(received.count { it == "/$point" } == 1)
                    check(effects().count { it == "/$point" } == if (point == "receipt") 0 else 1)
                }
            }
        } finally { pool.shutdownNow(); db.close() }
        Unit
    }

    @Test fun concurrentRoomWritersHaveExactlyOneWinnerPerCheckpoint() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val a = AppDatabase.create(app,"writers.db",true)
        val b = AppDatabase.create(app,"writers.db",true)
        try {
            val original = row("contested",true)
            check(a.plannerDao().insertTaskIfAbsent(original) >= 0)
            check(b.plannerDao().getTask(original.taskId) == original)
            val start = CompletableDeferred<Unit>()
            val jobs = (1..12).map { i -> async(Dispatchers.IO) {
                start.await()
                val dao = if (i%2==0) a.plannerDao() else b.plannerDao()
                dao.compareAndSet(original,original.copy(checkpoint="writer-$i"))
            } }
            start.complete(Unit)
            check(jobs.awaitAll().sum() == 1)
            val winner = requireNotNull(b.plannerDao().getTask(original.taskId))
            check(winner == a.plannerDao().getTask(original.taskId) && winner != original)
            check(a.plannerDao().compareAndSet(original,original.copy(priority=90)) == 0)
            check(PlannerTaskRecoveryCoordinator(b.plannerDao()) { 0 }.recoverInterruptedTasks().single().status == PlannerStatus.RESULT_UNKNOWN)
        } finally { a.close(); b.close() }
    }
}
