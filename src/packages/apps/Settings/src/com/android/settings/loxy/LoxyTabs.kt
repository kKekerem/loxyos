/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy

import android.annotation.SuppressLint
import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.widget.LinearLayout
import androidx.core.view.doOnNextLayout
import androidx.preference.Preference
import androidx.preference.PreferenceGroup
import androidx.preference.PreferenceScreen
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.loxy.common.LoxyDesign
import com.loxy.common.LoxyKeys
import com.loxy.common.LoxySpringValue
import com.loxy.drawing.pick.PickScenes
import com.loxy.parca.ParcaSegment
import com.loxy.parca.ParcaYay

/**
 * The tabs of a page of Loxy UI, in its XML (item 375): android:entries = their names, android:entryValues = for each of them
 * the keys of the categories it shows, with spaces between them. It is no row itself; [LoxyTabs] is what one sees.
 */
@SuppressLint("ResourceType")
class LoxyTabsPreference(context: Context, attrs: AttributeSet?) : Preference(context, attrs) {
    val names: Array<String>
    val parts: List<Set<String>>

    init {
        val a = context.obtainStyledAttributes(attrs, intArrayOf(android.R.attr.entries, android.R.attr.entryValues))
        names = a.getTextArray(0).orEmpty().map { it.toString() }.toTypedArray()
        parts = a.getTextArray(1).orEmpty().map { it.toString().split(' ').toSet() }
        a.recycle()
        isPersistent = false
        isVisible = false
    }
}

/**
 * A page of Loxy UI (items 375 and 409): at the top the one picture, which shows the choice that is being made, and the tabs
 * of the page if it has any; below them the rows scroll. Every choice opens where it stands, one at a time. A category that
 * belongs to no tab shows in all of them.
 */
class LoxyTabs(private val context: Context, private val page: String) {
    private val picture = LoxyPickTop(context)
    private val segment = ParcaSegment(context)

    /** The rows of the page begin with pictures of their own: the one at the top comes only with the row that needs it. */
    private val own = page in OWN
    private var screen: PreferenceScreen? = null
    private var parts: List<Set<String>> = emptyList()
    private var panels: List<LoxyPickPanel> = emptyList()

    /** The choice the picture shows. */
    private var top: LoxyPickPanel? = null
    private val barred = HashSet<String>()
    private var at = 0
    private var side = 1f
    private val d = context.resources.displayMetrics.density

    /** For the pinned place above the list. */
    val view = LinearLayout(context)

    /** The rows of the page, once it has a view. */
    var list: RecyclerView? = null

    /** The rows of the new tab come in from the side it lies on; the picture above them changes in its place. */
    private val slide = LoxySpringValue(1f, floatArrayOf(420f, 0.92f)) { v, _, _ ->
        list?.alpha = v.coerceIn(0f, 1f)
        list?.translationX = side * (1f - v) * WAY * d
    }

    init {
        view.orientation = LinearLayout.VERTICAL
        view.clipChildren = false
        view.addView(picture, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        val across = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        // the room of its own at its sides (15 dp) lies outside of the cards' edges
        val beside = px(LoxyDesign.PAGE_MARGIN - 15f)
        across.setMargins(beside, px(2f), beside, px(6f))
        view.addView(segment, across)
        segment.setKoyu(LoxyDesign.theme(context) != LoxyDesign.THEME_LIGHT)
        segment.setDinleyici { _, i, byUser -> if (byUser) turn(i) }
    }

    private fun px(v: Float) = LoxyDesign.dpi(context, v)

    /**
     * The page was read from its XML, for the first time ([fresh]) or again. [wanted] = the key of a setting the page was
     * opened for (from the search): its tab comes first and its row is open.
     */
    fun fill(screen: PreferenceScreen, tabs: LoxyTabsPreference?, fresh: Boolean, wanted: String?) {
        this.screen = screen
        parts = tabs?.parts ?: emptyList()
        panels = LoxyPicks.inPlace(screen, fresh)
        top = null
        for (p in panels) {
            p.turned = { it, yes -> turned(it, yes) }
            p.followed = { if (it === top) picture.show(it.key, it.shown, it.name) }
        }
        picture.room(panels.filter { it.pictured }.map { it.key } + BORROWED.filterKeys { it.startsWith("$page/") }.values)
        barred.clear()
        if (fresh) {
            kept.remove(page)
            rows.keys.removeAll { it.startsWith("$page/") }
        }
        at = (wanted?.let { tabOf(it) } ?: kept[page] ?: 0).coerceIn(0, maxOf(0, parts.size - 1))
        if (wanted != null && panels.any { it.key == wanted }) rows["$page/$at"] = wanted
        // one tab is no choice
        val names = tabs?.names.orEmpty()
        segment.visibility = if (names.size > 1) View.VISIBLE else View.GONE
        if (names.size > 1) {
            segment.setOgeler(*names)
            segment.setSecili(at)
        }
        open()
    }

    private fun tabOf(key: String): Int? = parts.indices.firstOrNull { i ->
        parts[i].any { it == key || screen?.findPreference<PreferenceGroup>(it)?.findPreference<Preference>(key) != null }
    }

    private fun turn(to: Int) {
        if (to == at) return
        side = if (to > at) 1f else -1f
        at = to
        kept[page] = to
        val rows = list
        // the rows come in together, not each by itself
        val animator = rows?.itemAnimator
        rows?.itemAnimator = null
        open()
        if (ParcaYay.hareketAzalt(context)) slide.snapTo(1f) else {
            slide.snapTo(0f)
            slide.animateTo(1f)
        }
        rows ?: return
        (rows.layoutManager as? LinearLayoutManager)?.scrollToPositionWithOffset(0, 0)
        // the adapter takes the change over in a message of its own
        rows.post {
            if (rows.isLayoutRequested) rows.doOnNextLayout { rows.itemAnimator = animator } else rows.itemAnimator = animator
        }
    }

    private fun open() {
        for ((i, keys) in parts.withIndex()) {
            for (key in keys) screen?.findPreference<Preference>(key)?.isVisible = i == at && key !in barred
        }
        settle()
    }

    /** The row of [p] was opened or closed by a tap. */
    private fun turned(p: LoxyPickPanel, yes: Boolean) {
        rows["$page/$at"] = if (yes) p.key else ""
        if (yes && p.pictured) top = p
        settle()
        // opened by hand it plays from the beginning, also when the picture was here already
        if (yes && p === top) picture.replay()
    }

    /**
     * Which row is open and which choice the picture shows, after anything that may have brought rows or taken them away. On
     * a page that was just opened that is the first choice with a picture; a row that was closed by hand stays closed.
     */
    fun settle() {
        panels.forEach { it.sync() }
        val here = panels.filter { it.preference.isShown }
        val last = rows["$page/$at"]
        val open = here.firstOrNull { it.key == last } ?: if (last == "" || own) null else here.firstOrNull { it.pictured }
        for (p in panels) p.open(p === open)
        val now = open?.takeIf { it.pictured }
        val of = if (own) now else top?.takeIf { it in here } ?: now ?: here.firstOrNull { it.pictured }
        top = of
        val borrowed = BORROWED["$page/$at"]
        if (of != null) picture.show(of.key, of.shown, of.name) else if (borrowed != null) picture.show(borrowed, null, null)
        picture.there(of != null || borrowed != null)
    }

    /** The setting [key] is being changed: the choice it belongs to comes to the top, for that is where the change shows. */
    private fun bring(key: String) {
        if (own) return
        val here = panels.filter { it.pictured && it.preference.isShown }
        val of = here.firstOrNull { it.key == key }
            ?: top?.takeIf { key in PickScenes.related(it.key) }
            ?: here.firstOrNull { key in PickScenes.related(it.key) }
        if (of == null || of === top) return
        top = of
        picture.show(of.key, of.shown, of.name)
    }

    /** A category of a tab that has something to say only sometimes; false when [key] is no such category. */
    fun show(key: String, visible: Boolean): Boolean {
        val i = parts.indexOfFirst { key in it }
        if (i < 0) return false
        if (visible) barred -= key else barred += key
        screen?.findPreference<Preference>(key)?.isVisible = visible && i == at
        return true
    }

    /** Settings may have been changed elsewhere. */
    fun refresh() {
        panels.forEach { it.refresh() }
        picture.refresh()
    }

    /** The setting [key] of the page was changed. */
    fun changed(key: String) {
        bring(key)
        refresh()
    }

    /** A value a finger is passing on a slider of the page. */
    fun live(key: String, value: Any) {
        bring(key)
        picture.live(key, value)
    }

    fun playTest() = picture.replay()

    private companion object {
        /** dp: how far the rows of a tab come from. */
        const val WAY = 28f

        val OWN = setOf("loxy_page_wallpaper")

        /** What the picture shows in a tab ("page/number") that has no choice with a picture. */
        val BORROWED = mapOf(
            "loxy_page_island/1" to LoxyKeys.ISLAND_MODE,
            "loxy_page_island/2" to LoxyKeys.ISLAND_MODE,
            "loxy_page_keyboard/1" to LoxyKeys.KB_THEME,
            "loxy_page_notifications/1" to LoxyKeys.EDGE_LIGHT_STYLE,
        )

        /** The open tab of each page: a page that starts over by itself (the theme changed on it) stays where it was. */
        val kept = HashMap<String, Int>()

        /** The open choice of each "page/tab"; "" = closed by hand. */
        val rows = HashMap<String, String>()
    }
}
