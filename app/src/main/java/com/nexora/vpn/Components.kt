package com.nexora.vpn

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

internal val Background = Color(0xFF090B13)
internal val CardColor = Color(0xFF151925)
internal val Purple = Color(0xFF9270FF)
internal val Cyan = Color(0xFF45C8FF)
internal val Green = Color(0xFF32E5AD)
internal val SecondaryText = Color(0xFF9299AF)
internal val ErrorColor = Color(0xFFFF858F)

@Composable
fun ConnectionStatus(phase: Phase) {
    val target = when (phase) {
        Phase.Connected -> Green
        Phase.Connecting, Phase.Disconnecting -> Cyan
        Phase.Idle -> SecondaryText
    }
    val color by animateColorAsState(
        targetValue = target,
        animationSpec = tween(500),
        label = "statusColor"
    )

    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.10f))
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .background(color, CircleShape)
        )
        Spacer(Modifier.width(9.dp))
        Text(
            text = when (phase) {
                Phase.Connected -> "VPN активен"
                Phase.Connecting -> "Подключение…"
                Phase.Disconnecting -> "Отключение…"
                Phase.Idle -> "Не подключено"
            },
            color = color,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
fun PowerButton(
    connected: Boolean,
    busy: Boolean,
    onClick: () -> Unit
) {
    val transition = rememberInfiniteTransition(label = "pulse")

    val pulse by transition.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseScale"
    )

    val accent by animateColorAsState(
        targetValue = if (connected) Green else Purple,
        animationSpec = tween(600),
        label = "accent"
    )

    Box(
        modifier = Modifier.size(260.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(238.dp)
                .scale(pulse)
                .background(
                    brush = Brush.radialGradient(
                        listOf(
                            accent.copy(alpha = 0.35f),
                            accent.copy(alpha = 0.08f),
                            Color.Transparent
                        )
                    ),
                    shape = CircleShape
                )
        )

        Box(
            modifier = Modifier
                .size(218.dp)
                .border(1.dp, accent.copy(alpha = 0.25f), CircleShape)
        )

        Box(
            modifier = Modifier
                .size(192.dp)
                .border(2.dp, accent.copy(alpha = 0.45f), CircleShape)
        )

        Box(
            modifier = Modifier
                .size(164.dp)
                .clip(CircleShape)
                .background(
                    Brush.linearGradient(
                        if (connected) {
                            listOf(Color(0xFF39E8BB), Color(0xFF079C89))
                        } else {
                            listOf(Color(0xFFA786FF), Color(0xFF6345E8), Color(0xFF4433AF))
                        }
                    )
                )
                .clickable(enabled = !busy, onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            if (busy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(48.dp),
                    color = Color.White,
                    strokeWidth = 3.dp
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.PowerSettingsNew,
                    contentDescription = if (connected) "Отключить VPN" else "Подключить VPN",
                    tint = Color.White,
                    modifier = Modifier.size(72.dp)
                )
            }
        }
    }
}

@Composable
fun ServerCard(
    server: Server?,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(CardColor)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(20.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .background(Purple.copy(alpha = 0.15f), RoundedCornerShape(15.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Language,
                contentDescription = null,
                tint = Purple
            )
        }

        Spacer(Modifier.width(15.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = server?.name ?: "Добавить сервер",
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
                fontSize = 16.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = server?.protocol ?: "Ключ vless / hysteria2, подписка или файл",
                color = SecondaryText,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = SecondaryText
        )
    }
}

@Composable
fun TrafficCard(
    title: String,
    value: String,
    color: Color,
    download: Boolean,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(24.dp))
            .background(CardColor)
            .padding(18.dp)
    ) {
        Icon(
            imageVector = if (download) Icons.Rounded.ArrowDownward else Icons.Rounded.ArrowUpward,
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(24.dp)
        )
        Spacer(Modifier.height(13.dp))
        Text(text = title, color = SecondaryText, fontSize = 12.sp)
        Spacer(Modifier.height(5.dp))
        Text(
            text = value,
            color = Color.White,
            fontSize = 19.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

fun formatDuration(seconds: Long): String {
    val hours = seconds / 3600
    val minutes = (seconds % 3600) / 60
    val rest = seconds % 60
    return String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, rest)
}

fun formatBytes(bytes: Long): String {
    val kb = 1024.0
    val mb = kb * 1024
    val gb = mb * 1024
    return when {
        bytes >= gb -> String.format(Locale.US, "%.2f ГБ", bytes / gb)
        bytes >= mb -> String.format(Locale.US, "%.1f МБ", bytes / mb)
        bytes >= kb -> String.format(Locale.US, "%.1f КБ", bytes / kb)
        else -> "$bytes Б"
    }
}
