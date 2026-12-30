package org.schabi.newpipe

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.schabi.newpipe.extractor.ServiceList

/**
 * Tiny corner badge showing which platform a video came from (Yuki design).
 *
 * Two-letter glass chip drawn in code — no copied trademark logo assets.
 * The chip itself is translucent dark glass (never a full brand-colour
 * fill); the brand colour shows only in the small dot and the letters.
 * Icon-only (no platform name text) so it can sit on Shorts and the
 * player without adding text clutter; the full platform name is exposed
 * via accessibility contentDescription only.
 *
 * Sizes: 24dp tall on large cards / player, 20dp on small thumbnails
 * and Shorts. Callers place it top-left with 8dp padding.
 *
 * Unknown / unlisted service ids render nothing.
 */
/** Synthetic service id for the TikTok Shorts lane (no extractor service). */
internal const val QPLAY_TIKTOK_SERVICE_ID = -1001

private data class QPlayPlatformBadgeSpec(
    val initials: String,
    val brand: Color
)

private fun qplayPlatformBadgeSpec(serviceId: Int): QPlayPlatformBadgeSpec? = when (serviceId) {
    ServiceList.YouTube.serviceId -> QPlayPlatformBadgeSpec("YT", Color(0xFFFF0033))
    ServiceList.BiliBili.serviceId -> QPlayPlatformBadgeSpec("Bi", Color(0xFF00A1D6))
    ServiceList.NicoNico.serviceId -> QPlayPlatformBadgeSpec("Ni", Color(0xFF9E9E9E))
    ServiceList.Dailymotion.serviceId -> QPlayPlatformBadgeSpec("Dm", Color(0xFF6C5CE7))
    ServiceList.Odysee.serviceId -> QPlayPlatformBadgeSpec("Od", Color(0xFF2F9176))
    ServiceList.AcFun.serviceId -> QPlayPlatformBadgeSpec("Ac", Color(0xFFFD4C5C))
    ServiceList.Rumble.serviceId -> QPlayPlatformBadgeSpec("Ru", Color(0xFF85C742))
    ServiceList.Vimeo.serviceId -> QPlayPlatformBadgeSpec("Vi", Color(0xFF17B3E8))
    ServiceList.Xiaohongshu.serviceId -> QPlayPlatformBadgeSpec("Xh", Color(0xFFFF2442))
    ServiceList.Weibo.serviceId -> QPlayPlatformBadgeSpec("Wb", Color(0xFFE6162D))
    ServiceList.Iqiyi.serviceId -> QPlayPlatformBadgeSpec("iQ", Color(0xFF00C853))
    ServiceList.Sohu.serviceId -> QPlayPlatformBadgeSpec("So", Color(0xFFFFD600))
    ServiceList.Douyu.serviceId -> QPlayPlatformBadgeSpec("Dy", Color(0xFFFF6D00))
    ServiceList.Instagram.serviceId -> QPlayPlatformBadgeSpec("Ig", Color(0xFFE1306C))
    ServiceList.Facebook.serviceId -> QPlayPlatformBadgeSpec("Fb", Color(0xFF1877F2))
    // TikTok's brand black is invisible on the dark glass chip (and on
    // video), so the badge uses its cyan accent instead.
    QPLAY_TIKTOK_SERVICE_ID -> QPlayPlatformBadgeSpec("Tk", Color(0xFF25F4EE))
    else -> null
}

/** Brand-ish dot colour, kept for source chips elsewhere in the UI. */
internal fun qplayPlatformDotColor(serviceId: Int): Color =
    qplayPlatformBadgeSpec(serviceId)?.brand ?: Color(0xFF7C5CFF)

@Composable
internal fun QPlayPlatformIconBadge(
    serviceId: Int,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    // Optional visible platform name (e.g. "YouTube") next to the
    // initials, for roomy placements like the Shorts top bar. Null keeps
    // the icon-only chip used on thumbnails.
    label: String? = null
) {
    val spec = qplayPlatformBadgeSpec(serviceId) ?: return
    val platformName = ServiceList.getById(serviceId)?.serviceInfo?.name
        ?: if (serviceId == QPLAY_TIKTOK_SERVICE_ID) "TikTok" else return
    val shape = RoundedCornerShape(size / 3)
    Row(
        modifier = modifier
            .height(size)
            .background(Color.Black.copy(alpha = 0.42f), shape)
            .border(0.75.dp, Color.White.copy(alpha = 0.35f), shape)
            .padding(horizontal = size / 4)
            .semantics { contentDescription = platformName },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            Modifier
                .size(if (size >= 24.dp) 6.dp else 5.dp)
                .background(spec.brand, CircleShape)
        )
        Text(
            text = spec.initials,
            color = spec.brand,
            fontSize = if (size >= 24.dp) 10.sp else 9.sp,
            fontWeight = FontWeight.ExtraBold,
            textAlign = TextAlign.Center,
            maxLines = 1
        )
        if (!label.isNullOrBlank()) {
            Text(
                text = label,
                color = Color.White,
                fontSize = if (size >= 24.dp) 12.sp else 11.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
    }
}
