package app.tasca.ui

// tasca.language: the tests set it to English
internal actual fun deviceLanguage(): String = System.getProperty("tasca.language") ?: java.util.Locale.getDefault().language
