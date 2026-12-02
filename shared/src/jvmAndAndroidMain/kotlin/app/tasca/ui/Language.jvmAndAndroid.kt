package app.tasca.ui

// tasca.language lets the screen tests ask for English, which they look for, on a computer set to Italian.
internal actual fun deviceLanguage(): String = System.getProperty("tasca.language") ?: java.util.Locale.getDefault().language
