package ir.ferestak.app.session

import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.PowerManager
import android.provider.ContactsContract
import android.provider.OpenableColumns
import ir.ferestak.app.core.model.NetworkMode
import ir.ferestak.app.core.model.SessionPhase
import ir.ferestak.app.core.model.SessionState
import ir.ferestak.app.core.model.SharedItem
import ir.ferestak.app.core.security.TokenManager
import ir.ferestak.app.network.LocalHttpServer
import ir.ferestak.app.network.LocalNetworkManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class TransferSessionManager(private val context: Context) {

    private val networkManager = LocalNetworkManager(context)
    private val _state = MutableStateFlow(SessionState())
    val state: StateFlow<SessionState> = _state.asStateFlow()

    private val activeClientIds = ConcurrentHashMap.newKeySet<String>()
    private var httpServer: LocalHttpServer? = null
    private var wakeLock: PowerManager.WakeLock? = null

    fun addUris(uris: List<Uri>, overrideMime: String? = null) {
        val current = _state.value.items.toMutableList()
        for (uri in uris) {
            val meta = queryUriMetadata(uri)
            val mime = overrideMime ?: meta.mimeType ?: context.contentResolver.getType(uri) ?: "application/octet-stream"
            val name = TokenManager.sanitizeFileName(meta.displayName ?: "item_${current.size + 1}")
            current.add(
                SharedItem(
                    displayName = name,
                    mimeType = mime,
                    sizeBytes = meta.sizeBytes,
                    uri = uri
                )
            )
        }
        _state.value = _state.value.copy(items = current)
    }

    fun addContactAsVcf(contactUri: Uri) {
        val cursor: Cursor? = context.contentResolver.query(contactUri, null, null, null, null)
        cursor?.use {
            if (!it.moveToFirst()) return
            val idIdx = it.getColumnIndex(ContactsContract.Contacts._ID)
            val nameIdx = it.getColumnIndex(ContactsContract.Contacts.DISPLAY_NAME)
            val contactId = if (idIdx >= 0) it.getString(idIdx) else ""
            val displayName = if (nameIdx >= 0) it.getString(nameIdx) ?: "مخاطب" else "مخاطب"

            var phone: String? = null
            if (contactId.isNotBlank()) {
                context.contentResolver.query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
                    "${ContactsContract.CommonDataKinds.Phone.CONTACT_ID} = ?",
                    arrayOf(contactId),
                    null
                )?.use { pCur ->
                    if (pCur.moveToFirst()) {
                        val pIdx = pCur.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                        if (pIdx >= 0) phone = pCur.getString(pIdx)
                    }
                }
            }

            val vcf = buildString {
                appendLine("BEGIN:VCARD")
                appendLine("VERSION:3.0")
                appendLine("FN:${displayName.replace("\n", " ")}")
                if (!phone.isNullOrBlank()) {
                    appendLine("TEL;TYPE=CELL:${phone.trim()}")
                }
                appendLine("END:VCARD")
            }

            val bytes = vcf.toByteArray(Charsets.UTF_8)
            val item = SharedItem(
                displayName = TokenManager.sanitizeFileName("$displayName.vcf"),
                mimeType = "text/vcard",
                sizeBytes = bytes.size.toLong(),
                uri = null,
                vcfContent = vcf
            )
            _state.value = _state.value.copy(items = _state.value.items + item)
        }
    }

    fun removeItem(itemId: String) {
        _state.value = _state.value.copy(
            items = _state.value.items.filterNot { it.id == itemId }
        )
    }

    fun startSession(ttlMinutes: Long = 30L) {
        stopSession(keepItems = true, finalPhase = SessionPhase.PREPARING_NETWORK)
        val resolution = networkManager.resolveLocalNetwork()
        val ip = resolution.ipv4Address

        if (ip == null) {
            _state.value = _state.value.copy(
                phase = SessionPhase.ERROR,
                networkMode = resolution.mode,
                localIp = null,
                shareUrl = null,
                statusMessage = "آدرس شبکه محلی یافت نشد",
                errorDetail = resolution.guidanceText
            )
            return
        }

        val token = TokenManager.generateToken()
        val sessionId = UUID.randomUUID().toString()
        val expiresAt = System.currentTimeMillis() + ttlMinutes * 60_000L

        try {
            val server = LocalHttpServer(
                context = context,
                bindIp = ip,
                port = 8765,
                tokenProvider = { _state.value.token },
                expiryProvider = { _state.value.expiresAtEpochMs },
                itemsProvider = { _state.value.items },
                onClientActivity = { clientKey, sent ->
                    activeClientIds.add(clientKey)
                    val prev = _state.value
                    _state.value = prev.copy(
                        connectedClientsCount = activeClientIds.size,
                        totalBytesSent = prev.totalBytesSent + sent
                    )
                }
            )
            val boundPort = server.start()
            httpServer = server
            acquireWakeLock()

            val url = "http://$ip:$boundPort/?token=$token"
            _state.value = _state.value.copy(
                phase = SessionPhase.ACTIVE,
                sessionId = sessionId,
                token = token,
                expiresAtEpochMs = expiresAt,
                networkMode = NetworkMode.WIFI_LAN,
                localIp = ip,
                port = boundPort,
                shareUrl = url,
                connectedClientsCount = 0,
                totalBytesSent = 0L,
                statusMessage = "نشست فعال است",
                errorDetail = null
            )
        } catch (ex: Exception) {
            stopSession(keepItems = true, finalPhase = SessionPhase.ERROR)
            _state.value = _state.value.copy(
                phase = SessionPhase.ERROR,
                statusMessage = "خطا در راه‌اندازی سرور محلی",
                errorDetail = ex.localizedMessage ?: "امکان باز کردن پورت شبکه وجود نداشت."
            )
        }
    }

    fun stopSession(keepItems: Boolean = true, finalPhase: SessionPhase = SessionPhase.STOPPED) {
        httpServer?.stop()
        httpServer = null
        activeClientIds.clear()
        releaseWakeLock()

        val prev = _state.value
        _state.value = prev.copy(
            phase = finalPhase,
            token = null,
            expiresAtEpochMs = 0L,
            shareUrl = null,
            connectedClientsCount = 0,
            items = if (keepItems) prev.items else emptyList(),
            statusMessage = when (finalPhase) {
                SessionPhase.STOPPED -> "نشست متوقف شد و توکن باطل گردید"
                SessionPhase.ERROR -> "خطا در نشست"
                else -> "در حال آماده‌سازی"
            }
        )
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ferestak:ActiveTransferLock").apply {
            setReferenceCounted(false)
            acquire(30 * 60 * 1000L)
        }
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        } catch (_: RuntimeException) {
        } finally {
            wakeLock = null
        }
    }

    private data class UriMeta(val displayName: String?, val sizeBytes: Long, val mimeType: String?)

    private fun queryUriMetadata(uri: Uri): UriMeta {
        var name: String? = null
        var size = 0L
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) name = cursor.getString(nameIdx)
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) size = cursor.getLong(sizeIdx)
                }
            }
        return UriMeta(name, size, context.contentResolver.getType(uri))
    }
}
