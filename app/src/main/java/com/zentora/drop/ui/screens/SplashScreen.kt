package com.zentora.drop.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zentora.drop.ui.components.ZentoraBrandMark
import com.zentora.drop.ui.theme.ZentoraGraphiteBg
import com.zentora.drop.ui.theme.ZentoraSapphire
import com.zentora.drop.ui.theme.ZentoraViolet
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun SplashScreen(
    onFinished: () -> Unit
) {
    val alphaAnim = remember { Animatable(0f) }
    val scaleAnim = remember { Animatable(0.84f) }

    LaunchedEffect(Unit) {
        launch {
            alphaAnim.animateTo(1f, animationSpec = tween(durationMillis = 550, easing = FastOutSlowInEasing))
        }
        launch {
            scaleAnim.animateTo(1f, animationSpec = tween(durationMillis = 600, easing = FastOutSlowInEasing))
        }
        delay(1150L)
        onFinished()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        ZentoraGraphiteBg,
                        Color(0xFF151923),
                        Color(0xFF10131A)
                    )
                )
            )
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
                onClick = onFinished
            )
            .navigationBarsPadding()
            .testTag("splash_screen")
    ) {
        // Subtle ambient glow centered near lower third
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 64.dp)
                .size(220.dp)
                .alpha(alphaAnim.value * 0.25f)
                .background(
                    Brush.radialGradient(
                        colors = listOf(ZentoraSapphire, ZentoraViolet.copy(alpha = 0.4f), Color.Transparent)
                    )
                )
        )

        // Lower-center original Zentora Drop emblem and wordmark
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 76.dp)
                .alpha(alphaAnim.value)
                .scale(scaleAnim.value),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ZentoraBrandMark(modifier = Modifier.size(38.dp))
                Text(
                    text = "Zentora Drop",
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.4).sp
                    ),
                    color = Color(0xFFF3F6FC)
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "BY ZENTORA CLC • OFFLINE TRANSFER",
                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.6.sp),
                color = Color(0xFF8B98B2)
            )
        }
    }
}
