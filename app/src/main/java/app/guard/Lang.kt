package app.guard

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

/** Мова додатка: англійська, російська або українська. За замовчуванням англійська. */
object Lang {
    val codes = listOf("en", "ru", "uk")
    val names = listOf("English", "Русский", "Українська")

    private fun prefs(context: Context) = context.getSharedPreferences("guard_settings", Context.MODE_PRIVATE)

    fun code(context: Context): String = prefs(context).getString("lang", "en") ?: "en"

    fun set(context: Context, code: String) = prefs(context).edit().putString("lang", code).apply()

    fun name(context: Context): String = names[codes.indexOf(code(context)).coerceAtLeast(0)]

    fun wrap(base: Context): Context {
        val config = Configuration(base.resources.configuration)
        config.setLocale(Locale.forLanguageTag(code(base)))
        return base.createConfigurationContext(config)
    }

    /** Слова, які підходять для підтвердження скидання, незалежно від мови інтерфейсу. */
    fun confirmWords(context: Context): List<String> = codes.map { code ->
        val config = Configuration(context.resources.configuration).apply { setLocale(Locale.forLanguageTag(code)) }
        context.createConfigurationContext(config).getString(R.string.forgot_word)
    }
}
