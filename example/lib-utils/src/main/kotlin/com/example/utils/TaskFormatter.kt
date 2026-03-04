package com.example.utils

import com.example.core.Task
import com.example.core.User

object TaskFormatter {

    fun formatTask(task: Task): String {
        val status = if (task.completed) "✓" else "○"
        val assignee = task.assignedTo?.name ?: "Unassigned"
        return "$status [${task.id}] ${task.title} (${assignee})"
    }

    fun formatTaskList(tasks: List<Task>): String {
        return tasks.joinToString("\n") { formatTask(it) }
    }

    fun formatUser(user: User): String {
        return "${user.name} <${user.email}> [ID: ${user.id}]"
    }

    fun generateSummary(tasks: List<Task>): String {
        val total = tasks.size
        val completed = tasks.count { it.completed }
        val pending = total - completed

        return """
            Task Summary:
            - Total: $total
            - Completed: $completed
            - Pending: $pending
            - Completion rate: ${if (total > 0) (completed * 100 / total) else 0}%
        """.trimIndent()
    }
}
