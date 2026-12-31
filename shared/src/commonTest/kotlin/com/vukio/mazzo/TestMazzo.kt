package com.vukio.mazzo

import androidx.room3.RoomDatabase
import kotlin.time.Clock
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

expect fun inMemoryDatabase(): RoomDatabase.Builder<MazzoDatabase>

fun mazzoTest(test: suspend TestScope.(Mazzo) -> Unit) = runTest {
    val database = testDatabase()
    test(mazzo(database))
    database.close()
}

fun TestScope.testDatabase() =
    inMemoryDatabase().open(StandardTestDispatcher(testScheduler))

/** The app as it opens over [database], so a second one stands for closing and opening the app. */
fun TestScope.mazzo(
    database: MazzoDatabase,
    shipped: Catalogue = parseCatalogue(testCatalogue),
    clock: Clock = Clock.System,
    server: Server = SimulatedServer().device(),
    connection: Flow<Connection> = emptyFlow(),
    notifications: Notifications? = null,
    downloadTournamentDecks: suspend () -> String? = { error("No connection") },
    downloadValues: suspend () -> String = { error("No connection") },
    changelog: List<VersionNews> = listOf(VersionNews("1.1.0", es = "", en = "")),
    isFromGooglePlay: Boolean = false,
    download: suspend () -> String = { error("No connection") },
) = Mazzo(
    database, backgroundScope, download, downloadTournamentDecks, downloadValues, server, connection, notifications, clock, isFromGooglePlay,
    { changelog },
) { shipped }

/** The app of a player with a [name], who can already add Friends. */
@OptIn(ExperimentalCoroutinesApi::class)
suspend fun TestScope.signedIn(
    database: MazzoDatabase, name: String, server: Server, clock: Clock = Clock.System,
    downloadValues: suspend () -> String = { error("No connection") },
) = signIn(mazzo(database, server = server, clock = clock, downloadValues = downloadValues), name)

@OptIn(ExperimentalCoroutinesApi::class)
suspend fun TestScope.signIn(mazzo: Mazzo, name: String): Mazzo {
    mazzo.signIn { GoogleToken(name.lowercase(), "") }
    runCurrent()
    mazzo.acceptTerms()
    runCurrent()
    mazzo.changeName(name)
    mazzo.refreshFriends()
    runCurrent()
    return mazzo
}

/** Adds Copies as a player would, through the tray. */
@OptIn(ExperimentalCoroutinesApi::class)
suspend fun TestScope.own(mazzo: Mazzo, vararg quantities: Pair<String, Int>) {
    for ((id, quantity) in quantities) {
        val found = mazzo.search(id.substringBefore("_")).single { it.printing.id == id }
        repeat(quantity) { mazzo.putInTray(found) }
    }
    runCurrent()
    mazzo.addTray()
    runCurrent()
}

/** Sends Copies from the tray to "On the way", as a player would. */
@OptIn(ExperimentalCoroutinesApi::class)
suspend fun TestScope.sendOnTheWay(mazzo: Mazzo, vararg quantities: Pair<String, Int>) {
    for ((id, quantity) in quantities) {
        val found = mazzo.search(id.substringBefore("_")).single { it.printing.id == id }
        repeat(quantity) { mazzo.putInTray(found) }
    }
    runCurrent()
    mazzo.sendTrayOnTheWay()
    runCurrent()
}

/** What is on the way, as `OP01-016 x2`. */
@OptIn(ExperimentalCoroutinesApi::class)
fun TestScope.onTheWay(mazzo: Mazzo): List<String> {
    runCurrent()
    return mazzo.onTheWay.value.flatMap { it.copiesByPrinting }.map { "${it.printing.id} x${it.quantity}" }
}

/** Puts Copies in a Deck, by the numbers of their Cards. */
@OptIn(ExperimentalCoroutinesApi::class)
suspend fun TestScope.put(mazzo: Mazzo, deck: String, vararg quantities: Pair<String, Int>) {
    for ((number, quantity) in quantities) {
        val card = mazzo.search(number).first().card
        repeat(quantity) { mazzo.putInDeck(deck, card) }
    }
    runCurrent()
}

@OptIn(ExperimentalCoroutinesApi::class)
fun TestScope.decks(mazzo: Mazzo): List<Deck> {
    runCurrent()
    return mazzo.decks.value!!
}

/** Leaves the new Deck open and returns its id. */
fun TestScope.create(mazzo: Mazzo, name: String): String {
    mazzo.selectTab(Tab.Decks)
    // A second tap, in case another Deck was open.
    mazzo.selectTab(Tab.Decks)
    mazzo.createDeck(name)
    return decks(mazzo).single { it.name == name }.id
}

const val testCatalogue =
    """
    {
      "cards": [
        {"game": "one-piece", "number": "OP01-001", "name": "Roronoa Zoro", "category": "Leader", "colors": ["Red"], "cost": 5, "copyLimit": 1, "effect": "[DON!! x1] [Your Turn] All of your Characters gain +1000 power.", "types": ["Supernovas", "Straw Hat Crew"]},
        {"game": "one-piece", "number": "OP01-016", "name": "Nami", "category": "Character", "colors": ["Red"], "cost": 1, "copyLimit": 4, "effect": "[On Play] Look at 5 cards from the top of your deck; reveal up to 1 {Straw Hat Crew} type card other than [Nami] and add it to your hand. Then, place the rest at the bottom of your deck in any order.", "types": ["Straw Hat Crew"]},
        {"game": "one-piece", "number": "OP01-025", "name": "Roronoa Zoro", "category": "Character", "colors": ["Red"], "cost": 3, "copyLimit": 4, "effect": "[Rush] (This card can attack on the turn in which it is played.)", "types": ["Supernovas", "Straw Hat Crew"]},
        {"game": "one-piece", "number": "OP01-075", "name": "Mr.1(Daz.Bonez)", "category": "Character", "colors": ["Blue"], "cost": 4, "copyLimit": null},
        {"game": "one-piece", "number": "OP01-040", "name": "Kin'emon", "category": "Character", "colors": ["Green"], "cost": 6, "copyLimit": 4},
        {"game": "one-piece", "number": "OP02-108", "name": "T-Bone", "category": "Character", "colors": ["Black"], "cost": 2, "copyLimit": 4},
        {"game": "one-piece", "number": "OP02-024", "name": "Moby Dick", "category": "Stage", "colors": ["Red"], "cost": 2, "copyLimit": 4},
        {"game": "one-piece", "number": "OP02-068", "name": "Gum-Gum Rain", "category": "Event", "colors": ["Blue"], "cost": null, "copyLimit": 4},
        {"game": "one-piece", "number": "OP03-022", "name": "Arlong", "category": "Leader", "colors": ["Green", "Yellow"], "cost": 4, "copyLimit": 1},
        {"game": "one-piece", "number": "OP03-053", "name": "Bell-mère", "category": "Character", "colors": ["Blue"], "cost": 1, "copyLimit": 4},
        {"game": "one-piece", "number": "OP10-016", "name": "Monkey.D.Luffy", "category": "Character", "colors": ["Red"], "cost": 2, "copyLimit": 4},
        {"game": "one-piece", "number": "P-001", "name": "Roronoa Zoro", "category": "Character", "colors": ["Red"], "cost": 6, "copyLimit": 4, "effect": "[Rush] (This card can attack on the turn in which it is played.)", "types": ["Supernovas", "Straw Hat Crew"]}
      ],
      "printings": [
        {"language": "en", "id": "OP01-001", "card": "OP01-001", "product": "ROMANCE DAWN", "rarity": "Leader", "picture": "https://example.com/OP01-001.png", "retired": false},
        {"language": "en", "id": "OP01-016", "card": "OP01-016", "product": "ROMANCE DAWN", "rarity": "Rare", "picture": "https://example.com/OP01-016.png", "retired": false},
        {"language": "en", "id": "OP01-016_p1", "card": "OP01-016", "product": "ROMANCE DAWN", "rarity": "Rare", "picture": "https://example.com/OP01-016_p1.png", "retired": false},
        {"language": "en", "id": "OP01-016_p2", "card": "OP01-016", "product": "HEROINES", "rarity": "Special", "picture": "https://example.com/OP01-016_p2.png", "retired": true},
        {"language": "en", "id": "OP01-025", "card": "OP01-025", "product": "ROMANCE DAWN", "rarity": "SuperRare", "picture": "https://example.com/OP01-025.png", "retired": false},
        {"language": "en", "id": "OP01-075", "card": "OP01-075", "product": "ROMANCE DAWN", "rarity": "Common", "picture": "https://example.com/OP01-075.png", "retired": false},
        {"language": "en", "id": "OP01-040", "card": "OP01-040", "product": "Booster", "rarity": "Common", "picture": "https://example.com/OP01-040.png", "retired": false},
        {"language": "en", "id": "OP02-108", "card": "OP02-108", "product": "Booster", "rarity": "Common", "picture": "https://example.com/OP02-108.png", "retired": false},
        {"language": "en", "id": "OP02-024", "card": "OP02-024", "product": "PARAMOUNT WAR", "rarity": "Common", "picture": "https://example.com/OP02-024.png", "retired": false},
        {"language": "en", "id": "OP02-068", "card": "OP02-068", "product": "PARAMOUNT WAR", "rarity": "Common", "picture": "https://example.com/OP02-068.png", "retired": false},
        {"language": "en", "id": "OP03-022", "card": "OP03-022", "product": "PILLARS OF STRENGTH", "rarity": "Leader", "picture": "https://example.com/OP03-022.png", "retired": false},
        {"language": "en", "id": "OP03-053", "card": "OP03-053", "product": "Booster", "rarity": "Common", "picture": "https://example.com/OP03-053.png", "retired": false},
        {"language": "en", "id": "OP10-016", "card": "OP10-016", "product": "ROYAL BLOOD", "rarity": "Rare", "picture": "https://example.com/OP10-016.png", "retired": false},
        {"language": "en", "id": "P-001", "card": "P-001", "product": "Promotion card", "rarity": "Promo", "picture": "https://example.com/P-001.png", "retired": false}
      ]
    }
    """

/** The codes of the Sets among those to choose. */
fun List<FilterOption>.sets() = filter { it.kind == FilterKind.CardSet }.map { it.value }

suspend fun Mazzo.acceptTrade(trade: Trade) = act(trade, TradeAction.Accept)

suspend fun Mazzo.declineTrade(trade: Trade) = act(trade, TradeAction.Decline)
