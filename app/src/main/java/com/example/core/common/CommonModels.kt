package com.example.core.common

import android.content.Context
import android.content.ContextWrapper
import android.content.res.AssetManager
import android.content.res.Configuration
import android.content.res.Resources
import android.os.LocaleList
import java.util.Locale

enum class AppLanguage(val code: String, val label: String) {
    ENGLISH("en", "English"),
    BENGALI("bn", "বাংলা");

    companion object {
        fun fromCode(code: String?): AppLanguage =
            entries.firstOrNull { it.code == code } ?: ENGLISH
    }
}

enum class ThemeMode(val key: String) {
    SYSTEM("system"),
    DARK("dark"),
    LIGHT("light");

    companion object {
        fun fromKey(key: String?): ThemeMode =
            entries.firstOrNull { it.key == key } ?: DARK
    }
}

object LocaleHelper {
    /**
     * Returns a [ContextWrapper] around [base] that serves localized [Resources]/[Assets]
     * without breaking the Activity ContextWrapper chain required by Compose APIs such as
     * `rememberLauncherForActivityResult`, `BackHandler`, and `startActivity`.
     */
    fun wrapContext(base: Context, languageCode: String): Context {
        val locale = Locale.forLanguageTag(languageCode.ifBlank { "en" })
        Locale.setDefault(locale)
        val config = Configuration(base.resources.configuration)
        config.setLocales(LocaleList(locale))
        val localizedConfigContext = base.createConfigurationContext(config)
        return object : ContextWrapper(base) {
            override fun getResources(): Resources = localizedConfigContext.resources
            override fun getAssets(): AssetManager = localizedConfigContext.assets
        }
    }

    fun formatUptime(totalSeconds: Long): String {
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return "%02d:%02d:%02d".format(Locale.ROOT, hours, minutes, seconds)
    }
}
