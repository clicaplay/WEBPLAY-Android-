package com.clica.webplay.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

val WebplayFocusBorderColor = Color(0xFF00E5FF)
val WebplayAccentRed = Color(0xFFE50914)

/**
 * Modificador padronizado de foco D-Pad para Android TV / TV Box e toque para Mobile.
 * Garante:
 * 1. BringIntoView automático (evita cards cortados nas bordas da TV).
 * 2. Escala suave + borda de alto contraste + elevação quando focado.
 * 3. Disparo confiável no botão OK / DPAD_CENTER / ENTER do controle remoto.
 */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.webplayTvFocusable(
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    focusRequester: FocusRequester? = null,
    shape: Shape = RoundedCornerShape(12.dp),
    focusedScale: Float = 1.05f,
    borderWidth: Dp = 2.5.dp,
    focusedBorderColor: Color = WebplayFocusBorderColor,
    unfocusedBorderColor: Color = Color.White.copy(alpha = 0.08f),
    onFocused: (() -> Unit)? = null
): Modifier = composed {
    var isFocused by remember { mutableStateOf(false) }
    val bringIntoViewRequester = remember { BringIntoViewRequester() }
    val coroutineScope = rememberCoroutineScope()
    val interactionSource = remember { MutableInteractionSource() }

    val scale by animateFloatAsState(
        targetValue = if (isFocused) focusedScale else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "tv_focus_scale"
    )

    val borderColor by animateColorAsState(
        targetValue = if (isFocused) focusedBorderColor else unfocusedBorderColor,
        label = "tv_focus_border"
    )

    this
        .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
        .bringIntoViewRequester(bringIntoViewRequester)
        .onFocusChanged { state ->
            val nowFocused = state.isFocused
            isFocused = nowFocused
            if (nowFocused) {
                onFocused?.invoke()
                coroutineScope.launch {
                    bringIntoViewRequester.bringIntoView()
                }
            }
        }
        .onPreviewKeyEvent { keyEvent ->
            if (keyEvent.type == KeyEventType.KeyUp &&
                (keyEvent.key == Key.DirectionCenter ||
                    keyEvent.key == Key.Enter ||
                    keyEvent.key == Key.NumPadEnter)
            ) {
                onClick()
                true
            } else if (keyEvent.type == KeyEventType.KeyUp &&
                keyEvent.key == Key.Menu &&
                onLongClick != null
            ) {
                onLongClick()
                true
            } else {
                false
            }
        }
        .scale(scale)
        .shadow(
            elevation = if (isFocused) 14.dp else 2.dp,
            shape = shape,
            ambientColor = if (isFocused) focusedBorderColor else Color.Black,
            spotColor = if (isFocused) focusedBorderColor else Color.Black
        )
        .border(
            width = if (isFocused) borderWidth else 1.dp,
            color = borderColor,
            shape = shape
        )
        .focusable(interactionSource = interactionSource)
        .clickable(
            interactionSource = interactionSource,
            indication = null,
            onClick = onClick
        )
}
