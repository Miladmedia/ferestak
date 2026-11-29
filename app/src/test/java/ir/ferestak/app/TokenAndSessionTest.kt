package ir.ferestak.app

import ir.ferestak.app.core.security.TokenManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TokenAndSessionTest {

    @Test
    fun generatedTokensAreNonEmptyAndUnique() {
        val t1 = TokenManager.generateToken()
        val t2 = TokenManager.generateToken()
        assertTrue(t1.length >= 24)
        assertNotEquals(t1, t2)
    }

    @Test
    fun tokenValidationRespectsExpiryAndConstantTimeComparison() {
        val token = TokenManager.generateToken()
        val now = 1_700_000_000_000L
        assertTrue(TokenManager.isTokenValid(token, token, now + 60_000L, now))
        assertFalse(TokenManager.isTokenValid(token, token, now - 1L, now))
        assertFalse(TokenManager.isTokenValid("wrong_token", token, now + 60_000L, now))
        assertFalse(TokenManager.isTokenValid(null, token, now + 60_000L, now))
    }

    @Test
    fun sanitizeFileNameBlocksTraversalAndControlChars() {
        val cleaned = TokenManager.sanitizeFileName("../../etc/passwd\r\n.txt")
        assertFalse(cleaned.contains(".."))
        assertFalse(cleaned.contains("/"))
        assertFalse(cleaned.contains("\r"))
        assertEquals("__etc_passwd__.txt", cleaned)
    }
}
