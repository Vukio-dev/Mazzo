package com.vukio.mazzo

import androidx.room3.RoomDatabase
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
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
fun TestScope.mazzo(database: MazzoDatabase) = Mazzo(database, backgroundScope) { testCatalogue }

private val testCatalogue = parseCatalogue(
    """
    {
      "cards": [
        {"game": "one-piece", "number": "OP01-001", "name": "Roronoa Zoro", "copyLimit": 1},
        {"game": "one-piece", "number": "OP01-016", "name": "Nami", "copyLimit": 4},
        {"game": "one-piece", "number": "OP01-025", "name": "Roronoa Zoro", "copyLimit": 4},
        {"game": "one-piece", "number": "OP01-075", "name": "Mr.1(Daz.Bonez)", "copyLimit": null},
        {"game": "one-piece", "number": "OP01-040", "name": "Kin'emon", "copyLimit": 4},
        {"game": "one-piece", "number": "OP02-108", "name": "T-Bone", "copyLimit": 4},
        {"game": "one-piece", "number": "OP03-053", "name": "Bell-mère", "copyLimit": 4},
        {"game": "one-piece", "number": "OP10-016", "name": "Monkey.D.Luffy", "copyLimit": 4},
        {"game": "one-piece", "number": "P-001", "name": "Roronoa Zoro", "copyLimit": 4}
      ],
      "printings": [
        {"language": "en", "id": "OP01-001", "card": "OP01-001", "product": "ROMANCE DAWN", "rarity": "Leader", "retired": false},
        {"language": "en", "id": "OP01-016", "card": "OP01-016", "product": "ROMANCE DAWN", "rarity": "Rare", "retired": false},
        {"language": "en", "id": "OP01-016_p1", "card": "OP01-016", "product": "ROMANCE DAWN", "rarity": "Rare", "retired": false},
        {"language": "en", "id": "OP01-016_p2", "card": "OP01-016", "product": "HEROINES", "rarity": "Special", "retired": true},
        {"language": "en", "id": "OP01-025", "card": "OP01-025", "product": "ROMANCE DAWN", "rarity": "SuperRare", "retired": false},
        {"language": "en", "id": "OP01-075", "card": "OP01-075", "product": "ROMANCE DAWN", "rarity": "Common", "retired": false},
        {"language": "en", "id": "OP01-040", "card": "OP01-040", "product": "Booster", "rarity": "Common", "retired": false},
        {"language": "en", "id": "OP02-108", "card": "OP02-108", "product": "Booster", "rarity": "Common", "retired": false},
        {"language": "en", "id": "OP03-053", "card": "OP03-053", "product": "Booster", "rarity": "Common", "retired": false},
        {"language": "en", "id": "OP10-016", "card": "OP10-016", "product": "ROYAL BLOOD", "rarity": "Rare", "retired": false},
        {"language": "en", "id": "P-001", "card": "P-001", "product": "Promotion card", "rarity": "Promo", "retired": false}
      ]
    }
    """
)
