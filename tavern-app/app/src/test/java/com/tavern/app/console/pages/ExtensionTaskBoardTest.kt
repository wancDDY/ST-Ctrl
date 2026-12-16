package com.tavern.app.console.pages

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * The running-task board under the threads that really write it.
 *
 * Progress events arrive from the download's own thread while start, cancel, completion cleanup
 * and dismiss come from the main thread. These run the same overlaps on a plain JVM executor: no
 * task or update may be lost, a start racing another start of the same extension has one winner,
 * and a removed task never reappears from a callback that was already in flight.
 */
class ExtensionTaskBoardTest {

    private fun task(
        id: String,
        name: String = id,
        url: String = "https://example.invalid/$id.zip",
    ) = ExtensionInstall.Task(
        id = id,
        url = url,
        name = name,
        phase = "准备",
        fraction = 0f,
    )

    private fun done(id: String) = ExtensionInstall.Result.Done(id, "扩展 $id")

    @Test
    fun concurrentStartsOfDifferentExtensionsAllLand() {
        val board = ExtensionTaskBoard()
        val pool = Executors.newFixedThreadPool(8)
        val gate = CountDownLatch(1)
        val futures = (0 until 8).map { i ->
            pool.submit<Boolean> {
                gate.await()
                board.add(task("t$i"))
            }
        }
        gate.countDown()
        assertTrue(futures.all { it.get(10, TimeUnit.SECONDS) })
        assertEquals((0 until 8).map { "t$it" }.toSet(), board.tasks.value.map { it.id }.toSet())
        pool.shutdownNow()
    }

    @Test
    fun twoStartsOfTheSameExtensionHaveExactlyOneWinner() {
        val board = ExtensionTaskBoard()
        val pool = Executors.newFixedThreadPool(2)
        val gate = CountDownLatch(1)
        // Same repository under two ids: the key is the repository's short name either way.
        val plugin = "https://github.com/owner/Same-Plugin"
        val futures = listOf("a", "b").map { id ->
            pool.submit<Boolean> {
                gate.await()
                board.add(task(id, url = plugin))
            }
        }
        gate.countDown()
        val winners = futures.map { it.get(10, TimeUnit.SECONDS) }.count { it }
        assertEquals(1, winners)
        assertEquals(1, board.tasks.value.size)
        pool.shutdownNow()
    }

    @Test
    fun updatesFromSeveralThreadsDoNotLoseEachOthersWork() {
        val board = ExtensionTaskBoard()
        assertTrue(board.add(task("a")))
        assertTrue(board.add(task("b")))
        val threads = 4
        val perThread = 250
        val pool = Executors.newFixedThreadPool(threads)
        val gate = CountDownLatch(1)
        val futures = (0 until threads).map { t ->
            pool.submit {
                gate.await()
                repeat(perThread) { i ->
                    val id = if ((i + t) % 2 == 0) "a" else "b"
                    board.update(id) { held ->
                        held.copy(
                            downloaded = held.downloaded + 1L,
                            lines = held.lines + "$t-$i",
                        )
                    }
                }
            }
        }
        gate.countDown()
        futures.forEach { it.get(20, TimeUnit.SECONDS) }
        val total = threads * perThread.toLong()
        assertEquals(total, board.tasks.value.sumOf { it.downloaded })
        assertEquals(total.toInt(), board.tasks.value.sumOf { it.lines.size })
        // Each line is unique: no update overwrote another thread's line with a stale copy.
        assertEquals(total.toInt(), board.tasks.value.flatMap { it.lines }.toSet().size)
        pool.shutdownNow()
    }

    @Test
    fun aLateUpdateDoesNotBringBackARemovedTask() {
        val board = ExtensionTaskBoard()
        assertTrue(board.add(task("a")))
        assertNotNull(board.remove("a"))
        board.update("a") { it.copy(phase = "迟到", downloaded = 9L) }
        assertTrue(board.tasks.value.isEmpty())
        // And a second removal reports nothing, so completion cannot file a second ending.
        assertNull(board.remove("a"))
    }

    @Test
    fun removingWhileUpdatesRunLeavesNoTaskBehind() {
        val board = ExtensionTaskBoard()
        for (i in 0 until 6) board.add(task("t$i"))
        val pool = Executors.newFixedThreadPool(4)
        val gate = CountDownLatch(1)
        val writers = (0 until 6).map { i ->
            pool.submit {
                gate.await()
                repeat(200) { step ->
                    board.update("t$i") { it.copy(downloaded = step.toLong()) }
                }
            }
        }
        val remover = pool.submit {
            gate.await()
            for (i in 0 until 6) board.remove("t$i")
        }
        gate.countDown()
        writers.forEach { it.get(20, TimeUnit.SECONDS) }
        remover.get(20, TimeUnit.SECONDS)
        assertTrue(board.tasks.value.isEmpty())
        pool.shutdownNow()
    }

    @Test
    fun aFinishedExtensionCanStartAgainAndItsOldResultSurvives() {
        val board = ExtensionTaskBoard()
        val plugin = "https://gitlab.com/owner/My-Plugin"
        assertTrue(board.add(task("a", "甲扩展", url = plugin)))
        assertNotNull(board.remove("a"))
        board.addResult(done("a"))
        // The same extension again is a new task, not blocked by the finished one.
        assertTrue(board.add(task("a2", "酒馆助手", url = plugin)))
        assertEquals(listOf("a2"), board.tasks.value.map { it.id })
        // Dismissing one ending leaves the others in place.
        board.addResult(done("b"))
        board.dismissResult("a")
        assertEquals(listOf("b"), board.results.value.map { it.taskId })
        assertNull(board.remove("missing"))
    }

    @Test
    fun resultsFromConcurrentTasksAllSurvive() {
        val board = ExtensionTaskBoard()
        val pool = Executors.newFixedThreadPool(6)
        val gate = CountDownLatch(1)
        val futures = (0 until 12).map { i ->
            pool.submit {
                gate.await()
                board.addResult(done("t$i"))
            }
        }
        gate.countDown()
        futures.forEach { it.get(10, TimeUnit.SECONDS) }
        assertEquals((0 until 12).map { "t$it" }.toSet(), board.results.value.map { it.taskId }.toSet())
        pool.shutdownNow()
    }
}
