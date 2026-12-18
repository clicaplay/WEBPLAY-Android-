package com.clica.webplay.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp
import com.clica.webplay.ui.theme.WebplayBgDeep
import com.clica.webplay.ui.theme.WebplayBgElevated
import com.clica.webplay.ui.theme.WebplayBgSurface

@Composable
private fun rememberSkeletonPulseAlpha(): Float {
    val transition = rememberInfiniteTransition(label = "webplaySkeletonPulse")
    val alpha by transition.animateFloat(
        initialValue = 0.34f,
        targetValue = 0.74f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 820, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "webplaySkeletonAlpha"
    )
    return alpha
}

@Composable
fun HeroBannerSkeleton(
    isTvLayout: Boolean,
    modifier: Modifier = Modifier
) {
    val pulse = rememberSkeletonPulseAlpha()
    val bannerHeight = if (isTvLayout) 410.dp else 330.dp
    val padH = if (isTvLayout) 28.dp else 18.dp

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(bannerHeight)
            .background(
                Brush.verticalGradient(
                    listOf(WebplayBgSurface, WebplayBgDeep)
                )
            )
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(horizontal = padH, vertical = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(96.dp)
                    .height(12.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(WebplayBgElevated.copy(alpha = pulse))
            )
            Box(
                modifier = Modifier
                    .width(if (isTvLayout) 300.dp else 220.dp)
                    .height(if (isTvLayout) 40.dp else 32.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(WebplayBgElevated.copy(alpha = pulse))
            )
            Box(
                modifier = Modifier
                    .width(if (isTvLayout) 420.dp else 280.dp)
                    .height(14.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(WebplayBgElevated.copy(alpha = pulse * 0.85f))
            )
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    modifier = Modifier
                        .width(126.dp)
                        .height(42.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(WebplayBgElevated.copy(alpha = pulse))
                )
                Box(
                    modifier = Modifier
                        .width(114.dp)
                        .height(42.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(WebplayBgElevated.copy(alpha = pulse * 0.78f))
                )
            }
        }
    }
}

@Composable
fun PosterRowSkeleton(
    isTvLayout: Boolean,
    cardCount: Int = 6,
    modifier: Modifier = Modifier
) {
    val pulse = rememberSkeletonPulseAlpha()
    val padH = if (isTvLayout) 28.dp else 16.dp
    val cardWidth = if (isTvLayout) 136.dp else 116.dp

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .padding(horizontal = padH)
                .width(170.dp)
                .height(16.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(WebplayBgElevated.copy(alpha = pulse))
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = padH),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            userScrollEnabled = false
        ) {
            items(cardCount) {
                Box(
                    modifier = Modifier
                        .width(cardWidth)
                        .aspectRatio(2f / 3f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(WebplayBgElevated.copy(alpha = pulse))
                )
            }
        }
    }
}

@Composable
fun PosterGridSkeleton(
    itemCount: Int = 12,
    modifier: Modifier = Modifier
) {
    val pulse = rememberSkeletonPulseAlpha()
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 118.dp),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        userScrollEnabled = false,
        modifier = modifier.fillMaxSize()
    ) {
        items(itemCount) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(2f / 3f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(WebplayBgElevated.copy(alpha = pulse))
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.75f)
                        .height(12.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(WebplayBgElevated.copy(alpha = pulse * 0.8f))
                )
            }
        }
    }
}
