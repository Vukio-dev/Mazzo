package com.vukio.mazzo

/** The day of [milliseconds] since 1970 where the phone is, as written in [language], such as `en`. */
expect fun dateText(milliseconds: Long, language: String): String
