package com.clica.webplay.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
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
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clica.webplay.ui.theme.WebplayAccentRed
import com.clica.webplay.ui.theme.WebplayBgDeep
import com.clica.webplay.ui.theme.WebplayBgSurface
import com.clica.webplay.ui.theme.WebplayFocusBorderColor
import com.clica.webplay.ui.theme.WebplayTextMuted
import com.clica.webplay.ui.theme.WebplayTextSecondary

enum class WebplayDestination(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    SEARCH("Buscar", Icons.Rounded.Search, Icons.Outlined.Search),
    HOME("Início", Icons.Rounded.Home, Icons.Outlined.Home),
    LIVE_TV("TV ao Vivo", Icons.Rounded.LiveTv, Icons.Outlined.LiveTv),
    MOVIES("Filmes", Icons.Rounded.Movie, Icons.Outlined.Movie),
    SERIES("Séries", Icons.Rounded.Tv, Icons.Outlined.Tv),
    FAVORITES("Minha Lista", Icons.Rounded.Favorite, Icons.Outlined.FavoriteBorder),
    SETTINGS("Ajustes", Icons.Rounded.Settings, Icons.Outlined.Settings)
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun WebplayNavigationRail(
    currentDestination: WebplayDestination,
    onSelectDestination: (WebplayDestination) -> Unit,
    contentFocusRequester: FocusRequester,
    railFocusRequester: FocusRequester = remember { FocusRequester() },
    modifier: Modifier = Modifier
) {
    var hasRailFocus by remember { mutableStateOf(false) }

    val railWidth by animateDpAsState(
        targetValue = if (hasRailFocus) 216.dp else 72.dp,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "rail_width"
    )

    val primaryDestinations = remember {
        listOf(
            WebplayDestination.SEARCH,
            WebplayDestination.HOME,
            WebplayDestination.LIVE_TV,
            WebplayDestination.MOVIES,
            WebplayDestination.SERIES,
            WebplayDestination.FAVORITES
        )
    }

    Column(
        modifier = modifier
            .width(railWidth)
            .fillMaxHeight()
            .background(
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        WebplayBgDeep.copy(alpha = 0.96f),
                        WebplayBgSurface.copy(alpha = 0.92f),
                        if (hasRailFocus) WebplayBgSurface.copy(alpha = 0.82f) else WebplayBgSurface.copy(alpha = 0.62f)
                    )
                )
            )
            .onFocusChanged { state ->
                hasRailFocus = state.hasFocus
            }
            .focusProperties {
                right = contentFocusRequester
            }
            .padding(vertical = 20.dp, horizontal = 10.dp),
        horizontalAlignment = Alignment.Start,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(WebplayAccentRed),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "W",
                    color = Color.White,
                    fontWeight = FontWeight.Black,
                    fontSize = 18.sp
                )
            }

            AnimatedVisibility(
                visible = hasRailFocus,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = "WEBPLAY",
                        color = Color.White,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 16.sp,
                        letterSpacing = 1.2.sp,
                        maxLines = 1
                    )
                }
            }
        }

        Column(
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            primaryDestinations.forEach { destination ->
                val isSelected = currentDestination == destination
                val itemModifier = if (destination == WebplayDestination.HOME) {
                    Modifier.focusRequester(railFocusRequester)
                } else {
                    Modifier
                }

                WebplayRailItem(
                    destination = destination,
                    isSelected = isSelected,
                    isExpanded = hasRailFocus,
                    onClick = { onSelectDestination(destination) },
                    modifier = itemModifier
                )
            }
        }

        WebplayRailItem(
            destination = WebplayDestination.SETTINGS,
            isSelected = currentDestination == WebplayDestination.SETTINGS,
            isExpanded = hasRailFocus,
            onClick = { onSelectDestination(WebplayDestination.SETTINGS) }
        )
    }
}

@Composable
private fun WebplayRailItem(
    destination: WebplayDestination,
    isSelected: Boolean,
    isExpanded: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var itemFocused by remember { mutableStateOf(false) }
    val interactionSource = remember { MutableInteractionSource() }

    val containerColor = when {
        itemFocused -> Color.White.copy(alpha = 0.16f)
        isSelected -> WebplayAccentRed.copy(alpha = 0.22f)
        else -> Color.Transparent
    }

    val contentColor = when {
        itemFocused || isSelected -> Color.White
        else -> WebplayTextSecondary
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(containerColor)
            .then(
                if (itemFocused) {
                    Modifier.border(
                        width = 1.5.dp,
                        color = WebplayFocusBorderColor,
                        shape = RoundedCornerShape(12.dp)
                    )
                } else {
                    Modifier
                }
            )
            .onFocusChanged { itemFocused = it.isFocused }
            .onPreviewKeyEvent { keyEvent ->
                if (keyEvent.type == KeyEventType.KeyUp &&
                    (keyEvent.key == Key.DirectionCenter ||
                        keyEvent.key == Key.Enter ||
                        keyEvent.key == Key.NumPadEnter)
                ) {
                    onClick()
                    true
                } else {
                    false
                }
            }
            .focusable(interactionSource = interactionSource)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(20.dp)
                .clip(CircleShape)
                .background(
                    when {
                        itemFocused -> WebplayFocusBorderColor
                        isSelected -> WebplayAccentRed
                        else -> Color.Transparent
                    }
                )
        )

        Spacer(modifier = Modifier.width(10.dp))

        Icon(
            imageVector = if (isSelected || itemFocused) destination.selectedIcon else destination.unselectedIcon,
            contentDescription = destination.label,
            tint = contentColor,
            modifier = Modifier.size(22.dp)
        )

        AnimatedVisibility(
            visible = isExpanded,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Spacer(modifier = Modifier.width(14.dp))
                Text(
                    text = destination.label,
                    color = contentColor,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (isSelected || itemFocused) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun WebplayBottomBar(
    currentDestination: WebplayDestination,
    onSelectDestination: (WebplayDestination) -> Unit,
    modifier: Modifier = Modifier
) {
    val mobileDestinations = remember {
        listOf(
            WebplayDestination.HOME,
            WebplayDestination.LIVE_TV,
            WebplayDestination.MOVIES,
            WebplayDestination.SERIES,
            WebplayDestination.SEARCH
        )
    }

    NavigationBar(
        modifier = modifier,
        containerColor = WebplayBgDeep.copy(alpha = 0.96f),
        tonalElevation = 8.dp
    ) {
        mobileDestinations.forEach { destination ->
            val selected = currentDestination == destination
            NavigationBarItem(
                selected = selected,
                onClick = { onSelectDestination(destination) },
                icon = {
                    Icon(
                        imageVector = if (selected) destination.selectedIcon else destination.unselectedIcon,
                        contentDescription = destination.label
                    )
                },
                label = {
                    Text(
                        text = destination.label,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontSize = 11.sp
                    )
                },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = Color.White,
                    selectedTextColor = Color.White,
                    indicatorColor = WebplayAccentRed.copy(alpha = 0.28f),
                    unselectedIconColor = WebplayTextMuted,
                    unselectedTextColor = WebplayTextMuted
                )
            )
        }
    }
}
