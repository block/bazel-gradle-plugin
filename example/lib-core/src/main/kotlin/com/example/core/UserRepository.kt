package com.example.core

class UserRepository : Repository<User> {
    private val users = mutableMapOf<Long, User>()
    private var nextId = 1L

    override fun findById(id: Long): User? = users[id]

    override fun save(entity: User): User {
        val user = if (entity.id == 0L) {
            entity.copy(id = nextId++)
        } else {
            entity
        }
        users[user.id] = user
        return user
    }

    override fun findAll(): List<User> = users.values.toList()

    override fun delete(id: Long): Boolean {
        return users.remove(id) != null
    }

    fun findByEmail(email: String): User? {
        return users.values.find { it.email == email }
    }
}
