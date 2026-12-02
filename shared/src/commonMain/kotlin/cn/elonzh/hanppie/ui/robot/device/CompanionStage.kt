package cn.elonzh.hanppie.ui.robot.device

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import cn.elonzh.hanppie.resources.*
import cn.elonzh.hanppie.ui.design.HanppieBrandAssets
import cn.elonzh.hanppie.ui.design.HanppieTheme
import cn.elonzh.hanppie.ui.i18n.tr
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.painterResource
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Allows UI test suites to settle immediately without waiting on ambient idle loops. */
internal val LocalHomeAmbientMotion = staticCompositionLocalOf { true }

/**
 * Lightweight 2D mechanical companion medallion driven only by real connection phase,
 * live 10Hz orientation telemetry, and direct user touch/hover interaction. Never sends robot commands.
 */
@Composable
internal fun CompanionStage(
    connected: Boolean,
    connecting: Boolean,
    pose: CompanionPoseState,
    foreground: Boolean,
    stageSize: Dp,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    val semantic = HanppieTheme.colors
    val scope = rememberCoroutineScope()
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val ambientEnabled = LocalHomeAmbientMotion.current && foreground && lifecycle.isAtLeast(Lifecycle.State.RESUMED)

    // Real 10Hz telemetry interpolation (shortest-path yaw wrap; zero fabricated motion when stale).
    var targetGimbalYaw by remember { mutableFloatStateOf(pose.gimbalYaw) }
    LaunchedEffect(pose.gimbalYaw, pose.gimbalStatus) {
        targetGimbalYaw = if (pose.gimbalStatus == PoseStatus.STANDBY) 0f
        else nearestYaw(targetGimbalYaw, pose.gimbalYaw)
    }
    val gimbalYaw by animateFloatAsState(
        targetValue = targetGimbalYaw,
        animationSpec = tween(durationMillis = 120, easing = FastOutSlowInEasing),
    )
    val gimbalPitch by animateFloatAsState(
        targetValue = if (pose.gimbalStatus == PoseStatus.LIVE) pose.gimbalPitch else 0f,
        animationSpec = tween(durationMillis = 120, easing = FastOutSlowInEasing),
    )

    var targetChassisYaw by remember { mutableFloatStateOf(pose.chassisYaw ?: 0f) }
    LaunchedEffect(pose.chassisYaw, pose.chassisStatus) {
        val next = pose.chassisYaw
        targetChassisYaw = if (next == null || pose.chassisStatus == PoseStatus.STANDBY) 0f
        else nearestYaw(targetChassisYaw, next)
    }
    val chassisYaw by animateFloatAsState(
        targetValue = targetChassisYaw,
        animationSpec = tween(durationMillis = 120, easing = FastOutSlowInEasing),
    )

    // Smooth material transitions across standby / connecting / connected.
    val innerWellColor by animateColorAsState(
        targetValue = if (connected) semantic.stageWellAccent else semantic.stageWell,
        animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing),
    )
    val innerRimColor by animateColorAsState(
        targetValue = when {
            connected -> semantic.stageChassisTrack.copy(alpha = 0.62f)
            connecting -> semantic.stageGimbalAccent.copy(alpha = 0.55f)
            else -> semantic.stageRim
        },
        animationSpec = tween(durationMillis = 320),
    )
    val liveGimbalAlpha by animateFloatAsState(
        targetValue = if (connected && pose.gimbalStatus == PoseStatus.LIVE) 1f else 0f,
        animationSpec = tween(durationMillis = 260),
    )
    val liveChassisAlpha by animateFloatAsState(
        targetValue = if (connected && pose.chassisStatus == PoseStatus.LIVE && pose.chassisYaw != null) 1f else 0f,
        animationSpec = tween(durationMillis = 260),
    )

    // Ambient breathing (standby) & discovery sweep (connecting) run only when foreground & enabled.
    val standbyBreath = remember { Animatable(0f) }
    LaunchedEffect(ambientEnabled, connected, connecting) {
        if (ambientEnabled && !connected && !connecting) {
            standbyBreath.snapTo(0f)
            standbyBreath.animateTo(
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 2_400, easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Reverse,
                ),
            )
        } else {
            standbyBreath.snapTo(0f)
        }
    }

    val searchSweep = remember { Animatable(0f) }
    LaunchedEffect(ambientEnabled, connecting) {
        if (ambientEnabled && connecting) {
            searchSweep.snapTo(0f)
            searchSweep.animateTo(
                targetValue = 360f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 1_500, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart,
                ),
            )
        } else {
            searchSweep.snapTo(0f)
        }
    }

    // One-shot wake-up & playful tap reaction physics (0% idle overhead).
    val pulseProgress = remember { Animatable(1f) }
    val nodTilt = remember { Animatable(0f) }
    val bounceScale = remember { Animatable(1f) }
    var tapDirection by remember { mutableFloatStateOf(1f) }
    var wasConnected by remember { mutableStateOf(connected) }

    fun playReaction(strong: Boolean) {
        val direction = tapDirection
        tapDirection = -tapDirection
        scope.launch {
            pulseProgress.snapTo(0f)
            pulseProgress.animateTo(1f, tween(durationMillis = 480, easing = FastOutSlowInEasing))
        }
        scope.launch {
            bounceScale.snapTo(if (strong) 0.92f else 0.95f)
            bounceScale.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMedium,
                ),
            )
        }
        scope.launch {
            nodTilt.snapTo(direction * if (strong) 8f else 6f)
            nodTilt.animateTo(
                targetValue = 0f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMediumLow,
                ),
            )
        }
    }

    LaunchedEffect(connected) {
        if (connected && !wasConnected) playReaction(strong = true)
        wasConnected = connected
    }

    // Subtle pointer hover / drag 2.5D parallax.
    var stagePixelSize by remember { mutableStateOf(IntSize.Zero) }
    var pointerX by remember { mutableFloatStateOf(0f) }
    var pointerY by remember { mutableFloatStateOf(0f) }
    val parallaxX by animateFloatAsState(
        targetValue = pointerX,
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
    )
    val parallaxY by animateFloatAsState(
        targetValue = pointerY,
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
    )

    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.95f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessHigh),
    )

    val stageLabel = tr(Res.string.home_stage_accessibility)
    val stageState = when {
        connected && pose.hasLiveTelemetry -> tr(Res.string.home_pose_live_status)
        connected -> tr(Res.string.connected)
        connecting -> tr(Res.string.connecting)
        else -> tr(Res.string.disconnected)
    }

    val housingColor = colors.surfaceContainer
    val ringTrackColor = semantic.stageRingTrack
    val outerRimColor = semantic.stageRim
    val gimbalAccent = semantic.stageGimbalAccent
    val chassisAccent = semantic.stageChassisTrack

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(stageSize)
                .testTag("companion-stage")
                .clip(CircleShape)
                .background(housingColor)
                .onSizeChanged { stagePixelSize = it }
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            when (event.type) {
                                PointerEventType.Move -> {
                                    val pos = event.changes.firstOrNull()?.position
                                    if (pos != null && stagePixelSize.width > 0 && stagePixelSize.height > 0) {
                                        pointerX = ((pos.x / stagePixelSize.width) * 2f - 1f).coerceIn(-1f, 1f)
                                        pointerY = ((pos.y / stagePixelSize.height) * 2f - 1f).coerceIn(-1f, 1f)
                                    }
                                }
                                PointerEventType.Exit, PointerEventType.Release -> {
                                    pointerX = 0f
                                    pointerY = 0f
                                }
                            }
                        }
                    }
                }
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    role = Role.Button,
                    onClick = { playReaction(strong = false) },
                )
                .semantics {
                    contentDescription = stageLabel
                    stateDescription = stageState
                },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val center = Offset(size.width / 2f, size.height / 2f)
                val radius = size.minDimension / 2f
                val strokeHairline = 1.dp.toPx()
                val trackStroke = 2.5.dp.toPx()
                val accentStroke = 3.5.dp.toPx()

                // 1. Machined outer housing rim.
                drawCircle(
                    color = outerRimColor,
                    radius = radius - strokeHairline,
                    center = center,
                    style = Stroke(width = strokeHairline),
                )

                // 2. Recessed inner mechanical well.
                val innerRadius = radius * 0.72f
                drawCircle(
                    color = innerWellColor,
                    radius = innerRadius,
                    center = center,
                )
                drawCircle(
                    color = innerRimColor,
                    radius = innerRadius,
                    center = center,
                    style = Stroke(width = 1.25.dp.toPx()),
                )

                // 3. Twelve restrained cardinal/index ticks around the outer bezel.
                val tickOuter = radius - 3.5.dp.toPx()
                for (index in 0 until 12) {
                    val angleRad = (index * 30.0 - 90.0) * PI / 180.0
                    val cardinal = index % 3 == 0
                    val tickLength = if (cardinal) 5.5.dp.toPx() else 2.5.dp.toPx()
                    val start = Offset(
                        center.x + cos(angleRad).toFloat() * (tickOuter - tickLength),
                        center.y + sin(angleRad).toFloat() * (tickOuter - tickLength),
                    )
                    val end = Offset(
                        center.x + cos(angleRad).toFloat() * tickOuter,
                        center.y + sin(angleRad).toFloat() * tickOuter,
                    )
                    drawLine(
                        color = ringTrackColor.copy(alpha = if (cardinal) 0.90f else 0.48f),
                        start = start,
                        end = end,
                        strokeWidth = if (cardinal) 1.5.dp.toPx() else 1.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                }

                // 4. Single dedicated state & orientation ring (no redundant battery arc).
                val trackRadius = (innerRadius + radius - 6.dp.toPx()) / 2f
                val trackTopLeft = Offset(center.x - trackRadius, center.y - trackRadius)
                val trackSize = Size(trackRadius * 2f, trackRadius * 2f)

                when {
                    connecting -> {
                        drawCircle(
                            color = ringTrackColor.copy(alpha = 0.42f),
                            radius = trackRadius,
                            center = center,
                            style = Stroke(width = trackStroke),
                        )
                        val sweepStart = -90f + searchSweep.value
                        drawArc(
                            color = gimbalAccent,
                            startAngle = sweepStart,
                            sweepAngle = 92f,
                            useCenter = false,
                            topLeft = trackTopLeft,
                            size = trackSize,
                            style = Stroke(width = accentStroke, cap = StrokeCap.Round),
                        )
                        val pulseFraction = (searchSweep.value % 180f) / 180f
                        val pulseR = innerRadius + (radius - innerRadius) * pulseFraction
                        drawCircle(
                            color = gimbalAccent.copy(alpha = (1f - pulseFraction) * 0.28f),
                            radius = pulseR,
                            center = center,
                            style = Stroke(width = 1.5.dp.toPx()),
                        )
                    }
                    connected -> {
                        drawCircle(
                            color = chassisAccent.copy(alpha = 0.28f),
                            radius = trackRadius,
                            center = center,
                            style = Stroke(width = trackStroke),
                        )
                        // Live chassis heading chevron on the outer bezel (real telemetry only).
                        if (liveChassisAlpha > 0.01f) {
                            val rad = (chassisYaw - 90f) * PI.toFloat() / 180f
                            val tipR = radius - 3.dp.toPx()
                            val baseR = radius - 9.5.dp.toPx()
                            val spread = 0.08f
                            val chevron = Path().apply {
                                moveTo(center.x + cos(rad) * tipR, center.y + sin(rad) * tipR)
                                lineTo(center.x + cos(rad - spread) * baseR, center.y + sin(rad - spread) * baseR)
                                lineTo(center.x + cos(rad + spread) * baseR, center.y + sin(rad + spread) * baseR)
                                close()
                            }
                            drawPath(chevron, color = chassisAccent.copy(alpha = 0.94f * liveChassisAlpha))
                        }
                        // Live gimbal sight arc & outward directional notch (real telemetry only).
                        if (liveGimbalAlpha > 0.01f) {
                            val gimbalAngle = -90f + gimbalYaw
                            drawArc(
                                color = gimbalAccent.copy(alpha = liveGimbalAlpha),
                                startAngle = gimbalAngle - 18f,
                                sweepAngle = 36f,
                                useCenter = false,
                                topLeft = trackTopLeft,
                                size = trackSize,
                                style = Stroke(width = accentStroke, cap = StrokeCap.Round),
                            )
                            val rad = gimbalAngle * PI.toFloat() / 180f
                            val pipStart = Offset(
                                center.x + cos(rad) * (trackRadius + 1.5.dp.toPx()),
                                center.y + sin(rad) * (trackRadius + 1.5.dp.toPx()),
                            )
                            val pipEnd = Offset(
                                center.x + cos(rad) * (trackRadius + 6.5.dp.toPx()),
                                center.y + sin(rad) * (trackRadius + 6.5.dp.toPx()),
                            )
                            drawLine(
                                color = gimbalAccent.copy(alpha = liveGimbalAlpha),
                                start = pipStart,
                                end = pipEnd,
                                strokeWidth = 2.5.dp.toPx(),
                                cap = StrokeCap.Round,
                            )
                        }
                    }
                    else -> {
                        val breathAlpha = 0.48f + standbyBreath.value * 0.36f
                        drawArc(
                            color = ringTrackColor.copy(alpha = breathAlpha),
                            startAngle = -142f,
                            sweepAngle = 62f,
                            useCenter = false,
                            topLeft = trackTopLeft,
                            size = trackSize,
                            style = Stroke(width = trackStroke, cap = StrokeCap.Round),
                        )
                        drawArc(
                            color = ringTrackColor.copy(alpha = breathAlpha),
                            startAngle = 38f,
                            sweepAngle = 62f,
                            useCenter = false,
                            topLeft = trackTopLeft,
                            size = trackSize,
                            style = Stroke(width = trackStroke, cap = StrokeCap.Round),
                        )
                    }
                }

                // 5. One-shot tactile / wake-up ripple ring.
                val ripple = pulseProgress.value
                if (ripple < 1f) {
                    val rippleRadius = innerRadius + (radius - innerRadius) * ripple
                    val rippleColor = if (connected) gimbalAccent else chassisAccent
                    drawCircle(
                        color = rippleColor.copy(alpha = (1f - ripple) * 0.42f),
                        radius = rippleRadius,
                        center = center,
                        style = Stroke(width = 2.dp.toPx()),
                    )
                }
            }

            // Hanppie mechanical companion emblem with physical spring, parallax, and live gimbal follow.
            val liveYawRad = (gimbalYaw.coerceIn(-90f, 90f) * PI / 180.0).toFloat()
            val liveShiftX = if (connected && pose.gimbalStatus == PoseStatus.LIVE) sin(liveYawRad) * 5f else 0f
            val liveShiftY = if (connected && pose.gimbalStatus == PoseStatus.LIVE) (-gimbalPitch.coerceIn(-25f, 25f) / 25f) * 3.5f else 0f
            val liveTilt = if (connected && pose.gimbalStatus == PoseStatus.LIVE) sin(liveYawRad) * 4f else 0f
            val breathFloat = if (!connected && !connecting) -standbyBreath.value * 2.5f else 0f
            val breathScale = if (!connected && !connecting) 1f + standbyBreath.value * 0.018f else 1f

            Image(
                painter = painterResource(HanppieBrandAssets.avatar),
                contentDescription = null,
                modifier = Modifier
                    .size(stageSize * 0.58f)
                    .graphicsLayer {
                        val densityPx = density
                        translationX = (parallaxX * 5f + liveShiftX) * densityPx
                        translationY = (parallaxY * 5f + liveShiftY + breathFloat) * densityPx
                        rotationZ = nodTilt.value + parallaxX * 3.5f + liveTilt
                        val totalScale = pressScale * bounceScale.value * breathScale
                        scaleX = totalScale
                        scaleY = totalScale
                    },
            )
        }

        // Whisper-quiet live pose readout ONLY when real telemetry is flowing.
        if (connected && pose.hasLiveTelemetry) {
            val readoutText = when {
                pose.gimbalStatus == PoseStatus.LIVE -> tr(
                    Res.string.home_pose_gimbal_readout,
                    formatSignedDegrees(pose.gimbalYaw),
                    formatSignedDegrees(pose.gimbalPitch),
                )
                pose.chassisYaw != null -> tr(
                    Res.string.home_pose_chassis_readout,
                    formatSignedDegrees(pose.chassisYaw),
                )
                else -> null
            }
            readoutText?.let { text ->
                Row(
                    modifier = Modifier
                        .testTag("companion-live-pose")
                        .clip(HanppieTheme.shapes.pill)
                        .background(colors.surfaceContainer)
                        .padding(horizontal = 12.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        Modifier
                            .size(6.dp)
                            .background(
                                if (pose.gimbalStatus == PoseStatus.LIVE) gimbalAccent else chassisAccent,
                                CircleShape,
                            ),
                    )
                    Text(
                        text = text,
                        style = HanppieTheme.typography.label.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.Medium,
                        color = colors.onSurfaceVariantSummary,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

private fun formatSignedDegrees(value: Float): String {
    val rounded = value.roundToInt()
    return if (rounded > 0) "+$rounded" else rounded.toString()
}
