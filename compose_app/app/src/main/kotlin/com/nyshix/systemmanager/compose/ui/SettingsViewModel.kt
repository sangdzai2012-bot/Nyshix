package com.nyshix.systemmanager.compose.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.nyshix.app.core.AppLanguage
import com.nyshix.app.core.AppSettings
import com.nyshix.app.core.SettingsRepository
import com.nyshix.app.core.ThemeModeSetting
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

class SettingsViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = SettingsRepository(application)

    private val _settings = MutableStateFlow(repository.load())
    val settings = _settings.asStateFlow()

    fun setLanguage(language: AppLanguage) = update { it.copy(language = language) }

    fun setThemeMode(mode: ThemeModeSetting) = update { it.copy(themeMode = mode) }

    fun setDynamicColor(enabled: Boolean) = update { it.copy(dynamicColor = enabled) }

    fun setAutoStartOnBoot(enabled: Boolean) = update { it.copy(autoStartOnBoot = enabled) }

    fun setWatchdogEnabled(enabled: Boolean) = update { it.copy(watchdogEnabled = enabled) }

    fun setConfirmDangerousCommands(enabled: Boolean) =
        update { it.copy(confirmDangerousCommands = enabled) }

    /** Marks the first-launch flow as seen so it does not open again. */
    fun completeOnboarding() = update { it.copy(onboardingCompleted = true) }

    private fun update(transform: (AppSettings) -> AppSettings) {
        val next = transform(_settings.value)
        _settings.value = next
        repository.save(next)
    }
}
