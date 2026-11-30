package com.amchogoem.tiatr

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.amchogoem.tiatr.data.TiatrRepository
import com.amchogoem.tiatr.ui.TiatrApp
import com.amchogoem.tiatr.ui.theme.AmchoTiatrTheme
import com.amchogoem.tiatr.ui.theme.StageGold
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            var isDarkMode by remember { mutableStateOf(TiatrRepository.getDarkMode(this)) }
            var showSplash by remember { mutableStateOf(true) }

            LaunchedEffect(Unit) {
                delay(1500)
                showSplash = false
            }

            AmchoTiatrTheme(darkTheme = isDarkMode) {
                Crossfade(
                    targetState = showSplash,
                    animationSpec = tween(durationMillis = 380),
                    label = "splash_crossfade"
                ) { splash ->
                    if (splash) {
                        DramaticStageSplash()
                    } else {
                        TiatrApp(
                            isDarkMode = isDarkMode,
                            onToggleDarkMode = {
                                isDarkMode = !isDarkMode
                                TiatrRepository.setDarkMode(this@MainActivity, isDarkMode)
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DramaticStageSplash() {
    val logoScale = remember { Animatable(0.45f) }
    val logoRotation = remember { Animatable(-8f) }
    val logoAlpha = remember { Animatable(0f) }
    val glowAlpha = remember { Animatable(0f) }
    val shineProgress = remember { Animatable(-0.5f) }
    val titleOffsetY = remember { Animatable(48f) }
    val titleAlpha = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        launch {
            logoAlpha.animateTo(1f, tween(350, easing = FastOutSlowInEasing))
        }
        launch {
            logoScale.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessLow
                )
            )
        }
        launch {
            logoRotation.animateTo(
                targetValue = 0f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessLow
                )
            )
        }
        launch {
            delay(180)
            glowAlpha.animateTo(0.85f, tween(550, easing = FastOutSlowInEasing))
        }
        launch {
            delay(280)
            titleAlpha.animateTo(1f, tween(450, easing = FastOutSlowInEasing))
        }
        launch {
            delay(280)
            titleOffsetY.animateTo(0f, tween(450, easing = FastOutSlowInEasing))
        }
        launch {
            delay(420)
            shineProgress.animateTo(1.6f, tween(650, easing = FastOutSlowInEasing))
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF4A0816),
                        Color(0xFF28040C),
                        Color(0xFF110205)
                    )
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        // Golden stage spotlight glow behind the logo
        Box(
            modifier = Modifier
                .size(300.dp)
                .alpha(glowAlpha.value)
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            StageGold.copy(alpha = 0.42f),
                            Color(0xFF9E1B32).copy(alpha = 0.18f),
                            Color.Transparent
                        )
                    )
                )
        )

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(32.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(172.dp)
                    .alpha(logoAlpha.value)
                    .scale(logoScale.value)
                    .rotate(logoRotation.value)
                    .clip(RoundedCornerShape(30.dp))
                    .border(2.5.dp, StageGold.copy(alpha = 0.85f), RoundedCornerShape(30.dp))
            ) {
                Image(
                    painter = painterResource(id = R.drawable.tiatr_logo),
                    contentDescription = "Amcho Tiatr",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )

                // Diagonal spotlight shimmer sweep across logo
                val sweep = shineProgress.value
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.linearGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    Color.White.copy(alpha = 0.28f),
                                    Color.Transparent
                                ),
                                start = Offset(sweep * 400f - 180f, 0f),
                                end = Offset(sweep * 400f + 60f, 400f)
                            )
                        )
                )
            }

            Spacer(modifier = Modifier.height(24.dp))

            Text(
                text = "AMCHO TIATR",
                color = StageGold,
                fontSize = 27.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 3.sp,
                modifier = Modifier
                    .alpha(titleAlpha.value)
                    .offset { IntOffset(0, titleOffsetY.value.roundToInt()) }
            )
        }
    }
}
