package dev.vukio.mazzo

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.unit.dp
import dev.vukio.mazzo.resources.Res
import dev.vukio.mazzo.resources.about_prices
import dev.vukio.mazzo.resources.boosters
import dev.vukio.mazzo.resources.boosters_are_luck
import dev.vukio.mazzo.resources.brings_at_least_one
import dev.vukio.mazzo.resources.buy_on_cardmarket
import dev.vukio.mazzo.resources.buy_one_by_one
import dev.vukio.mazzo.resources.can_contain
import dev.vukio.mazzo.resources.hide_cards
import dev.vukio.mazzo.resources.in_no_product
import dev.vukio.mazzo.resources.language
import dev.vukio.mazzo.resources.of_them_rare
import dev.vukio.mazzo.resources.one_by_one
import dev.vukio.mazzo.resources.only_special_in
import dev.vukio.mazzo.resources.see_all
import dev.vukio.mazzo.resources.see_cards
import dev.vukio.mazzo.resources.starter_decks
import dev.vukio.mazzo.resources.which_boosters
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** The boosters and starter decks that can bring what is left to buy for a Deck. Everything but the prices works offline. */
@Composable
fun BoostersScreen(mazzo: Mazzo, id: String, padding: PaddingValues) {
    val decks by mazzo.decks.collectAsState()
    val deck = decks?.find { it.id == id } ?: return
    val products by produceState<ProductsToBuy?>(null, id) { mazzo.productsToBuy(id).collect { value = it } }
    val buying = rememberBuying(mazzo, id, isOpen = true)
    /** The codes of the products with their cards in sight. */
    var expanded by rememberSaveable { mutableStateOf(emptyList<String>()) }
    /** The code of the product whose picture is open. */
    var large by rememberSaveable { mutableStateOf<String?>(null) }
    var hasAllDecks by rememberSaveable { mutableStateOf(false) }
    var hasAllBoosters by rememberSaveable { mutableStateOf(false) }
    // With none, the cards do not say either that they have no price.
    val prices = if (deck.buyTotal(buying.prices) == null) emptyMap() else buying.prices

    PartPage(mazzo, deck, stringResource(Res.string.which_boosters), padding) {
        fullWidth {
            SecondaryText(stringResource(Res.string.boosters_are_luck))
            Column(Modifier.padding(horizontal = 20.dp)) {
                RowButton(stringResource(Res.string.buy_on_cardmarket)) { buying.isOnCardmarket = true }
            }
        }
        val shown = products ?: return@PartPage
        // Once, over the first prices.
        val noted = when {
            prices.isEmpty() -> null
            shown.starterDecks.isNotEmpty() -> Res.string.starter_decks
            shown.boosters.isNotEmpty() -> Res.string.boosters
            else -> Res.string.in_no_product
        }
        fun section(title: StringResource, all: List<ProductToBuy>, hasAll: Boolean, onSeeAll: () -> Unit) =
            productSection(title, title == noted, if (hasAll) all else all.best(), all.size, deck.toBuy.size, expanded, prices, mazzo, onSeeAll, { large = it }) { code ->
                expanded = if (code in expanded) expanded - code else expanded + code
            }
        section(Res.string.starter_decks, shown.starterDecks, hasAllDecks) { hasAllDecks = true }
        section(Res.string.boosters, shown.boosters, hasAllBoosters) { hasAllBoosters = true }
        if (shown.inNone.isNotEmpty()) {
            fullWidth {
                SectionTitle(stringResource(Res.string.in_no_product))
                if (noted == Res.string.in_no_product) PriceNote()
                SecondaryText(stringResource(Res.string.buy_one_by_one))
            }
            fullWidthItems(shown.inNone, key = { "none ${it.row.card.number}" }) { (row, specialIn) ->
                MissingCard(row, row.toBuy, mazzo, priceText(row.card, prices)) {
                    if (specialIn.isNotEmpty()) StateText(MazzoIcons.Info, stringResource(Res.string.only_special_in, specialIn.joinToString()))
                }
            }
        }
    }
    BuyingSheets(deck, buying, mazzo)
    products?.run { starterDecks + boosters }?.find { it.code == large }?.let { LargeProductDialog(it) { large = null } }
}

/** Those [shown] of [all] the products of a kind, for a Deck with [cardsToBuy]. */
private fun LazyGridScope.productSection(
    title: StringResource, hasPriceNote: Boolean, shown: List<ProductToBuy>, all: Int, cardsToBuy: Int, expanded: List<String>, prices: Map<String, Int?>,
    mazzo: Mazzo, onSeeAll: () -> Unit, onEnlarge: (String) -> Unit, onTap: (String) -> Unit,
) {
    if (shown.isEmpty()) return
    fullWidth {
        SectionTitle(stringResource(title))
        if (hasPriceNote) PriceNote()
    }
    fullWidthItems(shown, key = { "product ${it.code}" }) { product ->
        val isExpanded = product.code in expanded
        ProductRow(product, cardsToBuy, prices, isExpanded, { onEnlarge(product.code) }) { onTap(product.code) }
        if (isExpanded) Column(Modifier.padding(start = 20.dp)) {
            product.cards.forEach { (row, printing) ->
                val details = "${row.card.number} · ${printing.rarityName}"
                MissingCard(row, row.toBuy, mazzo, priceText(row.card, prices), details = details) {}
            }
        }
    }
    if (shown.size < all) fullWidth {
        ButtonLine(Modifier.padding(horizontal = 20.dp)) { RowButton(stringResource(Res.string.see_all), onSeeAll) }
    }
}

@Composable
private fun PriceNote() = Column(Modifier.padding(horizontal = 20.dp)) { SmallText(stringResource(Res.string.about_prices)) }

@Composable
private fun ProductRow(
    product: ProductToBuy, cardsToBuy: Int, prices: Map<String, Int?>, isExpanded: Boolean, onEnlarge: () -> Unit, onTap: () -> Unit,
) = CardRow(
    product.name,
    listOfNotNull(product.code, product.released?.let { dateText(dayTime(it), stringResource(Res.string.language)) }).joinToString(" · "),
    avatar = { ProductPicture(product, onEnlarge) },
    onClickLabel = stringResource(if (isExpanded) Res.string.hide_cards else Res.string.see_cards),
    onClick = onTap,
    below = {
        val cards = product.cards.size
        val brings = if (product.isStarterDeck) Res.plurals.brings_at_least_one else Res.plurals.can_contain
        val what = pluralStringResource(brings, cardsToBuy, cards, cardsToBuy)
        // Of a single card, its rarity is in the list.
        val hasRare = !product.isStarterDeck && product.rareCards > 0 && cardsToBuy > 1
        SmallText(if (hasRare) stringResource(Res.string.of_them_rare, what, product.rareCards) else what)
        product.cost(prices)?.let { SmallText(costText(it, Res.string.one_by_one, roughEuros(it.cents.toLong()))) }
    },
) {
    Icon(
        MazzoIcons.Next.outline,
        contentDescription = null,
        Modifier.sizeWithText().rotate(if (isExpanded) 90f else 0f),
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
