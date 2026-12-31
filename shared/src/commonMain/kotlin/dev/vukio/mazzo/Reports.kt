package dev.vukio.mazzo

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import dev.vukio.mazzo.resources.Res
import dev.vukio.mazzo.resources.account_expired
import dev.vukio.mazzo.resources.already_reported
import dev.vukio.mazzo.resources.already_reported_community
import dev.vukio.mazzo.resources.already_reported_explained
import dev.vukio.mazzo.resources.block
import dev.vukio.mazzo.resources.close
import dev.vukio.mazzo.resources.communities_failed
import dev.vukio.mazzo.resources.friends_failed
import dev.vukio.mazzo.resources.offer_block
import dev.vukio.mazzo.resources.offer_block_friend
import dev.vukio.mazzo.resources.report_cheating
import dev.vukio.mazzo.resources.report_community_explained
import dev.vukio.mazzo.resources.report_community_title
import dev.vukio.mazzo.resources.report_explained
import dev.vukio.mazzo.resources.report_found_nothing
import dev.vukio.mazzo.resources.report_harassment
import dev.vukio.mazzo.resources.report_impersonation
import dev.vukio.mazzo.resources.report_offensive_name
import dev.vukio.mazzo.resources.report_outcome
import dev.vukio.mazzo.resources.report_sent
import dev.vukio.mazzo.resources.report_sent_explained
import dev.vukio.mazzo.resources.report_something_else
import dev.vukio.mazzo.resources.report_text
import dev.vukio.mazzo.resources.report_text_length
import dev.vukio.mazzo.resources.report_text_required
import dev.vukio.mazzo.resources.report_title
import dev.vukio.mazzo.resources.report_took_action
import dev.vukio.mazzo.resources.send_report
import dev.vukio.mazzo.resources.too_many_reports
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** What a Report says of a player or a Community. The server knows them by these names. */
enum class ReportReason(internal val label: StringResource) {
    OffensiveName(Res.string.report_offensive_name),
    Impersonation(Res.string.report_impersonation),
    Harassment(Res.string.report_harassment),
    Cheating(Res.string.report_cheating),
    SomethingElse(Res.string.report_something_else);

    /** Whether it says nothing without a text. */
    val needsText get() = this == SomethingElse

    companion object {
        /** Those that a Report about a Community can have. */
        val ofCommunity = listOf(OffensiveName, Impersonation, SomethingElse)
    }
}

/** The most characters that the text of a Report takes. */
private const val REPORT_LENGTH = 500

/** How sending a Report went. The server sends these names, except [Failed]. */
@Serializable
enum class ReportResult {
    Done,

    /** One of the player about the same person or Community waits for its review. */
    AlreadyReported,

    /** The player sent 10 in a day. */
    TooMany,
    Failed,
}

/** That the maintainer reviewed the Report with that [id], and whether it led to anything. */
@Serializable
data class ReportOutcome(val id: Long, val tookAction: Boolean)

/** Asks why the player reports the [other] one, says that the Report arrived, and offers to block them. */
@Composable
fun ReportDialog(mazzo: Mazzo, other: OtherPlayer, onClose: () -> Unit) {
    var isBlocking by rememberSaveable { mutableStateOf(false) }
    if (isBlocking) return BlockQuestion(mazzo, other, onClose)
    val friends by mazzo.friends.collectAsState()
    val friendList by mazzo.friendList.collectAsState()
    val isBlocked = friends?.blocked.orEmpty().any { it.player == other.player }
    val isFriend = friendList.any { it.player == other.player }
    val name = shownName(other.name)
    ReportQuestion(
        mazzo,
        title = stringResource(Res.string.report_title, name),
        explanation = stringResource(Res.string.report_explained, name),
        ReportReason.entries,
        failure = Res.string.friends_failed,
        alreadyReported = stringResource(Res.string.already_reported, name),
        offer = if (isBlocked) null else stringResource(if (isFriend) Res.string.offer_block_friend else Res.string.offer_block, name),
        onBlock = { isBlocking = true },
        onClose,
    ) { reason, text -> mazzo.report(other, reason, text) }
}

/** As [ReportDialog], about the Community with that [id] and [name], which nobody can block. */
@Composable
fun ReportCommunityDialog(mazzo: Mazzo, id: String, name: String, onClose: () -> Unit) {
    val shown = shownCommunity(name)
    ReportQuestion(
        mazzo,
        title = stringResource(Res.string.report_community_title, shown),
        explanation = stringResource(Res.string.report_community_explained),
        ReportReason.ofCommunity,
        failure = Res.string.communities_failed,
        alreadyReported = stringResource(Res.string.already_reported_community, shown),
        offer = null,
        onBlock = {},
        onClose,
    ) { reason, text -> mazzo.reportCommunity(id, reason, text) }
}

/** Asks for one of the [reasons], sends it with [onSend], and then says that it arrived, with the [offer] to block or none. */
@Composable
private fun ReportQuestion(
    mazzo: Mazzo,
    title: String,
    explanation: String,
    reasons: List<ReportReason>,
    failure: StringResource,
    alreadyReported: String,
    offer: String?,
    onBlock: () -> Unit,
    onClose: () -> Unit,
    onSend: suspend (ReportReason, text: String) -> ReportResult,
) {
    val scope = rememberCoroutineScope()
    val syncState by mazzo.syncState.collectAsState()
    var reason by rememberSaveable { mutableStateOf<ReportReason?>(null) }
    var text by rememberSaveable { mutableStateOf("") }
    var result by rememberSaveable { mutableStateOf<ReportResult?>(null) }
    var isBusy by remember { mutableStateOf(false) }
    if (result == ReportResult.Done || result == ReportResult.AlreadyReported) {
        return ReportSent(alreadyReported.takeIf { result == ReportResult.AlreadyReported }, offer, onBlock, onClose)
    }
    Question(
        title = title,
        onCancel = onClose,
        content = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                // First, where the player sees it whatever they had scrolled to.
                when (result) {
                    ReportResult.TooMany -> Problem(stringResource(Res.string.too_many_reports))
                    ReportResult.Failed ->
                        Problem(stringResource(if (syncState == SyncState.Expired) Res.string.account_expired else failure))
                    else -> {}
                }
                Text(explanation)
                Column(Modifier.padding(top = 8.dp).selectableGroup()) {
                    reasons.forEach { ReasonRow(it, isSelected = it == reason, onSelect = { reason = it }) }
                }
                MazzoTextField(
                    text,
                    onText = { text = it.take(REPORT_LENGTH) },
                    label = stringResource(if (reason?.needsText == true) Res.string.report_text_required else Res.string.report_text),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    isSingleLine = false,
                )
                SmallText(stringResource(Res.string.report_text_length, text.length, REPORT_LENGTH))
            }
        },
    ) {
        val chosen = reason
        DialogButton(
            stringResource(Res.string.send_report),
            isEnabled = !isBusy && chosen != null && (!chosen.needsText || text.isNotBlank()),
        ) {
            if (chosen == null) return@DialogButton
            isBusy = true
            result = null
            scope.launch {
                result = onSend(chosen, text)
                isBusy = false
            }
        }
    }
}

@Composable
private fun ReasonRow(reason: ReportReason, isSelected: Boolean, onSelect: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(isSelected, role = Role.RadioButton, onClick = onSelect).heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The whole row answers to the touch.
        RadioButton(isSelected, onClick = null, colors = RadioButtonDefaults.colors(selectedColor = MaterialTheme.colorScheme.onSurface))
        Text(stringResource(reason.label))
    }
}

/** Says that the Report arrived or, with [alreadyReported], that an earlier one did, and makes the [offer] to block if there is one. */
@Composable
private fun ReportSent(alreadyReported: String?, offer: String?, onBlock: () -> Unit, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(alreadyReported ?: stringResource(Res.string.report_sent)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(if (alreadyReported == null) Res.string.report_sent_explained else Res.string.already_reported_explained))
                if (offer != null) Text(offer)
            }
        },
        confirmButton = {
            Column(horizontalAlignment = Alignment.End) {
                if (offer != null) DialogButton(stringResource(Res.string.block), isDestructive = true, onClick = onBlock)
                DialogButton(stringResource(Res.string.close), onClick = onClose)
            }
        },
    )
}

/** Tells the player what came of their Reports, without saying whom they were about. */
@Composable
fun ReportOutcomeDialog(mazzo: Mazzo) {
    val outcomes = mazzo.reportOutcomes.collectAsState().value.ifEmpty { return }
    AlertDialog(
        // Only with the button, because they do not come back.
        onDismissRequest = {},
        title = { Text(stringResource(Res.string.report_outcome)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                // Once each, however many Reports ended the same way.
                outcomes.map { it.tookAction }.distinct().forEach { tookAction ->
                    Text(stringResource(if (tookAction) Res.string.report_took_action else Res.string.report_found_nothing))
                }
            }
        },
        confirmButton = { DialogButton(stringResource(Res.string.close), onClick = mazzo::closeReportOutcomes) },
    )
}
