package com.example.ui.splash

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.components.ApertureLogoMark
import com.example.ui.i18n.str
import com.example.ui.theme.ApertureGold
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.StudioSurface
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.delay

@Composable
fun SplashScreen(
    onFinished: () -> Unit
) {
    var started by remember { mutableStateOf(false) }

    val irisOpening by animateFloatAsState(
        targetValue = if (started) 0.44f else 0.18f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessLow
        ),
        label = "irisOpening"
    )
    val rotation by animateFloatAsState(
        targetValue = if (started) 0f else -45f,
        animationSpec = tween(durationMillis = 680, easing = FastOutSlowInEasing),
        label = "irisRotation"
    )
    val textAlpha by animateFloatAsState(
        targetValue = if (started) 1f else 0f,
        animationSpec = tween(durationMillis = 500, delayMillis = 150),
        label = "textAlpha"
    )

    LaunchedEffect(Unit) {
        started = true
        delay(950)
        onFinished()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(StudioSurface, ObsidianBg)
                )
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onFinished
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            ApertureLogoMark(
                modifier = Modifier.size(104.dp),
                irisOpening = irisOpening,
                rotationDegrees = rotation,
                ringAlpha = 0.35f
            )
            Spacer(modifier = Modifier.height(22.dp))
            Text(
                text = str(R.string.app_name),
                style = MaterialTheme.typography.displaySmall.copy(
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.5.sp
                ),
                color = TextPrimary,
                modifier = Modifier.alpha(textAlpha)
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = str(R.string.splash_tagline),
                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 2.2.sp),
                color = ApertureGold.copy(alpha = 0.85f),
                modifier = Modifier.alpha(textAlpha)
            )
        }
    }
}
