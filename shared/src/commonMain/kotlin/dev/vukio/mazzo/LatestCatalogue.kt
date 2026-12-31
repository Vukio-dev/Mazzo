package dev.vukio.mazzo

import kotlin.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.runningReduce
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** The newer of the Catalogue that the build shipped and the one downloaded since, and how it is kept up to date. */
internal class LatestCatalogue(
    private val database: MazzoDatabase,
    scope: CoroutineScope,
    loadShipped: suspend () -> Catalogue,
    private val download: suspend () -> String,
    private val clock: Clock,
) {
    private val dao = database.catalogue()
    private val latest = MutableStateFlow<Catalogue?>(null)

    /** Every Printing in the Collection, on the way, in the tray, a Friend's Collection, the Spares of a member or a Trade. */
    private val held = combine(
        combine(database.copies().owned(), database.copies().onTheWay()) { owned, onTheWay ->
            owned.map { it.identity } + onTheWay.map { it.identity }
        },
        database.copies().tray(), database.friends().friendPrintings(),
        database.trades().tradedPrintings(), database.communities().offeredPrintings(),
    ) { owned, tray, ofFriends, traded, offered ->
        owned.toSet() + tray.mapNotNull { it.identity } + ofFriends + traded + offered
    }

    /** And the numbers of every Card in the player's Decks. */
    private val wanted = combine(held, database.decks().decks()) { printings, decks ->
        Wanted(printings, decks.flatMap { it.cards }.filter { it.quantity > 0 }.map { it.card }.toSet())
    }

    private val unknown = combine(latest.filterNotNull(), wanted, Catalogue::lacking)

    /** The Catalogue to show, which stands in for the Printings it does not know yet. */
    val shown: Flow<Catalogue> = combine(
        latest.filterNotNull(),
        // Also those gone since the app opened, because removing the last Copy can be undone.
        held.runningReduce { all, now -> all + now },
    ) { catalogue, all -> catalogue to catalogue.lacking(all) }
        .distinctUntilChanged()
        .map { (catalogue, lacking) -> catalogue.withStandIns(lacking) }
        .stateIn(scope, SharingStarted.Eagerly, null)
        .filterNotNull()

    /** Without anything that stands in for what it does not know. */
    suspend fun newest(): Catalogue = latest.filterNotNull().first()

    private val checking = Mutex()

    // shortcut: forgotten when the app closes, so one that stays unknown is looked for each time it starts. Store it if that happens.
    /** Those already looked for in a published file that could be read, and not found. */
    private val lookedFor = MutableStateFlow(Wanted())

    /** Those of [lookedFor] that the Catalogue still lacks. */
    val gone: Flow<Wanted> = combine(latest.filterNotNull(), lookedFor, Catalogue::lacking)

    init {
        scope.launch {
            val downloaded = async { dao.file()?.let(::parseOrNull) }
            val shipped = loadShipped()
            // Sorting keeps the order of two of the same date, so then the shipped one is used.
            val both = listOfNotNull(downloaded.await(), shipped).sortedBy { it.published }
            database.noteUnreleased(both.last(), older = both.dropLast(1).singleOrNull())
            latest.value = both.last()
        }
        scope.launch {
            unknown.distinctUntilChanged().collect { if (it != Wanted()) check(isOpening = false) }
        }
    }

    /**
     * Downloads the published Catalogue if today's check is due or if a Printing, a Card of a Deck or any of [cards], by
     * number, is unknown, and keeps it if it is newer.
     */
    suspend fun check(isOpening: Boolean, cards: Set<String> = emptySet()) = checking.withLock {
        val current = newest()
        val unknown = unknown.first()
        val today = clock.now().epochSeconds / (24 * 60 * 60)
        val isDue = isOpening && dao.checkedOn() != today
        if (!isDue && unknown in lookedFor.value && current.hasCards(cards)) return@withLock
        try {
            val file = download()
            val published = parseOrNull(file)
            val newer = published?.takeIf { it.published > current.published }
            // A bad file says nothing about them, so they are looked for again. Also those that this one takes out, so that it
            // is not downloaded twice.
            if (published != null) lookedFor.value += (newer ?: current).lacking(wanted.first())
            // Before the file, so that a phone that closes in between compares them again.
            if (newer != null) database.noteUnreleased(newer)
            dao.save(today, file.takeIf { newer != null })
            if (newer != null) latest.value = newer
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Without a file, or without room for it, the day does not count and the next opening tries again.
        }
    }
}

/** Printings, and Cards by number, that the player needs the Catalogue to have. */
internal data class Wanted(val printings: Set<PrintingId> = emptySet(), val cards: Set<String> = emptySet()) {
    operator fun plus(other: Wanted) = Wanted(printings + other.printings, cards + other.cards)

    operator fun contains(other: Wanted) = printings.containsAll(other.printings) && cards.containsAll(other.cards)
}

/** Null if [file] is malformed, or no longer readable after an app update. */
private fun parseOrNull(file: String) = try {
    parseCatalogue(file)
} catch (_: IllegalArgumentException) {
    null
}
