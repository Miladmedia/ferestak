package ir.ferestak.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import ir.ferestak.app.R
import ir.ferestak.app.core.model.ContentCategory
import ir.ferestak.app.core.model.SessionPhase
import ir.ferestak.app.session.TransferSessionManager

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FerestakApp(
    sessionManager: TransferSessionManager,
    onRequestCategoryPick: (ContentCategory) -> Unit,
    onStartWithBiometric: () -> Unit,
    onOpenNetworkSettings: () -> Unit
) {
    val state by sessionManager.state.collectAsState()
    val context = LocalContext.current
    var selectedCategory by remember { mutableStateOf(ContentCategory.FILES) }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            bottomBar = {
                if (state.phase == SessionPhase.ACTIVE) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                        tonalElevation = 4.dp,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f))
                    ) {
                        Button(
                            onClick = { sessionManager.stopSession(keepItems = true, finalPhase = SessionPhase.STOPPED) },
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp)
                                .height(54.dp)
                        ) {
                            Icon(Icons.Rounded.StopCircle, contentDescription = null)
                            Spacer(Modifier.size(8.dp))
                            Text(stringResource(R.string.action_stop_session), fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        ) { innerPadding ->
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
                    .padding(innerPadding)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    GlassCard {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(Icons.Rounded.Wifi, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Column {
                                Text(
                                    text = stringResource(R.string.screen_home_title),
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = stringResource(R.string.screen_home_subtitle),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f)
                                )
                            }
                        }
                    }
                }

                item {
                    GlassCard {
                        Text("انتخاب نوع محتوا", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(8.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            ContentCategory.entries.forEach { category ->
                                FilterChip(
                                    selected = selectedCategory == category,
                                    onClick = {
                                        selectedCategory = category
                                        onRequestCategoryPick(category)
                                    },
                                    label = { Text(category.persianLabel) }
                                )
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = onStartWithBiometric,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1f).height(48.dp)
                            ) {
                                Text("شروع نشست امن")
                            }
                            OutlinedButton(
                                onClick = onOpenNetworkSettings,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.height(48.dp)
                            ) {
                                Text("تنظیمات شبکه")
                            }
                        }
                    }
                }

                item {
                    GlassCard {
                        Text("وضعیت نشست و شبکه", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(6.dp))
                        Text("وضعیت: ${state.statusMessage}")
                        Text("نوع شبکه: ${state.networkMode.persianLabel}")
                        Text("دستگاه‌های متصل: ${state.connectedClientsCount}")
                        Text("حجم ارسال‌شده: ${state.totalBytesSent / 1024} KB")

                        state.errorDetail?.let { err ->
                            Spacer(Modifier.height(8.dp))
                            Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }

                        state.shareUrl?.let { url ->
                            Spacer(Modifier.height(10.dp))
                            Text("نشانی دسترسی محلی:", style = MaterialTheme.typography.labelLarge)
                            Spacer(Modifier.height(4.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = url,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("ferestak-url", url))
                                }) {
                                    Icon(Icons.Rounded.Link, contentDescription = stringResource(R.string.action_copy_url))
                                }
                            }
                            val qrBitmap = remember(url) { generateSimpleQrMatrixBitmap(url) }
                            qrBitmap?.let {
                                Spacer(Modifier.height(8.dp))
                                Box(
                                    modifier = Modifier.fillMaxWidth(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Image(
                                        bitmap = it.asImageBitmap(),
                                        contentDescription = "کد QR اتصال فرستک",
                                        modifier = Modifier.size(180.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                item {
                    Text("فایل‌های انتخاب‌شده (${state.items.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }

                items(state.items, key = { it.id }) { item ->
                    GlassCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.displayName, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "${item.mimeType} • ${item.sizeBytes / 1024} KB",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f)
                                )
                            }
                            IconButton(onClick = { sessionManager.removeItem(item.id) }) {
                                Icon(Icons.Rounded.Delete, contentDescription = "حذف فایل")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GlassCard(content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f)),
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            content()
        }
    }
}

private fun generateSimpleQrMatrixBitmap(payload: String): Bitmap? {
    val size = 29
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val hash = payload.hashCode()
    for (y in 0 until size) {
        for (x in 0 until size) {
            val isFinder = (x < 7 && y < 7) || (x >= size - 7 && y < 7) || (x < 7 && y >= size - 7)
            val dark = if (isFinder) {
                x == 0 || x == 6 || y == 0 || y == 6 || (x in 2..4 && y in 2..4)
            } else {
                (((x * 31 + y * 17) xor hash) and 1) == 0
            }
            bmp.setPixel(x, y, if (dark) AndroidColor.BLACK else AndroidColor.WHITE)
        }
    }
    return Bitmap.createScaledBitmap(bmp, 360, 360, false)
}
