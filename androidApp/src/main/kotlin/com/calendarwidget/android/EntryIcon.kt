package com.calendarwidget.android

import androidx.annotation.DrawableRes
import com.calendarwidget.shared.model.CalendarEntry
import com.calendarwidget.shared.model.EntryCategory
import com.calendarwidget.shared.model.category

@DrawableRes
fun entryIcon(entry: CalendarEntry): Int = entryIcon(entry.category)

@DrawableRes
fun entryIcon(category: EntryCategory): Int = when (category) {
    EntryCategory.BIRTHDAY -> R.drawable.ic_cake
    EntryCategory.BUSY -> R.drawable.ic_lock
    EntryCategory.DENTIST -> R.drawable.ic_tooth
    EntryCategory.HEALTH -> R.drawable.ic_medical
    EntryCategory.SPORT -> R.drawable.ic_sport
    EntryCategory.GYM -> R.drawable.ic_gym
    EntryCategory.SKI -> R.drawable.ic_ski
    EntryCategory.TRAVEL -> R.drawable.ic_travel
    EntryCategory.TRAIN -> R.drawable.ic_train
    EntryCategory.FOOD -> R.drawable.ic_food
    EntryCategory.SCHOOL -> R.drawable.ic_school
    EntryCategory.WORK -> R.drawable.ic_work
    EntryCategory.MUSIC -> R.drawable.ic_music
    EntryCategory.FILM -> R.drawable.ic_film
    EntryCategory.PARTY -> R.drawable.ic_party
    EntryCategory.SHOPPING -> R.drawable.ic_shopping
    EntryCategory.PET -> R.drawable.ic_pet
    EntryCategory.CAR -> R.drawable.ic_car
    EntryCategory.HOME -> R.drawable.ic_home
    EntryCategory.OTHER -> R.drawable.ic_event
}
