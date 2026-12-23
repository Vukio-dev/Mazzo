package com.vukio.mazzo

/** Behaves like the functions in `supabase/migrations`, whose own tests cover the same cases. */
class SimulatedServer {
    private class Player {
        var name: String? = null
        var version = 0L
        val counted = mutableSetOf<String>()
        val owned = mutableMapOf<PrintingId, Pair<Int, Long>>()
        val decks = mutableMapOf<String, Pair<DeckContent?, Long>>()
    }

    private val players = mutableMapOf<String, Player>()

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
            player: String, changes: List<PendingChange>, decks: List<DeckVersion>, since: Long, isJoining: Boolean,
        ): Download {
            val download = answer { count(player, changes, decks, since, isJoining) }
            whileAnswering()
            check(!losesAnswers) { "The connection was lost" }
            return download
        }

        override suspend fun prices(cards: Set<String>) = answer {
            pricesAsked += cards
            prices.filterKeys { it in cards }
        }

        private fun count(
            player: String, changes: List<PendingChange>, newDecks: List<DeckVersion>, since: Long, isJoining: Boolean,
        ): Download {
            syncs++
            with(player(player)) {
                val isRetry = changes.any { it.id in counted } || newDecks.any { it.id in counted }
                val phoneHasData = changes.isNotEmpty() || newDecks.any { it.content != null }
                val accountHasData = owned.values.any { it.first > 0 } || decks.values.any { it.first != null }
                if (isJoining && phoneHasData && accountHasData && !isRetry) {
                    return Download(refused = true, name, version = 0, owned = emptyList(), decks = emptyList())
                }
                if (changes.isNotEmpty() || newDecks.isNotEmpty()) version++
                for (change in changes) {
                    if (!counted.add(change.id)) continue
                    val before = owned[change.identity]?.first ?: 0
                    owned[change.identity] = maxOf(0, before + change.change) to version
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
                )
            }
        }

        private fun player(id: String): Player {
            if (session != id) throw SessionExpired()
            return players.getOrPut(id) { Player() }
        }

        private fun <T> answer(action: () -> T): T {
            check(isReachable) { "No connection" }
            return action()
        }
    }
}
