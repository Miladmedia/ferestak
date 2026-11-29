package ir.ferestak.app.network

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.wifi.WifiManager
import android.os.Build
import android.provider.Settings
import ir.ferestak.app.core.model.NetworkMode
import java.net.Inet4Address

data class NetworkResolution(
    val mode: NetworkMode,
    val ipv4Address: String?,
    val guidanceText: String
)

class LocalNetworkManager(private val context: Context) {

    fun resolveLocalNetwork(): NetworkResolution {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val activeNetwork = cm.activeNetwork
        val linkProps: LinkProperties? = activeNetwork?.let { cm.getLinkProperties(it) }

        val ipv4 = linkProps?.linkAddresses
            ?.map { it.address }
            ?.firstOrNull { addr -> addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress }
            ?.hostAddress

        if (ipv4 != null) {
            return NetworkResolution(
                mode = NetworkMode.WIFI_LAN,
                ipv4Address = ipv4,
                guidanceText = "دستگاه گیرنده را به همین شبکه Wi-Fi متصل کنید و نشانی نمایش‌داده‌شده را در مرورگر باز کنید."
            )
        }

        val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val hotspotHint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            "شبکه Wi-Fi فعال یافت نشد. در اندروید می‌توانید هات‌اسپات را از تنظیمات روشن کنید؛ توجه داشته باشید در iOS یا ویندوز ممکن است پیام «بدون اینترنت» نمایش داده شود که در شبکه محلی طبیعی است."
        } else {
            "شبکه Wi-Fi فعال یافت نشد. هات‌اسپات را از تنظیمات دستگاه روشن کنید."
        }

        return NetworkResolution(
            mode = if (wifiManager.isWifiEnabled) NetworkMode.HOTSPOT_GUIDED else NetworkMode.NONE,
            ipv4Address = null,
            guidanceText = hotspotHint
        )
    }

    fun hotspotSettingsIntent(): Intent = Intent(Settings.ACTION_WIRELESS_SETTINGS)
}
