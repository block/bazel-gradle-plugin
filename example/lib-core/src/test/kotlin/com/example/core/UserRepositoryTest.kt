package com.example.core

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue

class UserRepositoryTest {

    @Test
    fun `save assigns id to new user`() {
        val repo = UserRepository()
        val user = User(0, "Alice", "alice@example.com")

        val saved = repo.save(user)

        assertTrue(saved.id > 0)
        assertEquals("Alice", saved.name)
    }

    @Test
    fun `findById returns saved user`() {
        val repo = UserRepository()
        val user = repo.save(User(0, "Bob", "bob@example.com"))

        val found = repo.findById(user.id)

        assertNotNull(found)
        assertEquals("Bob", found.name)
    }

    @Test
    fun `findById returns null for missing user`() {
        val repo = UserRepository()

        val found = repo.findById(999)

        assertNull(found)
    }

    @Test
    fun `findAll returns all users`() {
        val repo = UserRepository()
        repo.save(User(0, "Alice", "alice@example.com"))
        repo.save(User(0, "Bob", "bob@example.com"))
        repo.save(User(0, "Charlie", "charlie@example.com"))

        val all = repo.findAll()

        assertEquals(3, all.size)
    }

    @Test
    fun `delete removes user`() {
        val repo = UserRepository()
        val user = repo.save(User(0, "Alice", "alice@example.com"))

        val deleted = repo.delete(user.id)

        assertTrue(deleted)
        assertNull(repo.findById(user.id))
    }

    @Test
    fun `findByEmail returns user with matching email`() {
        val repo = UserRepository()
        repo.save(User(0, "Alice", "alice@example.com"))

        val found = repo.findByEmail("alice@example.com")

        assertNotNull(found)
        assertEquals("Alice", found.name)
    }
}
