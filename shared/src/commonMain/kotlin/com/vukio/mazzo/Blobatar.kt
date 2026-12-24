package com.vukio.mazzo

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

// The part of https://github.com/Alain00/blobatar 2.4.0 that Mazzo needs, in Kotlin. Its numbers and the names of its
// traits decide how everyone looks, so changing any of them changes the Avatars that players already know.

/** What the [seed] decides: for each key, a number from 0 until 1 that has nothing to do with the others. */
class Traits(seed: String) {
    // shortcut: seeds are not normalized as in the original, so other than lowercase ASCII they look different. Ids are.
    private val state = feed(1779033703 xor seed.length, seed.encodeToByteArray())

    fun of(key: String): Double {
        var h = feed(feed(state, byteArrayOf(-1)), key.encodeToByteArray())
        h = (h xor (h ushr 16)) * 0x85EBCA6B.toInt()
        h = (h xor (h ushr 13)) * 0xC2B2AE35.toInt()
        return (h xor (h ushr 16)).toUInt().toDouble() / 4294967296.0
    }

    fun between(key: String, min: Double, max: Double) = min + of(key) * (max - min)

    fun count(key: String, min: Int, max: Int) = min + (of(key) * (max - min + 1)).toInt()

    /** From minus [amount] to [amount]. */
    fun jitter(key: String, amount: Double) = (of(key) * 2 - 1) * amount

    private fun feed(state: Int, bytes: ByteArray) =
        bytes.fold(state) { h, byte -> ((h xor (byte.toInt() and 0xFF)) * 0xCC9E2D51.toInt()).rotateLeft(13) }
}

data class Oval(val x: Double, val y: Double, val rx: Double, val ry: Double) {
    fun shrunk(scale: Double) = Oval(x, y, rx * scale, ry * scale)
}

/** A superellipse, more square the higher its [n]. The [tilt] is in degrees. */
data class Eye(val oval: Oval, val n: Double, val tilt: Double)

/** Each silhouette comes up from the end of the one before [until] its own. The [size] is that of its body in the frame. */
private enum class Silhouette(val until: Double, val size: Double) {
    Round(0.22, 1.0),
    Organic(0.48, 0.98),
    Boxy(0.6, 0.86),
    Capsule(0.7, 1.02),
    Nub(0.79, 0.88),
    Cloud(0.86, 0.78),
    Droplet(0.915, 0.78),
    Hexagon(0.95, 1.05),
    Sun(0.98, 0.7),
    Triangle(1.0, 1.15),
}

/** A face in a frame of 100 x 100: the [paths] and [circles] of its body, all in one colour, and its two [eyes]. */
class Blobatar(traits: Traits) {
    /** As SVG path data. */
    val paths: List<String>
    val circles: List<Oval>
    val eyes: List<Eye>

    init {
        val silhouette = Silhouette.entries.first { traits.of("shape") < it.until }
        val r = traits.between("body.r", 31.0, 38.0) * silhouette.size
        val whole = Oval(
            50 + traits.jitter("body.x", 1.5), 50 + traits.jitter("body.y", 1.5), r, r * traits.between("body.ratio", 0.92, 1.08),
        )
        val body = when (silhouette) {
            Silhouette.Capsule -> whole.copy(ry = whole.ry * traits.between("capsule.squat", 0.55, 0.68))
            // Lower, to leave room for the point.
            Silhouette.Droplet -> whole.copy(y = whole.y + 0.22 * whole.ry)
            else -> whole
        }
        val radii = List(traits.count("body.pts", 6, 8)) { 1 + traits.jitter("body.r$it", 0.16) }

        fun circle(angle: Double, xDistance: Double, yDistance: Double, r: Double) =
            Oval(body.x + cos(angle) * xDistance, body.y + sin(angle) * yDistance, r, r)

        fun polygon(sides: Int, tilt: Double) =
            polygonPath(body, sides, traits.between("poly.round", 0.24, 0.5), traits.between("body.rot", -tilt, tilt))

        paths = when (silhouette) {
            Silhouette.Round, Silhouette.Nub, Silhouette.Sun -> listOf(superellipsePath(body, traits.between("body.n", 1.9, 2.5)))
            Silhouette.Boxy -> listOf(superellipsePath(body, traits.between("body.n", 3.4, 6.0), traits.between("body.rot", -20.0, 20.0)))
            Silhouette.Organic, Silhouette.Cloud -> listOf(splinePath(body, radii))
            Silhouette.Capsule -> listOf(boxPath(body.copy(rx = body.rx - body.ry)))
            Silhouette.Droplet -> listOf(superellipsePath(body, 2.0), pointPath(body, traits.between("droplet.tip", 1.4, 1.65)))
            Silhouette.Hexagon -> listOf(polygon(6, 12.0))
            Silhouette.Triangle -> listOf(polygon(3, 5.0))
        }
        circles = when (silhouette) {
            Silhouette.Capsule -> listOf(-1, 1).map { Oval(body.x + it * (body.rx - body.ry), body.y, body.ry, body.ry) }
            Silhouette.Nub -> List(traits.count("nub.n", 1, 2)) {
                val distance = body.rx * 0.88
                circle(traits.between("nub.a$it", 0.0, 2 * PI), distance, distance, body.rx * traits.between("nub.r$it", 0.24, 0.4))
            }
            Silhouette.Cloud -> {
                val count = traits.count("cloud.n", 4, 6)
                List(count) {
                    val angle = PI + PI * (it + 0.5) / count
                    circle(angle, body.rx * 0.8, body.rx * 0.5, body.rx * traits.between("cloud.r$it", 0.44, 0.62))
                }
            }
            Silhouette.Sun -> {
                val count = traits.count("sun.n", 6, 9)
                val distance = body.rx * traits.between("sun.dist", 1.0, 1.08)
                val start = traits.between("sun.rot", 0.0, 2 * PI)
                List(count) { circle(start + 2 * PI * it / count, distance, distance, body.rx * traits.between("sun.r", 0.2, 0.26)) }
            }
            else -> emptyList()
        }
        // Where the eyes have to fit.
        val face = when (silhouette) {
            Silhouette.Organic, Silhouette.Cloud -> body.shrunk(radii.min() * 0.95)
            Silhouette.Capsule -> body.shrunk(0.94)
            Silhouette.Droplet -> body.shrunk(0.88).copy(y = body.y + body.ry * 0.05)
            Silhouette.Hexagon -> body.shrunk(0.84)
            Silhouette.Triangle -> Oval(body.x, body.y + body.ry * 0.1, body.rx * 0.54, body.ry * 0.36)
            else -> body
        }
        eyes = eyes(traits, body.rx, face)
    }
}

/** Two eyes, not quite the same, as large as the [traits] say or else as the [face] allows. */
private fun eyes(traits: Traits, bodyRx: Double, face: Oval): List<Eye> {
    val rx = traits.between("eye.rx", 0.075, 0.105) * bodyRx
    val ratio = traits.between("eye.ratio", 1.9, 3.2)
    val scale = traits.between("eye.scale", 0.78, 1.24)
    val stretch = traits.between("eye.stretch", 0.85, 1.18)
    val clearance = traits.between("eye.gap", 0.1, 0.24) * bodyRx
    val widest = rx * max(1.0, scale)
    val tallest = rx * ratio * max(1.0, scale * stretch)
    val gap = widest + bodyRx * 0.03 + clearance

    val x = traits.jitter("gaze.x", 0.09) * face.rx
    val y = traits.between("gaze.y", -0.2, 0.08) * face.ry
    val secondY = traits.jitter("eye.dy", 0.04) * face.ry
    val reach = hypot(widest, tallest)
    val needed = hypot((abs(x) + gap + reach) / face.rx, (abs(y) + abs(secondY) + reach) / face.ry)
    val fit = min(1.0, 0.9 / needed)

    val steepest = min(12.0, asin(min(1.0, clearance / tallest)) * 180 / PI)
    val tilt = traits.between("eye.lean", -1.0, 1.0) * steepest
    val n = traits.between("eye.n", 3.5, 6.0)
    val first = Oval(face.x + (x - gap) * fit, face.y + y * fit, rx * fit, rx * fit * ratio)
    val second = Oval(face.x + (x + gap) * fit, first.y + secondY * fit, first.rx * scale, first.ry * scale * stretch)
    return listOf(Eye(first, n, tilt), Eye(second, n, (tilt + traits.jitter("eye.lean2", 3.5)).coerceIn(-12.0, 12.0)))
}

/** With two decimals, which is plenty in a frame of 100. */
private fun path(command: Char, vararg numbers: Double) =
    command + numbers.joinToString(" ") { number ->
        val rounded = floor(number * 100 + 0.5) / 100
        if (rounded == floor(rounded)) "${rounded.toInt()}" else "$rounded"
    }

fun superellipsePath(oval: Oval, n: Double, tilt: Double = 0.0): String {
    // With this offset the curve goes through the 45 degree point. A larger one would leave the oval.
    val k = min(1.0, (8 * 2.0.pow(-1 / n) - 4) / 3)
    val (x, y, a, b) = oval
    val cos = cos(tilt * PI / 180)
    val sin = sin(tilt * PI / 180)

    fun points(command: Char, vararg offsets: Pair<Double, Double>) =
        path(command, *offsets.flatMap { (dx, dy) -> listOf(x + dx * cos - dy * sin, y + dx * sin + dy * cos) }.toDoubleArray())

    return points('M', a to 0.0) +
        points('C', a to b * k, a * k to b, 0.0 to b) +
        points('C', -a * k to b, -a to b * k, -a to 0.0) +
        points('C', -a to -b * k, -a * k to -b, 0.0 to -b) +
        points('C', a * k to -b, a to -b * k, a to 0.0) + "Z"
}

/** The [count] corners of a regular polygon inside the [oval], from the angle [start]. It can be asked for any index. */
private fun corners(oval: Oval, count: Int, start: Double, radius: (Int) -> Double = { 1.0 }): (Int) -> Pair<Double, Double> = {
    val i = it.mod(count)
    val angle = start + 2 * PI * i / count
    oval.x + oval.rx * radius(i) * cos(angle) to oval.y + oval.ry * radius(i) * sin(angle)
}

/** A smooth curve through one point for each of the [radii]. */
private fun splinePath(oval: Oval, radii: List<Double>): String {
    val at = corners(oval, radii.size, start = 0.0) { radii[it] }
    val curves = radii.indices.joinToString("") {
        val (x0, y0) = at(it - 1)
        val (x1, y1) = at(it)
        val (x2, y2) = at(it + 1)
        val (x3, y3) = at(it + 2)
        path('C', x1 + (x2 - x0) / 6, y1 + (y2 - y0) / 6, x2 - (x3 - x1) / 6, y2 - (y3 - y1) / 6, x2, y2)
    }
    return path('M', at(0).first, at(0).second) + curves + "Z"
}

/** With its corners cut by the [round] part of each side, half of it at each end. The first one is at the top. */
private fun polygonPath(oval: Oval, sides: Int, round: Double, tilt: Double): String {
    val at = corners(oval, sides, start = tilt * PI / 180 - PI / 2)

    fun cut(from: Int, to: Int): Pair<Double, Double> {
        val (x0, y0) = at(from)
        val (x1, y1) = at(to)
        return x0 + (x1 - x0) * round / 2 to y0 + (y1 - y0) * round / 2
    }

    val (startX, startY) = cut(0, -1)
    return path('M', startX, startY) + (0 until sides).joinToString("") {
        val (x, y) = at(it)
        val (endX, endY) = cut(it, it + 1)
        val (nextX, nextY) = cut(it + 1, it)
        path('Q', x, y, endX, endY) + path('L', nextX, nextY)
    } + "Z"
}

private fun boxPath(oval: Oval): String {
    val (x, y, rx, ry) = oval
    return path('M', x - rx, y - ry) + path('H', x + rx) + path('V', y + ry) + path('H', x - rx) + "Z"
}

/** The point of a droplet, whose sides leave the [oval] without a corner. The [tip] is how high it is, in its radii. */
private fun pointPath(oval: Oval, tip: Double): String {
    val (x, y, rx, ry) = oval
    val baseX = rx * sqrt(1 - 1 / (tip * tip))
    val baseY = y - ry / tip
    val top = y - tip * ry
    val endX = baseX * 0.14
    val endY = baseY + 0.86 * (top - baseY)
    return path('M', x - baseX, baseY) + path('L', x - endX, endY) + path('Q', x, top, x + endX, endY) +
        path('L', x + baseX, baseY) + "Z"
}

/** The colours of a face, as RGB: the eyes can always be told from the body. */
data class BlobatarColours(val body: Int, val eyes: Int)

fun blobatarColours(traits: Traits): BlobatarColours {
    val hue = traits.between("hue", 0.0, 360.0)
    val tone = traits.of("tone")
    val authored = when {
        tone < 0.2 -> Oklch(0.86, 0.085, hue)
        tone < 0.36 -> Oklch(0.9, 0.028, hue)
        tone < 0.62 -> Oklch(0.73, 0.135, hue)
        tone < 0.8 -> Oklch(0.62, 0.165, hue)
        tone < 0.93 -> Oklch(0.87, 0.16, hue)
        else -> Oklch(0.34, 0.035, hue)
    }
    val visible = authored.awayFrom(Oklch(0.145, 0.0, 0.0), contrast = 1.5)
    val eyes = if (visible.lightness >= 0.5) Oklch(0.17, 0.02, hue) else Oklch(0.97, 0.012, hue)
    val body = visible.awayFrom(Oklch(0.965, 0.01, hue), contrast = 1.25)
    return BlobatarColours(body.rgb(), eyes.awayFrom(body, contrast = 4.5).rgb())
}

private data class Oklch(val lightness: Double, val chroma: Double, val hue: Double) {
    /** As light or dark as it has to be for that [contrast] with the [other], better in the direction where it already is. */
    fun awayFrom(other: Oklch, contrast: Double): Oklch {
        val step = if (lightness >= other.lightness) 0.02 else -0.02
        return listOf(step, -step).firstNotNullOfOrNull { change ->
            generateSequence(this) { it.copy(lightness = (it.lightness + change).coerceIn(0.0, 1.0)) }
                .take(61).find { it.contrast(other) >= contrast }
        } ?: this
    }

    private fun contrast(other: Oklch): Double {
        val (dark, light) = listOf(luminance(), other.luminance()).sorted()
        return (light + 0.05) / (dark + 0.05)
    }

    private fun luminance() = visibleLight().let { (r, g, b) -> 0.2126 * r + 0.7152 * g + 0.0722 * b }

    fun rgb() = visibleLight().fold(0) { rgb, light ->
        val encoded = if (light <= 0.0031308) 12.92 * light else 1.055 * light.pow(1 / 2.4) - 0.055
        (rgb shl 8) + floor(encoded * 255 + 0.5).toInt()
    }

    /** Linear sRGB, with as much chroma as a screen can show. Clipping the channels would change the hue. */
    private fun visibleLight(): List<Double> {
        var light = light(chroma)
        if (!light.isVisible()) {
            var low = 0.0
            var high = chroma
            repeat(12) {
                val middle = (low + high) / 2
                if (light(middle).isVisible()) low = middle else high = middle
            }
            light = light(low)
        }
        return light.map { it.coerceIn(0.0, 1.0) }
    }

    private fun List<Double>.isVisible() = all { it in -1e-4..1 + 1e-4 }

    private fun light(chroma: Double): List<Double> {
        val a = chroma * cos(hue * PI / 180)
        val b = chroma * sin(hue * PI / 180)
        val l = (lightness + 0.3963377774 * a + 0.2158037573 * b).pow(3)
        val m = (lightness - 0.1055613458 * a - 0.0638541728 * b).pow(3)
        val s = (lightness - 0.0894841775 * a - 1.291485548 * b).pow(3)
        return listOf(
            4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s,
            -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s,
            -0.0041960863 * l - 0.7034186147 * m + 1.707614701 * s,
        )
    }
}
