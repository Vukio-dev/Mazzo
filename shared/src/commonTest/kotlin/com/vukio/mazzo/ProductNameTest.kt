package com.vukio.mazzo

import kotlin.test.Test
import kotlin.test.assertEquals

/** What the app shows of the products of the official card list. */
class ProductNameTest {
    @Test
    fun namesLoseTheirCapitalsAndTheTypeOfProduct() {
        assertEquals("Romance Dawn [OP-01]", shown("BOOSTER PACK -ROMANCE DAWN- [OP-01]"))
        assertEquals("The Azure Sea’s Seven [OP14-EB04]", shown("BOOSTER PACK -THE AZURE SEA’S SEVEN- [OP14-EB04]"))
        assertEquals("Emperors in the New World [OP-09]", shown("BOOSTER PACK -EMPERORS IN THE NEW WORLD- [OP-09]"))
        assertEquals("Purple/Black Monkey.D.Luffy [ST-26]", shown("STARTER DECK -PURPLE/BLACK Monkey.D.Luffy- [ST-26]"))
        assertEquals("3D2Y [ST-14]", shown("STARTER DECK -3D2Y- [ST-14]"))
    }

    @Test
    fun otherTextsStayAsTheyAre() {
        for (product in listOf("Promotion card", "Other Product Card", "ROMANCE DAWN", "")) assertEquals(product, shown(product))
    }

    private fun shown(product: String) =
        Printing("en", "OP01-001", "OP01-001", product, rarity = "", picture = "", isRetired = false, block = null).productName
}
