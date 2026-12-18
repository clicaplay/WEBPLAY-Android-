package com.clica.webplay.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.clica.webplay.ui.theme.WebplayAccentRed
import com.clica.webplay.ui.theme.WebplayBgDeep
import com.clica.webplay.ui.theme.WebplayFocusBorderColor
import com.clica.webplay.ui.theme.WebplayRatingGold
import com.clica.webplay.ui.theme.WebplayTextPrimary
import com.clica.webplay.ui.theme.WebplayTextSecondary
import com.clica.webplay.ui.theme.webplayTvFocusable

data class HeroBannerItem(
    val id: String,
    val title: String,
    val backdropUrl: String?,
    val clearLogoUrl: String?,
    val overview: String,
    val year: String? = null,
    val imdbRating: Double? = null,
    val qualityBadge: String? = "FHD",
    val categoryTag: String? = null
)

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun HeroBannerSection(
    item: HeroBannerItem,
    onPlayClick: (HeroBannerItem) -> Unit,
    onDetailsClick: (HeroBannerItem) -> Unit,
    primaryPlayFocusRequester: FocusRequester = remember { FocusRequester() },
    railFocusRequester: FocusRequester? = null,
    isTvLayout: Boolean = true,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var logoLoadFailed by remember(item.id, item.clearLogoUrl) { mutableStateOf(false) }

    val bannerHeight = if (isTvLayout) 410.dp else 330.dp
    val backgroundCanvasColor = WebplayBgDeep

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(bannerHeight)
            .background(backgroundCanvasColor)
    ) {
        if (!item.backdropUrl.isNullOrBlank()) {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(item.backdropUrl)
                    .crossfade(400)
                    .build(),
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                modifier = Modifier.fillMaxSize()
            )
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    brush = Brush.horizontalGradient(
                        0.0f to backgroundCanvasColor.copy(alpha = 0.96f),
                        0.38f to backgroundCanvasColor.copy(alpha = 0.78f),
                        0.68f to backgroundCanvasColor.copy(alpha = 0.25f),
                        1.0f to Color.Transparent
                    )
                )
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    brush = Brush.verticalGradient(
                        0.0f to backgroundCanvasColor.copy(alpha = 0.25f),
                        0.55f to Color.Transparent,
                        0.85f to backgroundCanvasColor.copy(alpha = 0.85f),
                        1.0f to backgroundCanvasColor
                    )
                )
        )

        Column(
            modifier = Modifier
                .fillMaxHeight()
                .widthIn(max = if (isTvLayout) 560.dp else 440.dp)
                .padding(
                    start = if (isTvLayout) 28.dp else 18.dp,
                    end = 24.dp,
                    bottom = 26.dp,
                    top = 24.dp
                ),
            verticalArrangement = Arrangement.Bottom
        ) {
            if (!item.categoryTag.isNullOrBlank()) {
                Text(
                    text = item.categoryTag.uppercase(),
                    color = WebplayAccentRed,
                    fontSize = if (isTvLayout) 13.sp else 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.4.sp
                )
                Spacer(modifier = Modifier.height(8.dp))
            }

            if (!item.clearLogoUrl.isNullOrBlank() && !logoLoadFailed) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(item.clearLogoUrl)
                        .crossfade(300)
                        .build(),
                    contentDescription = item.title,
                    contentScale = ContentScale.Fit,
                    alignment = Alignment.CenterStart,
                    onError = { logoLoadFailed = true },
                    modifier = Modifier
                        .height(if (isTvLayout) 96.dp else 74.dp)
                        .widthIn(max = if (isTvLayout) 340.dp else 260.dp)
                )
            } else {
                Text(
                    text = item.title,
                    color = Color.White,
                    fontSize = if (isTvLayout) 32.sp else 24.sp,
                    fontWeight = FontWeight.Black,
                    lineHeight = if (isTvLayout) 36.sp else 28.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (item.imdbRating != null && item.imdbRating > 0.0) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(WebplayRatingGold.copy(alpha = 0.18f))
                            .padding(horizontal = 7.dp, vertical = 3.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Star,
                            contentDescription = "IMDb",
                            tint = WebplayRatingGold,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = String.format(java.util.Locale.US, "%.1f", item.imdbRating),
                            color = WebplayRatingGold,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                if (!item.year.isNullOrBlank()) {
                    Text(
                        text = item.year,
                        color = WebplayTextPrimary.copy(alpha = 0.88f),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                if (!item.qualityBadge.isNullOrBlank()) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(Color.White.copy(alpha = 0.14f))
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = item.qualityBadge,
                            color = Color.White,
                            fontSize = if (isTvLayout) 12.sp else 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            if (item.overview.isNotBlank()) {
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = item.overview,
                    color = WebplayTextSecondary,
                    style = MaterialTheme.typography.bodyMedium,
                    fontSize = if (isTvLayout) 15.sp else 13.sp,
                    lineHeight = if (isTvLayout) 21.sp else 18.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(WebplayAccentRed)
                        .then(
                            if (railFocusRequester != null) {
                                Modifier.focusProperties { left = railFocusRequester }
                            } else {
                                Modifier
                            }
                        )
                        .webplayTvFocusable(
                            onClick = { onPlayClick(item) },
                            focusRequester = primaryPlayFocusRequester,
                            shape = RoundedCornerShape(10.dp),
                            focusedScale = 1.06f,
                            focusedBorderColor = Color.White
                        )
                        .padding(horizontal = 20.dp, vertical = 11.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Assistir",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = if (isTvLayout) 15.sp else 14.sp
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.White.copy(alpha = 0.14f))
                        .webplayTvFocusable(
                            onClick = { onDetailsClick(item) },
                            shape = RoundedCornerShape(10.dp),
                            focusedScale = 1.06f,
                            focusedBorderColor = WebplayFocusBorderColor
                        )
                        .padding(horizontal = 16.dp, vertical = 11.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Detalhes",
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp
                    )
                }
            }
        }
    }
}
