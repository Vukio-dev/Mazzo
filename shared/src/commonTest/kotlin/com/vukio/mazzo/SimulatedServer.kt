package com.vukio.mazzo

import kotlin.math.abs
import kotlin.time.Duration.Companion.days

/** Behaves like the functions in `supabase/migrations`, whose own tests cover the same cases. */
class SimulatedServer {
    private class Player(var code: String) {
        var name: String? = null
        var version = 0L
        val counted = mutableSetOf<String>()
        val owned = mutableMapOf<PrintingId, Pair<Int, Long>>()
        val decks = mutableMapOf<String, Pair<DeckContent?, Long>>()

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

    private class AppliedTrade(
        val recorder: String, val friend: String, val names: Map<String, String>, val date: Long, var versions: Map<String, Long>,
    ) {
        /** As the recorder sees them. */
        val copies = mutableListOf<DownloadedTradeCopies>()
        var undoneBy: String? = null
    }

    private val trades = mutableMapOf<String, AppliedTrade>()

    private var codes = 0

    private fun newCode() = "MZ-" + "${++codes}".padStart(5, '0')

    var isReachable = true

    /** Syncs, but the answer never arrives. */
    var losesAnswers = false

    /** What happens between counting the changes and the answer arriving. */
    var whileAnswering: suspend () -> Unit = {}

    /** What happens before a sign-in is answered. */
    var whileSigningIn: suspend () -> Unit = {}

    /** How many times a device synced. */
    var syncs = 0
        private set

    /** In cents, by the number of the Card. */
    var prices = emptyMap<String, Int>()

    /** The Cards in each request for prices. */
    val pricesAsked = mutableListOf<Set<String>>()

    fun name(player: String) = players[player]?.name

    /** The Copies in the account of [player], as `OP01-016 x2`. */
    fun collection(player: String) = players[player]?.owned.orEmpty()
        .filterValues { (quantity) -> quantity > 0 }.map { (id, row) -> "${id.id} x${row.first}" }.sorted()

    /** The Decks in the account of [player], as `Zoro: OP01-016 x4`. */
    fun decks(player: String) = players[player]?.decks.orEmpty().values.mapNotNull { (content) -> content }
        .map { deck -> "${deck.name}: " + deck.cards.joinToString { "${it.card} x${it.quantity}" } }.sorted()

    /** The server as one phone sees it. The Google token stands for the player's id. */
    fun device() = Device()

    inner class Device : Server {
        private var session: String? = null

        fun expire() {
            session = null
        }

        override suspend fun signIn(token: GoogleToken): SignedIn {
            whileSigningIn()
            answer { session = token.idToken }
            return SignedIn(token.idToken, "Google ${token.idToken}")
        }

        override suspend fun signOut() = expire()

        override suspend fun changeName(player: String, name: String) = answer { player(player).name = name.trim() }

        override suspend fun sync(
            player: String,
            changes: List<PendingChange>,
            decks: List<DeckVersion>,
            trades: List<NewTrade>,
            since: Long,
            isJoining: Boolean,
        ): Download {
            val download = answer { count(player, changes, decks, trades, since, isJoining) }
            whileAnswering()
            check(!losesAnswers) { "The connection was lost" }
            return download
        }

        override suspend fun prices(cards: Set<String>) = answer {
            pricesAsked += cards
            prices.filterKeys { it in cards }
        }

        override suspend fun friends(player: String) = answer { friendsOf(player) }

        override suspend fun findPlayer(player: String, code: String) = answer {
            if (player(player).code == written(code)) return@answer CodeOwner.Self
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

        override suspend fun requestFriend(player: String, code: String) = answer {
            find(player, code)?.let {
                checkNotNull(player(player).name) { "A player needs a name to ask another one" }
                requests += player to it
                friendsOf(player)
            }
        }

        override suspend fun acceptRequest(player: String, sender: String) = answer {
            if (sender to player in requests) requests += player to sender
            friendsOf(player)
        }

        override suspend fun declineRequest(player: String, sender: String) = answer {
            if (player to sender !in requests) requests -= sender to player
            friendsOf(player)
        }

        override suspend fun cancelRequest(player: String, receiver: String) = answer {
            if (receiver to player !in requests) requests -= player to receiver
            friendsOf(player)
        }

        override suspend fun endFriendship(player: String, friend: String) = answer {
            val both = setOf(player to friend, friend to player)
            if (requests.containsAll(both)) requests -= both
            friendsOf(player)
        }

        override suspend fun replaceCode(player: String) = answer {
            player(player).code = newCode()
            friendsOf(player)
        }

        override suspend fun friendCollections(player: String, versions: Map<String, Long>) = answer {
            friendsOf(player).friends.map { (id, name) ->
                val friend = players.getValue(id)
                val changed = friend.owned.filterValues { it.second > (versions[id] ?: 0) }
                DownloadedFriend(id, name, friend.version, changed.map { (id, row) -> OwnedPrinting(id.language, id.id, row.first) })
            }
        }

        /** The code is at the end of what the player types or pastes. */
        private fun written(code: String) =
            "MZ-" + code.filter { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' }.uppercase()
                .replace('O', '0').replace('I', '1').replace('L', '1').takeLast(5)

        private fun find(player: String, code: String): String? {
            player(player)
            return players.entries.find { (id, other) -> id != player && other.name != null && other.code == written(code) }?.key
        }

        private fun friendsOf(player: String): Friends {
            val code = player(player).code
            val sent = requests.filter { it.first == player }.map { it.second }
            val received = requests.filter { it.second == player }.map { it.first }
            fun named(ids: List<String>) = ids.map { OtherPlayer(it, players.getValue(it).name.orEmpty()) }.sortedBy { it.name }
            return Friends(code, named(sent.filter { it in received }), named(received - sent.toSet()), named(sent - received.toSet()))
        }

        private fun count(
            player: String,
            changes: List<PendingChange>,
            newDecks: List<DeckVersion>,
            newTrades: List<NewTrade>,
            since: Long,
            isJoining: Boolean,
        ): Download {
            syncs++
            with(player(player)) {
                val isRetry = changes.any { it.id in counted } || newDecks.any { it.id in counted }
                val phoneHasData = changes.isNotEmpty() || newDecks.any { it.content != null }
                val accountHasData = owned.values.any { it.first > 0 } || decks.values.any { it.first != null }
                if (isJoining && phoneHasData && accountHasData && !isRetry) {
                    return Download(refused = true, name, version = 0, emptyList(), emptyList(), emptyList(), emptyList(), emptyList())
                }
                if (changes.isNotEmpty() || newDecks.isNotEmpty()) version++
                val new = newTrades.filter { it.id !in trades }
                val (allowed, rejected) = new.partition { trade ->
                    friendsOf(player).friends.any { it.player == trade.friend } && changes.any { it.trade == trade.id }
                }
                val held = allowed.mapNotNull { trade -> sameAs(player, trade, changes)?.let { HeldTrade(trade.id, it) } }
                val accepted = allowed.filter { trade -> held.none { it.trade == trade.id } }
                for ((id, friend, date) in accepted) {
                    val names = listOf(player, friend).associateWith { players.getValue(it).name.orEmpty() }
                    trades[id] = AppliedTrade(player, friend, names, date, mapOf(player to version, friend to ++players.getValue(friend).version))
                }
                val rejectedUndos = mutableSetOf<String>()
                val waiting = mutableSetOf<PrintingId>()
                for (change in changes) {
                    if (change.isUndo) {
                        if (!undo(player, change.trade!!)) rejectedUndos += change.trade!!
                        continue
                    }
                    if (held.any { it.trade == change.trade }) waiting += change.identity
                    if (change.trade == null && change.identity in waiting) continue
                    if (change.trade != null && accepted.none { it.id == change.trade }) continue
                    if (!counted.add(change.id)) continue
                    val lost = move(change.identity, change.change)
                    val trade = trades[change.trade] ?: continue
                    val removed = lost + players.getValue(trade.friend).move(change.identity, -change.change)
                    trade.copies += DownloadedTradeCopies(change.change < 0, change.language, change.printing, abs(change.change), removed)
                }
                for (new in newDecks) {
                    if (!counted.add(new.id)) continue
                    val before = decks[new.deck]
                    if (before == null || before.first != null) decks[new.deck] = new.content to version
                }
                val changed = owned.filterValues { it.second > since }
                return Download(
                    refused = false, name, version,
                    changed.map { (id, row) -> OwnedPrinting(id.language, id.id, row.first) },
                    decks.filterValues { it.second > since }.map { (id, row) -> DownloadedDeck(id, row.first) },
                    trades.filterValues { (it.versions[player] ?: 0) > since }.map { (id, trade) ->
                        val isMine = trade.recorder == player
                        val other = if (isMine) trade.friend else trade.recorder
                        val copies = trade.copies.map { it.copy(isGiven = it.isGiven == isMine) }
                        DownloadedTrade(id, other, trade.names.getValue(other), isMine, trade.undoneBy?.let { it == player }, trade.date, copies)
                    },
                    rejected.map { it.id } + rejectedUndos,
                    held,
                )
            }
        }

        /** The id of the Trade of the Friend that a new one may be the same as. */
        private fun sameAs(player: String, new: NewTrade, changes: List<PendingChange>): String? {
            val moved = changes.filter { it.trade == new.id }.map { it.identity to (it.change > 0) }
            return trades.filter { (id, trade) ->
                trade.recorder == new.friend && trade.friend == player && trade.undoneBy == null && id !in new.toldApart &&
                    abs(trade.date - new.date) <= 3.days.inWholeMilliseconds &&
                    trade.copies.any { PrintingId(it.language, it.printing) to it.isGiven in moved } &&
                    changes.none { it.isUndo && it.trade == id }
            }.minByOrNull { (_, trade) -> abs(trade.date - new.date) }?.key
        }

        /** False if it is rejected. */
        private fun undo(player: String, id: String): Boolean {
            val trade = trades[id]?.takeIf { player in it.versions } ?: return false
            if (trade.undoneBy != null) return true
            val other = trade.versions.keys.single { it != player }
            if (friendsOf(player).friends.none { it.player == other }) return false
            players.getValue(other).version++
            trade.undoneBy = player
            trade.versions = trade.versions.mapValues { (who) -> players.getValue(who).version }
            for (who in trade.versions.keys) {
                trade.copies.groupBy { PrintingId(it.language, it.printing) }.forEach { (printing, copies) ->
                    val change = copies.sumOf { if (it.isGiven == (who == trade.recorder)) it.removed else -it.quantity }
                    players.getValue(who).move(printing, change)
                }
            }
            return true
        }

        private fun player(id: String): Player {
            if (session != id) throw SessionExpired()
            return players.getOrPut(id) { Player(newCode()) }
        }

        private fun <T> answer(action: () -> T): T {
            check(isReachable) { "No connection" }
            return action()
        }
    }
}
