/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy

import android.app.settings.SettingsEnums
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceViewHolder
import com.android.settings.R
import com.android.settings.SettingsPreferenceFragment
import com.loxy.common.LoxyDesign
import com.loxy.common.LoxyKeys
import com.loxy.drawing.pick.PickScenes
import com.loxy.parca.ParcaRenkPaneli
import com.loxy.parca.ParcaRenkSatiri
import org.json.JSONException
import org.json.JSONObject

/**
 * How one app's notifications look: [color] of the notification, [edge] of the light around the screen (0 = the phone
 * decides) and [anim], the way they arrive ("" = like all others). Kept in LoxyKeys.APP_STYLES, read by SystemUI's LoxyAppStyles.
 */
internal data class LoxyAppStyle(val color: Int = 0, val edge: Int = 0, val anim: String = "") {
    fun summary(context: Context): String = listOfNotNull(
        R.string.loxy_app_style_has_color.takeIf { color != 0 },
        R.string.loxy_app_style_has_edge.takeIf { edge != 0 },
        R.string.loxy_app_style_has_anim.takeIf { anim.isNotEmpty() },
    ).ifEmpty { listOf(R.string.loxy_app_style_default) }.joinToString(" · ") { context.getString(it) }

    /** Every app's style, as stored. */
    class All(private val json: JSONObject) {
        fun of(pkg: String): LoxyAppStyle {
            val s = json.optJSONObject(pkg) ?: return LoxyAppStyle()
            return LoxyAppStyle(s.optInt("color", 0), s.optInt("edge", 0), s.optString("anim", ""))
        }

        /** Only what differs from the others is kept. */
        fun put(context: Context, pkg: String, style: LoxyAppStyle) {
            val s = json.optJSONObject(pkg) ?: JSONObject()
            fun field(name: String, value: Any?) = if (value == null) s.remove(name) else s.put(name, value)
            field("color", style.color.takeIf { it != 0 })
            field("edge", style.edge.takeIf { it != 0 })
            field("anim", style.anim.takeIf { it.isNotEmpty() })
            if (s.length() == 0) json.remove(pkg) else json.put(pkg, s)
            Settings.Secure.putString(context.contentResolver, LoxyKeys.APP_STYLES, json.toString())
        }
    }

    companion object {
        @JvmStatic
        fun all(context: Context): All {
            val raw = Settings.Secure.getString(context.contentResolver, LoxyKeys.APP_STYLES)
            return All(
                try {
                    if (raw.isNullOrEmpty()) JSONObject() else JSONObject(raw)
                } catch (e: JSONException) {
                    JSONObject()
                },
            )
        }
    }
}

/** A colour in one row of a page ([ParcaRenkSatiri]); 0 = [automatic], what the phone does by itself. */
class LoxyColorRowPreference(
    context: Context,
    private val automatic: String,
    private var color: Int,
    private val chosen: (Int) -> Unit,
) : Preference(context) {
    private var row: ParcaRenkSatiri? = null

    init {
        layoutResource = R.layout.loxy_color_row
        isPersistent = false
        isSelectable = false
    }

    override fun onBindViewHolder(holder: PreferenceViewHolder) {
        super.onBindViewHolder(holder)
        val r = holder.findViewById(R.id.loxy_pick) as? ParcaRenkSatiri ?: return
        if (row !== r) {
            row = r
            r.roller(listOf(ParcaRenkPaneli.Rol("", "Otomatik", automatic, LoxyDesign.accent(context))))
            r.dinleyici { value, argb, settled ->
                color = if (value.isEmpty()) 0 else argb
                if (settled) chosen(color)
            }
        }
        show()
    }

    fun set(value: Int) {
        color = value
        show()
    }

    private fun show() {
        row?.deger(if (color == 0) "" else ParcaRenkPaneli.hex(color), if (color == 0) LoxyDesign.accent(context) else color)
    }
}

/** The page of one app: its colours, its way of arriving with the picture of it on top, and the way to its sounds. */
class LoxyAppStyleFragment : SettingsPreferenceFragment() {
    private val pkg by lazy { requireArguments().getString(ARG_PACKAGE)!! }
    private lateinit var color: LoxyColorRowPreference
    private lateinit var edge: LoxyColorRowPreference
    private lateinit var arrival: ListPreference
    private lateinit var choice: LoxyPickPanel
    private lateinit var picture: LoxyPickTop
    private lateinit var reset: Preference

    override fun getMetricsCategory(): Int = SettingsEnums.PAGE_UNKNOWN

    private fun style() = LoxyAppStyle.all(requireContext()).of(pkg)

    private fun change(how: (LoxyAppStyle) -> LoxyAppStyle) {
        val all = LoxyAppStyle.all(requireContext())
        val now = how(all.of(pkg))
        all.put(requireContext(), pkg, now)
        reset.isVisible = now != LoxyAppStyle()
    }

    override fun onCreatePreferences(saved: Bundle?, rootKey: String?) {
        val c = prefContext
        val screen = preferenceManager.createPreferenceScreen(c)
        preferenceScreen = screen
        val now = style()

        color = LoxyColorRowPreference(c, "Uygulamanın kendi rengi", now.color) { v -> change { it.copy(color = v) } }
        category(R.string.loxy_app_style_color).addPreference(color)
        edge = LoxyColorRowPreference(c, "Bildirimin rengi", now.edge) { v -> change { it.copy(edge = v) } }
        category(R.string.loxy_app_style_edge).addPreference(edge)

        arrival = ListPreference(c).apply {
            key = ANIM
            title = getString(R.string.loxy_app_style_anim)
            isPersistent = false
            entries = arrayOf<CharSequence>(getString(R.string.loxy_app_style_anim_global)) +
                resources.getStringArray(R.array.loxy_notif_anim_entries)
            entryValues = arrayOf<CharSequence>("") + resources.getStringArray(R.array.loxy_notif_anim_values)
            value = now.anim
            setOnPreferenceChangeListener { _, v ->
                change { it.copy(anim = v as String) }
                true
            }
        }
        picture = LoxyPickTop(requireContext())
        picture.room(listOf(ANIM))
        // like all others: the picture shows what all others do
        choice = LoxyPickPanel(c, arrival) {
            Settings.Secure.getString(requireContext().contentResolver, ANIM)?.ifEmpty { null } ?: PickScenes.first(ANIM)
        }
        choice.followed = { picture.show(it.key, it.shown, it.name) }
        category(null).addPreference(choice.preference)
        choice.fill(saved == null, "$pkg/$ANIM")
        choice.open(true)

        val rest = category(null)
        rest.addPreference(Preference(c).apply {
            isPersistent = false
            setTitle(R.string.loxy_app_style_sound)
            setOnPreferenceClickListener {
                startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, pkg))
                true
            }
        })
        reset = Preference(c).apply {
            isPersistent = false
            setTitle(R.string.loxy_app_style_reset)
            isVisible = now != LoxyAppStyle()
            setOnPreferenceClickListener {
                change { LoxyAppStyle() }
                color.set(0)
                edge.set(0)
                arrival.value = ""
                choice.refresh()
                true
            }
        }
        rest.addPreference(reset)
    }

    private fun category(name: Int?): PreferenceCategory {
        val g = PreferenceCategory(prefContext)
        if (name != null) {
            g.setTitle(name)
        } else {
            g.layoutResource =
                com.android.settingslib.widget.category.R.layout.settingslib_expressive_untitled_preference_category
        }
        preferenceScreen.addPreference(g)
        return g
    }

    override fun onViewCreated(view: View, saved: Bundle?) {
        super.onViewCreated(view, saved)
        listView?.itemAnimator = LoxyRowSprings()
        // the page can get a new view while it keeps its picture
        (picture.parent as? ViewGroup)?.removeView(picture)
        setPinnedHeaderView(picture)
    }

    companion object {
        const val ARG_PACKAGE = "loxy_package"
        private const val ANIM = "loxy_notif_anim"
    }
}
