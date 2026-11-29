package ir.ferestak.app.core.security

import java.security.SecureRandom
import java.util.Base64

object TokenManager {
    private val secureRandom = SecureRandom()

    fun generateToken(byteLength: Int = 24): String {
        val bytes = ByteArray(byteLength)
        secureRandom.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    fun isTokenValid(
        providedToken: String?,
        expectedToken: String?,
        expiresAtEpochMs: Long,
        nowEpochMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (providedToken.isNullOrBlank() || expectedToken.isNullOrBlank()) return false
        if (nowEpochMs > expiresAtEpochMs) return false
        if (providedToken.length != expectedToken.length) return false

        var diff = 0
        for (i in providedToken.indices) {
            diff = diff or (providedToken[i].code xor expectedToken[i].code)
        }
        return diff == 0
    }

    fun sanitizeFileName(rawName: String?): String {
        val cleaned = (rawName ?: "file")
            .replace("../", "_")
            .replace("..\\", "_")
            .replace("..", "_")
            .replace("/", "_")
            .replace("\\", "_")
            .replace(Regex("[\\r\\n\"<>:]"), "_")
            .trim()
        return cleaned.ifEmpty { "file" }
    }
}
