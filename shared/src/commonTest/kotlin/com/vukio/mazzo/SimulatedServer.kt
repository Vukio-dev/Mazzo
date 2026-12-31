package com.vukio.mazzo

import kotlin.time.Clock
import kotlin.uuid.Uuid

/** For the tests that do not care about the id, which the dialog makes in the app. */
suspend fun Mazzo.createCommunity(name: String) = createCommunity(Uuid.random().toString(), name)

// Only the controls: what else `check_name` refuses or lets through, its server tests cover.
private fun checkName(name: String) {
    if (name.trim().any { it.isISOControl() }) throw NameNotAllowed()
}

/** Behaves like the functions in `supabase/migrations`, whose own tests cover the same cases, also those for 1.0.x. */
class SimulatedServer {
    private class Player(var code: String) {
        var name: String? = null
        var isNameRemoved = false

        /** Why they are Suspended, or null. */
        var suspension: String? = null
        var version = 0L
        val counted = mutableSetOf<String>()
        var failedTries = 0
        val owned = mutableMapOf<PrintingId, Pair<Int, Long>>()
        val kept = mutableMapOf<PrintingId, Pair<Boolean, Long>>()
        val onTheWay = mutableMapOf<PrintingId, Pair<Int, Long>>()
        val countedOnTheWay = mutableSetOf<String>()
        val decks = mutableMapOf<String, Pair<DeckContent?, Long>>()

        fun keptSince(version: Long) = kept.filterValues { it.second > version }.map { (id, row) -> DownloadedMark(id.language, id.id, row.first) }

        fun inDecks(): List<DownloadedCardInDecks> {
            val contents = decks.values.mapNotNull { it.first }
            return owned.filterValues { it.first > 0 }.entries.groupBy({ it.key.id.substringBefore('_') }, { it.value.first })
                .mapNotNull { (card, copies) ->
                    val used = contents.maxOfOrNull { deck -> deck.cards.filter { it.card == card }.sumOf { it.quantity } } ?: 0
                    DownloadedCardInDecks(card, maxOf(0, copies.sum() - used)).takeIf { used > 0 }
                }
        }

        fun spares(limits: Map<String, Int>) = owned.filterValues { it.first > 0 }.entries.groupBy { it.key.id.substringBefore('_') }
            .flatMap { (card, all) ->
                val limit = limits[card] ?: return@flatMap emptyList()
                val free = all.filter { kept[it.key]?.first != true }
                val offered = minOf(all.sumOf { it.value.first } - limit, free.sumOf { it.value.first })
                if (offered <= 0) emptyList()
                else free.map { (id, row) -> DownloadedSpares(id.language, id.id, offered, minOf(offered, row.first)) }
            }

        /** Moves what fits of the arrival from what is on the way to the Copies. [others] are the Copy changes sent with it. */
        fun arrive(arrival: PendingChange, others: List<PendingChange>, mostPrintings: Int) {
            val id = arrival.identity
            val coming = onTheWay[id]?.first ?: 0
            val moved = minOf(arrival.change, coming, 10_000 - (owned[id]?.first ?: 0))
            val rows = owned.keys + others.map { it.identity } + id
            if (moved <= 0 || id !in owned && rows.size > mostPrintings) return
            onTheWay[id] = coming - moved to version
            move(id, moved)
        }

        /** Returns how many Copies it took away. */
        fun move(printing: PrintingId, change: Int): Int {
            val before = owned[printing]?.first ?: 0
            val after = maxOf(0, before + change)
            owned[printing] = after to version
            return maxOf(0, before - after)
        }
    }

    private val players = mutableMapOf<String, Player>()

    /** Who asked whom. Two players who asked each other are Friends. */
    private val requests = mutableSetOf<Pair<String, String>>()

    /** Who blocked whom. */
    private val blocks = mutableSetOf<Pair<String, String>>()

    /** The [reported] is a player or a Community, by id. */
    private class Report(val id: Long, var reporter: String?, val reported: String, val name: String, val reason: ReportReason, val text: String) {
        /** Null until the maintainer reviews it. */
        var tookAction: Boolean? = null
        var isOutcomeSeen = false
    }

    private val reports = mutableListOf<Report>()

    private class RecordedTrade(
        val recorder: String,
        val friend: String,
        var names: Map<String, String>,
        /** When it was accepted, once a proposed one is. */
        var date: Long,
        val isProposed: Boolean,
        var versions: Map<String, Long>,
        /** As the recorder sees them. */
        var copies: List<DownloadedTradeCopies>,
    ) {
        var state = TradeState.Pending
        var undoneBy: String? = null
        var undoAskedBy: String? = null
        var isUndoDeclined = false

        /** Whether the two stopped being Friends, or sharing a Community, after they accepted it. */
        var isUndoEnded = false

        /** Gone for both. */
        var isRemoved = false

        /** Who deleted it from their history once undone. */
        val deletedBy = mutableSetOf<String>()

        /** The player whose move it is or, once it was answered, who answered. */
        var turn = friend

        /** Which version of its Copies it has. */
        var version = 1

        /** Whether whoever has the turn said "Sounds good". */
        var isAgreed = false

        /** What each giver kept when this version was written, by whether it is the recorder. */
        var wasKept = emptySet<Pair<Boolean, PrintingId>>()

        /** Those of the version before, as the recorder sees them. */
        var previous = emptyList<NewTradeCopies>()

        /** Whether [player] has the turn, or answered it. */
        fun isTurnOf(player: String) = turn == player

        fun undoSeenBy(player: String) = when {
            undoneBy != null -> if (undoneBy == player) Undo.ByPlayer else Undo.ByFriend
            isUndoEnded && undoAskedBy == null -> Undo.Ended
            undoAskedBy == player -> if (isUndoDeclined) Undo.Declined else Undo.AskedByPlayer
            else -> Undo.AskedByFriend.takeIf { undoAskedBy != null && !isUndoDeclined }
        }

        fun isSeenBy(player: String) = !isRemoved && player !in deletedBy && (state != TradeState.Declined || !isTurnOf(player))
    }

    private val trades = mutableMapOf<String, RecordedTrade>()

    private class StoredCommunity(var name: String, var code: String) {
        /** In the order in which they joined, with their roles. */
        val members = linkedMapOf<String, CommunityRole>()

        /** In the order in which they asked. */
        val requests = linkedSetOf<String>()
    }

    private val communities = linkedMapOf<String, StoredCommunity>()

    /** Lets as many players as needed into the Community with that [name] until it has [members]. */
    fun fill(name: String, members: Int) {
        val community = communities.values.single { it.name == name }
        while (community.members.size < members) {
            val id = "someone ${community.members.size}"
            players[id] = Player(newCode()).also { it.name = "Someone" }
            community.members[id] = CommunityRole.Member
        }
    }

    /** The role of Owner passes to the first Admin or else to the first member, and without either the Community goes. */
    private fun takeOut(id: String, player: String) {
        val community = communities[id] ?: return
        if (community.members.remove(player) == CommunityRole.Owner) nextOwner(community)?.let { community.members[it] = CommunityRole.Owner }
        if (CommunityRole.Owner !in community.members.values) communities -= id
        endTradesOfTheUnrelated()
    }

    /** What the server does whenever someone stops being in a Community. */
    private fun endTradesOfTheUnrelated() = trades.values.map { it.versions.keys.toList() }.distinct()
        .filter { it.size == 2 && !areRelated(it.first(), it.last()) }.forEach { (one, other) -> endWaitingTrades(one, other) }

    private fun isSuspended(player: String) = players[player]?.suspension != null

    private fun haveAskedEachOther(player: String, other: String) = requests.containsAll(setOf(player to other, other to player))

    private fun isFriend(player: String, other: String) = haveAskedEachOther(player, other) && canSee(player, other)

    /** Also while they may not see each other. */
    private fun areRelated(player: String, other: String) = player != other &&
        (haveAskedEachOther(player, other) || communities.values.any { player in it.members && other in it.members })

    /** Whether the two can have a Trade that waits for an answer. */
    private fun canTrade(player: String, other: String) = canSee(player, other) && areRelated(player, other)

    private fun canSee(player: String, other: String) =
        player to other !in blocks && other to player !in blocks && !isSuspended(player) && !isSuspended(other)

    private fun endWaitingTrades(player: String, other: String) {
        val between = trades.values.filter { it.versions.keys == setOf(player, other) && !it.isRemoved }
        between.filter { it.state == TradeState.Pending }.forEach { remove(it) }
        between.filter { it.state == TradeState.Accepted && it.undoneBy == null && (!it.isUndoEnded || it.undoAskedBy != null) }.forEach {
            setUndoRequest(it, null)
            it.isUndoEnded = true
        }
    }

    private fun remove(trade: RecordedTrade) {
        trade.isRemoved = true
        raiseVersions(trade)
    }

    private fun raiseVersions(trade: RecordedTrade) {
        trade.versions = trade.versions.mapValues { (who) -> ++players.getValue(who).version }
    }

    private fun setUndoRequest(trade: RecordedTrade, player: String?, isDeclined: Boolean = false) {
        trade.undoAskedBy = player
        trade.isUndoDeclined = isDeclined
        raiseVersions(trade)
    }

    /** An Admin before the rest, and never a Suspended player. */
    private fun nextOwner(community: StoredCommunity) = community.members.entries.filter { it.value != CommunityRole.Owner }
        .filterNot { isSuspended(it.key) }.minByOrNull { it.value != CommunityRole.Admin }?.key

    /** Takes their role from the Suspended members. The Owner keeps it while everybody else is Suspended too. */
    private fun passOnRole(community: StoredCommunity) {
        val members = community.members
        members.entries.filter { it.value == CommunityRole.Admin && isSuspended(it.key) }.forEach { it.setValue(CommunityRole.Member) }
        val next = nextOwner(community) ?: return
        val owner = members.entries.single { it.value == CommunityRole.Owner }.takeIf { isSuspended(it.key) } ?: return
        owner.setValue(CommunityRole.Member)
        members[next] = CommunityRole.Owner
    }

    /** The maintainer removes the name of the Community that has that [name]. */
    fun removeCommunityName(name: String) {
        communities.values.single { it.name == name }.name = ""
    }

    /** The maintainer closes the Community with that [name]. */
    fun closeCommunity(name: String) {
        communities.values.removeAll { it.name == name }
        endTradesOfTheUnrelated()
    }

    private var codes = 0

    private fun newCode() = "MZ-" + "${++codes}".padStart(5, '0')

    /** An hour later, every player can try codes again. */
    fun forgetFailedTries() = players.values.forEach { it.failedTries = 0 }

    var isReachable = true

    /** How many Printings an account has Copies of, those at 0 too, before an arrival adds no other one. */
    var mostPrintings = 30_000

    /** Syncs, but the answer never arrives. */
    var losesAnswers = false

    /** What happens between counting the changes and the answer arriving. */
    var whileAnswering: suspend () -> Unit = {}

    /** What happens between answering a Trade and the player knowing it. */
    var whileAnsweringTrade: suspend () -> Unit = {}

    /** What happens before a sign-in is answered. */
    var whileSigningIn: suspend () -> Unit = {}

    /** What the daily job stores, by the number of the Card. Whoever owns one that changes gets a new version. */
    var copyLimits = mapOf("OP01-001" to 1, "OP01-016" to 4, "OP01-025" to 4, "OP02-024" to 4)
        set(new) {
            val changed = (field.keys + new.keys).filter { field[it] != new[it] }
            field = new
            players.values.filter { player -> player.owned.keys.any { it.id.substringBefore('_') in changed } }.forEach { it.version++ }
        }

    /** How many members' Spares the server sent, without those that had not changed. */
    var sparesSent = 0
        private set

    /** How many times a device synced. */
    var syncs = 0
        private set

    /** In cents, by the number of the Card. */
    var prices = emptyMap<String, Int>()

    /** The Cards in each request for prices. */
    val pricesAsked = mutableListOf<Set<String>>()

    /** The live ones, from the newest, and the latest version published. */
    var notices = Notices()

    /** The player that each phone gets pushes for, and the value that they bring back, by the id of the phone. */
    val phones = mutableMapOf<String, Pair<String, String>>()

    /** The time of the server. */
    var clock: Clock = Clock.System

    /** The version of the terms of use that players have to accept. */
    var requiredTerms = 1

    /** The version of the terms that each player accepted. */
    val acceptedTerms = mutableMapOf<String, Int>()

    fun name(player: String) = players[player]?.name

    /** The Copies in the account of [player], as `OP01-016 x2`. */
    fun collection(player: String) = players[player]?.owned.orEmpty()
        .filterValues { (quantity) -> quantity > 0 }.map { (id, row) -> "${id.id} x${row.first}" }.sorted()

    /** What the account of [player] has on the way, as `OP01-016 x2`. */
    fun onTheWay(player: String) = players[player]?.onTheWay.orEmpty()
        .filterValues { (quantity) -> quantity > 0 }.map { (id, row) -> "${id.id} x${row.first}" }.sorted()

    /** What the maintainer reads, as `ana reports Luis for Cheating: He never gave me the Nami.` */
    fun reports() = reports.map { "${it.reporter} reports ${it.name} for ${it.reason}: ${it.text}" }

    /** The maintainer reviews those that wait. */
    fun closeReports(tookAction: Boolean) = reports.filter { it.tookAction == null }.forEach { it.tookAction = tookAction }

    /** The maintainer suspends the [player] for that [reason], or lifts it with null. */
    fun suspend(player: String, reason: String?) {
        players.getValue(player).suspension = reason
        communities.values.filter { player in it.members }.forEach(::passOnRole)
        resendTrades(player)
    }

    /** The maintainer removes the name of [player]. */
    fun removeName(player: String) {
        players.getValue(player).name = null
        players.getValue(player).isNameRemoved = true
        trades.values.filter { player in it.names }.forEach { it.names += player to "" }
        resendTrades(player)
    }

    private fun resendTrades(player: String) = trades.values.filter { player in it.versions }.forEach(::raiseVersions)

    /** The Decks in the account of [player], as `Zoro: OP01-016 x4`. */
    fun decks(player: String) = players[player]?.decks.orEmpty().values.mapNotNull { (content) -> content }
        .map { deck -> "${deck.name}: " + deck.cards.joinToString { "${it.card} x${it.quantity}" } }.sorted()

    /**
     * The server as one phone sees it, or one with 1.0.x if [isOld], which can only record Trades and sees only the accepted
     * ones. The Google token stands for the player's id.
     */
    fun device(isOld: Boolean = false) = Device(isOld)

    /** The accounts that were deleted. The same Google account gets another one afterwards, as `ana#1`. */
    private val deleted = mutableSetOf<String>()

    inner class Device(private val isOld: Boolean) : Server {
        private var session: String? = null

        fun expire() {
            session = null
        }

        override suspend fun signIn(token: GoogleToken): SignedIn {
            whileSigningIn()
            val player = generateSequence(0) { it + 1 }.map { if (it == 0) token.idToken else "${token.idToken}#$it" }
                .first { it !in deleted }
            answer { session = player }
            return SignedIn(player, "Google ${token.idToken}")
        }

        override suspend fun registerPhone(player: String, phone: String, signIn: String) = answer {
            player(player)
            phones[phone] = player to signIn
        }

        override suspend fun removePhone(player: String, signIn: String) = answer {
            if (session != player) throw SessionExpired()
            phones.values.removeAll { it == player to signIn }
            Unit
        }

        override suspend fun missingTerms(player: String) = answer {
            if (session != player) throw SessionExpired()
            if (player in deleted) throw AccountDeleted()
            requiredTerms.takeIf { !isOld && it > (acceptedTerms[player] ?: 0) }
        }

        override suspend fun acceptTerms(player: String, version: Int) = answer {
            if (session != player) throw SessionExpired()
            check(version == requiredTerms) { "These are not the terms to accept" }
            acceptedTerms[player] = version
        }

        override suspend fun accountExists(player: String) = answer { player !in deleted }

        override suspend fun signOut() = expire()

        override suspend fun changeName(player: String, name: String) = act {
            checkName(name)
            player(player).name = name.trim()
            player(player).isNameRemoved = false
        }

        override suspend fun deleteAccount(player: String) = answer {
            if (session != player) throw SessionExpired()
            acceptedTerms -= player
            for (trade in trades.values.filter { player in it.versions }) {
                trade.versions -= player
                remove(trade)
            }
            communities.keys.toList().forEach { takeOut(it, player) }
            communities.values.forEach { it.requests -= player }
            players -= player
            requests.removeAll { player == it.first || player == it.second }
            blocks.removeAll { player == it.first || player == it.second }
            reports.removeAll { it.reported == player }
            reports.filter { it.reporter == player }.forEach { it.reporter = null }
            phones.values.removeAll { it.first == player }
            deleted += player
            Unit
        }

        override suspend fun sync(
            player: String,
            changes: List<PendingChange>,
            marks: List<PendingMark>,
            decks: List<DeckVersion>,
            trades: List<NewTrade>,
            since: Long,
            isJoining: Boolean,
            onTheWay: List<PendingChange>,
        ): Download {
            val download = answer {
                count(player, changes, if (isOld) emptyList() else marks, decks, trades, since, isJoining, onTheWay.takeIf { !isOld })
                    .let { if (isOld) it.forOldVersions() else it }
            }
            whileAnswering()
            check(!losesAnswers) { "The connection was lost" }
            return download
        }

        override suspend fun proposeTrade(player: String, trade: NewTrade) = act { propose(player, trade) }.also { whileAnsweringTrade() }

        override suspend fun changeTrade(player: String, trade: String, version: Int, copies: List<NewTradeCopies>) =
            act { change(player, trade, version, copies) }.also { whileAnsweringTrade() }

        override suspend fun checkTrade(player: String, trade: String, version: Int) = act { check(player, trade, version) }

        override suspend fun agreeTrade(player: String, trade: String, version: Int) =
            act { agree(player, trade, version) }.also { whileAnsweringTrade() }

        override suspend fun answerTrade(player: String, trade: String, version: Int, isAccepting: Boolean) =
            act { respond(player, trade, version, isAccepting) }.also { whileAnsweringTrade() }

        override suspend fun removeTrade(player: String, trade: String, version: Int, isDeclined: Boolean) =
            act { remove(player, trade, version, isDeclined) }.also { whileAnsweringTrade() }

        override suspend fun requestUndo(player: String, trade: String) =
            act { askUndo(player, trade) }.also { whileAnsweringTrade() }

        override suspend fun deleteUndoneTrade(player: String, trade: String) =
            act { deleteUndone(player, trade) }.also { whileAnsweringTrade() }

        override suspend fun withdrawUndo(player: String, trade: String) =
            act { stopAsking(player, trade) }.also { whileAnsweringTrade() }

        override suspend fun answerUndo(player: String, trade: String, isAccepting: Boolean) =
            act { respondToUndo(player, trade, isAccepting) }.also { whileAnsweringTrade() }

        override suspend fun prices(cards: Set<String>) = answer {
            pricesAsked += cards
            prices.filterKeys { it in cards }
        }

        override suspend fun notices() = answer { notices }

        override suspend fun friends(player: String) = answer { friendsOf(player) }

        override suspend fun findPlayer(player: String, code: String) = answer {
            if (player(player).code == written(code)) {
                limitTries(player, isFound = true)
                return@answer CodeOwner.Self
            }
            blocks.find { it.first == player && !isSuspended(player) && !isSuspended(it.second) && players.getValue(it.second).code == written(code) }?.let { (_, id) ->
                limitTries(player, isFound = true)
                return@answer CodeOwner.Blocked(OtherPlayer(id, players.getValue(id).name.orEmpty()))
            }
            find(player, code)?.let { id ->
                val other = OtherPlayer(id, players.getValue(id).name!!)
                val isSent = player to id in requests
                val isReceived = id to player in requests
                when {
                    isSent && isReceived -> CodeOwner.AlreadyFriend(other)
                    isSent -> CodeOwner.Asked(other)
                    isReceived -> CodeOwner.HasAsked(other)
                    else -> CodeOwner.Stranger(other.name)
                }
            }
        }

        override suspend fun requestFriend(player: String, code: String) = act {
            find(player, code)?.let {
                checkNotNull(player(player).name) { "A player needs a name to ask another one" }
                requests += player to it
                friendsOf(player)
            }
        }

        override suspend fun requestMember(player: String, other: String) = act {
            checkNotNull(player(player).name) { "A player needs a name to ask another one" }
            if (!canTrade(player, other)) return@act null
            requests += player to other
            friendsOf(player)
        }

        override suspend fun acceptRequest(player: String, sender: String) = act {
            if (sender to player in requests && canSee(player, sender)) requests += player to sender
            friendsOf(player)
        }

        override suspend fun declineRequest(player: String, sender: String) = act {
            if (player to sender !in requests && canSee(player, sender)) requests -= sender to player
            friendsOf(player)
        }

        override suspend fun cancelRequest(player: String, receiver: String) = act {
            if (receiver to player !in requests && canSee(player, receiver)) requests -= player to receiver
            friendsOf(player)
        }

        override suspend fun endFriendship(player: String, friend: String) = act {
            val both = setOf(player to friend, friend to player)
            if (canSee(player, friend)) {
                if (requests.containsAll(both)) requests -= both
                endWaitingTrades(player, friend)
            }
            friendsOf(player)
        }

        override suspend fun blockPlayer(player: String, other: String) = act {
            player(player)
            if (!isSuspended(player)) {
                if (other in players && other != player) blocks += player to other
                requests -= setOf(player to other, other to player)
                communities.values.filter { it.isRunBy(player) }.forEach { it.requests -= other }
                endWaitingTrades(player, other)
            }
            friendsOf(player)
        }

        override suspend fun unblockPlayer(player: String, other: String) = act {
            player(player)
            blocks -= player to other
            friendsOf(player)
        }

        override suspend fun reportPlayer(player: String, other: String, reason: ReportReason, text: String) = act {
            player(player)
            check(other != player)
            if (other in players) store(player, other, players.getValue(other).name.orEmpty(), reason, text) else ReportResult.Done
        }

        override suspend fun reportCommunity(player: String, community: String, reason: ReportReason, text: String) = act {
            player(player)
            check(reason != ReportReason.Harassment && reason != ReportReason.Cheating) { "It is not for a Community" }
            communities[community]?.let { store(player, community, it.name, reason, text) } ?: ReportResult.Done
        }

        private fun store(player: String, reported: String, name: String, reason: ReportReason, text: String): ReportResult {
            val sent = reports.filter { it.reporter == player }
            if (sent.any { it.reported == reported && it.tookAction == null }) return ReportResult.AlreadyReported
            // Here no day ever passes.
            if (sent.size >= 10) return ReportResult.TooMany
            check(text.length <= 500 && (reason != ReportReason.SomethingElse || text.isNotBlank()))
            reports += Report(reports.size + 1L, player, reported, name, reason, text)
            return ReportResult.Done
        }

        override suspend fun reportOutcomes(player: String) = act {
            player(player)
            reports.filter { it.reporter == player && !it.isOutcomeSeen }.mapNotNull { report -> report.tookAction?.let { ReportOutcome(report.id, it) } }
        }

        override suspend fun seeReportOutcomes(player: String, ids: Set<Long>) = act {
            player(player)
            reports.filter { it.reporter == player && it.id in ids && it.tookAction != null }.forEach { it.isOutcomeSeen = true }
        }

        override suspend fun replaceCode(player: String) = answer {
            player(player).code = newCode()
            friendsOf(player)
        }

        override suspend fun friendCollections(player: String, versions: Map<String, Long>) = answer {
            friendsOf(player).friends.map { (id, name) ->
                val friend = players.getValue(id)
                val since = versions[id] ?: 0
                val changed = friend.owned.filterValues { it.second > since }.map { (id, row) -> OwnedPrinting(id.language, id.id, row.first) }
                val marks = if (isOld) emptyList() else friend.keptSince(since)
                val hasAccepted = isOld || (acceptedTerms[id] ?: 0) >= requiredTerms
                DownloadedFriend(id, name, friend.version, changed, marks, hasAccepted, friend.inDecks().takeIf { !isOld && friend.version > since })
            }
        }

        override suspend fun communities(player: String) = answer {
            player(player)
            val (mine, others) = communities.entries.filter { !isSuspended(player) }.partition { player in it.value.members }
            Communities(
                mine.map { (id, community) ->
                    val isRunning = community.isRunBy(player)
                    Community(
                        id, community.name, community.code,
                        community.members.filterKeys { community.showsMember(it, player) }
                            .map { (member, role) -> CommunityMember(member, players.getValue(member).name.orEmpty(), role) },
                        community.requests.filter { isRunning && canSee(player, it) }.map { OtherPlayer(it, players.getValue(it).name.orEmpty()) },
                    )
                },
                others.filter { player in it.value.requests }.map { (id, community) -> AskedCommunity(id, community.name) },
            )
        }

        override suspend fun spares(player: String, versions: Map<String, Long>) = answer {
            player(player)
            val friends = friendsOf(player).friends.map { it.player }
            communities.values.filter { player in it.members }.flatMap { it.members.keys }.distinct()
                .filter { it != player && it !in friends && canSee(player, it) }
                .map { id ->
                    val member = players.getValue(id)
                    val spares = member.spares(copyLimits).takeIf { member.version > (versions[id] ?: -1) }
                    if (spares != null) sparesSent++
                    DownloadedMember(id, member.version, spares)
                }
        }

        override suspend fun findCommunity(player: String, code: String) = answer {
            communityWith(player, code)?.let { (id, community) ->
                val members = community.members.keys.count { community.showsMember(it, player) }
                FoundCommunity(id, community.name, members, isMember = player in community.members, hasAsked = player in community.requests)
            }
        }

        override suspend fun createCommunity(player: String, id: String, name: String) = act {
            checkName(name)
            val hasRoom = hasRoomForCommunity(player)
            check(name.trim().length in 1..40) { "The name is empty or too long" }
            val existing = communities[id]
            val result = when {
                existing?.members?.get(player) == CommunityRole.Owner -> {
                    existing.name = name.trim()
                    CommunityResult.Done
                }
                !hasRoom -> CommunityResult.TooMany
                else -> {
                    check(existing == null) { "There is a Community with that id" }
                    communities[id] = StoredCommunity(name.trim(), communityCode("${++codes}"))
                        .also { it.members[player] = CommunityRole.Owner }
                    CommunityResult.Done
                }
            }
            check(!losesAnswers) { "The connection was lost" }
            result
        }

        override suspend fun askToJoin(player: String, code: String) = act {
            val community = communityWith(player, code)?.value ?: return@act null
            val hasRoom = hasRoomForCommunity(player)
            if (player in community.members || player in community.requests) return@act CommunityResult.Done
            if (!hasRoom) return@act CommunityResult.TooMany
            community.requests += player
            CommunityResult.Done
        }

        override suspend fun cancelJoinRequest(player: String, community: String) = act {
            player(player)
            if (!isSuspended(player)) communities[community]?.requests?.remove(player)
            Unit
        }

        override suspend fun answerJoinRequest(player: String, community: String, other: String, isAccepting: Boolean) = act {
            player(player)
            val asked = communities[community]
            when {
                asked == null || !asked.isRunBy(player) || !canSee(player, other) -> CommunityResult.Changed
                other in asked.members -> if (isAccepting) CommunityResult.Done else CommunityResult.Changed
                other !in asked.requests -> if (isAccepting) CommunityResult.Changed else CommunityResult.Done
                isAccepting && asked.members.size >= 50 -> CommunityResult.Full
                else -> {
                    asked.requests -= other
                    if (isAccepting) asked.members[other] = CommunityRole.Member
                    CommunityResult.Done
                }
            }
        }

        override suspend fun leaveCommunity(player: String, community: String) = act {
            player(player)
            if (!isSuspended(player)) takeOut(community, player)
            check(!losesAnswers) { "The connection was lost" }
        }

        override suspend fun expelMember(player: String, community: String, other: String) =
            run(player, community, isAllowed = { isRunBy(player) && members[other] != CommunityRole.Owner }) {
                if (!isSuspended(other)) takeOut(community, other)
            }

        override suspend fun setAdmin(player: String, community: String, other: String, isAdmin: Boolean) =
            run(player, community, isAllowed = { isRunBy(player) && !isSuspended(other) && members[other].let { it != null && it != CommunityRole.Owner } }) {
                members[other] = if (isAdmin) CommunityRole.Admin else CommunityRole.Member
            }

        override suspend fun renameCommunity(player: String, community: String, name: String) =
            run(player, community, isAllowed = { isRunBy(player) }) {
                checkName(name)
                check(name.trim().length in 1..40) { "The name is empty or too long" }
                this.name = name.trim()
            }

        override suspend fun replaceCommunityCode(player: String, community: String) =
            run(player, community, isAllowed = { isRunBy(player) }) { code = communityCode("${++codes}") }

        override suspend fun deleteCommunity(player: String, community: String) =
            run(player, community, isAllowed = { members[player] == CommunityRole.Owner && !isSuspended(player) }) {
                communities -= community
                endTradesOfTheUnrelated()
            }

        /** Does the [action] of who runs a [community], if they still may. */
        private fun run(
            player: String, community: String, isAllowed: StoredCommunity.() -> Boolean, action: StoredCommunity.() -> Unit,
        ) = act {
            player(player)
            val stored = communities[community]?.takeIf { it.isAllowed() } ?: return@act CommunityResult.Changed
            stored.action()
            CommunityResult.Done
        }

        private fun communityCode(number: String) = "MC-" + number.padStart(8, '0')

        private fun StoredCommunity.isRunBy(player: String) =
            !isSuspended(player) && (members[player] ?: CommunityRole.Member) != CommunityRole.Member

        private fun StoredCommunity.showsMember(member: String, player: String) = canSee(player, member) || isRunBy(player) && !isSuspended(member)

        /** Like a Friend code, but longer. */
        private fun communityWith(player: String, code: String): Map.Entry<String, StoredCommunity>? {
            player(player)
            return communities.entries.find { it.value.code == "MC-" + characters(code).takeLast(8) && !isSuspended(player) }
                .also { limitTries(player, isFound = it != null) }
        }

        private fun hasRoomForCommunity(player: String): Boolean {
            check(player(player).name != null && !isSuspended(player)) { "A player needs a name to be in a Community, and not to be Suspended" }
            return communities.values.count { player in it.members || player in it.requests } < 10
        }

        /** Whether the [player] may see the other one of the [trade], who may have deleted their account. */
        private fun canSeeOther(player: String, trade: RecordedTrade) = canSee(player, if (trade.recorder == player) trade.friend else trade.recorder)

        /** The code is at the end of what the player types or pastes. */
        private fun written(code: String) = "MZ-" + characters(code).takeLast(5)

        private fun characters(code: String) = code.filter { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' }.uppercase()
            .replace('O', '0').replace('I', '1').replace('L', '1')

        private fun find(player: String, code: String): String? {
            player(player)
            return players.entries.find { (id, other) -> id != player && other.name != null && other.code == written(code) && canSee(player, id) }?.key
                .also { limitTries(player, isFound = it != null) }
        }

        private fun limitTries(player: String, isFound: Boolean) {
            if (player(player).failedTries >= 20) throw TooManyTries()
            if (!isFound) player(player).failedTries++
        }

        private fun friendsOf(player: String): Friends {
            val code = player(player).code
            val sent = requests.filter { it.first == player }.map { it.second }.filter { canSee(player, it) }
            val received = requests.filter { it.second == player }.map { it.first }.filter { canSee(player, it) }
            fun named(ids: List<String>) = ids.map { OtherPlayer(it, players.getValue(it).name.orEmpty()) }.sortedBy { it.name }
            val blocked = blocks.filter { it.first == player }.map { it.second }.filter { !isSuspended(player) && !isSuspended(it) }
            return Friends(
                code, named(sent.filter { it in received }), named(received - sent.toSet()), named(sent - received.toSet()), named(blocked),
            )
        }

        private fun count(
            player: String,
            changes: List<PendingChange>,
            marks: List<PendingMark>,
            newDecks: List<DeckVersion>,
            newTrades: List<NewTrade>,
            since: Long,
            isJoining: Boolean,
            /** Null from a version without it, which is not asked about what it cannot see. */
            onTheWay: List<PendingChange>?,
        ): Download {
            syncs++
            with(player(player)) {
                val coming = onTheWay.orEmpty()
                val isRetry = changes.any { it.id in counted } || newDecks.any { it.id in counted } ||
                    coming.any { it.id in countedOnTheWay }
                val phoneHasData = changes.isNotEmpty() || newDecks.any { it.content != null } || coming.isNotEmpty()
                val accountHasData = owned.values.any { it.first > 0 } || decks.values.any { it.first != null } ||
                    onTheWay != null && this.onTheWay.values.any { it.first > 0 }
                if (isJoining && phoneHasData && accountHasData && !isRetry) {
                    return Download(
                        refused = true, name, isNameRemoved, suspension, version = 0, emptyList(), emptyList(), emptyList(), emptyList(), emptyList(),
                        emptyList(), emptyList(),
                    )
                }
                if (listOf(changes, marks, newDecks, newTrades, coming).any { it.isNotEmpty() }) version++
                val (allowed, rejected) = newTrades.filter { it.id !in trades }.partition { trade ->
                    isFriend(player, trade.friend) && trade.copies.isNotEmpty()
                }
                for (trade in allowed) store(player, trade, isProposed = false)
                for (change in coming) {
                    if (!countedOnTheWay.add(change.id)) continue
                    if (change.isArrival) {
                        arrive(change, changes, mostPrintings)
                        continue
                    }
                    val quantity = (this.onTheWay[change.identity]?.first ?: 0) + change.change
                    this.onTheWay[change.identity] = quantity.coerceIn(0, 10_000) to version
                }
                for (change in changes) if (counted.add(change.id)) move(change.identity, change.change)
                for (mark in marks) if (counted.add(mark.id)) kept[mark.identity] = mark.isKept to version
                for (new in newDecks) {
                    if (!counted.add(new.id)) continue
                    val before = decks[new.deck]
                    if (before == null || before.first != null) decks[new.deck] = new.content to version
                }
                val changed = owned.filterValues { it.second > since }
                // Those of each arrival, changed or not, so that the phone has them after moving what the server did not.
                val arrived = coming.filter { it.isArrival }.map { it.identity }.distinct()
                val (seen, removed) = trades.filterValues { (it.versions[player] ?: 0) > since }.entries
                    .partition { (_, trade) ->
                        trade.isSeenBy(player) && (trade.state != TradeState.Pending || canSeeOther(player, trade))
                    }
                return Download(
                    refused = false, name, isNameRemoved, suspension, version,
                    changed.map { (id, row) -> OwnedPrinting(id.language, id.id, row.first) } +
                        arrived.map { OwnedPrinting(it.language, it.id, owned[it]?.first ?: 0) },
                    this.onTheWay.filterValues { it.second > since }.map { (id, row) -> PrintingOnTheWay(id.language, id.id, row.first) } +
                        arrived.map { PrintingOnTheWay(it.language, it.id, this.onTheWay[it]?.first ?: 0) },
                    keptSince(since),
                    decks.filterValues { it.second > since }.map { (id, row) -> DownloadedDeck(id, row.first) },
                    seen.map { (id, trade) ->
                        val isMine = trade.recorder == player
                        val other = if (isMine) trade.friend else trade.recorder
                        val copies = trade.copies.map { it.copy(isGiven = it.isGiven == isMine) }
                        DownloadedTrade(
                            id, other, trade.names.getValue(other), isMine, trade.state,
                            trade.undoSeenBy(player).takeIf { it != Undo.AskedByPlayer && it != Undo.AskedByFriend || canSeeOther(player, trade) },
                            trade.date, copies,
                            trade.isProposed, trade.isTurnOf(player), trade.isAgreed, trade.version,
                            trade.previous.map { it.copy(isGiven = it.isGiven == isMine) },
                        )
                    },
                    removed.map { it.key },
                    rejected.map { it.id },
                )
            }
        }

        /** The [player] who sends it has the version that brings it already. */
        private fun store(player: String, trade: NewTrade, isProposed: Boolean) {
            val names = listOf(player, trade.friend).associateWith { players.getValue(it).name.orEmpty() }
            val versions = mapOf(player to players.getValue(player).version, trade.friend to ++players.getValue(trade.friend).version)
            trades[trade.id] = RecordedTrade(
                player, trade.friend, names, trade.date, isProposed, versions,
                trade.copies.map { DownloadedTradeCopies(it.isGiven, it.language, it.printing, it.quantity, removed = null) },
            ).also(::noteKept)
        }

        private fun propose(player: String, trade: NewTrade): ProposeResult {
            val proposer = player(player)
            if (trades[trade.id]?.recorder == player) return ProposeResult.Done
            if (!canTrade(player, trade.friend)) return ProposeResult.NotRelated
            val pending = proposals(player, trade.friend)
            if (pending.size >= 5) return ProposeResult.TooMany
            problemAsking(player, trade.friend, trade.copies.filter { !it.isGiven }, trade.copies, pending)?.let { return it }
            check(trade.copies.isNotEmpty() && trade.id !in trades) { "It has no Copies, or the id of a Trade of someone else" }
            proposer.version++
            store(player, trade, isProposed = true)
            return ProposeResult.Done
        }

        private fun proposals(player: String, friend: String) = trades.values.filter {
            it.recorder == player && it.friend == friend && it.isProposed && it.state == TradeState.Pending && !it.isRemoved
        }

        /**
         * Why a [player] cannot ask a [friend] for the Copies in [asked], which are those in the [whole] version that they had not
         * left before, with [others] pending, or null.
         */
        private fun problemAsking(
            player: String, friend: String, asked: List<NewTradeCopies>, whole: List<NewTradeCopies>, others: List<RecordedTrade>,
        ): ProposeResult? {
            val quantities = asked.associate { PrintingId(it.language, it.printing) to it.quantity }
            val asksAlready = others.any { other -> other.copies.any { !it.isGiven && PrintingId(it.language, it.printing) in quantities } }
            if (asksAlready) return ProposeResult.AlreadyAsked
            val giver = players.getValue(friend)
            val spares = giver.spares(copyLimits)
            val canGive = quantities.all { (printing, quantity) ->
                if (isFriend(player, friend)) return@all (giver.owned[printing]?.first ?: 0) >= quantity && giver.kept[printing]?.first != true
                val offer = spares.find { PrintingId(it.language, it.printing) == printing } ?: return@all false
                val ofTheCard = whole.filter { !it.isGiven && it.printing.substringBefore('_') == printing.id.substringBefore('_') }
                quantity <= offer.most && ofTheCard.sumOf { it.quantity } <= offer.offered
            }
            return if (canGive) null else ProposeResult.Unavailable
        }

        private fun change(player: String, id: String, version: Int, copies: List<NewTradeCopies>): ProposeResult {
            player(player)
            val trade = trades[id]?.takeIf { player in it.versions && !it.isRemoved } ?: return ProposeResult.Changed
            val isRecorder = trade.recorder == player
            val before = trade.copies.map { NewTradeCopies(it.isGiven, it.language, it.printing, it.quantity) }
            val after = copies.map { it.copy(isGiven = it.isGiven == isRecorder) }
            val isSame = before.toSet() == after.toSet()
            if (trade.version == version + 1 && !trade.isTurnOf(player) && isSame) return ProposeResult.Done
            if (trade.version != version || trade.state != TradeState.Pending || !trade.isTurnOf(player)) return ProposeResult.Changed
            val other = trade.versions.keys.single { it != player }
            if (!canTrade(player, other)) return ProposeResult.NotRelated
            check(after.isNotEmpty() && !isSame) { "It has no Copies, or nothing different" }
            if (trade.isProposed) {
                val asked = copies.filter { new ->
                    !new.isGiven && before.none {
                        it.isGiven != isRecorder && it.language == new.language && it.printing == new.printing && it.quantity >= new.quantity
                    }
                }
                problemAsking(player, other, asked, copies, proposals(player, other) - trade)?.let { return it }
            }
            trade.previous = before
            trade.copies = after.map { DownloadedTradeCopies(it.isGiven, it.language, it.printing, it.quantity, removed = null) }
            trade.version++
            trade.turn = other
            trade.isAgreed = false
            noteKept(trade)
            raiseVersions(trade)
            return ProposeResult.Done
        }

        /** The Trade with that [id] of [player] if it has that [version] and [isTurn] says whether they have, or had, the turn. */
        private fun answered(player: String, id: String, version: Int, isTurn: Boolean): RecordedTrade? {
            player(player)
            return trades[id]?.takeIf { player in it.versions && it.isTurnOf(player) == isTurn && it.version == version }
        }

        private fun giver(trade: RecordedTrade, copies: DownloadedTradeCopies) =
            players.getValue(if (copies.isGiven) trade.recorder else trade.friend)

        private fun isKept(trade: RecordedTrade, copies: DownloadedTradeCopies) =
            giver(trade, copies).kept[PrintingId(copies.language, copies.printing)]?.first == true

        private fun noteKept(trade: RecordedTrade) {
            trade.wasKept = trade.copies.filter { isKept(trade, it) }.map { it.isGiven to PrintingId(it.language, it.printing) }.toSet()
        }

        /** Null if it does not wait for this player any more. */
        private fun check(player: String, id: String, version: Int): List<DownloadedProblem>? {
            val trade = waitingFor(player, id, version) ?: return null
            return trade.copies.map {
                val printing = PrintingId(it.language, it.printing)
                DownloadedProblem(
                    isGiven = it.isGiven == (trade.recorder == player), it.language, it.printing,
                    lacksCopies = (giver(trade, it).owned[printing]?.first ?: 0) < it.quantity,
                    isKept = isKept(trade, it) && it.isGiven to printing !in trade.wasKept,
                )
            }.filter { it.lacksCopies || it.isKept }
        }

        /** False if it was recorded or does not wait for this player any more. */
        private fun agree(player: String, id: String, version: Int): Boolean {
            val trade = waitingFor(player, id, version)?.takeIf { it.isProposed } ?: return false
            if (!trade.isAgreed) raiseVersions(trade)
            trade.isAgreed = true
            return true
        }

        private fun waitingFor(player: String, id: String, version: Int) = answered(player, id, version, isTurn = true)?.takeIf { trade ->
            !trade.isRemoved && trade.state == TradeState.Pending && canTrade(player, trade.versions.keys.single { it != player })
        }

        /** False if it did not wait for this player any more, unless it had this answer. */
        private fun respond(player: String, id: String, version: Int, isAccepting: Boolean): Boolean {
            val trade = answered(player, id, version, isTurn = true)?.takeIf { !it.isRemoved } ?: return false
            val state = if (isAccepting) TradeState.Accepted else TradeState.Declined
            if (trade.state != TradeState.Pending) return trade.state == state
            if (!canSeeOther(player, trade)) return false
            if (isAccepting && !canTrade(player, trade.versions.keys.single { it != player })) return false
            trade.state = state
            if (isAccepting && trade.isProposed) trade.date = clock.now().toEpochMilliseconds()
            raiseVersions(trade)
            if (!isAccepting) return true
            // What the recorder gives goes first, as in the real one.
            trade.copies = trade.copies.sortedByDescending { it.isGiven }.map { copies ->
                val printing = PrintingId(copies.language, copies.printing)
                val (giver, receiver) = if (copies.isGiven) trade.recorder to trade.friend else trade.friend to trade.recorder
                val removed = players.getValue(giver).move(printing, -copies.quantity)
                players.getValue(receiver).move(printing, copies.quantity)
                copies.copy(removed = removed)
            }
            return true
        }

        /** False if it was in another state, unless it was removed before. */
        private fun remove(player: String, id: String, version: Int, isDeclined: Boolean): Boolean {
            val trade = answered(player, id, version, isTurn = false) ?: return false
            if (trade.isRemoved) return true
            if (trade.state != if (isDeclined) TradeState.Declined else TradeState.Pending) return false
            if (!isDeclined && !canSeeOther(player, trade)) return false
            remove(trade)
            return true
        }

        private fun acceptedTrade(player: String, id: String): RecordedTrade? {
            player(player)
            return trades[id]?.takeIf { player in it.versions && !it.isRemoved && it.state == TradeState.Accepted && canSeeOther(player, it) }
        }

        /** False if they are not related, or were not since, unless it was undone or asked for before. */
        private fun askUndo(player: String, id: String): Boolean {
            val trade = acceptedTrade(player, id) ?: return false
            val isWaiting = trade.undoAskedBy != null && !trade.isUndoDeclined
            if (trade.undoneBy != null || isWaiting && trade.undoAskedBy == player) return true
            val other = trade.versions.keys.single { it != player }
            if (!canTrade(player, other) || trade.isUndoEnded && !isFriend(player, other)) return false
            if (isWaiting) undo(trade) else setUndoRequest(trade, player)
            return true
        }

        /** False if the Friend had answered. */
        private fun stopAsking(player: String, id: String): Boolean {
            val trade = acceptedTrade(player, id) ?: return false
            if (trade.undoneBy != null || trade.undoAskedBy == player && trade.isUndoDeclined) return false
            if (trade.undoAskedBy == player) setUndoRequest(trade, null)
            return true
        }

        /** False if it did not wait for this player any more, unless it had this answer. */
        private fun respondToUndo(player: String, id: String, isAccepting: Boolean): Boolean {
            val trade = acceptedTrade(player, id) ?: return false
            if (trade.undoneBy != null) return isAccepting
            if (trade.undoAskedBy == null || trade.undoAskedBy == player) return false
            if (trade.isUndoDeclined) return !isAccepting
            if (isAccepting) undo(trade) else setUndoRequest(trade, trade.undoAskedBy, isDeclined = true)
            return true
        }

        /** False if it was not undone, unless it is gone for both. */
        private fun deleteUndone(player: String, id: String): Boolean {
            val account = player(player)
            val trade = trades[id]?.takeIf { player in it.versions } ?: return false
            if (trade.isRemoved) return true
            if (trade.undoneBy == null) return false
            if (trade.deletedBy.add(player)) trade.versions += player to ++account.version
            return true
        }

        private fun undo(trade: RecordedTrade) {
            trade.undoneBy = trade.undoAskedBy
            trade.undoAskedBy = null
            raiseVersions(trade)
            for (who in trade.versions.keys) {
                trade.copies.groupBy { PrintingId(it.language, it.printing) }.forEach { (printing, copies) ->
                    val change = copies.sumOf { if (it.isGiven == (who == trade.recorder)) it.removed!! else -it.quantity }
                    players.getValue(who).move(printing, change)
                }
            }
        }

        private fun player(id: String): Player {
            if (session != id) throw SessionExpired()
            if (id in deleted) throw AccountDeleted()
            // An old version does not know of them.
            if (!isOld && requiredTerms > (acceptedTerms[id] ?: 0)) throw TermsNotAccepted()
            return players.getOrPut(id) { Player(newCode()) }
        }

        /** What an old version cannot do. */
        private fun <T> act(action: () -> T): T = answer {
            check(!isOld) { "This function is gone" }
            action()
        }

        private fun Download.forOldVersions(): Download {
            val (accepted, waiting) = trades.partition { it.state == TradeState.Accepted }
            val shown = accepted.map { trade -> trade.copy(undo = trade.undo.takeIf { it == Undo.ByPlayer || it == Undo.ByFriend }) }
            return copy(onTheWay = emptyList(), kept = emptyList(), trades = shown, removed = removed + waiting.map { it.id })
        }

        private fun <T> answer(action: () -> T): T {
            check(isReachable) { "No connection" }
            return action()
        }
    }
}
