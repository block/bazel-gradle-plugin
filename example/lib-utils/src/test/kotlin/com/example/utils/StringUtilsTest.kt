package com.example.utils

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue

class StringUtilsTest {

    @Test
    fun `capitalize makes first letter uppercase`() {
        assertEquals("Hello", StringUtils.capitalize("hello"))
        assertEquals("World", StringUtils.capitalize("world"))
        assertEquals("A", StringUtils.capitalize("a"))
    }

    @Test
    fun `toSlug converts to lowercase kebab case`() {
        assertEquals("hello-world", StringUtils.toSlug("Hello World"))
        assertEquals("foo-bar-baz", StringUtils.toSlug("Foo Bar Baz"))
        assertEquals("test-123", StringUtils.toSlug("Test 123"))
        assertEquals("no-special-chars", StringUtils.toSlug("No!@#Special$%^Chars"))
    }

    @Test
    fun `truncate shortens long strings`() {
        assertEquals("Hello...", StringUtils.truncate("Hello World", 8))
        assertEquals("Test", StringUtils.truncate("Test", 10))
        assertEquals("Long---", StringUtils.truncate("Long text here", 7, "---"))
    }

    @Test
    fun `isValidEmail validates email format`() {
        assertTrue(StringUtils.isValidEmail("test@example.com"))
        assertTrue(StringUtils.isValidEmail("user.name@domain.co.uk"))
        assertTrue(StringUtils.isValidEmail("valid+email@test.org"))

        assertFalse(StringUtils.isValidEmail("invalid"))
        assertFalse(StringUtils.isValidEmail("@example.com"))
        assertFalse(StringUtils.isValidEmail("user@"))
        assertFalse(StringUtils.isValidEmail("user @example.com"))
    }
}
