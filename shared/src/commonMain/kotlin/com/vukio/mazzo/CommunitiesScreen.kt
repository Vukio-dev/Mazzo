package com.vukio.mazzo

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import com.vukio.mazzo.resources.already_member
import com.vukio.mazzo.resources.ask_to_join
import com.vukio.mazzo.resources.asked_to_join
import com.vukio.mazzo.resources.cancel
import com.vukio.mazzo.resources.cancel_request
import com.vukio.mazzo.resources.close
import com.vukio.mazzo.resources.communities_failed
import com.vukio.mazzo.resources.community_code
import com.vukio.mazzo.resources.community_ends
import com.vukio.mazzo.resources.community_full
import com.vukio.mazzo.resources.community_members
import com.vukio.mazzo.resources.community_name
import com.vukio.mazzo.resources.community_notice
import com.vukio.mazzo.resources.community_passes_on
import com.vukio.mazzo.resources.create
import com.vukio.mazzo.resources.create_community
import com.vukio.mazzo.resources.create_community_explained
import com.vukio.mazzo.resources.decline
import com.vukio.mazzo.resources.find_community
import com.vukio.mazzo.resources.join_community
import com.vukio.mazzo.resources.join_community_explained
import com.vukio.mazzo.resources.join_request_changed
import com.vukio.mazzo.resources.leave_community
import com.vukio.mazzo.resources.leave_community_explained
import com.vukio.mazzo.resources.leave_community_title
import com.vukio.mazzo.resources.members
import com.vukio.mazzo.resources.no_communities
import com.vukio.mazzo.resources.nobody_with_community_code
import com.vukio.mazzo.resources.see_collection
import com.vukio.mazzo.resources.see_community
import com.vukio.mazzo.resources.see_spares
import com.vukio.mazzo.resources.share_community_text
import com.vukio.mazzo.resources.spares_offered
import com.vukio.mazzo.resources.too_many_codes
import com.vukio.mazzo.resources.too_many_communities
import com.vukio.mazzo.resources.try_again
import com.vukio.mazzo.resources.waiting_for_answer
import com.vukio.mazzo.resources.wants_to_join
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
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
    LaunchedEffect(mazzo) { mazzo.sync() }

    Column {
        // An expired session is above.
        if (syncState != SyncState.Expired) SyncNotice(syncState)
        CommunityProblem(actions.result, syncState)
        for (community in communities.communities) {
            for (from in community.requests) {
                CardRow(from.name, stringResource(Res.string.wants_to_join, community.name), avatar = { Avatar(from.player) }, below = {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for ((answer, isAccepting) in listOf(Res.string.accept to true, Res.string.decline to false)) {
                            RowButton(
                                stringResource(answer),
                                { actions.run { mazzo.answerJoinRequest(community, from, isAccepting) } }.takeIf { !actions.isBusy },
                            )
                        }
                    }
                }) {}
            }
        }
        for (community in communities.communities) {
            CardRow(
                community.name,
                details = membersText(community.members.size),
                onClickLabel = stringResource(Res.string.see_community),
                onClick = { mazzo.open(OpenCommunity(community.id)) },
            ) {}
        }
        for (community in communities.asked) {
            CardRow(community.name, stringResource(Res.string.waiting_for_answer)) {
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
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false),
        )
        MainButton(stringResource(Res.string.find_community), mainButtonPlace, isEnabled = code.isNotBlank() && finding == null) {
            finding = code
        }
    }
    if (isCreating) CreateCommunityDialog(mazzo, onClose = { isCreating = false })
    finding?.let { looked -> JoinCommunityDialog(mazzo, looked, onClose = { finding = null }, onSent = { code = "" }) }
}

/** A Community of the player: its code and its members, with how many Spares each one offers. */
@Composable
fun CommunityScreen(mazzo: Mazzo, id: String, padding: PaddingValues, onMessage: (String) -> Unit) {
    val communities by mazzo.communities.collectAsState()
    val community = communities?.communities?.find { it.id == id } ?: return
    val syncState by mazzo.syncState.collectAsState()
    val account by mazzo.account.collectAsState()
    val sparesOffered by mazzo.sparesOffered.collectAsState(emptyMap())
    val friends by mazzo.friendList.collectAsState()
    var isLeaving by rememberSaveable { mutableStateOf(false) }
    // Who takes over when the Owner leaves may have changed.
    LaunchedEffect(mazzo) { mazzo.sync() }
    Column(Modifier.padding(top = padding.calculateTopPadding())) {
        BackRow(
            mazzo::goBack, listOf(stringResource(Res.string.leave_community) to { isLeaving = true }),
            community.name, details = "", isScrolled = false,
        )
        Refreshable(isEnabled = true, mazzo::sync, Modifier) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = padding.withoutTop()) {
                item {
                    PageTitle(community.name)
                    SyncNotice(syncState)
                    CodeRow(
                        community.code,
                        details = stringResource(Res.string.community_code),
                        text = stringResource(Res.string.share_community_text, community.name, community.code),
                        onMessage,
                    )
                    SectionTitle(stringResource(Res.string.members))
                }
                items(community.members, key = { it.player }) { member ->
                    // Nobody knows what whoever blocked the player offers, or the other way round.
                    val spares = sparesOffered[member.player]
                    MovingRow {
                        CardRow(
                            member.name,
                            details = spares?.let { pluralStringResource(Res.plurals.spares_offered, it, it) },
                            avatar = { Avatar(member.player) },
                            onClickLabel = stringResource(
                                if (friends.any { it.player == member.player }) Res.string.see_collection else Res.string.see_spares,
                            ),
                            onClick = { mazzo.openMember(member) }.takeIf { spares != null && member.player != account?.player },
                        ) {}
                    }
                }
            }
        }
    }
    if (isLeaving) LeaveQuestion(mazzo, community, onClose = { isLeaving = false })
}

@Composable
private fun CreateCommunityDialog(mazzo: Mazzo, onClose: () -> Unit) {
    val syncState by mazzo.syncState.collectAsState()
    val actions = rememberCommunityActions()
    var name by rememberSaveable { mutableStateOf("") }
    Question(
        title = stringResource(Res.string.create_community),
        onCancel = onClose,
        content = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                CommunityProblem(actions.result, syncState)
                MazzoTextField(name, onText = { name = it.take(LONGEST_NAME) }, label = stringResource(Res.string.community_name))
                SecondaryText(stringResource(Res.string.community_notice))
            }
        },
    ) {
        DialogButton(stringResource(Res.string.create), isEnabled = name.isNotBlank() && !actions.isBusy) {
            actions.run(onDone = onClose) { mazzo.createCommunity(name) }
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
    val canAsk = community != null && !community.isMember && !community.hasAsked
    Question(
        title = community?.name ?: stringResource(Res.string.join_community),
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
    }
}

@Composable
private fun LeaveQuestion(mazzo: Mazzo, community: Community, onClose: () -> Unit) {
    val account by mazzo.account.collectAsState()
    val syncState by mazzo.syncState.collectAsState()
    val actions = rememberCommunityActions()
    Question(
        title = stringResource(Res.string.leave_community_title, community.name),
        onCancel = onClose,
        content = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                CommunityProblem(actions.result, syncState)
                ownerChange(community, account?.player)?.let { SecondaryText(it) }
                SecondaryText(stringResource(Res.string.leave_community_explained))
            }
        },
    ) {
        // Once it is done, the screen closes with the question.
        DialogButton(stringResource(Res.string.leave_community), isEnabled = !actions.isBusy, isDestructive = true) {
            actions.run { mazzo.leaveCommunity(community) }
        }
    }
}

/** What happens to the [community] once [player] is not in it, or null if they are not its Owner. */
@Composable
fun ownerChange(community: Community, player: String?): String? {
    if (community.roleOf(player) != CommunityRole.Owner) return null
    val next = community.nextOwner ?: return stringResource(Res.string.community_ends, community.name)
    return stringResource(Res.string.community_passes_on, next.name, community.name)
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
        CommunityResult.Changed -> Res.string.join_request_changed
        CommunityResult.Failed -> if (state == SyncState.Expired) Res.string.account_expired else Res.string.communities_failed
    }
    Problem(stringResource(text))
}
