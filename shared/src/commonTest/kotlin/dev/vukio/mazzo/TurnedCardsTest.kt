package dev.vukio.mazzo

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** The warning that an Unreleased card turned out to be another one, at the app seam. */
@OptIn(ExperimentalCoroutinesApi::class)
class TurnedCardsTest {
    private var now = Instant.parse("2026-12-23T10:00:00Z")
    private val clock = object : Clock {
        override fun now() = now
    }

    /** What the server answers. */
    private var published = catalogue("2026-12-23", higuma)

    @Test
    fun oneInTheCollectionThatIsPublishedAsAnotherCardIsToldAndNothingChanges() = turnedTest { mazzo ->
        own(mazzo, "EB06-004" to 2)

        publish(mazzo, morgan)

        assertEquals(listOf("EB06-004: Higuma, Morgan"), told(mazzo))
        assertEquals(listOf("Morgan 2"), mazzo.collection.value!!.map { "${it.card.name} ${it.copies}" })
    }

    @Test
    fun alsoOneOnTheWayOrInADeck() = turnedTest { mazzo ->
        sendOnTheWay(mazzo, "EB06-004" to 1)
        publish(mazzo, morgan)
        assertEquals(listOf("EB06-004: Higuma, Morgan"), told(mazzo))
    }

    @Test
    fun aDeckCounts() = turnedTest { mazzo ->
        val deck = create(mazzo, "Zoro")
        val card = mazzo.searchForDeck(deck, Browsing("EB06-004"), withIllegal = true).first().single().card
        mazzo.putInDeck(deck, card)
        runCurrent()

        publish(mazzo, morgan)

        assertEquals(listOf("EB06-004: Higuma, Morgan"), told(mazzo))
    }

    @Test
    fun aCorrectedTextIsNotAnotherCard() {
        val corrections = mapOf(
            "a Trigger that the unofficial text lacked" to
                higuma.official().replace(""""trigger": null""", """"trigger": "[Trigger] Play this card. Then, draw 2 cards and trash 1 card from your hand.""""),
            "a minus sign" to higuma.official().replace("2000", "−2000"),
            "a typo" to higuma.official().replace("opponent's", "opponents"),
            "nothing" to higuma.official(),
        )
        for ((what, official) in corrections) {
            published = catalogue("2026-12-23", higuma)
            turnedTest { mazzo ->
                own(mazzo, "EB06-004" to 1)
                publish(mazzo, official)
                assertEquals(emptyList(), told(mazzo), what)
            }
        }
    }

    @Test
    fun onlyWhoHasItIsToldAlsoNotWhenTheyGetItLater() = turnedTest { mazzo ->
        publish(mazzo, morgan)
        own(mazzo, "EB06-004" to 1)

        assertEquals(emptyList(), told(mazzo))
    }

    @Test
    fun anUpdateOfTheAppThatShipsTheOfficialCardTellsItToo() = runTest {
        val database = testDatabase()
        // Without a connection: only what the app ships.
        val before = mazzo(database, parseCatalogue(published), clock)
        runCurrent()
        own(before, "EB06-004" to 1)

        val after = mazzo(database, parseCatalogue(catalogue("2026-12-24", morgan)), clock)

        assertEquals(listOf("EB06-004: Higuma, Morgan"), told(after))
        database.close()
    }

    @Test
    fun anUpdateOfTheAppComparesWithWhatWasDownloaded() = runTest {
        val database = testDatabase()
        val before = mazzo(database, parseCatalogue(testCatalogue), clock) { published }
        before.opened()
        runCurrent()
        own(before, "EB06-004" to 1)

        val after = mazzo(database, parseCatalogue(catalogue("2026-12-24", morgan)), clock)

        assertEquals(listOf("EB06-004: Higuma, Morgan"), told(after))
        database.close()
    }

    @Test
    fun itIsToldUntilClosedAndOnlyOnce() = runTest {
        val database = testDatabase()
        val mazzo = open(database)
        own(mazzo, "EB06-004" to 1)
        publish(mazzo, morgan)

        // The app closes before the player sees it.
        val reopened = open(database)
        assertEquals(listOf("EB06-004: Higuma, Morgan"), told(reopened))

        reopened.closeTurnedNews()
        assertEquals(emptyList(), told(reopened))
        assertEquals(emptyList(), told(open(database)))
        database.close()
    }

    @Test
    fun oneThatHadLeftMazzoDoesNotWarnWhenItComesBackAsAnother() = turnedTest { mazzo ->
        own(mazzo, "EB06-004" to 1)
        publish(mazzo, null)

        publish(mazzo, morgan, date = "2026-12-25")

        assertEquals(emptyList(), told(mazzo))
    }

    private fun turnedTest(test: suspend TestScope.(Mazzo) -> Unit) = runTest {
        val database = testDatabase()
        test(open(database))
        database.close()
    }

    private fun TestScope.open(database: MazzoDatabase): Mazzo {
        val mazzo = mazzo(database, clock = clock) { published }
        mazzo.opened()
        runCurrent()
        return mazzo
    }

    private fun TestScope.publish(mazzo: Mazzo, card: String?, date: String = "2026-12-24") {
        published = catalogue(date, card)
        now += 24.hours
        mazzo.opened()
        runCurrent()
    }

    private fun TestScope.told(mazzo: Mazzo): List<String> {
        runCurrent()
        return mazzo.turnedNews.value.map { "${it.number}: ${it.oldName}, ${it.newName}" }
    }

    private companion object {
        val higuma = """{"number": "EB06-004", "name": "Higuma", "category": "Character", "colors": ["Red"], "cost": 1, "copyLimit": 4,
            "effect": "[On Play] K.O. up to 1 of your opponent's Characters with 2000 base power or less.", "trigger": null,
            "types": ["East Blue", "Mountain Bandits"], "unreleased": true}"""
        val morgan = """{"number": "EB06-004", "name": "Morgan", "category": "Character", "colors": ["Red"], "cost": 5, "copyLimit": 4,
            "effect": "[Blocker] (After your opponent declares an attack, you may rest this card.)", "trigger": null, "types": ["East Blue", "Navy"]}"""

        fun String.official() = replace(""", "unreleased": true""", "")

        /** The test Catalogue as published on [date], perhaps with one more [card] and, if it is official, its Printing. */
        fun catalogue(date: String, card: String?) = testCatalogue
            .replaceFirst("{", """{"published": "$date",""")
            .replace(""""cards": [""", """"cards": [${card?.let { "$it," }.orEmpty()}""")
            .replace(
                """"printings": [""",
                """"printings": [""" + if (card == null || "unreleased" in card) "" else
                    """{"language": "en", "id": "EB06-004", "card": "EB06-004", "product": "EAST BLUE", "rarity": "Rare", "picture": "", "retired": false},""",
            )
    }
}
