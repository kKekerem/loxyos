/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy

import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.app.admin.DevicePolicyManager
import android.app.settings.SettingsEnums
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable
import android.icu.text.ListFormatter
import android.os.Build
import android.os.SELinux
import android.os.SystemProperties
import android.os.storage.StorageManager
import android.provider.Settings
import android.text.format.DateUtils
import android.util.AttributeSet
import android.view.View
import android.widget.TextView
import androidx.lifecycle.LifecycleOwner
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceScreen
import androidx.preference.PreferenceViewHolder
import androidx.preference.SwitchPreferenceCompat
import com.android.settings.R
import com.android.settings.core.BasePreferenceController
import com.android.settings.core.SubSettingLauncher
import com.android.settings.safetycenter.ui.model.LiveSafetyCenterViewModel
import com.android.settings.safetycenter.ui.model.StatusUiData
import com.android.settingslib.development.DevelopmentSettingsEnabler
import com.android.settingslib.utils.ThreadUtils
import com.android.settingslib.widget.GroupSectionDividerMixin
import com.loxy.common.LoxyColors
import com.loxy.common.LoxyDesign
import com.loxy.common.LoxyKeys
import com.loxy.common.LoxyRoot
import com.loxy.drawing.secure.SecureLockView
import com.loxy.parca.ParcaDugme
import com.loxy.parca.ParcaSembol
import com.loxy.parca.ParcaYazi
import java.io.File
import java.text.DateFormat
import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * The symbols of Loxy Secure's rows. Their colour says how things stand, the same everywhere on the page: green protects,
 * orange is worth a look, red is a danger, grey is not in use or not known; blue is for the pages about privacy.
 */
internal object LoxySecureIcon {
    enum class State(val pair: IntArray) {
        SAFE(LoxyColors.GREEN), LOOK(LoxyColors.ORANGE), DANGER(LoxyColors.RED), IDLE(LoxyColors.GRAY), PRIVACY(LoxyColors.BLUE)
    }

    @JvmStatic
    fun of(context: Context, key: String, state: State): Drawable =
        ParcaSembol.of(symbol(key)).optik().boy(LoxyDesign.dpi(context, 26f)).apply {
            setTint(LoxyColors.pick(state.pair, LoxyDesign.theme(context) != LoxyDesign.THEME_LIGHT))
        }

    private fun symbol(key: String): Int = when (key) {
        "device_unlock_subpage" -> ParcaSembol.KILIT
        LoxyKeys.SECURE_PIN -> ParcaSembol.SAYI
        LoxyKeys.SECURE_POWER -> ParcaSembol.GUC
        LoxyKeys.SECURE_NETWORK -> ParcaSembol.WIFI
        LoxyKeys.SECURE_RESTART -> ParcaSembol.ZAMANLAYICI
        "loxy_app_lock" -> ParcaSembol.IZGARA
        "app_security_subpage", "advanced_protection" -> ParcaSembol.KALKAN
        "private_space" -> ParcaSembol.GOZ_KAPALI
        "privacy_permissions_usage" -> ParcaSembol.GECMIS
        "privacy_controls_page" -> ParcaSembol.EL
        "loxy_state_data" -> ParcaSembol.ANAHTAR
        "loxy_state_boot" -> ParcaSembol.CIP
        "loxy_state_rules" -> ParcaSembol.TERMINAL
        "loxy_state_marks" -> ParcaSembol.KALKAN
        "loxy_state_patch" -> ParcaSembol.TAKVIM
        "loxy_state_adb" -> ParcaSembol.BOCEK
        "loxy_state_root" -> ParcaSembol.INGILIZ_ANAHTARI
        "system_and_updates_subpage" -> ParcaSembol.GUNCELLEME
        "account_security_subpage" -> ParcaSembol.KISI_DAIRE
        "device_finders_subpage" -> ParcaSembol.KONUM
        "work_policy_info" -> ParcaSembol.CANTA
        else -> ParcaSembol.DAHA_DAIRE
    }
}

/** The padlock at the top of Loxy Secure's pages: shut when the phone (or an app) is, with what that means below it. */
class LoxySecureHero(context: Context, attrs: AttributeSet?) : Preference(context, attrs), GroupSectionDividerMixin {
    constructor(context: Context) : this(context, null)

    private var view: SecureLockView? = null
    private var locked = false
    private var action: CharSequence? = null
    private var actionMain = false
    private var actionOn = true
    private var onAction: (() -> Unit)? = null

    init {
        layoutResource = R.layout.loxy_secure_hero
        isSelectable = false
        isPersistent = false
    }

    fun show(locked: Boolean, title: CharSequence, sentence: CharSequence) {
        this.locked = locked
        view?.setLocked(locked)
        this.title = title
        summary = sentence
    }

    /** The button below the sentence; null = none. */
    fun button(text: CharSequence?, main: Boolean = false, enabled: Boolean = true, click: () -> Unit = {}) {
        action = text
        actionMain = main
        actionOn = enabled
        onAction = click
        notifyChanged()
    }

    /** One more thing is protected, or one less: the lock answers. */
    fun answer(on: Boolean) {
        view?.answer(on)
    }

    override fun onBindViewHolder(holder: PreferenceViewHolder) {
        super.onBindViewHolder(holder)
        val lock = holder.findViewById(R.id.loxy_secure_lock) as? SecureLockView ?: return
        view = lock
        lock.lockSize = 112f
        lock.setLocked(locked)
        (holder.findViewById(android.R.id.title) as TextView).let { ParcaYazi.uygula(it, ParcaYazi.Stil.BASLIK2) }
        (holder.findViewById(android.R.id.summary) as TextView).let { ParcaYazi.uygula(it, ParcaYazi.Stil.ALT_BASLIK) }
        val b = holder.findViewById(R.id.loxy_secure_button) as ParcaDugme
        b.visibility = if (action == null) View.GONE else View.VISIBLE
        b.tur(if (actionMain) ParcaDugme.Tur.BIRINCIL else ParcaDugme.Tur.IKINCIL).boy(ParcaDugme.Boy.ORTA).yazi(action?.toString() ?: "")
        b.isEnabled = actionOn
        b.setOnClickListener { onAction?.invoke() }
    }
}

/**
 * Loxy Secure (items 290 and 349.4): Android's own page of security and privacy, with the padlock on top, what this phone
 * is like read from the system each time the page opens, and the protections Android has no switch for. Whatever is not as it
 * should be moves up into a group of its own, so that nothing has to be looked for.
 */
// Settings holds MANAGE_SAFETY_CENTER, which the view model needs
@SuppressLint("MissingPermission")
class LoxySecureController(context: Context, key: String) : BasePreferenceController(context, key) {
    var viewModel: LiveSafetyCenterViewModel? = null
    private val store = LoxySecureDataStore(context.contentResolver)
    private var screen: PreferenceScreen? = null
    private var hero: LoxySecureHero? = null

    override fun getAvailabilityStatus(): Int = AVAILABLE

    override fun onViewCreated(owner: LifecycleOwner) {
        viewModel?.safetyCenterUiLiveData?.observe(owner) { summary() }
        viewModel?.statusUiLiveData?.observe(owner) { summary() }
    }

    override fun displayPreference(screen: PreferenceScreen) {
        super.displayPreference(screen)
        this.screen = screen
        hero = screen.findPreference(preferenceKey)
        for (key in SWITCHES) {
            val p = screen.findPreference<SwitchPreferenceCompat>(key) ?: continue
            p.isChecked = store.getBoolean(key, false)
            p.setOnPreferenceChangeListener { _, on ->
                store.putBoolean(key, on as Boolean)
                icon(p, if (on) LoxySecureIcon.State.SAFE else LoxySecureIcon.State.IDLE)
                hero?.answer(on)
                true
            }
        }
        screen.findPreference<ListPreference>(LoxyKeys.SECURE_RESTART)?.let { p ->
            p.value = store.getString(p.key, "0")
            p.setOnPreferenceChangeListener { _, hours ->
                store.putString(p.key, hours as String)
                restart(p, hours)
                hero?.answer(hours != "0")
                true
            }
        }
    }

    override fun updateState(preference: Preference) {
        super.updateState(preference)
        val screen = screen ?: return
        val locked = locked()

        val encrypted = StorageManager.isFileEncrypted()
        state(
            "loxy_state_data", encrypted && locked,
            if (!encrypted) R.string.loxy_state_data_off else if (locked) R.string.loxy_state_data_on else R.string.loxy_state_data_open,
        )
        bootloader()
        val rules = SELinux.isSELinuxEnabled() && SELinux.isSELinuxEnforced()
        state("loxy_state_rules", rules, if (rules) R.string.loxy_state_rules_on else R.string.loxy_state_rules_off)
        marks()
        patch()
        val cr = mContext.contentResolver
        val adb = Settings.Global.getInt(cr, Settings.Global.ADB_ENABLED, 0) != 0 ||
            Settings.Global.getInt(cr, Settings.Global.ADB_WIFI_ENABLED, 0) != 0
        state(
            "loxy_state_adb", !adb, if (adb) R.string.loxy_state_adb_on else R.string.loxy_state_adb_off,
            if (DevelopmentSettingsEnabler.isDevelopmentSettingsEnabled(mContext)) {
                Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).setPackage(mContext.packageName)
            } else {
                null
            },
        )
        root()

        // these only mean something on a phone that locks
        for (key in SWITCHES) {
            val p = screen.findPreference<SwitchPreferenceCompat>(key) ?: continue
            p.isEnabled = locked
            icon(p, if (p.isChecked && locked) LoxySecureIcon.State.SAFE else LoxySecureIcon.State.IDLE)
        }
        screen.findPreference<ListPreference>(LoxyKeys.SECURE_RESTART)?.let {
            it.isEnabled = locked
            restart(it, it.value)
        }
        for (key in PRIVACY) screen.findPreference<Preference>(key)?.let { icon(it, LoxySecureIcon.State.PRIVACY) }
        screen.findPreference<Preference>("safety_center_more_security_privacy")?.let { icon(it, LoxySecureIcon.State.IDLE) }
        appLock()
        summary()
    }

    private fun locked() = mContext.getSystemService(KeyguardManager::class.java)!!.isDeviceSecure

    private fun icon(p: Preference, state: LoxySecureIcon.State) {
        p.icon = LoxySecureIcon.of(mContext, p.key, state)
    }

    /** The padlock and its sentence: Android's own findings and the rows that wait for a look, counted together. */
    private fun summary() {
        val h = hero ?: return
        val data = viewModel?.safetyCenterUiLiveData?.value
        val scanning = data != null && StatusUiData(data).isRefreshInProgress
        val look = (screen?.findPreference<PreferenceCategory>(LOOK)?.preferenceCount ?: 0) + (data?.getActiveIssues()?.size ?: 0)
        val r = mContext.resources
        if (!locked()) {
            h.show(false, r.getString(R.string.loxy_hero_open_t), r.getString(R.string.loxy_hero_open_s))
            h.button(r.getString(R.string.loxy_hero_set), main = true) {
                h.context.startActivity(Intent(DevicePolicyManager.ACTION_SET_NEW_PASSWORD).setPackage(mContext.packageName))
            }
            return
        }
        h.show(
            true,
            r.getString(if (look == 0) R.string.loxy_hero_safe_t else R.string.loxy_hero_locked_t),
            when {
                scanning -> r.getString(R.string.loxy_hero_scanning)
                look == 0 -> r.getString(R.string.loxy_hero_safe_s)
                else -> r.getQuantityString(R.plurals.loxy_hero_look, look, look)
            },
        )
        h.button(r.getString(R.string.loxy_hero_scan), enabled = !scanning) {
            if (viewModel?.statusUiLiveData?.value?.isRefreshInProgress == false) viewModel?.rescan()
        }
    }

    private fun state(key: String, good: Boolean, text: Int, page: Intent? = null) = state(key, good, mContext.getString(text), page)

    private fun state(key: String, good: Boolean, text: CharSequence, page: Intent? = null) {
        val screen = screen ?: return
        val p = screen.findPreference<Preference>(key) ?: return
        icon(p, if (good) LoxySecureIcon.State.SAFE else LoxySecureIcon.State.LOOK)
        p.summary = text
        p.intent = page
        p.isSelectable = page != null
        val look = screen.findPreference<PreferenceCategory>(LOOK)!!
        val place = if (good) screen.findPreference<PreferenceCategory>(SYSTEM)!! else look
        val now = p.parent
        if (now !== place) {
            now?.removePreference(p)
            place.addPreference(p)
        }
        look.isVisible = look.preferenceCount > 0
    }

    private fun bootloader() {
        val boot = SystemProperties.get("ro.boot.verifiedbootstate")
        val flash = SystemProperties.get("ro.boot.flash.locked")
        val known = boot.isNotEmpty() || flash.isNotEmpty()
        val shut = known && boot != "orange" && flash != "0"
        state(
            "loxy_state_boot", shut,
            if (!known) R.string.loxy_state_boot_unknown else if (shut) R.string.loxy_state_boot_on else R.string.loxy_state_boot_off,
        )
    }

    /** Item 411: what apps for money look for in a system before they work on it, read the way they read it. */
    private fun marks() {
        val found = ArrayList<String>()
        if (SU.any { File(it).exists() }) found += mContext.getString(R.string.loxy_state_marks_su)
        if (SystemProperties.getInt("ro.debuggable", 0) == 1) found += mContext.getString(R.string.loxy_state_marks_debug)
        if ("test-keys" in Build.TAGS) found += mContext.getString(R.string.loxy_state_marks_key)
        state(
            "loxy_state_marks", found.isEmpty(),
            if (found.isEmpty()) {
                mContext.getString(R.string.loxy_state_marks_none)
            } else {
                mContext.getString(R.string.loxy_state_marks_some, ListFormatter.getInstance().format(found))
            },
        )
    }

    private fun patch() {
        try {
            val d = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).parse(Build.VERSION.SECURITY_PATCH)!!
            state(
                "loxy_state_patch", System.currentTimeMillis() - d.time < OLD_PATCH,
                DateFormat.getDateInstance(DateFormat.LONG).format(d),
            )
        } catch (e: ParseException) {
            // shown as the system gives it
            state("loxy_state_patch", false, Build.VERSION.SECURITY_PATCH)
        }
    }

    private fun root() {
        val p = screen?.findPreference<Preference>("loxy_state_root") ?: return
        if (!LoxyRoot.available()) {
            p.isVisible = false
            return
        }
        val root = LoxyRoot.read()
        val n = root.apps.size
        state(
            p.key, !root.on,
            if (root.on) mContext.resources.getQuantityString(R.plurals.loxy_state_root_on, n, n) else mContext.getString(R.string.loxy_root_off_s),
            SubSettingLauncher(mContext)
                .setDestination(LoxyRootFragment::class.java.name)
                .setTitleRes(R.string.loxy_root_t)
                .setSourceMetricsCategory(SettingsEnums.SAFETY_CENTER)
                .toIntent(),
        )
    }

    private fun appLock() {
        val p = screen?.findPreference<Preference>("loxy_app_lock") ?: return
        p.isVisible = LoxyAppLockFragment.available()
        if (!p.isVisible) return
        val app = mContext.applicationContext
        ThreadUtils.postOnBackgroundThread {
            val n = LoxyAppLockFragment.apps(app).count { it.locked }
            ThreadUtils.postOnMainThread {
                icon(p, if (n > 0) LoxySecureIcon.State.SAFE else LoxySecureIcon.State.IDLE)
                p.summary = if (n == 0) mContext.getString(R.string.loxy_app_lock_s) else mContext.resources.getQuantityString(R.plurals.loxy_app_lock_n, n, n)
            }
        }
    }

    private fun restart(p: ListPreference, hours: String?) {
        val i = p.findIndexOfValue(hours)
        val what = mContext.getString(R.string.loxy_secure_restart_s)
        p.summary = if (i <= 0) what else "${p.entries[i]}\n$what"
        icon(p, if (i > 0 && p.isEnabled) LoxySecureIcon.State.SAFE else LoxySecureIcon.State.IDLE)
    }

    private companion object {
        const val LOOK = "loxy_look"
        const val SYSTEM = "loxy_system"
        val SU = listOf("/system/xbin/su", "/system/bin/su", "/system_ext/bin/su", "/vendor/bin/su", "/sbin/su")

        /** A security patch older than this is worth a look. */
        const val OLD_PATCH = 180 * DateUtils.DAY_IN_MILLIS
        val SWITCHES = listOf(LoxyKeys.SECURE_PIN, LoxyKeys.SECURE_POWER, LoxyKeys.SECURE_NETWORK)
        val PRIVACY = listOf("privacy_permissions_usage", "privacy_controls_page")
    }
}
