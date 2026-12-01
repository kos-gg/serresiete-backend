package com.kos.tasks

import com.kos.tasks.TasksTestHelper.task
import java.time.OffsetDateTime
import kotlin.test.Test
import kotlin.test.assertEquals

class TasksLauncherTest {

    private val now = OffsetDateTime.now()
    private val period = 120

    @Test
    fun `a task that never ran starts right away`() {
        assertEquals(0, initialDelayMinutes(null, now, period))
    }

    @Test
    fun `a task waits what is left of its period since it last ran`() {
        assertEquals(90, initialDelayMinutes(task(now.minusMinutes(30)), now, period))
    }

    @Test
    fun `a task whose period has passed starts right away`() {
        assertEquals(0, initialDelayMinutes(task(now.minusMinutes(150)), now, period))
    }

    @Test
    fun `a failed task still waits for its period`() {
        val failed = task(now.minusMinutes(30)).copy(
            taskStatus = TaskStatus(Status.ERROR),
            error = TaskError(null, "boom")
        )
        assertEquals(90, initialDelayMinutes(failed, now, period))
    }

    @Test
    fun `a task interrupted by a shutdown starts right away`() {
        val interrupted = task(now.minusMinutes(30)).copy(
            taskStatus = TaskStatus(Status.WARNING),
            error = TaskError(null, INTERRUPTED_DETAIL)
        )
        assertEquals(0, initialDelayMinutes(interrupted, now, period))
    }
}
