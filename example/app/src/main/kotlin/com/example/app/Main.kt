package com.example.app

import com.example.core.Task
import com.example.core.User
import com.example.core.UserRepository
import com.example.utils.TaskFormatter

fun main() {
    println("=== Task Management App ===\n")

    val userRepo = UserRepository()

    // Create some users
    val alice = userRepo.save(User(0, "Alice", "alice@example.com"))
    val bob = userRepo.save(User(0, "Bob", "bob@example.com"))

    println("Users:")
    userRepo.findAll().forEach { user ->
        println("  ${TaskFormatter.formatUser(user)}")
    }

    println()

    // Create some tasks
    val tasks = listOf(
        Task(1, "Implement REAPI cache", "Add cache support", alice, true),
        Task(2, "Write tests", "Comprehensive test coverage", alice, true),
        Task(3, "Update documentation", "Add usage examples", bob, false),
        Task(4, "Performance testing", "Test with large project", bob, false)
    )

    println("Tasks:")
    println(TaskFormatter.formatTaskList(tasks))

    println()
    println(TaskFormatter.generateSummary(tasks))
}
