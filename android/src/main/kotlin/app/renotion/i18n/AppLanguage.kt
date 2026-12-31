package app.renotion.i18n

import android.app.LocaleManager
import android.content.Context
import android.os.LocaleList
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.LocalTextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection

enum class AppLanguage(val tag: String, val nativeName: String) {
    English("en", "English"),
    Indonesian("id", "Bahasa Indonesia");

    companion object {
        fun match(tags: List<String>): AppLanguage? = tags.firstNotNullOfOrNull { tag ->
            when (tag.trim().replace('_', '-').substringBefore('-').lowercase()) {
                "id", "in" -> Indonesian
                "en" -> English
                else -> null
            }
        }

        fun preselect(phoneTags: List<String>): AppLanguage = match(phoneTags) ?: English

        fun suggestedOrder(top: AppLanguage): List<AppLanguage> = listOf(top) + entries.filter { it != top }
    }
}

private fun LocaleList.tags() = (0 until size()).map { get(it).toLanguageTag() }

private fun Context.locales() = getSystemService(LocaleManager::class.java)

fun phoneLanguage(context: Context): AppLanguage = AppLanguage.preselect(context.locales().systemLocales.tags())

fun currentLanguage(context: Context): AppLanguage =
    AppLanguage.match(context.locales().applicationLocales.tags()) ?: phoneLanguage(context)

fun keepLegacyLanguage(context: Context) {
    val prefs = context.getSharedPreferences("language", Context.MODE_PRIVATE)
    val manager = context.locales()
    val current = manager.applicationLocales.tags()
    val legacy = prefs.getString("tag", null)
    if (current.isNotEmpty() || legacy != null) {
        val selected = AppLanguage.match(current.ifEmpty { listOfNotNull(legacy) })
        val locales = selected?.let { LocaleList.forLanguageTags(it.tag) } ?: LocaleList.getEmptyLocaleList()
        if (manager.applicationLocales != locales) manager.applicationLocales = locales
    }
    if (legacy != null) prefs.edit().remove("tag").apply()
}

fun applyLanguage(context: Context, language: AppLanguage) {
    context.locales().applicationLocales = LocaleList.forLanguageTags(language.tag)
}

@Composable
fun Ltr(content: @Composable () -> Unit) = CompositionLocalProvider(
    LocalLayoutDirection provides LayoutDirection.Ltr,
    LocalTextStyle provides LocalTextStyle.current.copy(textAlign = TextAlign.Left, textDirection = TextDirection.Content),
    content = content,
)
