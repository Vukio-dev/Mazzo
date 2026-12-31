package com.vukio.mazzo

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.vukio.mazzo.resources.Res
import com.vukio.mazzo.resources.accept
import com.vukio.mazzo.resources.account_expired
import com.vukio.mazzo.resources.admin
import com.vukio.mazzo.resources.already_member
import com.vukio.mazzo.resources.ask_to_join
import com.vukio.mazzo.resources.asked_to_join
import com.vukio.mazzo.resources.became_admin
import com.vukio.mazzo.resources.became_owner
import com.vukio.mazzo.resources.block
import com.vukio.mazzo.resources.cancel
import com.vukio.mazzo.resources.cancel_request
import com.vukio.mazzo.resources.close
import com.vukio.mazzo.resources.communities
import com.vukio.mazzo.resources.communities_failed
import com.vukio.mazzo.resources.community_changed
import com.vukio.mazzo.resources.community_code
import com.vukio.mazzo.resources.community_ends
import com.vukio.mazzo.resources.community_full
import com.vukio.mazzo.resources.community_members
import com.vukio.mazzo.resources.community_name
import com.vukio.mazzo.resources.community_notice
import com.vukio.mazzo.resources.community_passes_on
import com.vukio.mazzo.resources.community_without_name
import com.vukio.mazzo.resources.create
import com.vukio.mazzo.resources.create_community
import com.vukio.mazzo.resources.create_community_explained
import com.vukio.mazzo.resources.decline
import com.vukio.mazzo.resources.delete_community
import com.vukio.mazzo.resources.delete_community_explained
import com.vukio.mazzo.resources.delete_community_title
import com.vukio.mazzo.resources.expel
import com.vukio.mazzo.resources.expel_explained
import com.vukio.mazzo.resources.expel_title
import com.vukio.mazzo.resources.find_community
import com.vukio.mazzo.resources.join_community
import com.vukio.mazzo.resources.join_community_explained
import com.vukio.mazzo.resources.leave_community
import com.vukio.mazzo.resources.leave_community_explained
import com.vukio.mazzo.resources.leave_community_title
import com.vukio.mazzo.resources.make_admin
import com.vukio.mazzo.resources.make_admin_explained
import com.vukio.mazzo.resources.make_admin_title
import com.vukio.mazzo.resources.members
import com.vukio.mazzo.resources.no_communities
import com.vukio.mazzo.resources.no_longer_in
import com.vukio.mazzo.resources.nobody_with_community_code
import com.vukio.mazzo.resources.owner
import com.vukio.mazzo.resources.remove_admin
import com.vukio.mazzo.resources.remove_admin_explained
import com.vukio.mazzo.resources.remove_admin_title
import com.vukio.mazzo.resources.name_not_allowed
import com.vukio.mazzo.resources.rename_community
import com.vukio.mazzo.resources.replace_community_code
import com.vukio.mazzo.resources.replace_community_code_explained
import com.vukio.mazzo.resources.replace_community_code_title
import com.vukio.mazzo.resources.report
import com.vukio.mazzo.resources.save
import com.vukio.mazzo.resources.see_collection
import com.vukio.mazzo.resources.see_community
import com.vukio.mazzo.resources.see_spares
import com.vukio.mazzo.resources.share_community_text
import com.vukio.mazzo.resources.spares_offered
import com.vukio.mazzo.resources.too_many_codes
import com.vukio.mazzo.resources.too_many_communities
import com.vukio.mazzo.resources.trades_lost
import com.vukio.mazzo.resources.try_again
import com.vukio.mazzo.resources.waiting_for_answer
import com.vukio.mazzo.resources.wants_to_join
import kotlinx.coroutines.CoroutineScope
import kotlin.uuid.Uuid
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** The part of Friends with the requests that the player can answer, their Communities, and how to create or join one. */
@Composable
fun CommunitiesPart(mazzo: Mazzo) {
    val communities = mazzo.communities.collectAsState().value ?: return
    val syncState by mazzo.syncState.collectAsState()
    val actions = rememberCommunityActions()
    var isCreating by rememberSaveable { mutableStateOf(false) }
    var code by rememberSaveable { mutableStateOf("") }
    var finding by rememberSaveable { mutableStateOf<String?>(null) }
    /** Who to report or block, by id and name, which can be saved. */
    var reporting by rememberSaveable(stateSaver = otherPlayerSaver) { mutableStateOf<OtherPlayer?>(null) }
    var blocking by rememberSaveable(stateSaver = otherPlayerSaver) { mutableStateOf<OtherPlayer?>(null) }
    LaunchedEffect(mazzo) { mazzo.sync() }

    Column {
        // An expired session is above.
        if (syncState != SyncState.Expired) SyncNotice(syncState)
        CommunityProblem(actions.result, syncState)
        for (community in communities.communities) {
            for (from in community.requests) {
                CardRow(shownName(from.name), stringResource(Res.string.wants_to_join, shownCommunity(community.name)), avatar = { Avatar(from.player) }, below = {
                    ButtonLine {
                        for ((answer, isAccepting) in listOf(Res.string.accept to true, Res.string.decline to false)) {
                            RowButton(
                                stringResource(answer),
                                { actions.run { mazzo.answerJoinRequest(community, from, isAccepting) } }.takeIf { !actions.isBusy },
                            )
                        }
                    }
                }) {
                    MoreMenu(
                        shownName(from.name),
                        listOf(
                            stringResource(Res.string.report) to { reporting = from },
                            stringResource(Res.string.block) to { blocking = from },
                        ),
                    )
                }
            }
        }
        for (community in communities.communities) {
            CardRow(
                shownCommunity(community.name),
                details = membersText(community.members.size),
                onClickLabel = stringResource(Res.string.see_community),
                onClick = { mazzo.open(OpenCommunity(community.id)) },
                opensScreen = true,
            ) {}
        }
        for (community in communities.asked) {
            CardRow(shownCommunity(community.name), stringResource(Res.string.waiting_for_answer)) {
                RowButton(
                    stringResource(Res.string.cancel_request),
                    { actions.run { mazzo.cancelJoinRequest(community) } }.takeIf { !actions.isBusy },
                )
            }
        }
        if (communities == Communities()) SecondaryText(stringResource(Res.string.no_communities))

        SectionTitle(stringResource(Res.string.create_community))
        SecondaryText(stringResource(Res.string.create_community_explained))
        MainButton(stringResource(Res.string.create), mainButtonPlace, isEnabled = true) { isCreating = true }

        SectionTitle(stringResource(Res.string.join_community))
        SecondaryText(stringResource(Res.string.join_community_explained))
        MazzoTextField(
            code,
            onText = { code = it },
            label = stringResource(Res.string.community_code),
            modifier = Modifier.padding(horizontal = 20.dp),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false),
        )
        MainButton(stringResource(Res.string.find_community), mainButtonPlace, isEnabled = code.isNotBlank() && finding == null) {
            finding = code
        }
    }
    if (isCreating) {
        // Trying again in the same dialog sends the same one, and opening it again sends another.
        val newId = rememberSaveable { Uuid.random().toString() }
        CommunityNameDialog(
            mazzo, Res.string.create_community, Res.string.create, current = "", Res.string.community_notice,
            onClose = { isCreating = false },
        ) { mazzo.createCommunity(newId, it) }
    }
    PlayerDialogs(mazzo, reporting, blocking, onClose = {
        reporting = null
        blocking = null
    })
    finding?.let { looked -> JoinCommunityDialog(mazzo, looked, onClose = { finding = null }, onSent = { code = "" }) }
}

/** Reports or blocks one of them, by id and name, if there is any. */
@Composable
private fun PlayerDialogs(mazzo: Mazzo, reporting: OtherPlayer?, blocking: OtherPlayer?, onClose: () -> Unit) {
    reporting?.let { ReportDialog(mazzo, it, onClose) }
    blocking?.let { BlockQuestion(mazzo, it, onClose) }
}

/** The name of a Community, which is empty while it has none because the maintainer removed it. */
@Composable
fun shownCommunity(name: String): String = name.ifEmpty { stringResource(Res.string.community_without_name) }

/** What the player can do in a Community that needs a question first. The last ones are about a member. */
private enum class CommunityAction { Leave, Report, Delete, ReplaceCode, Rename, MakeAdmin, RemoveAdmin, Expel }

/** A Community of the player: its code, its members with how many Spares each one offers and, for its Owner and its Admins, how to run it. */
@Composable
fun CommunityScreen(mazzo: Mazzo, id: String, padding: PaddingValues, onMessage: (String) -> Unit) {
    val communities by mazzo.communities.collectAsState()
    val community = communities?.communities?.find { it.id == id } ?: return
    val account by mazzo.account.collectAsState()
    val syncState by mazzo.syncState.collectAsState()
    val sparesOffered by mazzo.sparesOffered.collectAsState(emptyMap())
    val friends by mazzo.friendList.collectAsState()
    var asking by rememberSaveable { mutableStateOf<CommunityAction?>(null) }
    /** The member that it is about, by id. */
    var about by rememberSaveable { mutableStateOf<String?>(null) }
    /** Who to report or block, by id and name: whoever is expelled first is no longer among the members. */
    var reporting by rememberSaveable(stateSaver = otherPlayerSaver) { mutableStateOf<OtherPlayer?>(null) }
    var blocking by rememberSaveable(stateSaver = otherPlayerSaver) { mutableStateOf<OtherPlayer?>(null) }
    val blocked = mazzo.friends.collectAsState().value?.blocked.orEmpty()
    val name = shownCommunity(community.name)
    val role = community.roleOf(account?.player)
    val isRunning = role == CommunityRole.Owner || role == CommunityRole.Admin
    // Who takes over when the Owner leaves may have changed.
    LaunchedEffect(mazzo) { mazzo.sync() }
    Column(Modifier.padding(top = padding.calculateTopPadding())) {
        BackRow(
            mazzo::goBack,
            listOfNotNull(
                (Res.string.rename_community to CommunityAction.Rename).takeIf { isRunning },
                (Res.string.replace_community_code to CommunityAction.ReplaceCode).takeIf { isRunning },
                Res.string.report to CommunityAction.Report,
                Res.string.leave_community to CommunityAction.Leave,
                (Res.string.delete_community to CommunityAction.Delete).takeIf { role == CommunityRole.Owner },
            ).map { (name, action) -> stringResource(name) to { asking = action } },
            name, details = "", isScrolled = false,
        )
        Refreshable(isEnabled = true, mazzo::sync, Modifier) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = padding.withoutTop()) {
                item {
                    PageTitle(name)
                    SyncNotice(syncState)
                    CodeRow(
                        community.code,
                        details = stringResource(Res.string.community_code),
                        text = stringResource(Res.string.share_community_text, name, COMMUNITY_LINK_START + community.code),
                        onMessage,
                    )
                    SectionTitle(stringResource(Res.string.members))
                }
                items(community.members, key = { it.player }) { member ->
                    val memberRole = when (member.role) {
                        CommunityRole.Owner -> Res.string.owner
                        CommunityRole.Admin -> Res.string.admin
                        CommunityRole.Member -> null
                    }
                    // Nobody knows what whoever blocked the player offers, or the other way round.
                    val spares = sparesOffered[member.player]
                    val canOpen = spares != null && member.player != account?.player
                    MovingRow {
                        CardRow(
                            shownName(member.name),
                            details = listOfNotNull(
                                memberRole?.let { stringResource(it) }, spares?.let { pluralStringResource(Res.plurals.spares_offered, it, it) },
                            ).joinToString(" · ").ifEmpty { null },
                            avatar = { Avatar(member.player) },
                            onClickLabel = stringResource(
                                if (friends.any { it.player == member.player }) Res.string.see_collection else Res.string.see_spares,
                            ),
                            onClick = { mazzo.openMember(member) }.takeIf { canOpen },
                            opensScreen = canOpen,
                        ) {
                            if (member.player == account?.player) return@CardRow
                            val change =
                                if (member.role == CommunityRole.Admin) Res.string.remove_admin to CommunityAction.RemoveAdmin
                                else Res.string.make_admin to CommunityAction.MakeAdmin
                            val running =
                                if (community.canExpel(account?.player, member.player)) listOf(change, Res.string.expel to CommunityAction.Expel)
                                else emptyList()
                            MoreMenu(
                                shownName(member.name),
                                running.map { (name, action) ->
                                    stringResource(name) to {
                                        about = member.player
                                        asking = action
                                    }
                                } + listOfNotNull(
                                    stringResource(Res.string.report) to { reporting = OtherPlayer(member.player, member.name) },
                                    // Whoever runs it still sees those that they blocked.
                                    (stringResource(Res.string.block) to { blocking = OtherPlayer(member.player, member.name) })
                                        .takeIf { blocked.none { it.player == member.player } },
                                ),
                            )
                        }
                    }
                }
            }
        }
    }
    PlayerDialogs(mazzo, reporting, blocking, onClose = {
        reporting = null
        blocking = null
    })
    asking?.let { action ->
        CommunityQuestion(mazzo, community, action, community.members.find { it.player == about }, onClose = { asking = null })
    }
}

/** Asks before doing the [action] in the [community], and says it if it did not work. Some are about a [member]. */
@Composable
private fun CommunityQuestion(
    mazzo: Mazzo, community: Community, action: CommunityAction, member: CommunityMember?, onClose: () -> Unit,
) {
    val account by mazzo.account.collectAsState()
    val tradesLost by remember(community) { mazzo.tradesLostWithout(community) }.collectAsState(0)
    val lost = if (tradesLost == 0) null else pluralStringResource(Res.plurals.trades_lost, tradesLost, tradesLost)
    val name = shownCommunity(community.name)
    when (action) {
        CommunityAction.Report -> ReportCommunityDialog(mazzo, community.id, community.name, onClose)
        // Once either of these two is done, the screen closes with the question.
        CommunityAction.Leave -> CommunityQuestion(
            mazzo, stringResource(Res.string.leave_community_title, name),
            listOfNotNull(lost, ownerChange(community, account?.player), stringResource(Res.string.leave_community_explained)),
            stringResource(Res.string.leave_community), isDestructive = true, onClose,
        ) { leaveCommunity(community) }
        CommunityAction.Delete -> CommunityQuestion(
            mazzo, stringResource(Res.string.delete_community_title, name), listOfNotNull(lost, stringResource(Res.string.delete_community_explained)),
            stringResource(Res.string.delete_community), isDestructive = true, onClose,
        ) { deleteCommunity(community) }
        CommunityAction.ReplaceCode -> CommunityQuestion(
            mazzo, stringResource(Res.string.replace_community_code_title), listOf(stringResource(Res.string.replace_community_code_explained)),
            stringResource(Res.string.replace_community_code), isDestructive = false, onClose,
        ) { replaceCommunityCode(community) }
        CommunityAction.Rename -> CommunityNameDialog(
            mazzo, Res.string.rename_community, Res.string.save, community.name, notice = null, onClose,
        ) { mazzo.renameCommunity(community, it) }
        CommunityAction.MakeAdmin, CommunityAction.RemoveAdmin, CommunityAction.Expel -> {
            // They may have left meanwhile.
            if (member == null) return
            when (action) {
                CommunityAction.MakeAdmin -> CommunityQuestion(
                    mazzo, stringResource(Res.string.make_admin_title, shownName(member.name)), listOf(stringResource(Res.string.make_admin_explained)),
                    stringResource(Res.string.make_admin), isDestructive = false, onClose,
                ) { setAdmin(community, member, isAdmin = true) }
                CommunityAction.RemoveAdmin -> CommunityQuestion(
                    mazzo, stringResource(Res.string.remove_admin_title, shownName(member.name)), listOf(stringResource(Res.string.remove_admin_explained)),
                    stringResource(Res.string.remove_admin), isDestructive = false, onClose,
                ) { setAdmin(community, member, isAdmin = false) }
                else -> CommunityQuestion(
                    mazzo, stringResource(Res.string.expel_title, shownName(member.name)), listOf(stringResource(Res.string.expel_explained)),
                    stringResource(Res.string.expel), isDestructive = true, onClose,
                ) { expel(community, member) }
            }
        }
    }
}

@Composable
private fun CommunityQuestion(
    mazzo: Mazzo, title: String, texts: List<String>, answer: String, isDestructive: Boolean, onClose: () -> Unit,
    action: suspend Mazzo.() -> CommunityResult,
) {
    val syncState by mazzo.syncState.collectAsState()
    val actions = rememberCommunityActions()
    Question(
        title = title,
        onCancel = onClose,
        content = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                CommunityProblem(actions.result, syncState)
                texts.forEach { SecondaryText(it) }
            }
        },
    ) {
        DialogButton(answer, isEnabled = !actions.isBusy, isDestructive = isDestructive) { actions.run(onDone = onClose) { mazzo.action() } }
    }
}

/** Tells the player what changed for them in their Communities, over any screen. */
@Composable
fun CommunityNewsDialog(mazzo: Mazzo) {
    val news = mazzo.communityNews.collectAsState().value.ifEmpty { return }
    AlertDialog(
        // Only with the button, because they do not come back.
        onDismissRequest = {},
        title = { Text(stringResource(Res.string.communities)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                news.forEach { (_, name, role) ->
                    val text = when (role) {
                        CommunityRole.Owner -> Res.string.became_owner
                        CommunityRole.Admin -> Res.string.became_admin
                        else -> Res.string.no_longer_in
                    }
                    Text(stringResource(text, shownCommunity(name)))
                }
            }
        },
        confirmButton = { DialogButton(stringResource(Res.string.close), onClick = mazzo::closeCommunityNews) },
    )
}

/** Asks for the name of a Community, which is [current] now, and says [notice] below. */
@Composable
private fun CommunityNameDialog(
    mazzo: Mazzo, title: StringResource, answer: StringResource, current: String, notice: StringResource?, onClose: () -> Unit,
    action: suspend (name: String) -> CommunityResult,
) {
    val syncState by mazzo.syncState.collectAsState()
    val actions = rememberCommunityActions()
    var name by rememberSaveable { mutableStateOf(current) }
    Question(
        title = stringResource(title),
        onCancel = onClose,
        content = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                CommunityProblem(actions.result, syncState)
                MazzoTextField(name, onText = { name = it.take(LONGEST_NAME) }, label = stringResource(Res.string.community_name))
                if (notice != null) Text(stringResource(notice), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
    ) {
        DialogButton(stringResource(answer), isEnabled = name.isNotBlank() && !actions.isBusy) {
            actions.run(onDone = onClose) { action(name) }
        }
    }
}

/**
 * Looks up which Community has the [code] and, once it knows, says what its members will see of the player and lets them ask to
 * join. It fits over any screen, and nothing is sent without a tap.
 */
@Composable
fun JoinCommunityDialog(mazzo: Mazzo, code: String, onClose: () -> Unit, onSent: () -> Unit = {}) {
    val scope = rememberCoroutineScope()
    val syncState by mazzo.syncState.collectAsState()
    val actions = rememberCommunityActions()
    var search by remember(code) { mutableStateOf<CommunitySearch?>(null) }
    LaunchedEffect(code) { search = mazzo.findCommunity(code) }

    val found = search ?: return
    val community = found as? FoundCommunity
    var isReporting by rememberSaveable { mutableStateOf(false) }
    if (isReporting && community != null) {
        return ReportCommunityDialog(mazzo, community.id, community.name, onClose = { isReporting = false })
    }
    val canAsk = community != null && !community.isMember && !community.hasAsked
    Question(
        title = community?.let { shownCommunity(it.name) } ?: stringResource(Res.string.join_community),
        onCancel = onClose,
        content = {
            Column(Modifier.verticalScroll(rememberScrollState()).semantics { liveRegion = LiveRegionMode.Polite }) {
                CommunityProblem(actions.result, syncState)
                when (found) {
                    is FoundCommunity -> {
                        SecondaryText(membersText(found.members))
                        SecondaryText(
                            stringResource(
                                when {
                                    found.isMember -> Res.string.already_member
                                    found.hasAsked -> Res.string.asked_to_join
                                    else -> Res.string.community_notice
                                },
                            ),
                        )
                    }
                    CommunitySearch.Nobody -> CommunityProblem(CommunityResult.Nobody, syncState)
                    CommunitySearch.TooManyTries -> CommunityProblem(CommunityResult.TooManyTries, syncState)
                    CommunitySearch.Unreachable -> CommunityProblem(CommunityResult.Failed, syncState)
                }
            }
        },
        cancelText = stringResource(if (canAsk) Res.string.cancel else Res.string.close),
    ) {
        if (canAsk) {
            DialogButton(stringResource(Res.string.ask_to_join), isEnabled = !actions.isBusy) {
                actions.run(
                    onDone = {
                        search = community.copy(hasAsked = true)
                        onSent()
                    },
                ) { mazzo.askToJoin(code) }
            }
        } else if (found == CommunitySearch.Unreachable && syncState != SyncState.Expired) {
            DialogButton(stringResource(Res.string.try_again)) { scope.launch { search = mazzo.findCommunity(code) } }
        }
        if (community != null) DialogButton(stringResource(Res.string.report)) { isReporting = true }
    }
}

/** What happens to the [community] once [player] is not in it, or null if they are not its Owner. */
@Composable
fun ownerChange(community: Community, player: String?): String? {
    if (community.roleOf(player) != CommunityRole.Owner) return null
    val next = community.nextOwner ?: return stringResource(Res.string.community_ends, shownCommunity(community.name))
    return stringResource(Res.string.community_passes_on, shownName(next.name), shownCommunity(community.name))
}

@Composable
private fun membersText(members: Int) = pluralStringResource(Res.plurals.community_members, members, members)

/** Does what needs a connection, one thing at a time, and remembers how the last one went. */
class CommunityActions(private val scope: CoroutineScope) {
    var isBusy by mutableStateOf(false)
        private set

    /** Null until the first one ends, and while there is another one. */
    var result by mutableStateOf<CommunityResult?>(null)
        private set

    fun run(onDone: () -> Unit = {}, action: suspend () -> CommunityResult) {
        isBusy = true
        result = null
        scope.launch {
            val answer = action()
            result = answer
            isBusy = false
            if (answer == CommunityResult.Done) onDone()
        }
    }
}

@Composable
fun rememberCommunityActions(): CommunityActions {
    val scope = rememberCoroutineScope()
    return remember(scope) { CommunityActions(scope) }
}

/** Says why the last action did not work, if it did not. */
@Composable
fun CommunityProblem(result: CommunityResult?, state: SyncState?) {
    val text = when (result) {
        CommunityResult.Done, null -> return
        CommunityResult.Nobody -> Res.string.nobody_with_community_code
        CommunityResult.TooManyTries -> Res.string.too_many_codes
        CommunityResult.TooMany -> Res.string.too_many_communities
        CommunityResult.Full -> Res.string.community_full
        CommunityResult.Changed -> Res.string.community_changed
        CommunityResult.NameNotAllowed -> Res.string.name_not_allowed
        CommunityResult.Failed -> if (state == SyncState.Expired) Res.string.account_expired else Res.string.communities_failed
    }
    Problem(stringResource(text))
}
