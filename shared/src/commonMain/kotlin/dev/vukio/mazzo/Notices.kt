package dev.vukio.mazzo

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import dev.vukio.mazzo.resources.Res
import dev.vukio.mazzo.resources.close
import dev.vukio.mazzo.resources.language
import dev.vukio.mazzo.resources.update
import dev.vukio.mazzo.resources.version_is_out
import kotlinx.serialization.Serializable
import org.jetbrains.compose.resources.stringResource

/** The live [notices], the newest first, and the latest version published, or null before the first one. */
@Serializable
data class Notices(val notices: List<Notice> = emptyList(), val latestVersion: String? = null)

/** A message from the maintainer in each language, for the versions up to [highestVersion], or for all if it is null. */
@Serializable
data class Notice(
    val id: Long,
    val es: String,
    val en: String,
    val highestVersion: String? = null,
    /** Whether it has a button to update Mazzo. */
    val hasUpdate: Boolean = false,
) {
    fun isFor(version: String) = highestVersion == null || compareVersions(version, highestVersion) <= 0
}

/** By their numbers, because 1.10.0 comes after 1.9.0. The server only keeps versions of three numbers. */
internal fun compareVersions(one: String, other: String): Int =
    one.split('.').zip(other.split('.')) { a, b -> a.toInt().compareTo(b.toInt()) }.firstOrNull { it != 0 } ?: 0

/** What the maintainer tells the player, and that there is a newer version. */
@Composable
fun NoticeCard(mazzo: Mazzo) {
    val notice by mazzo.notice.collectAsState()
    val newVersion by mazzo.newVersion.collectAsState()
    val isSpanish = stringResource(Res.string.language) == "es"
    notice?.let {
        Message(mazzo, if (isSpanish) it.es else it.en, it.hasUpdate, onClose = { mazzo.closeNotice(it) })
    }
    newVersion?.let {
        Message(mazzo, stringResource(Res.string.version_is_out, it), hasUpdate = true, onClose = { mazzo.closeNewVersion(it) })
    }
}

@Composable
private fun Message(mazzo: Mazzo, text: String, hasUpdate: Boolean, onClose: () -> Unit) {
    val browser = LocalUriHandler.current
    Surface(
        Modifier.fillMaxWidth().padding(start = 20.dp, top = 16.dp, end = 20.dp),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f),
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column {
            Text(text, Modifier.padding(start = 16.dp, top = 12.dp, end = 16.dp))
            FlowRow(Modifier.align(Alignment.End).padding(horizontal = 4.dp)) {
                DialogButton(stringResource(Res.string.close), onClick = onClose)
                if (hasUpdate) DialogButton(stringResource(Res.string.update)) { browser.openUri(mazzo.updateAddress) }
            }
        }
    }
}
