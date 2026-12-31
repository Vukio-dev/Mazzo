package dev.vukio.mazzo

import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

actual fun dateText(milliseconds: Long, language: String): String =
    DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(Locale.forLanguageTag(language))
        .format(Instant.ofEpochMilli(milliseconds).atZone(ZoneId.systemDefault()))

actual fun numberText(number: Long, language: String): String =
    NumberFormat.getIntegerInstance(Locale.forLanguageTag(language)).format(number)
