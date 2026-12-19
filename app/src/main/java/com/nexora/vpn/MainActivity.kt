package com.nexora.vpn

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge()
        ServerStore.init(applicationContext)

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Purple,
                    background = Background,
                    surface = CardColor,
                    onSurface = Color.White
                )
            ) {
                NexoraApp()
            }
        }
    }
}

/** Готовит конфиг и запускает сервис. Возвращает текст ошибки или null. */
private fun beginConnect(context: Context, server: Server?): String? {
    if (server == null) return "Сначала добавьте сервер"

    val config = try {
        ConfigBuilder.build(ProxyParser.toOutbound(server.uri))
    } catch (e: Exception) {
        return e.message ?: "Не удалось разобрать ключ"
    }

    VpnRuntime.pendingConfig = config
    VpnRuntime.setConnecting()
    ContextCompat.startForegroundService(
        context,
        Intent(context, NexoraVpnService::class.java).setAction(NexoraVpnService.ACTION_START)
    )
    return null
}

private fun stopConnection(context: Context) {
    context.startService(
        Intent(context, NexoraVpnService::class.java).setAction(NexoraVpnService.ACTION_STOP)
    )
}

@Composable
fun NexoraApp() {
    val context = LocalContext.current

    val vpn by VpnRuntime.state.collectAsStateWithLifecycle()
    val servers by ServerStore.servers.collectAsStateWithLifecycle()
    val selectedId by ServerStore.selected.collectAsStateWithLifecycle()
    val selected = servers.firstOrNull { it.id == selectedId }

    var showServers by remember { mutableStateOf(false) }
    var localError by remember { mutableStateOf<String?>(null) }

    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val vpnPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            localError = beginConnect(context, selected)
        } else {
            VpnRuntime.fail("Разрешение VPN не предоставлено")
        }
    }

    val busy = vpn.phase == Phase.Connecting || vpn.phase == Phase.Disconnecting
    val connected = vpn.phase == Phase.Connected

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF17132D), Background, Background)
                )
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.Shield,
                    contentDescription = null,
                    tint = Purple,
                    modifier = Modifier.size(32.dp)
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "NEXORA",
                    fontSize = 25.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 3.sp,
                    color = Color.White
                )
                Spacer(Modifier.weight(1f))
                Text(text = "VPN", color = Purple, fontWeight = FontWeight.Bold)
            }

            Spacer(Modifier.height(44.dp))

            ConnectionStatus(vpn.phase)

            Spacer(Modifier.height(30.dp))

            PowerButton(connected = connected, busy = busy) {
                localError = null
                when {
                    vpn.phase == Phase.Connected || vpn.phase == Phase.Connecting -> stopConnection(context)

                    selected == null -> showServers = true

                    else -> {
                        val intent = VpnService.prepare(context)
                        if (intent != null) {
                            vpnPermission.launch(intent)
                        } else {
                            localError = beginConnect(context, selected)
                        }
                    }
                }
            }

            Spacer(Modifier.height(24.dp))

            Text(
                text = formatDuration(vpn.seconds),
                color = Color.White,
                fontSize = 32.sp,
                fontWeight = FontWeight.Light,
                letterSpacing = 3.sp
            )

            Spacer(Modifier.height(8.dp))

            Text(text = "Время подключения", color = SecondaryText, fontSize = 13.sp)

            Spacer(Modifier.height(32.dp))

            ServerCard(
                server = selected,
                enabled = vpn.phase == Phase.Idle
            ) { showServers = true }

            Spacer(Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                TrafficCard(
                    title = "Загружено",
                    value = formatBytes(vpn.downloaded),
                    color = Cyan,
                    download = true,
                    modifier = Modifier.weight(1f)
                )
                TrafficCard(
                    title = "Отправлено",
                    value = formatBytes(vpn.uploaded),
                    color = Purple,
                    download = false,
                    modifier = Modifier.weight(1f)
                )
            }

            (localError ?: vpn.error)?.let { message ->
                Spacer(Modifier.height(18.dp))
                Text(text = message, color = ErrorColor, fontSize = 14.sp)
            }

            Spacer(Modifier.height(24.dp))

            Text(
                text = "NEXORA  •  0.2.0  •  sing-box",
                color = SecondaryText,
                fontSize = 11.sp,
                letterSpacing = 2.sp
            )

            Spacer(Modifier.height(16.dp))
        }
    }

    if (showServers) {
        ServersDialog(onDismiss = { showServers = false })
    }
}
