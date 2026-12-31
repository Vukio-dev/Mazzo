package com.vukio.mazzo

import androidx.compose.animation.core.EaseIn
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.withInfiniteAnimationFrameMillis
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.vector.toPath
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The face of a [player], which only depends on their id. It says nothing to screen readers, because their name is always
 * beside it. One that [isMoving] draws every frame, so there should only be one on a screen.
 */
@Composable
fun Avatar(player: String, size: Dp = 40.dp, isMoving: Boolean = false) {
    val avatar = remember(player) { DrawnAvatar(player) }
    // Null while it is still.
    var time by remember { mutableStateOf<Long?>(null) }
    if (isMoving) LaunchedEffect(Unit) {
        val system = coroutineContext[MotionDurationScale]
        // Zero when the player turned the animations of the system off.
        while (system?.scaleFactor != 0f) withInfiniteAnimationFrameMillis { time = it }
        time = null
    }
    // So that the darkest and the lightest ones do not vanish into the page.
    val outline = MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(Modifier.size(size)) { avatar.draw(this, time?.let(avatar.motion::at) ?: AvatarPose(), outline) }
}

/** What differs from the neutral face. The numbers of the [second] eye add to those of both. */
enum class Expression(
    val width: Float = 1f, val height: Float = 1f, val tilt: Float = 0f, val down: Float = 0f, val apart: Float = 0f,
    val second: SecondEye = SecondEye(), val bodyDown: Float = 0f,
) {
    // Their order decides who has which one. Blobatar has more, but nobody chooses theirs: no one wants to look sad for
    // ever, and those that change the colour would make players look alike.
    Neutral,
    Happy(1.72f, 0.3f, 8f, -1.5f, 1.5f, SecondEye(0.08f, 0.05f, -16f), -2.2f),
    Surprised(1.34f, 1.2f, -6f, -1.05f, 0.5f, SecondEye(0.05f, 0.07f, 3f), -1.4f),
    Wink(1.32f, 0.76f, 5f, -0.6f, 0.8f, SecondEye(0.26f, -0.56f, -11f), -1.1f),
    Sleepy(1.14f, 0.22f, 0f, 2.4f, 0.3f, SecondEye(-0.04f, 0.03f, 4f), 1.2f),
    Smug(1.3f, 0.42f, 18f, -0.5f, 0.5f, SecondEye(0.06f, -0.06f, -36f), -1f),
    Unsure(0.95f, 1.02f, 4f, -0.2f, 0.3f, SecondEye(0.24f, -0.44f, -18f)),
    Thinking(1.15f, 0.62f, 0f, 4.2f, 0.4f, SecondEye(0.02f, 0.06f, 0f, -8.4f), -0.4f);

    class SecondEye(val width: Float = 0f, val height: Float = 0f, val tilt: Float = 0f, val down: Float = 0f)

    companion object {
        fun of(traits: Traits) = entries[traits.count("expression", 0, entries.size - 1)]
    }
}

/** How a moving Avatar is at some moment. Without arguments, how a still one always is. */
data class AvatarPose(
    /** From 0 to 1. */
    val breath: Float = 0f,
    val bodyDown: Float = 0f,
    val glance: Offset = Offset.Zero,
    /** 1 when they are open. */
    val eyesOpen: Float = 1f,
    /** From 1 to -1, where the eyes of [Expression.Thinking] have swapped heights. */
    val seesaw: Float = 1f,
)

/** Breathing, blinking and looking around, each player at their own pace. */
class AvatarMotion(traits: Traits) {
    private val breathStart = traits.between("motion.phase", 0.0, 2800.0)
    private val bobStart = traits.between("motion.bob", 0.0, 3400.0)
    private val blinkEvery = traits.between("motion.blink", 3500.0, 6500.0)
    private val blinkStart = traits.between("motion.blinkPhase", 0.0, blinkEvery)
    private val glanceEvery = traits.between("motion.saccade", 4200.0, 7600.0)
    private val glanceStart = traits.between("motion.saccadePhase", 0.0, glanceEvery)
    private val glanceX = traits.between("motion.lookX", 1.0, 2.2) * if (traits.of("motion.lookXFlip") < 0.5) -1 else 1
    private val glanceY = traits.between("motion.lookY", 0.8, 1.7) * if (traits.of("motion.lookYFlip") < 0.5) -1 else 1

    /** At that [time] in milliseconds. */
    fun at(time: Long): AvatarPose {
        fun cycle(start: Double, length: Double) = ((time + start) / length % 1).toFloat()

        /** From 0 to 1 and back. */
        fun swing(start: Double, length: Double) = cycle(start, 2 * length).let { EaseInOut.transform(if (it < 0.5f) it * 2 else 2 - it * 2) }

        val blink = cycle(blinkStart, blinkEvery)
        val closed = when {
            blink < 0.972f -> 0f
            blink < 0.986f -> EaseIn.transform((blink - 0.972f) / 0.014f)
            else -> 1 - EaseOut.transform((blink - 0.986f) / 0.014f)
        }
        val glance = glanceAt(cycle(glanceStart, glanceEvery))
        return AvatarPose(
            swing(breathStart, 2800.0),
            -1.1f * swing(bobStart, 3400.0),
            Offset(glance.x * glanceX.toFloat(), glance.y * glanceY.toFloat()),
            1 - 0.92f * closed,
            1 - 2 * swing(0.0, 450.0),
        )
    }

    /** The eyes jump from one place to the next and stay there. */
    private fun glanceAt(cycle: Float): Offset {
        val jumps = glanceJumps.count { cycle >= it }
        if (jumps == 0) return Offset.Zero
        val progress = ((cycle - glanceJumps[jumps - 1]) / 0.015f).coerceAtMost(1f)
        return lerp(glancePlaces[jumps - 1], glancePlaces[jumps], progress)
    }
}

private val glanceJumps = listOf(0.15f, 0.31f, 0.47f, 0.63f, 0.79f, 0.985f)
private val glancePlaces = listOf(
    Offset.Zero, Offset(-0.8f, -0.9f), Offset(1f, 0.1f), Offset(-0.15f, 0.85f), Offset(0.75f, -0.8f), Offset(-1f, -0.15f), Offset.Zero,
)

/** Everything about an Avatar that never changes, so that a frame only has to move it. */
private class DrawnAvatar(player: String) {
    private val traits = Traits(player)
    private val blobatar = Blobatar(traits)
    private val paths = blobatar.paths.map { addPathNodes(it).toPath() }
    // Around the origin, because they turn and stretch around their centre.
    private val eyePaths = blobatar.eyes.map { addPathNodes(superellipsePath(it.oval.copy(x = 0.0, y = 0.0), it.n)).toPath() }
    private val colours = blobatarColours(traits)
    private val bodyColour = Color(0xFF000000 or colours.body.toLong())
    private val eyeColour = Color(0xFF000000 or colours.eyes.toLong())
    private val expression = Expression.of(traits)
    val motion = AvatarMotion(traits)

    fun draw(scope: DrawScope, pose: AvatarPose, outline: Color) = with(scope) {
        // Twice what shows, because the body covers its inner half. In the units of the frame of 100.
        val line = Stroke(2.dp.toPx() * 100 / size.width, join = StrokeJoin.Round)
        withTransform({
            scale(size.width / 100, size.height / 100, Offset.Zero)
            scale(1 + 0.022f * pose.breath, 1 - 0.018f * pose.breath, Offset(50f, 50f))
            translate(0f, expression.bodyDown + pose.bodyDown)
        }) {
            // All the outlines first, so that only that of the whole body shows.
            blobatar.circles.forEach { drawCircle(outline, it.rx.toFloat(), Offset(it.x.toFloat(), it.y.toFloat()), style = line) }
            paths.forEach { drawPath(it, outline, style = line) }
            blobatar.circles.forEach { drawCircle(bodyColour, it.rx.toFloat(), Offset(it.x.toFloat(), it.y.toFloat())) }
            paths.forEach { drawPath(it, bodyColour) }
            eyePaths.forEachIndexed { index, path ->
                val eye = blobatar.eyes[index]
                val side = if (index == 0) -1 else 1
                val second = if (index == 0) noDifference else expression.second
                val down = if (expression == Expression.Thinking) thinkingDown(side, pose.seesaw) else second.down
                val tilt = if (expression == Expression.Neutral) eye.tilt.toFloat() else (expression.tilt + second.tilt) * side
                withTransform({
                    translate(
                        eye.oval.x.toFloat() + expression.apart * side + pose.glance.x,
                        eye.oval.y.toFloat() + expression.down + down + pose.glance.y,
                    )
                    rotate(tilt, Offset.Zero)
                    scale(expression.width + second.width, (expression.height + second.height) * pose.eyesOpen, Offset.Zero)
                }) { drawPath(path, eyeColour) }
            }
        }
    }

    /** Most of the way between the heights of both eyes. */
    private fun thinkingDown(side: Int, seesaw: Float) =
        expression.second.down * ((if (side == 1) 0.2f else 0f) + 0.8f * (1 + side * seesaw) / 2)
}

private val noDifference = Expression.SecondEye()
