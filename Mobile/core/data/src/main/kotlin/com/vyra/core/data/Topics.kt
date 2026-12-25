package com.vyra.core.data

/** As many as the server takes, for communities and listings. */
const val MAX_TOPICS = 5

/** "Photography, #Travel" is two topics. */
fun topicsOf(text: String): List<String> =
    text.lowercase().split(',', '#', ' ', '\n').map { it.trimStart('-', '_').take(30) }.filter { it.isNotEmpty() }.distinct()

/** Only what a topic can hold, and what goes between two. */
fun topicsText(value: String): String =
    value.lowercase().filter { it in 'a'..'z' || it in '0'..'9' || it in "-_#, " }.take(200)
