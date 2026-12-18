package com.clica.webplay.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.KeyEvent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.clica.webplay.R
import com.clica.webplay.WebplayRemoteKeyDispatcher
import com.clica.webplay.ui.theme.WebplayAccentRed
import com.clica.webplay.ui.theme.WebplayBgDeep
import com.clica.webplay.ui.theme.WebplayFontFamily
import com.clica.webplay.ui.theme.WebplayTextSecondary
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Abertura animada nativa leve (~1,35s) sem ExoPlayer nem arquivo MP4 embutido.
 * Reduz ~3 MB do APK e acelera drasticamente a entrada na Home em TV Boxes.
 */
@Composable
fun IntroSplashScreen(
    onFinished: () -> Unit
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findIntroActivity() }
    val isTv = LocalConfiguration.current.smallestScreenWidthDp >= 600
    var hasFinished by remember { mutableStateOf(false) }

    val logoScale = remember { Animatable(0.84f) }
    val logoAlpha = remember { Animatable(0f) }
    val textAlpha = remember { Animatable(0f) }
    val glowScale = remember { Animatable(0.75f) }
    val exitAlpha = remember { Animatable(1f) }

    fun finishOnce() {
        if (!hasFinished) {
            hasFinished = true
            onFinished()
        }
    }

    // Modo imersivo durante a abertura
    DisposableEffect(activity) {
        val window = activity?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    // Permite pular com qualquer botão de confirmação/voltar no controle remoto
    DisposableEffect(Unit) {
        WebplayRemoteKeyDispatcher.setHandler { ev ->
            if (ev.action == KeyEvent.ACTION_DOWN && ev.repeatCount == 0 &&
                (ev.keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
                    ev.keyCode == KeyEvent.KEYCODE_ENTER ||
                    ev.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER ||
                    ev.keyCode == KeyEvent.KEYCODE_BACK ||
                    ev.keyCode == KeyEvent.KEYCODE_ESCAPE ||
                    ev.keyCode == KeyEvent.KEYCODE_SPACE)
            ) {
                finishOnce()
                true
            } else {
                false
            }
        }
        onDispose {
            WebplayRemoteKeyDispatcher.setHandler(null)
        }
    }

    LaunchedEffect(Unit) {
        launch {
            logoAlpha.animateTo(1f, animationSpec = tween(420, easing = FastOutSlowInEasing))
        }
        launch {
            logoScale.animateTo(1f, animationSpec = tween(520, easing = FastOutSlowInEasing))
        }
        launch {
            glowScale.animateTo(1.18f, animationSpec = tween(900, easing = FastOutSlowInEasing))
        }
        delay(240L)
        textAlpha.animateTo(1f, animationSpec = tween(380, easing = FastOutSlowInEasing))
        delay(560L)
        exitAlpha.animateTo(0f, animationSpec = tween(220, easing = FastOutSlowInEasing))
        finishOnce()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(WebplayBgDeep)
            .alpha(exitAlpha.value)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { finishOnce() }
            ),
        contentAlignment = Alignment.Center
    ) {
        // Glow radial vermelho cinematográfico atrás da marca
        Box(
            modifier = Modifier
                .size(if (isTv) 420.dp else 300.dp)
                .scale(glowScale.value)
                .background(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            WebplayAccentRed.copy(alpha = 0.28f),
                            WebplayAccentRed.copy(alpha = 0.08f),
                            Color.Transparent
                        )
                    )
                )
        )

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 24.dp)
        ) {
            Image(
                painter = painterResource(id = R.drawable.logo_clica),
                contentDescription = "WEBPLAY",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .size(if (isTv) 156.dp else 124.dp)
                    .scale(logoScale.value)
                    .alpha(logoAlpha.value)
            )

            Spacer(modifier = Modifier.height(if (isTv) 18.dp else 14.dp))

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.alpha(textAlpha.value)
            ) {
                Text(
                    text = "WEBPLAY",
                    color = Color.White,
                    fontFamily = WebplayFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = if (isTv) 34.sp else 28.sp,
                    letterSpacing = 4.sp
                )
                Spacer(modifier = Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .width(if (isTv) 76.dp else 58.dp)
                        .height(3.5.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(WebplayAccentRed)
                )
            }
        }

        // Dica sutil de skip na base
        Text(
            text = if (isTv) "Pressione OK para pular" else "Toque para pular",
            color = WebplayTextSecondary.copy(alpha = 0.55f),
            fontFamily = WebplayFontFamily,
            fontSize = if (isTv) 13.sp else 12.sp,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .alpha(textAlpha.value)
                .padding(bottom = if (isTv) 32.dp else 28.dp)
        )
    }
}

private fun Context.findIntroActivity(): Activity? {
    var ctx: Context? = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}
