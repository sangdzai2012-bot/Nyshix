package com.nyshix.app.core

import android.content.Context
import java.io.File

enum class ThemeModeSetting { SYSTEM, LIGHT, DARK }

enum class AppLanguage { VIETNAMESE, ENGLISH }

data class AppSettings(
    val language: AppLanguage = AppLanguage.VIETNAMESE,
    val themeMode: ThemeModeSetting = ThemeModeSetting.SYSTEM,
    val dynamicColor: Boolean = true,
    val autoStartOnBoot: Boolean = false,
    val watchdogEnabled: Boolean = true,
    val confirmDangerousCommands: Boolean = true,
    val onboardingCompleted: Boolean = false,
)

class SettingsRepository(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    init {
        migrateLegacyPrefs()
    }

    fun load(): AppSettings = AppSettings(
        language = runCatching {
            AppLanguage.valueOf(prefs.getString("language", "VIETNAMESE") ?: "VIETNAMESE")
        }.getOrDefault(AppLanguage.VIETNAMESE),
        themeMode = runCatching {
            ThemeModeSetting.valueOf(prefs.getString("theme_mode", "SYSTEM") ?: "SYSTEM")
        }.getOrDefault(ThemeModeSetting.SYSTEM),
        dynamicColor = prefs.getBoolean("dynamic_color", true),
        autoStartOnBoot = prefs.getBoolean("auto_start_boot", false),
        watchdogEnabled = prefs.getBoolean("watchdog_enabled", true),
        confirmDangerousCommands = prefs.getBoolean("confirm_dangerous", true),
        onboardingCompleted = prefs.getBoolean("onboarding_completed", false),
    )

    fun save(settings: AppSettings) {
        prefs.edit()
            .putString("language", settings.language.name)
            .putString("theme_mode", settings.themeMode.name)
            .putBoolean("dynamic_color", settings.dynamicColor)
            .putBoolean("auto_start_boot", settings.autoStartOnBoot)
            .putBoolean("watchdog_enabled", settings.watchdogEnabled)
            .putBoolean("confirm_dangerous", settings.confirmDangerousCommands)
            .putBoolean("onboarding_completed", settings.onboardingCompleted)
            .apply()
    }

    /**
     * The rename moved the prefs file from `aether_settings` to `nyshix_settings`. Copy the
     * old Compose values once, then fall back to Flutter's `flutter.*` keys for installs that
     * came straight from the Flutter build instead of resetting the user's choices.
     */
    private fun migrateLegacyPrefs() {
        if (migrationChecked) return
        synchronized(SettingsRepository::class.java) {
            if (migrationChecked) return
            migrationChecked = true
            if (prefs.getBoolean(KEY_MIGRATED, false)) return
            val editor = prefs.edit()

        // Reading legacy preference files is only useful when they exist. Touching
        // them through getSharedPreferences() would create empty XML files and, for
        // an install that never had legacy data, repeated that disk work on every
        // cold start because the "migrated" flag stayed unset.
        val composeLegacy = prefsFile(LEGACY_PREFS_NAME).takeIf { it.exists() }?.let {
            appContext.getSharedPreferences(LEGACY_PREFS_NAME, Context.MODE_PRIVATE)
        }
        composeLegacy?.getString("theme_mode", null)?.let {
            editor.putString("theme_mode", it)
        }
        if (composeLegacy != null) {
            for (key in BOOLEAN_KEYS) {
                if (composeLegacy.contains(key)) {
                    editor.putBoolean(key, composeLegacy.getBoolean(key, false))
                }
            }
        }

        val flutter = prefsFile(FLUTTER_PREFS_NAME).takeIf { it.exists() }?.let {
            appContext.getSharedPreferences(FLUTTER_PREFS_NAME, Context.MODE_PRIVATE)
        }
        if (flutter != null) {
            val all = flutter.all
            (all["flutter.theme_mode"] as? Int)?.let { index ->
                editor.putString(
                    "theme_mode",
                    when (index) {
                        1 -> ThemeModeSetting.LIGHT.name
                        2 -> ThemeModeSetting.DARK.name
                        else -> ThemeModeSetting.SYSTEM.name
                    },
                )
            }
            for (key in BOOLEAN_KEYS) {
                (all["flutter.$key"] as? Boolean)?.let {
                    editor.putBoolean(key, it)
                }
            }
        }

        // Set even when nothing was copied: the legacy check is a one-time migration.
            editor.putBoolean(KEY_MIGRATED, true)
            editor.apply()
        }
    }

    private fun prefsFile(name: String): File =
        File(File(appContext.applicationInfo.dataDir, "shared_prefs"), "$name.xml")

    private companion object {
        @Volatile private var migrationChecked = false
        const val PREFS_NAME = "nyshix_settings"
        const val LEGACY_PREFS_NAME = "aether_settings"
        const val FLUTTER_PREFS_NAME = "FlutterSharedPreferences"
        const val KEY_MIGRATED = "migrated_legacy_settings"
        val BOOLEAN_KEYS = arrayOf(
            "dynamic_color",
            "auto_start_boot",
            "watchdog_enabled",
            "confirm_dangerous",
        )
    }
}
