package com.vukio.mazzo

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** Which boosters and starter decks can bring what is left to buy for a Deck. */
@OptIn(ExperimentalCoroutinesApi::class)
class BoostersTest {
    private val server = SimulatedServer()

    @Test
    fun aBoosterCountsWithoutItsSpecialVersionsAndAStarterDeckWithAll() = boostersTest(
        listOf(
            "OP01-001 Common in $dawn",
            "OP01-002_r1 SuperRare in $dawn",
            "OP01-003_p1 Rare in $dawn",
            "OP01-004 Special in $dawn",
            "OP01-005_r1 TreasureRare in $dawn",
            "OP01-006 SecretRare in $dawn",
            "OP01-003_p2 Rare in $hats",
            "OP01-004_p1 Special in ULTRA DECK -The Three Captains- [ST-10]",
        ),
    ) { mazzo, deck ->
        putAll(mazzo, deck, 1..6)

        assertEquals(listOf("OP-01: OP01-001, OP01-002, OP01-006, 2 rare"), boosters(mazzo, deck))
        assertEquals(listOf("ST-01: OP01-003, 0 rare", "ST-10: OP01-004, 0 rare"), starterDecks(mazzo, deck))
        assertEquals(listOf("OP01-005: OP-01"), inNone(mazzo, deck))
    }

    @Test
    fun whatIsNotSoldByThatNameIsNeverThere() = boostersTest(
        listOf(
            "OP01-001 Promo in Promotion card",
            "OP01-002 Common in Other Product Card",
            "OP01-003_p1 Rare in $dawn",
            "OP01-003_p2 Rare in $wars",
            "OP01-003_p3 Special in $wars",
            "OP01-004 Common in $wars",
            "OP01-004_p1 Promo in Promotion card",
        ),
        retired = "OP01-004",
    ) { mazzo, deck ->
        putAll(mazzo, deck, 1..4)

        assertEquals(emptyList(), boosters(mazzo, deck))
        assertEquals(emptyList(), starterDecks(mazzo, deck))
        assertEquals(listOf("OP01-001: ", "OP01-002: ", "OP01-003: OP-01, OP-02", "OP01-004: "), inNone(mazzo, deck))
    }

    @Test
    fun onlyTheCardsUnderBuyCount() = boostersTest((1..4).map { "OP01-00$it Common in $dawn" }) { mazzo, deck ->
        val luis = signIn(mazzo(testDatabase(), catalogue((1..4).map { "OP01-00$it Common in $dawn" }), server = server.device()), "Luis")
        signIn(mazzo, "Ana")
        luis.requestFriend(mazzo.friends.value!!.code)
        mazzo.requestFriend(luis.friends.value!!.code)
        own(luis, "OP01-002" to 1)
        luis.sync()
        mazzo.sync()
        own(mazzo, "OP01-001" to 1)
        putAll(mazzo, deck, 1..3)
        assertEquals(listOf("OP-01: OP01-003, 0 rare"), boosters(mazzo, deck))

        val asked = decks(mazzo).single().toAsk.single()
        mazzo.buyInstead(deck, asked.cards.single().row.card, asked.friend)
        assertEquals(listOf("OP-01: OP01-002, OP01-003, 0 rare"), boosters(mazzo, deck))
    }

    @Test
    fun mostCardsGoFirstThenMostCopiesThenTheNewest() = boostersTest(
        listOf(
            "OP01-001 Common in $dawn",
            "OP01-002 Common in $dawn",
            "OP01-003 Common in $wars",
            "OP01-004 Common in BOOSTER PACK -OLD- [OP-03]",
            "OP01-005 Common in BOOSTER PACK -NEW- [OP-04]",
            "OP01-006 Common in BOOSTER PACK -UNKNOWN- [OP-05]",
        ),
        released = mapOf("OP-01" to "2022-12-02", "OP-02" to "2023-03-10", "OP-03" to "2023-06-30", "OP-04" to "2023-09-22"),
    ) { mazzo, deck ->
        putAll(mazzo, deck, 1..6)
        put(mazzo, deck, "OP01-003" to 1)

        val found = shown(mazzo, deck).boosters
        assertEquals(listOf("OP-01", "OP-02", "OP-04", "OP-03", "OP-05"), found.map { it.code })
        assertEquals(listOf("OP-01", "OP-02", "OP-04"), found.best().map { it.code })
        assertEquals(listOf(2, 2, 1, 1, 1), found.map { it.copies })
    }

    @Test
    fun aProductKnowsWhatItsCardsCostOneByOne() = boostersTest(
        listOf("OP01-001 Common in $dawn", "OP01-002 Rare in $dawn", "OP01-003 Rare in $dawn"),
    ) { mazzo, deck ->
        putAll(mazzo, deck, 1..3)
        put(mazzo, deck, "OP01-001" to 2)

        val dawn = shown(mazzo, deck).boosters.single()

        assertEquals(BuyTotal(cents = 340, cardsWithoutPrice = 1), dawn.cost(mapOf("OP01-001" to 80, "OP01-002" to 100, "OP01-003" to null)))
        assertEquals("Romance Dawn", dawn.name)
        assertEquals(listOf("Common", "Rare", "Rare"), dawn.cards.map { it.printing.rarity })
    }

    @Test
    fun aProductHasThePictureThatTheOfficialListGives() = boostersTest(
        listOf("OP01-001 Common in $dawn", "OP01-002 Common in $wars", "OP01-003 Common in $hats"),
        released = mapOf("OP-01" to "2022-12-02", "OP-02" to "2023-03-10"),
        pictures = mapOf("OP-01" to "https://example.com/op01.webp"),
    ) { mazzo, deck ->
        putAll(mazzo, deck, 1..3)

        val found = shown(mazzo, deck)
        // OP-02 has none in the list, and ST-01 is not in it. Both show their code and name.
        assertEquals(listOf("OP-02" to null, "OP-01" to "https://example.com/op01.webp"), found.boosters.map { it.code to it.picture })
        assertEquals(listOf("ST-01" to null), found.starterDecks.map { it.code to it.picture })
    }

    @Test
    fun itWorksWithoutConnection() = boostersTest(listOf("OP01-001 Common in $dawn")) { mazzo, deck ->
        server.isReachable = false
        putAll(mazzo, deck, 1..1)

        assertEquals(listOf("OP-01: OP01-001, 0 rare"), boosters(mazzo, deck))
        assertEquals(null, shown(mazzo, deck).boosters.single().cost(emptyMap()))
    }

    @Test
    fun theScreenClosesOnceNothingIsLeftToBuy() = boostersTest(listOf("OP01-001 Common in $dawn")) { mazzo, deck ->
        putAll(mazzo, deck, 1..1)
        mazzo.open(OpenBuy(deck))
        mazzo.open(OpenBoosters(deck))

        own(mazzo, "OP01-001" to 1)

        assertEquals(OpenDeck(deck), mazzo.navigation.value.screen)
    }

    private val dawn = "BOOSTER PACK -ROMANCE DAWN- [OP-01]"
    private val wars = "BOOSTER PACK -PARAMOUNT WAR- [OP-02]"
    private val hats = "STARTER DECK -Straw Hat Crew- [ST-01]"

    private fun boostersTest(
        printings: List<String>,
        released: Map<String, String> = emptyMap(),
        retired: String? = null,
        pictures: Map<String, String> = emptyMap(),
        test: suspend TestScope.(Mazzo, String) -> Unit,
    ) = runTest {
        val database = testDatabase()
        val mazzo = mazzo(database, catalogue(printings, released, retired, pictures), server = server.device())
        test(mazzo, create(mazzo, "Zoro"))
        database.close()
    }

    /** With [printings] such as `OP01-001_p1 Common in Promotion card`. */
    private fun catalogue(
        printings: List<String>, released: Map<String, String> = emptyMap(), retired: String? = null, pictures: Map<String, String> = emptyMap(),
    ): Catalogue {
        val parts = printings.map { it.substringBefore(" in ").split(" ") + it.substringAfter(" in ") }
        val cards = parts.map { it[0].substringBefore("_") }.distinct().joinToString {
            """{"number": "$it", "name": "$it", "category": "Character", "colors": ["Red"], "cost": 1, "copyLimit": 4}"""
        }
        val rows = parts.joinToString { (id, rarity, product) ->
            """{"language": "en", "id": "$id", "card": "${id.substringBefore("_")}", "product": "$product", "rarity": "$rarity",
                "picture": "", "retired": ${id == retired}}"""
        }
        val products = released.entries.joinToString { (code, day) ->
            """{"code": "$code", "name": "", "released": "$day", "picture": ${pictures[code]?.let { "\"$it\"" }}}"""
        }
        return parseCatalogue("""{"cards": [$cards], "printings": [$rows], "products": [$products]}""")
    }

    private suspend fun TestScope.putAll(mazzo: Mazzo, deck: String, positions: IntRange) =
        put(mazzo, deck, *positions.map { "OP01-00$it" to 1 }.toTypedArray())

    private suspend fun TestScope.shown(mazzo: Mazzo, deck: String): ProductsToBuy {
        runCurrent()
        return mazzo.productsToBuy(deck).first()
    }

    private suspend fun TestScope.boosters(mazzo: Mazzo, deck: String) = shown(mazzo, deck).boosters.map { it.asText() }
    private suspend fun TestScope.starterDecks(mazzo: Mazzo, deck: String) = shown(mazzo, deck).starterDecks.map { it.asText() }

    private fun ProductToBuy.asText() = "$code: ${cards.joinToString { it.row.card.number }}, $rareCards rare"

    /** The Cards in no product, with where they are only as a special version. */
    private suspend fun TestScope.inNone(mazzo: Mazzo, deck: String) =
        shown(mazzo, deck).inNone.map { "${it.row.card.number}: ${it.specialIn.joinToString()}" }
}
