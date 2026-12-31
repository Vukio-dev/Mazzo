package dev.vukio.mazzo

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** The Sets and Traits that "Filter and sort" offers, and what choosing them shows. */
@OptIn(ExperimentalCoroutinesApi::class)
class SetsAndTraitsTest {
    @Test
    fun everyWordTypedIsTheBeginningOfAWordOfTheNameOrOfTheCode() = withCards { mazzo ->
        val options = mazzo.ownedFilters.first()
        fun found(query: String) = options.matching(query).map { it.value }

        assertEquals(listOf("Whitebeard Pirates"), found("white pi"))
        for (query in listOf("OP-05", "op5", "awak")) assertEquals(listOf("OP05"), found(query), query)
        // Also the other Sets with that number.
        assertEquals(listOf("OP05", "ST05"), found("05"))
        assertEquals(listOf("P"), found("promo"))
        assertEquals(emptyList(), found("beard"))
    }

    @Test
    fun setsHaveTheNameOfTheEarliestProductWithTheirCodeAndGoInGroupsNewestFirst() = withCards { mazzo ->
        val sets = mazzo.ownedFilters.first().filter { it.kind == FilterKind.CardSet }

        assertEquals(
            listOf(
                "OP14 · The Azure Sea’s Seven" to SetGroup.Boosters,
                "OP05 · Awakening of the New Era" to SetGroup.Boosters,
                "OP01 · Romance Dawn" to SetGroup.Boosters,
                // Without a Product it has not come out yet.
                "EB06" to SetGroup.ExtraBoosters,
                "EB04 · The Azure Sea’s Seven" to SetGroup.ExtraBoosters,
                "ST05 · One Piece Film edition" to SetGroup.StarterDecks,
                "P · Promos" to SetGroup.Others,
            ),
            sets.map { it.label to it.group },
        )
    }

    @Test
    fun traitsGoByNumberOfCardsAndOnlyThoseOwnedAreThere() = withCards { mazzo ->
        val traits = mazzo.ownedFilters.first().filter { it.kind == FilterKind.Trait }

        assertEquals(listOf("Navy" to 3, "Whitebeard Pirates" to 2, "FILM" to 1), traits.map { it.label to it.cards })
    }

    @Test
    fun severalOfOneKindShowAnyOfThemAndBothKindsOnlyThoseWithBoth() = withCards { mazzo ->
        fun shown(browsing: Browsing): List<String> {
            mazzo.browse(browsing)
            runCurrent()
            return mazzo.collection.value!!.map { it.card.number }
        }

        assertEquals(listOf("OP05-001", "OP05-002", "ST05-001"), shown(Browsing(traits = setOf("Whitebeard Pirates", "FILM"))))
        assertEquals(listOf("OP01-001", "OP05-001", "OP05-002"), shown(Browsing(sets = setOf("OP01", "OP05"))))
        val both = Browsing(traits = setOf("Navy"), sets = setOf("OP05"))
        assertEquals(listOf("OP05-002"), shown(both))
        assertEquals(2, both.filters)
    }

    @Test
    fun choosingAgainRemovesIt() = withCards { mazzo ->
        val (navy, op14) = mazzo.ownedFilters.first().let { all -> all.matching("navy").single() to all.matching("op14").single() }

        val chosen = Browsing().toggle(navy.kind, navy.value).toggle(op14.kind, op14.value)

        assertEquals(Browsing(traits = setOf("Navy"), sets = setOf("OP14")), chosen)
        assertEquals(Browsing(), chosen.toggle(op14.kind, op14.value).toggle(navy.kind, navy.value))
    }

    @Test
    fun theSearchFieldSuggestsUpToThreeAndNoneBeforeTyping() = withCards { mazzo ->
        val options = mazzo.ownedFilters.first()
        fun suggested(query: String) = options.suggested(query, Browsing()).map { it.value }

        for (query in listOf("", " - ")) assertEquals(emptyList(), suggested(query), query)
        // Those that begin with what is typed go first, and then those with more Cards.
        assertEquals(listOf("P", "Whitebeard Pirates", "ST05"), suggested("p"))
        assertEquals(listOf("OP05", "OP14", "OP01"), suggested("o"))
    }

    @Test
    fun aSuggestionIsTheSameChoiceAsInThePanelAndEmptiesTheText() = withCards { mazzo ->
        val options = mazzo.ownedFilters.first()
        val navy = options.suggested("n", Browsing()).first()

        val chosen = Browsing(text = "n").choose(navy)

        assertEquals(Browsing(traits = setOf("Navy")), chosen)
        assertEquals(Browsing().toggle(navy.kind, navy.value), chosen)
        // Already chosen, so only the other one that "n" finds is left.
        assertEquals(listOf("OP05"), options.suggested("n", chosen).map { it.value })
    }

    private fun withCards(test: suspend TestScope.(Mazzo) -> Unit) = runTest {
        val database = testDatabase()
        val mazzo = mazzo(database, shipped = parseCatalogue(catalogue))
        own(mazzo, *owned.map { it to 1 }.toTypedArray())
        test(mazzo)
        database.close()
    }

    private val owned = listOf("OP01-001", "OP05-001", "OP05-002", "OP14-001", "EB04-001", "EB06-001", "ST05-001", "P-001")

    /** With one Card more, which nobody owns. */
    private val catalogue: String
        get() {
            val traits = mapOf(
                "OP01-001" to listOf("Navy"),
                "OP02-001" to listOf("Giant"),
                "OP05-001" to listOf("Whitebeard Pirates"),
                "OP05-002" to listOf("Navy", "Whitebeard Pirates"),
                "EB04-001" to listOf("Navy"),
                "ST05-001" to listOf("FILM"),
            )
            val numbers = owned + "OP02-001"
            val cards = numbers.joinToString { number ->
                val own = traits[number].orEmpty().joinToString { "\"$it\"" }
                """{"number": "$number", "name": "Nami", "category": "Character", "colors": ["Red"], "cost": 1, "copyLimit": 4, "types": [$own]}"""
            }
            val printings = numbers.joinToString { number ->
                """{"language": "en", "id": "$number", "card": "$number", "product": "Booster", "rarity": "Common", "picture": "", "retired": false}"""
            }
            val products = listOf(
                Triple("OP-01", "2022-12-02", "BOOSTER PACK -ROMANCE DAWN- [OP-01]"),
                Triple("OP-05", "2023-12-08", "BOOSTER PACK -Awakening of the New Era- [OP-05]"),
                Triple("OP15-EB04", "2026-04-03", "BOOSTER PACK -ADVENTURE ON KAMI’S ISLAND- [OP15-EB04]"),
                Triple("OP14-EB04", "2026-01-16", "BOOSTER PACK -THE AZURE SEA’S SEVEN- [OP14-EB04]"),
                Triple("ST-05", "2022-12-02", "STARTER DECK ONE PIECE FILM edition【ST-05】"),
            ).joinToString { (code, released, name) ->
                """{"code": "$code", "name": "$name", "released": "$released", "picture": null}"""
            }
            return """{"cards": [$cards], "printings": [$printings], "products": [$products]}"""
        }
}
