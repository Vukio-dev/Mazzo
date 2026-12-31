package com.vukio.mazzo

import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/** The accounts, Collections, Decks, Friends, Communities, Trades, prices and Notices. Without an answer, every call fails. */
interface Server {
    suspend fun signIn(token: GoogleToken): SignedIn

    /**
     * Sends pushes for [player] to the [phone] from now on, and no longer to who had it before. Each one brings [signIn]
     * back. Fails as [sync] does.
     */
    suspend fun registerPhone(player: String, phone: String, signIn: String)

    /** Sends no more pushes to the phone that registered with [signIn]. Fails as [sync] does. */
    suspend fun removePhone(player: String, signIn: String)

    /**
     * The version of the terms of use that [player] has yet to accept, or null if there is none. Until they do, everything
     * else for a player fails with [TermsNotAccepted] and stores nothing, except deleting the account. Fails as [sync] does.
     */
    suspend fun missingTerms(player: String): Int?

    /** Accepts that [version] of the terms, unless another one is required by now. Fails as [sync] does. */
    suspend fun acceptTerms(player: String, version: Int)

    /** Whether the account of [player] still exists, which needs no session. Without an answer, it fails. */
    suspend fun accountExists(player: String): Boolean

    /** Forgets the session on this phone. */
    suspend fun signOut()

    suspend fun changeName(player: String, name: String)

    /** Deletes the account of [player] with everything in it, for good. Fails as [sync] does. */
    suspend fun deleteAccount(player: String)

    /**
     * Counts the [changes], [marks] and [decks] not counted before and returns what changed after the version [since]. Each of the
     * [trades] waits for the Friend to accept it, or is rejected if they are not Friends. If [isJoining], these are all the
     * Copies and Decks on a phone that is not part of the account yet, and an account with any of either refuses them. The [marks] never count for that.
     *
     * Fails with [SessionExpired] if [player] is not the one signed in.
     */
    suspend fun sync(
        player: String,
        changes: List<PendingChange>,
        marks: List<PendingMark>,
        decks: List<DeckVersion>,
        trades: List<NewTrade>,
        since: Long,
        isJoining: Boolean,
        /** Counted like the [changes], for what is on the way. */
        onTheWay: List<PendingChange> = emptyList(),
    ): Download

    /**
     * Proposes a [trade], which waits for the Friend to answer it. Proposing it again with the same id is not an error. Fails
     * as [sync] does, and never says [ProposeResult.Failed].
     */
    suspend fun proposeTrade(player: String, trade: NewTrade): ProposeResult

    /**
     * Puts [copies] in the place of those of a [trade] where it is the player's turn, which passes the turn. It says
     * [ProposeResult.Changed] if it did not wait any more or has another [version], unless it was changed so before. Fails as
     * [sync] does, and never says [ProposeResult.Failed].
     */
    suspend fun changeTrade(player: String, trade: String, version: Int, copies: List<NewTradeCopies>): ProposeResult

    /**
     * What is wrong by now with the Copies in a [trade] that waits for the player, or null if it does not wait any more or has another
     * [version]. Fails as [sync] does.
     */
    suspend fun checkTrade(player: String, trade: String, version: Int): List<DownloadedProblem>?

    /**
     * Makes a proposed [trade] that waits for the player Agreed, and it goes on waiting for them. False if it did not wait any more or
     * has another [version], unless it was Agreed before. Fails as [sync] does.
     */
    suspend fun agreeTrade(player: String, trade: String, version: Int): Boolean

    /**
     * Accepts a [trade] that waits for the player, which changes both Collections, or declines it. False if it did not wait
     * any more or has another [version], unless it already had this answer. Fails as [sync] does.
     */
    suspend fun answerTrade(player: String, trade: String, version: Int, isAccepting: Boolean): Boolean

    /**
     * Removes for both a [trade] where it is the Friend's turn: a pending one, or one that they declined if [isDeclined].
     * False if it was in another state or has another [version], unless it was removed before. Fails as [sync] does.
     */
    suspend fun removeTrade(player: String, trade: String, version: Int, isDeclined: Boolean): Boolean

    /**
     * Asks the Friend to undo an accepted [trade], or undoes it if they had asked too. False if they are no longer Friends.
     * Fails as [sync] does.
     */
    suspend fun requestUndo(player: String, trade: String): Boolean

    /** Withdraws the request of the player to undo a [trade]. False if the Friend had answered it. Fails as [sync] does. */
    suspend fun withdrawUndo(player: String, trade: String): Boolean

    /**
     * Accepts the Friend's request to undo a [trade], which changes both Collections, or declines it. False if it did not
     * wait any more, unless it already had this answer. Fails as [sync] does.
     */
    suspend fun answerUndo(player: String, trade: String, isAccepting: Boolean): Boolean

    /**
     * Deletes an undone [trade] from the history of the player, and not from that of the other one. False if it was not undone.
     * Fails as [sync] does.
     */
    suspend fun deleteUndoneTrade(player: String, trade: String): Boolean

    /** What each of the [cards] costs, in cents of euro, by number and without those that have no price. Needs no account. */
    suspend fun prices(cards: Set<String>): Map<String, Int>

    /** The Notices that did not end, also those for older versions, and the latest version. Needs no account. */
    suspend fun notices(): Notices

    /** Everything about Friends fails with [SessionExpired] as [sync] does, and what changes something returns this too. */
    suspend fun friends(player: String): Friends

    /** Who has that [code], or null if nobody does. Fails with [TooManyTries] after too many that nobody has. */
    suspend fun findPlayer(player: String, code: String): CodeOwner?

    /** Asks the other player with that [code], who becomes a Friend if they had asked too. Null if there is none. Fails as [findPlayer] does. */
    suspend fun requestFriend(player: String, code: String): Friends?

    /** The same without a code, to the [other] member of a Community of the player. Null if they share none any more. */
    suspend fun requestMember(player: String, other: String): Friends?

    suspend fun acceptRequest(player: String, sender: String): Friends

    suspend fun declineRequest(player: String, sender: String): Friends

    suspend fun cancelRequest(player: String, receiver: String): Friends

    /** The [friend] is not told, and becoming Friends again takes a new request. */
    suspend fun endFriendship(player: String, friend: String): Friends

    /**
     * From now on neither of the two sees, finds or sends anything to the other. It also ends their friendship, or removes the
     * requests between them. The [other] one is not told.
     */
    suspend fun blockPlayer(player: String, other: String): Friends

    /** Restores nothing of what blocking removed. */
    suspend fun unblockPlayer(player: String, other: String): Friends

    /** Tells the maintainer that the [other] player goes against the terms of use. Never says [ReportResult.Failed]. */
    suspend fun reportPlayer(player: String, other: String, reason: ReportReason, text: String): ReportResult

    /** As [reportPlayer], with a [ReportReason.ofCommunity]. The player does not have to be in it. */
    suspend fun reportCommunity(player: String, community: String, reason: ReportReason, text: String): ReportResult

    /** What came of the Reports of [player], without those seen. Fails as [sync] does. */
    suspend fun reportOutcomes(player: String): List<ReportOutcome>

    /** The [player] has seen those outcomes. Fails as [sync] does. */
    suspend fun seeReportOutcomes(player: String, ids: Set<Long>)

    /** Gives the player another code. The one before stops working. */
    suspend fun replaceCode(player: String): Friends

    /**
     * Every current Friend, with the quantities that changed after the version in [versions], which has the last one
     * downloaded of each Friend, by id. Those that are not there come whole.
     */
    suspend fun friendCollections(player: String, versions: Map<String, Long>): List<DownloadedFriend>

    /** Of the other members and of those who ask to join there is only the id, the name and the role. Fails as [sync] does. */
    suspend fun communities(player: String): Communities

    /**
     * What each of the other members of the player's Communities offers, unless nothing of theirs changed after the version in
     * [versions], which has the last one downloaded of each, by id. Without the Friends, whose Collections the player has, and
     * those who may not see one another. Fails as [sync] does.
     */
    suspend fun spares(player: String, versions: Map<String, Long>): List<DownloadedMember>

    /** The Community with that [code], or null if there is none. Fails as [findPlayer] does. */
    suspend fun findCommunity(player: String, code: String): FoundCommunity?

    /** Makes the player its Owner. [CommunityResult.Done] or [CommunityResult.TooMany]. Fails as [sync] does. */
    suspend fun createCommunity(player: String, id: String, name: String): CommunityResult

    /**
     * Asks to join the Community with that [code]. As [createCommunity], and null if there is none. Doing it again, or being in
     * it already, is not an error. Fails as [findPlayer] does.
     */
    suspend fun askToJoin(player: String, code: String): CommunityResult?

    suspend fun cancelJoinRequest(player: String, community: String)

    /**
     * Lets the [other] player in, or not. [CommunityResult.Full] if nobody else fits, or [CommunityResult.Changed] if there is no
     * such request for the player to answer, unless it already had this answer. Fails as [sync] does.
     */
    suspend fun answerJoinRequest(player: String, community: String, other: String, isAccepting: Boolean): CommunityResult

    /**
     * The role of Owner passes to the Admin who joined first or else to the member who did, and the Community goes with its last
     * member. Fails as [sync] does.
     */
    suspend fun leaveCommunity(player: String, community: String)

    // What only the Owner and the Admins can do. [CommunityResult.Done], also if it was so already, or [CommunityResult.Changed]
    // if the player may not do it, or no longer. They fail as [sync] does.

    /** Never the Owner. */
    suspend fun expelMember(player: String, community: String, other: String): CommunityResult

    /** Makes the [other] member an Admin, or no longer one. Never the Owner. */
    suspend fun setAdmin(player: String, community: String, other: String, isAdmin: Boolean): CommunityResult

    suspend fun renameCommunity(player: String, community: String, name: String): CommunityResult

    /** The code before stops working. */
    suspend fun replaceCommunityCode(player: String, community: String): CommunityResult

    /** Only for its Owner. */
    suspend fun deleteCommunity(player: String, community: String): CommunityResult
}

/** What Google gives to prove who the player is, with the [nonce] that it was asked for. */
data class GoogleToken(val idToken: String, val nonce: String)

/** The [player] is Mazzo's own id. */
data class SignedIn(val player: String, val googleName: String?)

@Serializable
data class Download(
    val refused: Boolean,
    val name: String?,
    /** Whether the maintainer removed the name and the player has not chosen another. */
    val isNameRemoved: Boolean,
    /** Why the player is Suspended, or null. */
    val suspension: String?,
    val version: Long,
    val owned: List<OwnedPrinting>,
    val onTheWay: List<PrintingOnTheWay>,
    val kept: List<DownloadedMark>,
    val decks: List<DownloadedDeck>,
    val trades: List<DownloadedTrade>,
    /** The ids of the Trades that the player does not see any more. */
    val removed: List<String>,
    /** The ids of the Trades sent that were not recorded. */
    val rejected: List<String>,
)

/** Whether a Printing is Kept, after a change. */
@Serializable
data class DownloadedMark(val language: String, val printing: String, val isKept: Boolean) {
    val identity get() = PrintingId(language, printing)
}

/** The last version of a [deck], or null if it was deleted. */
@Serializable
data class DownloadedDeck(val deck: String, val content: DeckContent?)

/** A Friend and what changed in their Collection up to [version]. */
@Serializable
data class DownloadedFriend(
    val player: String,
    val name: String,
    val version: Long,
    val owned: List<OwnedPrinting>,
    val kept: List<DownloadedMark>,
    /** Whether they accepted the terms of use, without which they can answer no Trade. */
    val hasAcceptedTerms: Boolean,
    /** Every Card that they own and use in a Deck, or null if nothing of theirs changed. */
    val inDecks: List<DownloadedCardInDecks>?,
)

/** How many Copies of a [card] a Friend can give without leaving any of their Decks short. */
@Serializable
data class DownloadedCardInDecks(val card: String, val canGive: Int)

/** A member of a Community of the player and what they offer up to [version], or null if nothing of theirs changed. */
@Serializable
data class DownloadedMember(val player: String, val version: Long, val spares: List<DownloadedSpares>?)

/** How many Copies of its Card a member [offered] in total, of any Printing, and the [most] that can be of this one. */
@Serializable
data class DownloadedSpares(val language: String, val printing: String, val offered: Int, val most: Int)

/** The server does nothing for the player until they do something, as [state] says. */
sealed class PlayerNeeded(val state: SyncState, message: String) : Exception(message)

class SessionExpired : PlayerNeeded(SyncState.Expired, "The session expired")

/** What the server answers with a session that is still valid. Without one, [Server.accountExists] tells. */
class AccountDeleted : PlayerNeeded(SyncState.Expired, "The account was deleted")

class TermsNotAccepted : PlayerNeeded(SyncState.TermsMissing, "The player has to accept the terms of use")

/** The server answers no code for a while, not even one that somebody has. */
class TooManyTries : Exception("Too many failed tries of a code")

/** The server refuses a name that could pass for empty, or for another one. */
class NameNotAllowed : Exception("The name is not allowed")

enum class NameResult { Done, NotAllowed, Failed }

enum class SignInResult { Done, Cancelled, Failed, OtherAccount }

/** How the last sync went. [Refused] is when both this phone and the account had data, so the player has to choose. */
enum class SyncState { Synced, Unreachable, Expired, Refused, TermsMissing }

/** Whether nothing syncs until the player signs in again, accepts the terms, or chooses what to keep to finish signing in. */
internal val SyncState?.needsPlayer get() =
    this == SyncState.Expired || this == SyncState.Refused || this == SyncState.TermsMissing

/** What there is in each place when the player has to choose what to keep. */
data class JoinChoice(val phone: Amounts, val account: Amounts)

data class Amounts(val copies: Int, val decks: Int)

/** Each time that there is a connection again. Starting with one is not. */
internal fun Flow<Connection>.returns() = map { it != Connection.None }.distinctUntilChanged().dropWhile { it }.filter { it }

/** Keeps the Collection, the Decks and the Trades on this phone and those in the account the same, and brings the Friends' Collections and the Communities. */
internal class Sync(
    private val database: MazzoDatabase,
    private val scope: CoroutineScope,
    private val server: Server,
    /** Starting with how it is now. */
    private val connection: Flow<Connection>,
    private val clock: Clock,
    private val notifications: Notifications?,
    /** After each sync that worked. */
    private val onSynced: () -> Unit,
) {
    private val dao = database.sync()

    /** Null also once it is known to be deleted. */
    val account = dao.account().map { it.unlessDeleted() }.stateIn(scope, SharingStarted.Eagerly, null)

    /** Whether the account was deleted on another phone and the player has yet to say what stays on this one. */
    val isAccountDeleted = dao.account().map { it?.stage == Stage.Deleted }.stateIn(scope, SharingStarted.Eagerly, false)

    /** Null until the first sync since the app started. */
    val state = MutableStateFlow<SyncState?>(null)

    /** What the account had when it last refused what is on the phone. */
    private val inAccount = MutableStateFlow(Amounts(0, 0))

    /** Null unless the player has to choose. */
    val joinChoice = combine(state, inAccount, dao.owned(), dao.onTheWay(), dao.decks()) { state, inAccount, owned, onTheWay, decks ->
        val copies = owned.sumOf { it.quantity } + onTheWay.sumOf { it.quantity }
        if (state == SyncState.Refused) JoinChoice(Amounts(copies, decks.size), inAccount) else null
    }.stateIn(scope, SharingStarted.Eagerly, null)

    /** The player known to have accepted the terms that the server requires, which this asks once each time the app starts. */
    private var acceptedBy: String? = null

    private val missingTerms = MutableStateFlow<Int?>(null)

    /** The version of the terms that the player has to accept, or null if there is none or no connection to ask. */
    val termsToAccept = combine(state, missingTerms) { state, version -> version.takeIf { state == SyncState.TermsMissing } }
        .stateIn(scope, SharingStarted.Eagerly, null)

    /** Whether it is known, as far as it can be, that the player has no terms to accept. */
    val hasNoTermsPending = combine(dao.account(), state) { account, state ->
        account == null || state != null && state != SyncState.TermsMissing
    }

    /** Another value after each change by the player. Null when none is pending. */
    private val pending = combine(dao.lastPending(), dao.pendingMarks(), dao.pendingDecks(), dao.unsentTrades()) { last, marks, decks, trades ->
        if (last == null && marks.isEmpty() && decks.isEmpty() && trades.isEmpty()) null else listOf(last, marks, decks, trades)
    }

    /** Whether the account may lack a change made on this phone. */
    val hasUnsyncedChanges = pending.map { it != null }.stateIn(scope, SharingStarted.Eagerly, false)

    /** Whether the player is looking at the app. */
    val isInFront = MutableStateFlow(false)

    private val syncing = Mutex()

    init {
        scope.launch {
            isInFront.collectLatest { isInFront ->
                if (!isInFront) return@collectLatest
                // Apart, so that leaving the app does not interrupt it.
                scope.launch { sync() }
                connection.returns().collect { scope.launch { sync() } }
            }
        }
        scope.launch {
            // Mazzo goes on working, and the terms wait for the next sync.
            connection.filter { it == Connection.None }.collect {
                state.update { if (it == SyncState.TermsMissing) SyncState.Unreachable else it }
            }
        }
        scope.launch {
            pending.distinctUntilChanged().collectLatest { last ->
                if (last == null) return@collectLatest
                // So that several taps in a row travel together.
                delay(1.seconds)
                scope.launch {
                    // Another sync may have taken them while this one waited.
                    syncing.withLock { if (pending.first() != null) exchange() }
                }
            }
        }
    }

    /** Sends the pending changes and downloads what other phones and the Friends changed. Without an account it does nothing. */
    suspend fun sync() = syncing.withLock { exchange() }

    private suspend fun exchange() {
        // Until the player chooses, so that nothing changes under the question.
        if (state.value == SyncState.Refused) return
        val account = dao.readAccount().unlessDeleted() ?: return
        val player = account.player
        state.value = try {
            // Before reading what to send, which would already make this phone part of the account.
            checkTerms(player)
            val sent = dao.startSync() ?: return
            val account = sent.account
            val download = server.sync(
                account.player, sent.changes, sent.marks, sent.decks, sent.trades, account.version,
                isJoining = account.stage == Stage.Joining, onTheWay = sent.onTheWay,
            )
            if (download.refused) {
                // Without changes it only reads. Before finishing, so that if it fails the changes still count as not sent.
                val all = server.sync(account.player, emptyList(), emptyList(), emptyList(), emptyList(), since = 0, isJoining = false)
                val copies = all.owned.sumOf { it.quantity } + all.onTheWay.sumOf { it.quantity }
                inAccount.value = Amounts(copies, all.decks.count { it.content != null })
            }
            dao.finishSync(sent, download)
            if (download.refused) {
                SyncState.Refused
            } else {
                dao.saveFriends(server.friendCollections(account.player, dao.friendVersions()), clock.now().toEpochMilliseconds())
                if (download.suspension != null) {
                    // They are hidden from a Suspended player, who is still in them.
                    dao.forgetCommunities()
                } else {
                    val communities = server.communities(account.player)
                    val members = if (communities.communities.isEmpty()) emptyList() else server.spares(account.player, dao.memberVersions())
                    dao.saveCommunities(account.player, communities)
                    dao.saveSpares(members, clock.now().toEpochMilliseconds())
                }
                onSynced()
                SyncState.Synced
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: PlayerNeeded) {
            if (isDeleted(player, e)) return forgetDeleted(account)
            if (e is TermsNotAccepted) askForNewTerms()
            e.state
        } catch (_: Exception) {
            // A paused or broken server too. The changes wait for the next sync.
            SyncState.Unreachable
        }
    }

    private suspend fun isDeleted(player: String, reason: PlayerNeeded) =
        reason is AccountDeleted || reason is SessionExpired && !exists(player)

    /** True without an answer, which concludes nothing. */
    private suspend fun exists(player: String) = try {
        server.accountExists(player)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        true
    }

    /** Removes at once what comes from other players, and leaves the rest until the player answers. */
    private suspend fun forgetDeleted(account: Account) = withContext(NonCancellable) {
        dao.markDeleted()
        leave(account)
    }

    /** What the player chose after the account was deleted. */
    suspend fun closeDeletedAccount(isKeeping: Boolean) = syncing.withLock {
        if (dao.readAccount()?.stage != Stage.Deleted) return@withLock
        if (!isKeeping) {
            dao.clearData()
            dao.clearTray()
        }
        // The account is not joined any more, so this keeps what is left.
        dao.leaveAccount()
    }

    private fun Account?.unlessDeleted() = this?.takeIf { it.stage != Stage.Deleted }

    /** Fails with [TermsNotAccepted] if [player] has terms to accept, so that nothing of theirs leaves the phone before. */
    private suspend fun checkTerms(player: String) {
        if (acceptedBy == player) return
        missingTerms.value = server.missingTerms(player)
        if (missingTerms.value != null) throw TermsNotAccepted()
        acceptedBy = player
    }

    /** The server refused a player who had accepted the terms, so there are new ones. The next sync brings which. */
    private fun askForNewTerms() {
        if (acceptedBy == null) return
        acceptedBy = null
        scope.launch { sync() }
    }

    /** Accepts [termsToAccept] and syncs. If it fails, that sync finds out why. */
    suspend fun acceptTerms() = syncing.withLock {
        val player = dao.readAccount()?.player ?: return@withLock
        val version = termsToAccept.value ?: return@withLock
        try {
            server.acceptTerms(player, version)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Still missing, so nothing is sent below.
        }
        exchange()
    }

    /** Sends a proposal, and downloads it or what does not let it be. It needs a connection. */
    suspend fun propose(trade: NewTrade): ProposeResult = syncing.withLock {
        ask(ifFailed = ProposeResult.Failed) { player -> server.proposeTrade(player, trade).also { exchange() } }
    }

    /** Does the [action] in a Community, [leaving] one or none, and downloads what that changed. It needs a connection. */
    suspend fun changeCommunities(
        leaving: Community? = null, action: suspend Server.(player: String) -> CommunityResult,
    ): CommunityResult = syncing.withLock {
        ask(ifFailed = CommunityResult.Failed) { player ->
            // Before, because the answer may be lost.
            if (leaving != null) dao.markLeaving(leaving.id)
            try {
                server.action(player).also { exchange() }
            } catch (_: TooManyTries) {
                CommunityResult.TooManyTries
            } catch (_: NameNotAllowed) {
                CommunityResult.NameNotAllowed
            }
        }
    }

    /** Sends the [copies] that a [trade] has from now on, as [propose] does. */
    suspend fun change(trade: Trade, copies: List<NewTradeCopies>): ProposeResult = syncing.withLock {
        ask(ifFailed = ProposeResult.Failed) { player -> server.changeTrade(player, trade.id, trade.version, copies).also { exchange() } }
    }

    /** Asks what is wrong by now with the Copies in a [trade] that waits for the player, as they saw it. It needs a connection. */
    suspend fun check(trade: Trade): TradeCheck = syncing.withLock {
        if (!sendPending()) return TradeCheck(AnswerResult.Failed)
        ask(ifFailed = TradeCheck(AnswerResult.Failed)) { player ->
            val found = server.checkTrade(player, trade.id, trade.version)
            if (found == null) {
                exchange()
                return@ask TradeCheck(if (isGone(trade)) AnswerResult.Cancelled else AnswerResult.Changed)
            }
            TradeCheck(AnswerResult.Done, found.mapNotNull { problem ->
                (if (problem.isGiven) trade.given else trade.received)
                    .find { it.printing.identity == PrintingId(problem.language, problem.printing) }
                    ?.let { CopiesProblem(it, problem.isGiven, problem.lacksCopies, problem.isKept) }
            })
        }
    }

    /** Syncs until the account has all that is on the phone. False if it could not. */
    private suspend fun sendPending(): Boolean {
        do {
            exchange()
            if (state.value != SyncState.Synced) return false
            // The player may have changed something while the rest was on its way.
        } while (pending.first() != null)
        return true
    }

    /** Does the [action] on a [trade], as the player saw it, and downloads what that changed. It needs a connection. */
    suspend fun act(trade: Trade, action: TradeAction): AnswerResult = syncing.withLock {
        // Asking to undo may accept too.
        if (action == TradeAction.Accept || action == TradeAction.AcceptUndo || action == TradeAction.AskUndo) {
            // Otherwise a Copy added just before would arrive after the giver had stopped at 0, and count twice.
            if (!sendPending()) return AnswerResult.Failed
        }
        ask(ifFailed = AnswerResult.Failed) { player ->
            val isDone = when (action) {
                TradeAction.Accept -> server.answerTrade(player, trade.id, trade.version, isAccepting = true)
                TradeAction.Agree -> server.agreeTrade(player, trade.id, trade.version)
                TradeAction.Decline -> server.answerTrade(player, trade.id, trade.version, isAccepting = false)
                TradeAction.Cancel -> server.removeTrade(player, trade.id, trade.version, isDeclined = false)
                TradeAction.Delete -> server.removeTrade(player, trade.id, trade.version, isDeclined = true)
                TradeAction.AskUndo -> server.requestUndo(player, trade.id)
                TradeAction.WithdrawUndo -> server.withdrawUndo(player, trade.id)
                TradeAction.AcceptUndo -> server.answerUndo(player, trade.id, isAccepting = true)
                TradeAction.DeclineUndo -> server.answerUndo(player, trade.id, isAccepting = false)
                TradeAction.DeleteUndone -> server.deleteUndoneTrade(player, trade.id)
            }
            exchange()
            when {
                isDone -> AnswerResult.Done
                action.needsCheck && isGone(trade) -> AnswerResult.Cancelled
                else -> AnswerResult.Changed
            }
        }
    }

    private suspend fun isGone(trade: Trade) = database.trades().readTrades().none { it.trade.id == trade.id }

    /** What the server answers to [action], or [ifFailed] without an account, a connection or an answer. */
    private suspend fun <T> ask(ifFailed: T, action: suspend (player: String) -> T): T {
        val player = account.value?.player ?: return ifFailed
        return try {
            action(player)
        } catch (e: CancellationException) {
            throw e
        } catch (e: PlayerNeeded) {
            stop(player, e)
            ifFailed
        } catch (_: Exception) {
            ifFailed
        }
    }

    /** Never during a sign-out, which it would undo. */
    suspend fun signIn(token: GoogleToken): SignInResult = syncing.withLock {
        val (player, googleName) = try {
            server.signIn(token)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return SignInResult.Failed
        }
        val before = dao.signIn(Account(player, googleName))
        if (before != player) {
            server.signOut()
            val account = dao.readAccount()
            if (account == null || exists(before)) return SignInResult.OtherAccount
            forgetDeleted(account)
            return SignInResult.Cancelled
        }
        exchange()
        SignInResult.Done
    }

    /** What the player chose when both places had data: to add what is on the phone to the account, or to delete it. */
    suspend fun join(isAdding: Boolean) = syncing.withLock {
        if (!dao.join(isAdding)) return@withLock
        state.value = null
        exchange()
    }

    /** Sends the pushes for the account to the [phone] from now on. */
    suspend fun registerPhone(phone: String) = ifAccepted { server.registerPhone(it.player, phone, it.signIn) }

    /** Sends no more pushes for the account to this phone. */
    suspend fun removePhone() = ifAccepted { server.removePhone(it.player, it.signIn) }

    /** Whether there is an account whose player accepted the terms. False without a connection to know. */
    suspend fun hasAcceptedTerms(): Boolean {
        var hasAccepted = false
        ifAccepted { hasAccepted = true }
        return hasAccepted
    }

    /**
     * Does the [action] for a player who accepted the terms. Never during a sign-in or a sign-out, so that the phone is never
     * left to the account before.
     */
    private suspend fun ifAccepted(action: suspend (Account) -> Unit) = syncing.withLock {
        val account = dao.readAccount().unlessDeleted() ?: return@withLock
        try {
            checkTerms(account.player)
            action(account)
        } catch (e: CancellationException) {
            throw e
        } catch (e: PlayerNeeded) {
            stop(account.player, e)
        } catch (_: Exception) {
            // It tries again when the app opens.
        }
    }

    /** Those that the player has not seen, as Mazzo found them when it last opened. */
    val reportOutcomes = MutableStateFlow(emptyList<ReportOutcome>())

    // shortcut: closed without a connection, an outcome shows again if the app closes before the next one. Store it if that matters.
    private var seenOutcomes = emptySet<Long>()

    suspend fun downloadReportOutcomes() = ifAccepted {
        if (seenOutcomes.isNotEmpty()) server.seeReportOutcomes(it.player, seenOutcomes)
        reportOutcomes.value = server.reportOutcomes(it.player)
    }

    suspend fun closeReportOutcomes() {
        seenOutcomes = seenOutcomes + reportOutcomes.value.map { it.id }
        reportOutcomes.value = emptyList()
        ifAccepted { server.seeReportOutcomes(it.player, seenOutcomes) }
    }

    /** Another call found the [reason] why the server does nothing for [player]. */
    fun stop(player: String, reason: PlayerNeeded) {
        if (account.value?.player != player) return
        state.update { if (it == SyncState.Refused) it else reason.state }
        // The next sync finds out whether the account was deleted.
        if (reason is TermsNotAccepted) askForNewTerms() else scope.launch { sync() }
    }

    /** Undoes a sign-in to an account that refused what is on the phone, or whose terms the player does not accept. */
    suspend fun cancelSignIn() = syncing.withLock {
        val account = dao.readAccount() ?: return@withLock
        if (account.stage == Stage.Joined) return@withLock
        dao.leaveAccount()
        leave(account)
    }

    /** Ends the session of the [account] that is no longer on the phone, and its notifications. */
    private suspend fun leave(account: Account?) {
        state.value = null
        acceptedBy = null
        reportOutcomes.value = emptyList()
        if (account != null && notifications != null) {
            notifications.clear(PushKind.entries.toSet())
            try {
                server.removePhone(account.player, account.signIn)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The server goes on sending, and the phone discards what arrives.
            }
            notifications.unregister()
        }
        server.signOut()
    }

    /**
     * Signs out, and removes the player's data from the phone, unless it never became part of the account. Never during a
     * sync, whose answer could bring some back. Cancelling works while it waits for one, and not later.
     */
    suspend fun signOut() = syncing.withLock {
        withContext(NonCancellable) {
            val account = dao.readAccount()
            // First, because the rest may wait for a connection.
            dao.leaveAccount()
            leave(account)
        }
    }

    /**
     * Deletes the account, and then the player's data from the phone, unless it never became part of the account. False if it
     * failed, because it needs a connection.
     */
    suspend fun deleteAccount(): Boolean = syncing.withLock {
        val account = dao.readAccount() ?: return false
        try {
            server.deleteAccount(account.player)
        } catch (e: CancellationException) {
            throw e
        } catch (e: PlayerNeeded) {
            stop(account.player, e)
            return false
        } catch (_: Exception) {
            return false
        }
        dao.leaveAccount()
        leave(account)
        true
    }

    /** Needs a connection. */
    suspend fun changeName(name: String): NameResult = syncing.withLock {
        // Never during a sync, whose answer could bring the old name back.
        ask(ifFailed = NameResult.Failed) { player ->
            try {
                server.changeName(player, name.trim())
                dao.saveName(name.trim())
                NameResult.Done
            } catch (_: NameNotAllowed) {
                NameResult.NotAllowed
            }
        }
    }
}
