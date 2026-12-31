package dev.vukio.mazzo

import androidx.compose.runtime.Composable
import dev.vukio.mazzo.resources.Res
import dev.vukio.mazzo.resources.alternate_art
import dev.vukio.mazzo.resources.reprint
import org.jetbrains.compose.resources.stringResource

/** What the name of a Printing needs, besides its version, to be no other's among those of its Card. */
enum class NameTie { None, Product, Number }

private val versionSuffix = Regex("_([pr])([0-9]+)")

private val Printing.suffix get() = versionSuffix.matchEntire(id.removePrefix(cardNumber))

/** These, each with what it takes to tell it apart from the others. */
fun withNameTies(printings: List<Printing>): List<Printing> {
    fun Printing.version() = listOf(language, cardNumber, suffix?.groupValues?.get(1))
    fun Printing.versionInProduct() = version() + productName
    val versions = printings.groupingBy { it.version() }.eachCount()
    val inProducts = printings.groupingBy { it.versionInProduct() }.eachCount()
    return printings.map {
        val tie = when {
            it.suffix == null || versions.getValue(it.version()) == 1 -> NameTie.None
            inProducts.getValue(it.versionInProduct()) == 1 -> NameTie.Product
            else -> NameTie.Number
        }
        if (tie == it.nameTie) it else it.copy(nameTie = tie)
    }
}

/**
 * The number with which version it is, the only place that says what a Printing is called. Without [withProduct] where the
 * Product is beside it.
 */
fun Printing.nameWith(alternateArt: String, reprint: String, withProduct: Boolean): String {
    // An id of a shape that the source has not used reads as it is.
    val suffix = suffix ?: return id.replace('_', ' ')
    val (kind, number) = suffix.destructured
    val version = if (kind == "p") alternateArt else reprint
    val numbered = if (nameTie == NameTie.Number) "$version $number" else version
    val name = "$cardNumber · $numbered"
    return if (withProduct && nameTie != NameTie.None && productName.isNotEmpty()) "$name · $productName" else name
}

@Composable
fun printingName(printing: Printing, withProduct: Boolean = true): String =
    printing.nameWith(stringResource(Res.string.alternate_art), stringResource(Res.string.reprint), withProduct)
