package scantest

import android.Manifest
import android.app.AlertDialog
import android.graphics.Color
import android.os.Bundle
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.text.InputType
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.LinearLayout.LayoutParams
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageProxy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.File

/**
 * PROTOTYPE, throwaway. Reads card numbers live and logs everything to log.tsv, so counting rules can be
 * replayed afterwards with other thresholds. Lines: time, kind (S start, F frame, C count, M mark), details.
 */
@ExperimentalGetImage
class MainActivity : ComponentActivity() {
    private val cards by lazy { assets.open("cards.tsv").bufferedReader().readLines().map { it.split('\t') } }
    private val names by lazy { cards.associate { it[0] to it[1] } }
    private val matcher by lazy { Matcher(cards.associate { it[0] to it[2] }) }
    private val reader by lazy { Reader(names.keys) }
    private val ocr = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    private val log by lazy { File(getExternalFilesDir(null), "log.tsv").bufferedWriterAppending() }
    private val camera by lazy { LifecycleCameraController(this) }
    private lateinit var result: TextView
    private lateinit var status: TextView

    private val conditions = listOf("bare", "sleeved", "foil", "glare", "dim")
    private var condition = 0
    private var marks = 0

    // Counting rule under test: the card filling the picture, recognised twice within WINDOW_MS to count,
    // unseen for GONE_MS before it counts again.
    private val pending = mutableMapOf<String, Long>()
    private val active = mutableMapOf<String, Long>()
    private var firstText = 0L
    private var lastText = 0L

    private var counting = false
    private var counted = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val preview = PreviewView(this).apply { controller = camera }
        result = TextView(this).apply { textSize = 24f; setTextColor(Color.WHITE); minLines = 3; setPadding(24, 8, 24, 8) }
        status = TextView(this).apply { textSize = 14f; setPadding(24, 0, 24, 8) }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            setBackgroundColor(Color.BLACK)
            addView(preview, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
            addView(result)
            addView(status)
            addView(row(
                button("Right") { mark("right") },
                button("Wrong") { mark("wrong") },
                button("Not read") { mark("unread") },
            ))
            addView(row(
                button(conditions[0]) { condition = (condition + 1) % conditions.size; it.text = conditions[condition]; reset() },
                button("Light") { camera.enableTorch(camera.torchState.value != 1) },
                button("Count") { toggleCount(it) },
            ))
        })
        write("S", android.os.Build.MODEL, "android " + android.os.Build.VERSION.RELEASE)
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
            if (ok) kotlin.concurrent.thread { matcher; runOnUiThread { startCamera() } } else result.text = "The camera permission is needed"
        }.launch(Manifest.permission.CAMERA)
        show()
    }

    override fun onStop() { super.onStop(); log.flush() }

    private fun startCamera() {
        camera.setEnabledUseCases(LifecycleCameraController.IMAGE_ANALYSIS) // photo capture would cap the analysis size
        camera.imageAnalysisResolutionSelector = ResolutionSelector.Builder()
            .setAllowedResolutionMode(ResolutionSelector.PREFER_HIGHER_RESOLUTION_OVER_CAPTURE_RATE)
            .setResolutionStrategy(ResolutionStrategy(android.util.Size(2560, 1920), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
            .build()
        camera.setImageAnalysisAnalyzer(mainExecutor, ::analyse)
        camera.bindToLifecycle(this)
    }

    private fun analyse(frame: ImageProxy) {
        val image = frame.image ?: return frame.close()
        val start = SystemClock.elapsedRealtime()
        ocr.process(InputImage.fromMediaImage(image, frame.imageInfo.rotationDegrees))
            .addOnSuccessListener { text ->
                val found = text.textBlocks.flatMap { it.lines }.flatMap { reader.find(it.text) }.distinct()
                val now = SystemClock.elapsedRealtime()
                val size = "${frame.width}x${frame.height}"
                val tail = text.textBlocks.flatMap { it.lines }.map { it.text }.filter { '-' in it && it.any(Char::isDigit) }
                val card = matcher.pick(text.text, found)
                write("F", now - start, size, text.text.length, found.joinToString(","), tail.joinToString(" / "), text.text, card ?: "")
                seen(listOfNotNull(card), text.text.length >= MIN_TEXT, start)
            }
            .addOnFailureListener { write("E", it.toString()) }
            .addOnCompleteListener { frame.close() }
    }

    private fun seen(found: List<String>, hasText: Boolean, now: Long) {
        if (hasText) {
            if (now - lastText > GONE_MS) firstText = now
            lastText = now
        }
        for (number in found) {
            val seenAt = active[number]
            if (seenAt != null && now - seenAt <= GONE_MS) { active[number] = now; continue }
            active.remove(number)
            val before = pending.put(number, now)
            if (before == null || now - before > WINDOW_MS) continue
            pending.remove(number)
            active[number] = now
            counted++
            val took = SystemClock.elapsedRealtime() - firstText
            write("C", number, took, conditions[condition])
            signal()
            result.text = "$number\n${names[number]}\n${took} ms"
            show()
        }
    }

    /** Not a touch vibration: players who turn those off would get no signal. The flash covers the rest. */
    private fun signal() {
        val media = android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_MEDIA).build()
        @Suppress("DEPRECATION")
        getSystemService(Vibrator::class.java).vibrate(VibrationEffect.createOneShot(80, VibrationEffect.DEFAULT_AMPLITUDE), media)
        result.setBackgroundColor(Color.rgb(0, 130, 60))
        result.postDelayed({ result.setBackgroundColor(Color.BLACK) }, 300)
    }

    private fun mark(verdict: String) {
        val number = result.text.toString().substringBefore('\n')
        if (verdict != "unread" && number !in names) return
        write("M", verdict, if (verdict == "unread") "" else number, conditions[condition])
        marks++
        reset()
    }

    private fun toggleCount(button: Button) {
        if (!counting) {
            counting = true; counted = 0; button.text = "Stop"; signal()
            write("M", "count-start", "", conditions[condition])
            return reset()
        }
        counting = false; button.text = "Count"
        write("M", "count-stop", counted, conditions[condition])
        val input = EditText(this).apply { inputType = InputType.TYPE_CLASS_NUMBER }
        AlertDialog.Builder(this).setTitle("App counted $counted. How many cards did you really show?").setView(input).setCancelable(false)
            .setPositiveButton("Save") { _, _ -> write("M", "count-real", input.text, conditions[condition]); log.flush() }
            .show()
        reset()
    }

    /** Only clears the display: the card still in view must not count again. */
    private fun reset() { result.text = "Show a card"; show(); log.flush() }

    private fun show() {
        status.text = if (counting) "Counting: $counted" else "${conditions[condition]} · $marks cards marked"
    }

    private fun write(vararg fields: Any?) =
        log.appendLine((listOf(SystemClock.elapsedRealtime()) + fields).joinToString("\t") { it.toString().replace(Regex("[\t\n]"), " ") })

    private fun File.bufferedWriterAppending() = java.io.FileWriter(this, true).buffered()

    private fun row(vararg views: Button) = LinearLayout(this).apply {
        views.forEach { addView(it, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)) }
    }

    private fun button(label: String, onClick: (Button) -> Unit) =
        Button(this).apply { text = label; isAllCaps = false; setOnClickListener { onClick(this) } }

    private companion object {
        const val GONE_MS = 1000L
        const val WINDOW_MS = 1500L
        const val MIN_TEXT = 15
    }
}
