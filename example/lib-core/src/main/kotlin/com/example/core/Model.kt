package com.example.core

data class User(
    val id: Long,
    val name: String,
    val email: String
)

data class Task(
    val id: Long,
    val title: String,
    val description: String,
    val assignedTo: User?,
    val completed: Boolean = false
)

interface Repository<T> {
    fun findById(id: Long): T?
    fun save(entity: T): T
    fun findAll(): List<T>
    fun delete(id: Long): Boolean
}
