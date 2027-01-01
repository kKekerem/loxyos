/*
 * Copyright (C) 2027 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.provider.Settings
import android.provider.Telephony
import android.telecom.TelecomManager
import android.view.View
import android.view.Window
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.Toast
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import com.android.settings.R
import com.loxy.common.LoxyColorTheme
import com.loxy.common.LoxyDesign
import com.loxy.common.LoxyKeys
import com.loxy.drawing.pick.ThemeEditor
import com.loxy.drawing.pick.ThemeStage

/** Item 424, Loxy UI > Görünüm > "Tema oluştur": gives [ThemeEditor] the phone it draws and stores what was made. */
class LoxyThemeEditorActivity : Activity(), ThemeEditor.Host {
    private var editor: ThemeEditor? = null
    private lateinit var source: LoxyPickSource

    /** Going back closes the picker of a part first; without one the page itself goes, with the system's own movement. */
    private val closes = OnBackInvokedCallback { editor?.letGo() }
    private var catches = false

    /** What the pictures need from the phone tells its view to be drawn again: here that is the whole editor. */
    private inner class Relay(c: Context) : View(c) {
        override fun invalidate() {
            super.invalidate()
            editor?.refresh()
        }
    }

    override fun onCreate(state: Bundle?) {
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        super.onCreate(state)
        val light = LoxyDesign.theme(this) == LoxyDesign.THEME_LIGHT
        window.setDecorFitsSystemWindows(false)
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        window.attributes.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS

        val root = FrameLayout(this)
        val relay = Relay(this)
        source = LoxyPickSource(relay)
        source.refresh()
        val now = LoxyColorTheme.now()
        val made = ThemeEditor(this, source.kit, screens(), now, icons(now), this)
        root.addView(relay, FrameLayout.LayoutParams(0, 0))
        root.addView(made, FrameLayout.LayoutParams(-1, -1))
        root.setOnApplyWindowInsetsListener { _, i ->
            val b = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            made.insets(b.top, maxOf(b.bottom, i.getInsets(WindowInsets.Type.ime()).bottom))
            WindowInsets.CONSUMED
        }
        setContentView(root)
        editor = made
        source.attach()
        val bars = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        window.insetsController?.setSystemBarsAppearance(if (light) bars else 0, bars)
    }

    override fun onDestroy() {
        source.detach()
        editor = null
        super.onDestroy()
    }

    /** The screens, each with the app whose colours it has; an app the phone does not have has no screen. */
    private fun screens(): List<ThemeStage.Screen> {
        val settings = packageName
        val out = arrayListOf(
            ThemeStage.Screen(ThemeStage.SETTINGS, getString(R.string.loxy_theme_settings), settings),
            ThemeStage.Screen(ThemeStage.SETTINGS_PAGE, getString(R.string.loxy_theme_settings_page), settings),
        )
        fun add(kind: Int, name: Int, app: String?) {
            if (!app.isNullOrEmpty()) out += ThemeStage.Screen(kind, getString(name), app)
        }
        add(ThemeStage.PHONE, R.string.loxy_theme_phone, getSystemService(TelecomManager::class.java)?.defaultDialerPackage)
        add(ThemeStage.MESSAGES, R.string.loxy_theme_messages, Telephony.Sms.getDefaultSmsPackage(this))
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        add(ThemeStage.HOME, R.string.loxy_theme_home, packageManager.resolveActivity(home, 0)?.activityInfo?.packageName)
        val calendar = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALENDAR)
        add(ThemeStage.CALENDAR, R.string.loxy_theme_calendar, packageManager.resolveActivity(calendar, 0)?.activityInfo?.packageName)
        add(ThemeStage.PANEL, R.string.loxy_theme_panel, "com.android.systemui")
        val keys = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
        add(ThemeStage.KEYBOARD, R.string.loxy_theme_keyboard, keys?.let(ComponentName::unflattenFromString)?.packageName)
        return out
    }

    /** The settings of the app icons that a theme made before has changed, as they are now. */
    private fun icons(theme: LoxyColorTheme): Map<String, String?> =
        ICONS.filter { theme.values()[BEFORE + it] != null }.associateWith { Settings.Secure.getString(contentResolver, it) }

    override fun staged(values: Map<String, String?>) = source.stage(values)

    override fun apply(theme: LoxyColorTheme, settings: Map<String, String?>) {
        val r = contentResolver
        val kept = HashMap<String, String?>()
        for (key in ICONS) {
            val before = theme.values()[BEFORE + key]
            if (key in settings) {
                // what it was before the first theme, for the day the theme goes
                if (before == null) kept[BEFORE + key] = Settings.Secure.getString(r, key)?.ifEmpty { null } ?: NOTHING
            } else if (before != null) {
                Settings.Secure.putString(r, key, before.takeIf { it != NOTHING })
                kept[BEFORE + key] = null
            }
        }
        if (!theme.with(kept).save(r)) {
            Toast.makeText(this, R.string.loxy_theme_not_saved, Toast.LENGTH_LONG).show()
            return
        }
        for ((key, value) in settings) Settings.Secure.putString(r, key, value)
        finish()
    }

    override fun chosen(any: Boolean) {
        if (any == catches) return
        catches = any
        if (any) onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, closes)
        else onBackInvokedDispatcher.unregisterOnBackInvokedCallback(closes)
    }

    override fun close() = finish()

    private companion object {
        /** In the colour file: what a setting was before the theme. */
        const val BEFORE = "geri."
        const val NOTHING = "-"
        val ICONS = listOf(LoxyKeys.ICON_MODE, LoxyKeys.ICON_COLOR_BG, LoxyKeys.ICON_COLOR_GLYPH, LoxyKeys.ICON_COLOR_DETAIL)
    }
}
