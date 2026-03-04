package com.example.utils

import com.example.core.Task
import com.example.core.User
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.assertTrue

class TaskFormatterTest {

    @Test
    fun `formatTask shows completed tasks with checkmark`() {
        val user = User(1, "Alice", "alice@example.com")
        val task = Task(1, "Test task", "Description", user, completed = true)

        val formatted = TaskFormatter.formatTask(task)

        assertTrue(formatted.contains("✓"))
        assertTrue(formatted.contains("Test task"))
        assertTrue(formatted.contains("Alice"))
    }

    @Test
    fun `formatTask shows pending tasks with circle`() {
        val task = Task(2, "Pending task", "Todo", null, completed = false)

        val formatted = TaskFormatter.formatTask(task)

        assertTrue(formatted.contains("○"))
        assertTrue(formatted.contains("Pending task"))
        assertTrue(formatted.contains("Unassigned"))
    }

    @Test
    fun `generateSummary calculates statistics`() {
        val tasks = listOf(
            Task(1, "Task 1", "", null, true),
            Task(2, "Task 2", "", null, true),
            Task(3, "Task 3", "", null, false),
            Task(4, "Task 4", "", null, false)
        )

        val summary = TaskFormatter.generateSummary(tasks)

        assertTrue(summary.contains("Total: 4"))
        assertTrue(summary.contains("Completed: 2"))
        assertTrue(summary.contains("Pending: 2"))
        assertTrue(summary.contains("50%"))
    }
}
