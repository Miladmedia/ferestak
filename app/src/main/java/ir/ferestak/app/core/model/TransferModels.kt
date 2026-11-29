package ir.ferestak.app.core.model

import android.net.Uri
import java.util.UUID

enum class ContentCategory(val persianLabel: String, val mimeFilter: Array<String>) {
    FILES("فایل", arrayOf("*/*")),
    IMAGES("عکس", arrayOf("image/*")),
    VIDEOS("ویدیو", arrayOf("video/*")),
    DOCUMENTS("سند", arrayOf("application/pdf", "text/*", "application/msword", "application/vnd.openxmlformats-officedocument.*")),
    CONTACTS("مخاطب (.vcf)", arrayOf("text/x-vcard")),
    APK("فایل نصب APK", arrayOf("application/vnd.android.package-archive"))
}

enum class SessionPhase {
    IDLE,
    AUTHENTICATING,
    PREPARING_NETWORK,
    ACTIVE,
    STOPPED,
    ERROR
}

enum class NetworkMode(val persianLabel: String) {
    WIFI_LAN("شبکه Wi-Fi محلی"),
    HOTSPOT_GUIDED("هات‌اسپات / راهنمای اتصال دستی"),
    NONE("بدون شبکه محلی فعال")
}

data class SharedItem(
    val id: String = UUID.randomUUID().toString(),
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val uri: Uri?,
    val vcfContent: String? = null,
    val bytesTransferred: Long = 0L
)

data class SessionState(
    val phase: SessionPhase = SessionPhase.IDLE,
    val sessionId: String? = null,
    val token: String? = null,
    val expiresAtEpochMs: Long = 0L,
    val networkMode: NetworkMode = NetworkMode.NONE,
    val localIp: String? = null,
    val port: Int = 8765,
    val shareUrl: String? = null,
    val connectedClientsCount: Int = 0,
    val totalBytesSent: Long = 0L,
    val items: List<SharedItem> = emptyList(),
    val statusMessage: String = "آماده",
    val errorDetail: String? = null
)
