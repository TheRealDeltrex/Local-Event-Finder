package com.therealdeltrex.localeventfinder

import android.content.Context
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import org.json.JSONObject
import java.util.Locale

// The web clients load the same JSON object as a classic script. Read only the data.
internal class Language(val de: Boolean, private val labels: JSONObject) {
    val locale = if (de) Locale.GERMANY else Locale.UK
    operator fun invoke(text: String): String = if (de) labels.optString(text, text) else text

    fun price(value: String): String = if (!de) value else value.split(" · ").joinToString(" · ") {
        invoke(it).replace("(currency unknown)", invoke("(currency unknown)")).replace('.', ',')
    }

    fun status(text: String): String = if (!de) text else invoke(text)
        .replace(Regex("""^(\d+) results within (\d+) km of (.*)$"""), "$1 Ergebnisse im Umkreis von $2 km um $3")
        .replace(Regex("""^Last searched near (.*)\. Search again to refresh\.$"""), "Letzte Suche bei $1. Zum Aktualisieren erneut suchen.")
}

internal val LocalLanguage = staticCompositionLocalOf<Language> { error("Missing language") }

@Composable
internal fun LanguageProvider(content: @Composable (() -> Unit) -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("language", Context.MODE_PRIVATE) }
    var german by remember { mutableStateOf(prefs.getBoolean("de", Locale.getDefault().language == "de")) }
    val labels = remember {
        val script = context.assets.open("de.js").bufferedReader().use { it.readText() }
        JSONObject(script.substringAfter("const DE = ").trim().removeSuffix(";"))
    }
    CompositionLocalProvider(LocalLanguage provides remember(german) { Language(german, labels) }) {
        content {
            german = !german
            prefs.edit().putBoolean("de", german).apply()
        }
    }
}