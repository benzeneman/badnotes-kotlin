package com.badnotes.ink.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LockMathTest {
    @Test fun chains() {
        assertEquals(listOf("/a", "/a/b"), LockMath.folderChain("/a/b"))
        assertEquals(listOf("f:/a", "n:x"), LockMath.noteChain("x", "/a"))
        assertEquals(listOf("n:x"), LockMath.noteChain("x", ""))
    }

    @Test fun outermostFirst() {
        val chain = LockMath.noteChain("x", "/a/b")
        val locked = setOf("f:/a", "n:x")
        assertEquals("f:/a", LockMath.toOpen(chain, locked, emptySet()))
        assertEquals("n:x", LockMath.toOpen(chain, locked, setOf("f:/a")))
        assertNull(LockMath.toOpen(chain, locked, locked))
    }

    @Test fun hashVerify() {
        val e = LockMath.entry("secret", " hint ", 1)
        assertEquals("hint", e.hint)
        assertTrue(LockMath.verify(e, "secret"))
        assertFalse(LockMath.verify(e, "Secret"))
    }

    @Test fun moveAndRemove() {
        val e = LockEntry("s", "h")
        val book = mapOf("f:/a" to e, "f:/a/b" to e, "f:/ab" to e, "n:x" to e)
        assertEquals(setOf("f:/z", "f:/z/b", "f:/ab", "n:x"), LockMath.moved(book, "/a", "/z").keys)
        assertEquals(setOf("f:/ab", "n:x"), LockMath.removed(book, "/a").keys)
    }
}
