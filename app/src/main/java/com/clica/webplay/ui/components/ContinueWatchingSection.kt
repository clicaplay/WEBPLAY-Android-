package com.clica.webplay.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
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
import com.clica.webplay.domain.usecase.ContinueWatchingCardModel
import com.clica.webplay.ui.theme.WebplayAccentRed
import com.clica.webplay.ui.theme.WebplayBgDeep
import com.clica.webplay.ui.theme.WebplayBgSurface
import com.clica.webplay.ui.theme.WebplayFocusBorderColor
import com.clica.webplay.ui.theme.WebplayTextSecondary
import com.clica.webplay.ui.theme.webplayTvFocusable

@Composable
fun ContinueWatchingSection(
    items: List<ContinueWatchingCardModel>,
    onCardClick: (ContinueWatchingCardModel) -> Unit,
    onRemoveCard: ((ContinueWatchingCardModel) -> Unit)? = null,
    isTvLayout: Boolean = true,
    modifier: Modifier = Modifier
) {
    if (items.isEmpty()) return

    val cardWidth = if (isTvLayout) 264.dp else 216.dp
    val horizontalPadding = if (isTvLayout) 28.dp else 18.dp

    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = "Continuar Assistindo",
            color = Color.White,
            fontSize = if (isTvLayout) 19.sp else 17.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = horizontalPadding)
        )

        Spacer(modifier = Modifier.height(12.dp))

        LazyRow(
            contentPadding = PaddingValues(horizontal = horizontalPadding, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            items(
                items = items,
                key = { it.groupKey }
            ) { card ->
                ContinueWatchingCard16x9(
                    card = card,
                    onClick = { onCardClick(card) },
                    onLongClick = onRemoveCard?.let { { it(card) } },
                    modifier = Modifier.width(cardWidth)
                )
            }
        }
    }
}

@Composable
private fun ContinueWatchingCard16x9(
    card: ContinueWatchingCardModel,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val shape = RoundedCornerShape(12.dp)
    val hasOnlyVerticalPoster = card.thumbnailUrl == card.fallbackPosterUrl && !card.fallbackPosterUrl.isNullOrBlank()

    Box(
        modifier = modifier
            .aspectRatio(16f / 9f)
            .clip(shape)
            .background(WebplayBgSurface)
            .webplayTvFocusable(
                onClick = onClick,
                onLongClick = onLongClick,
                shape = shape,
                focusedScale = 1.06f,
                focusedBorderColor = WebplayFocusBorderColor
            )
    ) {
        if (!card.thumbnailUrl.isNullOrBlank()) {
            if (hasOnlyVerticalPoster) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(card.thumbnailUrl)
                        .size(160, 90)
                        .crossfade(200)
                        .build(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .alpha(0.24f)
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            brush = Brush.horizontalGradient(
                                0.0f to WebplayBgDeep.copy(alpha = 0.90f),
                                0.30f to WebplayBgDeep.copy(alpha = 0.42f),
                                0.70f to WebplayBgDeep.copy(alpha = 0.42f),
                                1.0f to WebplayBgDeep.copy(alpha = 0.90f)
                            )
                        )
                )
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(card.thumbnailUrl)
                        .crossfade(250)
                        .build(),
                    contentDescription = card.primaryTitle,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxHeight()
                        .align(Alignment.Center)
                )
            } else {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(card.thumbnailUrl)
                        .crossfade(300)
                        .build(),
                    contentDescription = card.primaryTitle,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    brush = Brush.verticalGradient(
                        0.0f to Color.Transparent,
                        0.42f to WebplayBgDeep.copy(alpha = 0.25f),
                        1.0f to WebplayBgDeep.copy(alpha = 0.95f)
                    )
                )
        )

        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(10.dp)
                .size(30.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.62f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.PlayArrow,
                contentDescription = "Retomar",
                tint = Color.White,
                modifier = Modifier.size(18.dp)
            )
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Text(
                    text = card.primaryTitle,
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = card.subtitle,
                    color = if (card.isNextEpisodeSuggestion) WebplayAccentRed else WebplayTextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (card.progressFraction > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .background(Color.White.copy(alpha = 0.22f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(card.progressFraction.coerceIn(0.02f, 1f))
                            .fillMaxHeight()
                            .background(WebplayAccentRed)
                    )
                }
            }
        }
    }
}
