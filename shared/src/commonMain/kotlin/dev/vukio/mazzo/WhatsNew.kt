package dev.vukio.mazzo

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.vukio.mazzo.resources.Res
import dev.vukio.mazzo.resources.close
import dev.vukio.mazzo.resources.language
import dev.vukio.mazzo.resources.whats_new
import kotlinx.serialization.Serializable
import org.jetbrains.compose.resources.stringResource

/** What a [version] brings to players, in each language. */
@Serializable
data class VersionNews(val version: String, val es: String, val en: String)

/** Shows what is new after an update, or when the player asks in Profile. */
@Composable
fun WhatsNewDialog(mazzo: Mazzo) {
    val versions = mazzo.whatsNew.collectAsState().value.ifEmpty { return }
    val isSpanish = stringResource(Res.string.language) == "es"
    AlertDialog(
        onDismissRequest = mazzo::closeWhatsNew,
        title = { Text(stringResource(Res.string.whats_new)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                versions.forEach {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Mazzo ${it.version}", Modifier.semantics { heading() }, fontWeight = FontWeight.Bold)
                        Text(if (isSpanish) it.es else it.en)
                    }
                }
            }
        },
        confirmButton = { DialogButton(stringResource(Res.string.close), onClick = mazzo::closeWhatsNew) },
    )
}
