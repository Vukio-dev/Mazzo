package com.vukio.mazzo

import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSDateFormatterMediumStyle
import platform.Foundation.NSDateFormatterNoStyle
import platform.Foundation.NSLocale
import platform.Foundation.NSNumber
import platform.Foundation.NSNumberFormatter
import platform.Foundation.NSNumberFormatterDecimalStyle
import platform.Foundation.dateWithTimeIntervalSince1970

actual fun dateText(milliseconds: Long, language: String): String =
    NSDateFormatter().apply {
        locale = NSLocale(localeIdentifier = language)
        dateStyle = NSDateFormatterMediumStyle
        timeStyle = NSDateFormatterNoStyle
    }.stringFromDate(NSDate.dateWithTimeIntervalSince1970(milliseconds / 1000.0))

actual fun numberText(number: Long, language: String): String =
    NSNumberFormatter().apply {
        locale = NSLocale(localeIdentifier = language)
        numberStyle = NSNumberFormatterDecimalStyle
    }.stringFromNumber(NSNumber(long = number))!!
