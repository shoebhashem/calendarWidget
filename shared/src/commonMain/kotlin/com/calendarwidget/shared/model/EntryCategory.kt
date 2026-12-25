package com.calendarwidget.shared.model

/** What an entry is about, only used to pick its icon. */
enum class EntryCategory {
    BIRTHDAY, BUSY, DENTIST, HEALTH, SPORT, GYM, SKI, TRAVEL, TRAIN, FOOD, SCHOOL, WORK, MUSIC, FILM, PARTY, SHOPPING, PET, CAR, HOME, OTHER
}

/** Beginnings of words in English and Swedish. The first category with a match wins. */
private val WORDS = listOf(
    EntryCategory.DENTIST to listOf("dentist", "tooth", "tandl", "tandv"),
    EntryCategory.HEALTH to listOf("doctor", "läkar", "vårdc", "hospital", "sjukhus", "bvc", "vaccin"),
    EntryCategory.SKI to listOf("ski", "skid", "snowboard", "slalom"),
    EntryCategory.GYM to listOf("gym", "workout", "yoga", "pilates", "crossfit"),
    EntryCategory.SPORT to listOf("match", "football", "soccer", "handball", "fotboll", "handboll", "hockey", "innebandy", "träning", "training", "practice", "tennis", "padel", "cup", "turnering", "tournament"),
    EntryCategory.TRAIN to listOf("train", "tåg"),
    EntryCategory.TRAVEL to listOf("flight", "flyg", "trip", "travel", "resa", "vacation", "holiday", "semester", "airport"),
    EntryCategory.FOOD to listOf("lunch", "dinner", "breakfast", "brunch", "middag", "frukost", "restaurant", "restaurang", "fika", "coffee", "café"),
    EntryCategory.SCHOOL to listOf("school", "skol", "exam", "tenta", "lesson", "lektion", "class", "förskol", "homework", "läxa", "utvecklingssamtal"),
    EntryCategory.MUSIC to listOf("concert", "konsert", "piano", "guitar", "gitarr", "choir", "kör", "festival"),
    EntryCategory.FILM to listOf("movie", "cinema", "film", "bio", "theatre", "teater"),
    EntryCategory.PARTY to listOf("party", "fest", "kalas", "wedding", "bröllop", "dop", "graduation", "student", "anniversary"),
    EntryCategory.SHOPPING to listOf("shopping", "groceries", "handla"),
    EntryCategory.PET to listOf("vet", "veterinär", "dog", "hund", "cat", "katt"),
    EntryCategory.CAR to listOf("car", "bil", "besiktning", "garage", "verkstad"),
    EntryCategory.WORK to listOf("meeting", "möte", "standup", "work", "jobb", "interview", "intervju", "workshop", "review", "sync", "conference", "konferens"),
    EntryCategory.HOME to listOf("cleaning", "städ", "plumber", "rörmokare", "tvätt", "laundry", "moving", "flytt"),
)

/** Short words only count as whole words, so "cat" doesn't match "catering". */
private const val WHOLE_WORD_LENGTH = 3

val CalendarEntry.category: EntryCategory
    get() {
        if (busyOnly) return EntryCategory.BUSY
        if (kind == EntryKind.BIRTHDAY) return EntryCategory.BIRTHDAY
        val words = title.lowercase().split(Regex("[^\\p{L}]+"))
        return WORDS.firstOrNull { (_, starts) ->
            words.any { word -> starts.any { if (it.length <= WHOLE_WORD_LENGTH) word == it else word.startsWith(it) } }
        }?.first ?: EntryCategory.OTHER
    }
