package dev.vukio.mazzo

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest

/** What stops a Deck from being Legal, at the app seam, with a small set of rules and a controlled clock. */
class DeckRulesTest {
    private var now = Instant.parse("2026-12-23T12:00:00Z")
    private val clock = object : Clock {
        override fun now() = now
    }

    private fun card(number: String, colour: String = "Red", limit: Int? = 4, type: String = "Character") =
        """{"number": "$number", "name": "$number", "category": "$type", "colors": ["$colour"], "cost": 1,
            "copyLimit": $limit, "effect": "What $number does."}"""

    private fun printing(number: String, block: Int?, suffix: String = "") =
        """{"language": "en", "id": "$number$suffix", "card": "$number", "product": "", "rarity": "", "block": $block,
            "picture": "", "retired": false}"""

    private val catalogue = """{
        "cards": [${
        listOf(
            card("L-01", type = "Leader", limit = 1),
            card("L-02", type = "Leader", limit = 1, colour = "Blue"),
            card("L-03", type = "Leader", limit = 1),
            card("A-01"), card("A-02"), card("A-03"), card("A-04"), card("A-05"),
            card("FREE-1", limit = null),
            card("BLUE-1", colour = "Blue"),
            card("OLD-1"), card("OLD-2"), card("OLD-3"), card("OLD-4"), card("NONE-1"), card("SOON-1"),
        ).joinToString()
    }],
        "printings": [${
        (listOf("L-01", "L-02", "L-03", "A-01", "A-02", "A-03", "A-04", "A-05", "FREE-1", "BLUE-1").map { printing(it, 3) } + listOf(
            printing("OLD-1", 1),
            // Reprinted.
            printing("OLD-2", 1), printing("OLD-2", 3, suffix = "_r1"),
            printing("OLD-3", 1),
            printing("OLD-4", 1),
            printing("NONE-1", null),
            printing("SOON-1", 2),
        )).joinToString()
    }],
        "rules": {
            "standardBlocks": [{"from": "2026-04-01", "blocks": [2, 3]}, {"from": "2027-04-01", "blocks": [3, 4]}],
            "blockExceptions": [
                {"from": "2026-04-01", "block": null, "cards": ["OLD-3"]},
                {"from": "2026-04-01", "block": 2, "cards": ["OLD-4"]}
            ],
            "banned": [{"from": "2026-11-27", "cards": ["A-01"]}, {"from": "2027-01-22", "cards": ["A-05"]}],
            "restricted": [{"from": "2026-11-27", "cards": ["A-02"]}],
            "bannedPairs": [
                {"from": "2026-11-27", "cards": ["A-03", "A-04"]},
                {"from": "2026-11-27", "cards": ["L-02", "A-03"]},
                {"from": "2026-11-27", "cards": ["L-01", "L-03"]}
            ],
            "leadersWithOwnRule": ["L-02"]
        }
    }"""

    private fun rulesTest(test: suspend TestScope.(Mazzo) -> Unit) = runTest {
        val database = testDatabase()
        test(mazzo(database, parseCatalogue(catalogue), clock))
        database.close()
    }

    private fun DeckProblem.asText() = listOfNotNull(card?.number, reason, with?.number).joinToString(" ")

    private fun TestScope.problems(mazzo: Mazzo) = decks(mazzo).single().problems.map { it.asText() }

    @Test
    fun anUnfinishedDeckHasNoProblems() = rulesTest { mazzo ->
        val deck = create(mazzo, "Zoro")
        assertEquals(emptyList(), problems(mazzo))

        put(mazzo, deck, "A-03" to 4, "FREE-1" to 5, "BLUE-1" to 1)

        assertEquals(emptyList(), problems(mazzo))
    }

    @Test
    fun aCardWithAProblemIsStillToBuyAndKeepsItsMark() = rulesTest { mazzo ->
        val deck = create(mazzo, "Zoro")

        put(mazzo, deck, "L-01" to 1, "A-01" to 2)

        assertEquals(
            listOf("L-01 x1 []", "A-01 x2 [A-01 Banned]"),
            decks(mazzo).single().toBuy.map { row -> "${row.card.number} x${row.missing} ${row.problems.map { it.asText() }}" },
        )
    }

    @Test
    fun mainHasAtMost50Cards() = rulesTest { mazzo ->
        val deck = create(mazzo, "Zoro")
        put(mazzo, deck, "L-01" to 1, "FREE-1" to 50)
        assertEquals(emptyList(), problems(mazzo))

        put(mazzo, deck, "FREE-1" to 1)

        assertEquals(listOf("TooManyCards"), problems(mazzo))
    }

    @Test
    fun eachCardSaysWhatIsWrongWithIt() = rulesTest { mazzo ->
        val deck = create(mazzo, "Zoro")

        put(mazzo, deck, "L-01" to 1, "A-01" to 1, "A-02" to 2, "A-03" to 5, "BLUE-1" to 1)

        assertEquals(listOf("A-01 Banned", "A-02 Restricted", "A-03 CopyLimit", "BLUE-1 Colour"), problems(mazzo))
        assertEquals(
            listOf(listOf("A-01 Banned"), listOf("A-02 Restricted"), listOf("A-03 CopyLimit"), listOf("BLUE-1 Colour")),
            decks(mazzo).single().main.map { row -> row.problems.map { it.asText() } },
        )

        val main = decks(mazzo).single().main.map { it.card }
        main.forEach { mazzo.takeFromDeck(deck, it) }

        // Those at 0 that stay on the screen no longer count, and one Copy of a restricted Card is allowed.
        assertEquals(emptyList(), problems(mazzo))
    }

    @Test
    fun aBannedPairShowsOnBothCardsAndCountsOnce() = rulesTest { mazzo ->
        val deck = create(mazzo, "Zoro")

        put(mazzo, deck, "A-03" to 1, "A-04" to 1)

        assertEquals(listOf("A-03 BannedPair A-04"), problems(mazzo))
        assertEquals(
            listOf("A-03 BannedPair A-04", "A-04 BannedPair A-03"),
            decks(mazzo).single().main.flatMap { it.problems }.map { it.asText() },
        )
    }

    @Test
    fun aLeaderCanBePartOfABannedPair() = rulesTest { mazzo ->
        val deck = create(mazzo, "Law")

        put(mazzo, deck, "L-02" to 1, "A-03" to 1)

        assertEquals(listOf("A-03 Colour", "A-03 BannedPair L-02"), problems(mazzo))
        assertEquals("L-02 BannedPair A-03", decks(mazzo).single().leader!!.problems.single().asText())
    }

    @Test
    fun rotationOnlyAppliesToStandardAndBansToBothFormats() = runTest {
        val database = testDatabase()
        val mazzo = mazzo(database, parseCatalogue(catalogue), clock)
        val deck = create(mazzo, "Zoro")

        put(mazzo, deck, "OLD-1" to 1, "OLD-2" to 1, "OLD-3" to 1, "OLD-4" to 1, "NONE-1" to 1, "A-01" to 1)
        assertEquals(listOf("A-01 Banned", "OLD-1 Block"), problems(mazzo))

        mazzo.changeFormat(deck, Format.Extra)

        assertEquals(listOf("A-01 Banned"), problems(mazzo))
        assertEquals(Format.Extra, decks(mazzo(database, parseCatalogue(catalogue), clock)).single().format)
        database.close()
    }

    @Test
    fun owningAPrintingThatTheCatalogueLacksDoesNotBringItsCardBackToStandard() = runTest {
        val database = testDatabase()
        val newer = catalogue.replace(printing("OLD-1", 1), "${printing("OLD-1", 1)}, ${printing("OLD-1", 1, suffix = "_p1")}")
        own(mazzo(database, parseCatalogue(newer), clock), "OLD-1_p1" to 1)
        val mazzo = mazzo(database, parseCatalogue(catalogue), clock)

        put(mazzo, create(mazzo, "Zoro"), "OLD-1" to 1)

        assertEquals(1, decks(mazzo).single().main.single().owned)
        assertEquals(listOf("OLD-1 Block"), problems(mazzo))
        database.close()
    }

    @Test
    fun aRuleIsAnnounced30DaysBeforeAndAppliesOnItsDay() = rulesTest { mazzo ->
        val deck = create(mazzo, "Zoro")
        // Those in the Deck already, to check that a problem of today is not announced too.
        put(mazzo, deck, "A-01" to 1, "A-05" to 1, "SOON-1" to 1, "OLD-4" to 1)
        fun notices() = decks(mazzo).single().notices.map { "${it.from} ${it.problem.asText()}" }

        now = Instant.parse("2026-12-22T12:00:00Z")
        mazzo.opened()
        assertEquals(emptyList(), notices())

        now += 1.days
        mazzo.opened()
        assertEquals(listOf("2027-01-22 A-05 Banned"), notices())
        assertEquals(listOf("A-01 Banned"), problems(mazzo))

        now = Instant.parse("2027-01-22T00:00:00Z")
        mazzo.opened()
        assertEquals(emptyList(), notices())
        assertEquals(listOf("A-01 Banned", "A-05 Banned"), problems(mazzo))

        now = Instant.parse("2027-03-31T12:00:00Z")
        mazzo.opened()
        // The exception counts as a Card of block 2, which also leaves.
        assertEquals(listOf("2027-04-01 OLD-4 Block", "2027-04-01 SOON-1 Block"), notices())
    }

    @Test
    fun aLeaderWithItsOwnRuleShowsItsText() = rulesTest { mazzo ->
        val deck = create(mazzo, "Zoro")
        put(mazzo, deck, "L-01" to 1)
        assertEquals(null, decks(mazzo).single().leaderRule)

        put(mazzo, deck, "L-02" to 1)

        assertEquals("What L-02 does.", decks(mazzo).single().leaderRule)
        assertEquals(emptyList(), problems(mazzo))
    }

    @Test
    fun onceThereIsALeaderTheSearchHidesWhatWouldNotBeLegal() = rulesTest { mazzo ->
        val deck = create(mazzo, "Zoro")
        suspend fun found(query: String, withIllegal: Boolean = false) =
            mazzo.searchForDeck(deck, Browsing(query), withIllegal).first().map { it.card.number }

        assertEquals(listOf("A-01", "A-02", "A-03", "A-04", "A-05"), found("a"))

        // More Copies than allowed do not hide a Card, or it would go while the player taps +.
        put(mazzo, deck, "L-01" to 1, "A-02" to 2, "A-03" to 5)

        assertEquals(listOf("A-02", "A-03", "A-05"), found("a"))
        assertEquals(listOf("A-01", "A-02", "A-03", "A-04", "A-05"), found("a", withIllegal = true))
        assertEquals(emptyList(), found("blue"))
        assertEquals(listOf("OLD-2", "OLD-3", "OLD-4"), found("old"))
        assertEquals(listOf("L-01"), found("l-0"))
        // Another Leader would take the place of this one, so neither its colours nor a pair with it matter.
        assertEquals(listOf("L-01", "L-02", "L-03"), found("l-0", withIllegal = true))
        assertEquals(emptyList(), mazzo.searchForDeck(deck, Browsing("l-03"), withIllegal = true).first().single().problems)
        assertEquals(
            listOf("A-04 BannedPair A-03"),
            mazzo.searchForDeck(deck, Browsing("a 04"), withIllegal = true).first().single().problems.map { it.asText() },
        )
    }
}
