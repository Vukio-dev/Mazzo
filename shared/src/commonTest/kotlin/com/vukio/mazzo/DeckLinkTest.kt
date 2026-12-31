package com.vukio.mazzo

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

private const val PAGE = "https://oplaytcg.com/deck-builder"

/** Decks that go to oplaytcg.com and come from it in a link, at the app seam. */
@OptIn(ExperimentalCoroutinesApi::class)
class DeckLinkTest {
    @Test
    fun aRealLinkBecomesItsDeckAndIsWrittenBackIdentically() {
        // Published in an issue of OPlay-tcg-plus.
        comesBackIdentical(
            "2gNAMgIIA-IMEXCRAJASjtAGgOxB4hsROJHEviZAIAGkADXBJADhKgGgA",
            """
            1xOP13-003
            4xEB04-007
            4xEB06-034
            2xEB06-036
            3xOP09-004
            3xOP09-118
            2xOP13-007
            4xOP13-065
            2xOP13-067
            4xOP13-068
            4xOP13-072
            4xOP13-075
            3xOP13-076
            2xOP16-003
            3xP-107
            4xST18-001
            2xST21-003
            """.trimIndent(),
        )
        // Copied from the site by the maintainer, with more than 4 Copies of a Card.
        comesBackIdentical(
            "2gBDwZD_iBxB4hcQ-InEXiNxH4kcSV559BgxWsG7UQ0",
            "1xOP01-060\n" + (63..72).joinToString("") { "4xOP01-0$it\n" } + "2xOP01-073\n8xOP01-075",
        )
    }

    /** The worked example of the research. */
    @Test
    fun anUnfinishedDeckIsWrittenInOrder() =
        comesBackIdentical("2gBAEJBDgzkAACBAgYgu", "1xOP01-001\n4xOP01-016\n4xOP01-025\n1xP-001\n2xST01-012")

    @Test
    fun anyDeckThatFitsComesBackTheSame() {
        for (list in listOf(
            "4xOP01-016",
            "1xOP01-001",
            "5xOP01-016\n4xOP01-025",
            "1xOP03-022\n127xOP01-016\n5xOP01-025\n1xOP01-075\n4xPRB01-001",
            (1..127).joinToString("\n") { "1xOP05-${"$it".padStart(3, '0')}" },
        )) comesBack(list)
    }

    @Test
    fun aDeckThatDoesNotFitHasNoLink() {
        for (list in listOf(
            "128xOP01-016",
            (1..128).joinToString("\n") { "1xOP05-${"$it".padStart(3, '0')}" },
            // Mazzo does not know how a code says this Set.
            "1xOP01-001\n4xXY01-001",
        )) linkTest(list) { mazzo ->
            assertEquals(null, created(mazzo, list).link, list)
        }
    }

    @Test
    fun theLinkIsFoundInsideOtherTextAndWinsOverAList() = mazzoTest { mazzo ->
        val link = "$PAGE?d=2gBAEJBDgzkAACBAgYgu"
        for (text in listOf(
            link, "$link&s=copy", "$PAGE?s=share&d=2gBAEJBDgzkAACBAgYgu", "Look at my deck! #OnePiece $link&s=share", "($link).", "$link#top",
            "3xOP01-040\n$link\n3xOP01-040",
        )) assertEquals(mapOf("ST01-012" to 2), ready(mazzo, text).unknown, text)
        assertEquals("Roronoa Zoro, 9/50", ready(mazzo, link).let { "${it.leader?.name}, ${it.counter}" })
    }

    @Test
    fun anotherAddressIsNotALink() = mazzoTest { mazzo ->
        for (address in listOf(
            "http://oplaytcg.com/deck-builder?d=", "https://www.oplaytcg.com/deck-builder?d=", "https://oplaytcg.com.example.com/deck-builder?d=",
            "https://oplaytcg.com/decks?d=", "https://oplaytcg.com/deck-builder/new?d=", "$PAGE?id=",
        )) {
            mazzo.importDeck("${address}2gBAEJBDgzkAACBAgYgu")
            runCurrent()
            assertEquals(DeckImport.Reason.NoDeck, mazzo.reason, address)
        }
        assertEquals("3/50", ready(mazzo, "$PAGE\n3xOP01-040").counter)
    }

    @Test
    fun aDamagedLinkSaysSoAndCreatesNothing() = mazzoTest { mazzo ->
        val code = "2gBAEJBDgzkAACBAgYgu"
        val damaged = listOf(
            "", "2", "2g",
            // Another version, a character too few, one too many, one changed and one from outside the alphabet.
            "3" + code.drop(1), code.dropLast(1), code + "A", code.replace("JB", "JC"), code.replace("JB", "J*"),
            "$code&d=$code",
            // From here on, the check character is right.
            // No Cards.
            coded("0" + "0000000"),
            // One Card less and one more than it says.
            coded("0" + "0000010" + NAMI), coded("0" + "0000001" + NAMI + NAMI),
            // Something in the fill.
            coded("0" + "0000001" + NAMI + "0001"),
            // The set of the Card before, without one.
            coded("0" + "0000001" + "1" + "0000010000" + "11"),
            // Families and a set that do not exist.
            coded("0" + "0000001" + "0" + "0101" + "0000001" + "0000010000" + "11"),
            coded("0" + "0000001" + "0" + "1110" + "0000001" + "0000010000" + "11"),
            coded("0" + "0000001" + "0" + "0100" + "0000001" + "0000010000" + "11"),
            // A number in full that is not one, and one without Copies.
            coded("0" + "0000001" + inFull("OP01/016", 8)), coded("0" + "0000001" + inFull("OP01-016", 0)),
            // Which set the last Card has is not clear.
            coded("0" + "0000011" + NAMI + inFull("OP02-024", 8) + "1" + "0000010000" + "11"),
        )
        for (wrong in damaged) {
            mazzo.importDeck("4xOP01-016\n$PAGE?d=$wrong")
            runCurrent()
            assertEquals(DeckImport.Reason.UnreadableLink, mazzo.reason, wrong)
        }
        mazzo.createImported("Nami")
        assertEquals(emptyList(), decks(mazzo))
    }

    @Test
    fun aBareCodeIsReadAsItsLink() = mazzoTest { mazzo ->
        val code = "2gBAEJBDgzkAACBAgYgu"
        val linked = ready(mazzo, "$PAGE?d=$code")
        for (text in listOf(code, "  $code ", "\n$code\r\n", "\u00A0$code\t")) assertEquals(linked.copy(text = text), ready(mazzo, text), text)
    }

    @Test
    fun aBareCodeIsOnlyReadWholeAndUndamaged() = mazzoTest { mazzo ->
        val code = "2gBAEJBDgzkAACBAgYgu"
        for (text in listOf(
            "Look: $code", "$code.", "$code $code", "d=$code", code.chunked(10).joinToString("\n"),
            // Another version, a character too few, one too many and one changed.
            "3" + code.drop(1), code.dropLast(1), code + "A", code.replace("JB", "JC"),
            // The check character is right, but it says one Card more than it has, or one less.
            coded("0" + "0000010" + NAMI), coded("0" + "0000001" + NAMI + NAMI),
        )) {
            mazzo.importDeck(text)
            runCurrent()
            assertEquals(DeckImport.Reason.NoDeck, mazzo.reason, text)
        }
        assertEquals("3/50", ready(mazzo, "$code\n3xOP01-040").counter)
    }

    /** After a number in full, the Card before is of the same Set whichever one counts. */
    @Test
    fun aCardCanShareTheSetOfOneWithMoreThan4Copies() = mazzoTest { mazzo ->
        val code = coded("0" + "0000011" + NAMI + inFull("OP01-075", 8) + "1" + "0000101000" + "01")
        assertEquals("14/50", ready(mazzo, "$PAGE?d=$code").counter)
    }

    private fun comesBackIdentical(code: String, list: String) = linkTest(list) { mazzo ->
        val deck = created(mazzo, "$PAGE?d=$code&s=copy")
        assertEquals(content(list), content(deck.list))
        assertEquals("$PAGE?d=$code", deck.link)
    }

    private fun comesBack(list: String) = linkTest(list) { mazzo ->
        val link = created(mazzo, list).link!!
        assertEquals(content(list), content(created(mazzo, link).list))
    }

    /** With every Card in [list], and the first as a Leader if it has one Copy. */
    private fun linkTest(list: String, test: suspend TestScope.(Mazzo) -> Unit) = runTest {
        val numbers = list.trim().lines().map { it.substringAfter("x") }
        val leader = numbers.first().takeIf { list.startsWith("1x") && numbers.size < 100 }
        val cards = numbers.map { Card(it, it, null, if (it == leader) "Leader" else "Character", listOf("Red"), 1) }
        val printings = numbers.map { Printing("en", it, it, "", "", "", isRetired = false) }
        val database = testDatabase()
        test(mazzo(database, Catalogue(cards, printings)))
        database.close()
    }

    /** The quantities by number, which a list may split in several lines. */
    private fun content(list: String) = list.trim().lines()
        .groupBy({ it.substringAfter("x") }, { it.substringBefore("x").toInt() }).mapValues { it.value.sum() }

    private val Mazzo.reason get() = (importing.value as? DeckImport.Editing)?.reason

    private fun TestScope.ready(mazzo: Mazzo, text: String): DeckImport.Ready {
        mazzo.importDeck(text)
        runCurrent()
        return assertIs<DeckImport.Ready>(mazzo.importing.value, text)
    }

    private fun TestScope.created(mazzo: Mazzo, text: String): Deck {
        ready(mazzo, text)
        mazzo.createImported("Imported")
        return decks(mazzo).single { OpenDeck(it.id) == mazzo.navigation.value.screen }
    }
}

/** 4 Copies of OP01-016 after a Card of another Set. */
private const val NAMI = "0" + "0000" + "0000001" + "0000010000" + "11"

private fun inFull(number: String, quantity: Int) =
    "0" + "1111" + bits(number.length - 1, 5) + number.map { bits(it.code, 7) }.joinToString("") + bits(quantity, 7)

private fun bits(value: Int, size: Int) = value.toString(2).padStart(size, '0')

/** The code with these [bits] and the check character that they need. */
private fun coded(bits: String): String {
    val alphabet = ('A'..'Z') + ('a'..'z') + ('0'..'9') + '-' + '_'
    val payload = bits.chunked(6).map { alphabet[it.padEnd(6, '0').toInt(2)] }.joinToString("")
    return "2" + payload + alphabet[payload.fold(7) { sum, it -> (31 * sum + it.code) % 4093 } % 64]
}
