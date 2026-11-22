package com.partlock.controller.ui.theme

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Manages persistent storage and reactive observation of the user's selected theme in Controller.
 */
class ThemePreferences(private val prefs: SharedPreferences) {

    constructor(context: Context) : this(
        context.getSharedPreferences("controller_accounts_prefs", Context.MODE_PRIVATE)
    )

    private val _themeFlow = MutableStateFlow(getTheme())
    val themeFlow: StateFlow<AppTheme> = _themeFlow.asStateFlow()

    fun getTheme(): AppTheme {
        val name = prefs.getString(KEY_SELECTED_THEME, AppTheme.DARK_PURPLE.id)
        return AppTheme.fromString(name)
    }

    fun setTheme(theme: AppTheme) {
        prefs.edit().putString(KEY_SELECTED_THEME, theme.id).apply()
        _themeFlow.value = theme
    }

    companion object {
        const val KEY_SELECTED_THEME = "selected_theme"
    }
}
