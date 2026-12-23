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
        {"game": "one-piece", "number": "OP01-001", "name": "Roronoa Zoro", "category": "Leader", "colors": ["Red"], "cost": 5, "copyLimit": 1},
        {"game": "one-piece", "number": "OP01-016", "name": "Nami", "category": "Character", "colors": ["Red"], "cost": 1, "copyLimit": 4},
        {"game": "one-piece", "number": "OP01-025", "name": "Roronoa Zoro", "category": "Character", "colors": ["Red"], "cost": 3, "copyLimit": 4},
        {"game": "one-piece", "number": "OP01-075", "name": "Mr.1(Daz.Bonez)", "category": "Character", "colors": ["Blue"], "cost": 4, "copyLimit": null},
        {"game": "one-piece", "number": "OP01-040", "name": "Kin'emon", "category": "Character", "colors": ["Green"], "cost": 6, "copyLimit": 4},
        {"game": "one-piece", "number": "OP02-108", "name": "T-Bone", "category": "Character", "colors": ["Black"], "cost": 2, "copyLimit": 4},
        {"game": "one-piece", "number": "OP02-024", "name": "Moby Dick", "category": "Stage", "colors": ["Red"], "cost": 2, "copyLimit": 4},
        {"game": "one-piece", "number": "OP02-068", "name": "Gum-Gum Rain", "category": "Event", "colors": ["Blue"], "cost": null, "copyLimit": 4},
        {"game": "one-piece", "number": "OP03-022", "name": "Arlong", "category": "Leader", "colors": ["Green", "Yellow"], "cost": 4, "copyLimit": 1},
        {"game": "one-piece", "number": "OP03-053", "name": "Bell-mère", "category": "Character", "colors": ["Blue"], "cost": 1, "copyLimit": 4},
        {"game": "one-piece", "number": "OP10-016", "name": "Monkey.D.Luffy", "category": "Character", "colors": ["Red"], "cost": 2, "copyLimit": 4},
        {"game": "one-piece", "number": "P-001", "name": "Roronoa Zoro", "category": "Character", "colors": ["Red"], "cost": 6, "copyLimit": 4}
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
        {"language": "en", "id": "OP02-024", "card": "OP02-024", "product": "PARAMOUNT WAR", "rarity": "Common", "retired": false},
        {"language": "en", "id": "OP02-068", "card": "OP02-068", "product": "PARAMOUNT WAR", "rarity": "Common", "retired": false},
        {"language": "en", "id": "OP03-022", "card": "OP03-022", "product": "PILLARS OF STRENGTH", "rarity": "Leader", "retired": false},
        {"language": "en", "id": "OP03-053", "card": "OP03-053", "product": "Booster", "rarity": "Common", "retired": false},
        {"language": "en", "id": "OP10-016", "card": "OP10-016", "product": "ROYAL BLOOD", "rarity": "Rare", "retired": false},
        {"language": "en", "id": "P-001", "card": "P-001", "product": "Promotion card", "rarity": "Promo", "retired": false}
      ]
    }
    """
)
