package com.example.ui.splash

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.components.RetroApertureIcon
import com.example.ui.components.RetroAppBackground
import com.example.ui.components.RetroWordmark
import com.example.ui.theme.IbmPlexMonoFamily
import com.example.ui.theme.RetroTheme
import kotlinx.coroutines.delay

@Composable
fun SplashScreen(
    onFinished: () -> Unit
) {
    val c = RetroTheme.colors
    var started by remember { mutableStateOf(false) }

    val rotation by animateFloatAsState(
        targetValue = if (started) 0f else -45f,
        animationSpec = tween(durationMillis = 680, easing = FastOutSlowInEasing),
        label = "irisRotation"
    )
    val contentAlpha by animateFloatAsState(
        targetValue = if (started) 1f else 0f,
        animationSpec = tween(durationMillis = 500, delayMillis = 120),
        label = "splashAlpha"
    )

    LaunchedEffect(Unit) {
        started = true
        delay(900)
        onFinished()
    }

    RetroAppBackground(
        modifier = Modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onFinished
            )
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                RetroApertureIcon(
                    modifier = Modifier
                        .size(92.dp)
                        .rotate(rotation),
                    strokeColor = c.ink,
                    innerFillColor = c.goldTop
                )
                Spacer(modifier = Modifier.height(22.dp))
                RetroWordmark(
                    fontSize = 40.sp,
                    modifier = Modifier.alpha(contentAlpha)
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "PHASE 1 STUDIO",
                    fontFamily = IbmPlexMonoFamily,
                    fontWeight = FontWeight.Medium,
                    fontSize = 11.sp,
                    letterSpacing = 3.sp,
                    color = c.muted,
                    modifier = Modifier.alpha(contentAlpha)
                )
            }
        }
    }
}
