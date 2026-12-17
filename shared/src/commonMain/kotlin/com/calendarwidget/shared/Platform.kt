package com.calendarwidget.shared

/** Small platform hook, used by the apps to show that the shared module is wired in. */
expect fun platformName(): String

fun greeting(): String = "Calendar Widget is running on ${platformName()}"
