/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.loxy.ai.ui

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import com.loxy.ai.AiCompany
import com.loxy.ai.AiException
import com.loxy.ai.AiFault
import com.loxy.ai.AiKey
import com.loxy.ai.AiPrefs
import com.loxy.ai.AiRole
import com.loxy.ai.R
import com.loxy.parca.ParcaBolum
import com.loxy.parca.ParcaDugme
import com.loxy.parca.ParcaMetinAlani
import com.loxy.parca.ParcaSatir
import com.loxy.parca.ParcaSayfa
import com.loxy.parca.ParcaUyari
import java.util.concurrent.Executors

/**
 * Settings > Loxy AI (items 351.3 and 388): who answers, how it opens, what is sent; and a page for each company with its
 * key and its models. They belong to this app and not to Settings, because the key is typed here and must not pass through
 * another one.
 */
class AiSettingsActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var prefs: AiPrefs
    private lateinit var role: AiRole
    private lateinit var page: ParcaSayfa

    /** The company this page is about; null on the first page. */
    private var company: AiCompany? = null
    private var rows = emptyList<ParcaSatir>()
    private var byKeys: ParcaSatir? = null
    private var byBar: ParcaSatir? = null
    private var listens: ParcaSatir? = null
    private var main: ParcaSatir? = null
    private var trying = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // a page that shows a key being typed stays out of screenshots and recordings
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        prefs = AiPrefs(this)
        role = AiRole(this)
        company = intent.getStringExtra(COMPANY)?.let { AiCompany.of(it) }
        build()
    }

    override fun onResume() {
        super.onResume()
        show()
    }

    override fun onDestroy() {
        worker.shutdownNow()
        super.onDestroy()
    }

    private fun build() {
        val c = company
        page = ParcaSayfa(this, c?.title ?: getString(R.string.app_name))
        if (c == null) first() else one(c)
        page.goster()
    }

    // ------------------------------------------------------------------ the first page

    private fun first() {
        val who = page.bolum(getString(R.string.set_who))
        rows = AiCompany.entries.map { c ->
            who.satir(c.title).apply {
                setOnClickListener { startActivity(Intent(this@AiSettingsActivity, AiSettingsActivity::class.java).putExtra(COMPANY, c.id)) }
            }
        }
        who.dipnot(getString(R.string.set_who_more))

        val open = page.bolum(getString(R.string.set_open))
        main = switch(open, R.string.set_assistant, R.string.set_assistant_more, role.assistant) { on -> if (on != role.assistant) role.setAssistant(on) { show() } }
        byKeys = switch(open, R.string.set_keys, R.string.set_keys_more, role.keys) { role.keys = it }
        byBar = switch(open, R.string.set_bar, R.string.set_bar_more, role.bar) { role.bar = it }
        listens = switch(open, R.string.set_listen, R.string.set_listen_more, prefs.listen) { prefs.listen = it }

        val sent = page.bolum(getString(R.string.set_sent))
        switch(sent, R.string.set_screen, R.string.set_screen_more, prefs.screenAlways) { prefs.screenAlways = it }
        sent.dipnot(getString(R.string.set_sent_more))
    }

    /** What may have changed while the page was away: a key, the assistant. */
    private fun show() {
        if (company != null) return
        AiCompany.entries.forEachIndexed { i, c ->
            val key = AiKey(this, c)
            val model = prefs.model(c)
            rows[i].alt(
                when {
                    !key.present -> getString(R.string.set_add)
                    else -> prefs.models(c).firstOrNull { it.id == model }?.name ?: getString(R.string.set_there)
                }
            )
            rows[i].secili(key.present && c == prefs.company)
        }
        val on = role.assistant
        main?.anahtar()?.setChecked(on, true)
        byKeys?.anahtar()?.setChecked(role.keys, true)
        byBar?.anahtar()?.setChecked(role.bar, true)
        for (r in listOf(byKeys, byBar, listens)) r?.visibility = if (on) View.VISIBLE else View.GONE
    }

    private fun switch(b: ParcaBolum, title: Int, more: Int, on: Boolean, change: (Boolean) -> Unit): ParcaSatir {
        val r = b.satir(getString(title)).alt(getString(more)).aksesuar(ParcaSatir.Aksesuar.ANAHTAR)
        r.anahtar().setChecked(on, false)
        r.anahtar().setDinleyici { _, x -> change(x) }
        return r
    }

    // ------------------------------------------------------------------ one company

    private fun one(c: AiCompany) {
        val key = AiKey(this, c)
        if (!key.present) {
            ask(c)
            return
        }
        val models = prefs.models(c)
        val answers = page.bolum(null)
        switch(answers, R.string.set_answers, R.string.set_answers_more, prefs.company == c) { on ->
            prefs.company = if (on) c else AiCompany.entries.firstOrNull { it != c && AiKey(this, it).present } ?: c
            if (!on && prefs.company == c) build() // there is no other one to answer
        }
        if (models.isNotEmpty()) {
            val list = page.bolum(getString(R.string.set_model))
            for (m in models) list.satir(m.name)
            list.tekSecim(models.indexOfFirst { it.id == prefs.model(c) }) { _, i -> prefs.setModel(c, models[i].id) }
        }
        val own = page.bolum(getString(R.string.set_key))
        own.satir(getString(R.string.set_key_there, key.tail))
        own.satir(getString(R.string.set_key_forget)).yikici(true).setOnClickListener { forget(c, key) }
        own.dipnot(getString(R.string.set_key_kept, c.maker))
    }

    private fun forget(c: AiCompany, key: AiKey) {
        val no = ParcaUyari.Dugme(getString(R.string.set_keep), ParcaUyari.DugmeTuru.IPTAL, null)
        val yes = ParcaUyari.Dugme(getString(R.string.set_key_forget), ParcaUyari.DugmeTuru.YIKICI) {
            key.clear()
            prefs.setModels(c, emptyList())
            if (prefs.company == c) AiCompany.entries.firstOrNull { AiKey(this, it).present }?.let { prefs.company = it }
            build()
        }
        ParcaUyari.uyari(page.kok, getString(R.string.set_forget_title, c.title), getString(R.string.set_forget_text, c.keys), listOf(no, yes), true)
    }

    private fun ask(c: AiCompany) {
        val d = resources.displayMetrics.density
        val field = ParcaMetinAlani(this).tur(ParcaMetinAlani.Tur.SIFRE).etiket(getString(R.string.set_key)).koyu(page.koyu)
        field.alan().imeOptions = EditorInfo.IME_ACTION_DONE
        // neither the keyboard nor the saved state of the page keeps what is typed here
        field.alan().imeOptions = field.alan().imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        field.alan().isSaveEnabled = false
        val save = ParcaDugme(this).tur(ParcaDugme.Tur.BIRINCIL).boy(ParcaDugme.Boy.BUYUK).yazi(getString(R.string.set_key_save)).tamGenislik(true).koyu(page.koyu)
        val go = { save(c, field, save) }
        save.setOnClickListener { go() }
        field.alan().setOnEditorActionListener { _, a, _ -> (a == EditorInfo.IME_ACTION_DONE).also { if (it) go() } }
        fun put(v: View, top: Float) {
            val p = LinearLayout.LayoutParams(-1, -2)
            p.setMargins((20 * d).toInt(), (top * d).toInt(), (20 * d).toInt(), 0)
            page.sutun.addView(v, p)
        }
        put(field, 0f)
        put(save, 18f)
        // the words under it stand where a card's own note would
        page.bolum(null).dipnot(getString(R.string.set_key_more, c.keys, c.maker))
    }

    /** The key is kept only when the company takes it; the same answer brings the list of its models. */
    private fun save(c: AiCompany, field: ParcaMetinAlani, button: ParcaDugme) {
        val text = field.metin().trim()
        if (trying || text.isEmpty()) return
        trying = true
        field.hata(null)
        button.yukleniyor(true, getString(R.string.set_key_trying))
        worker.execute {
            var wrong: AiFault? = null
            try {
                val list = c.engine(text, "").models()
                if (list.isEmpty()) throw AiException(AiFault.NO_MODEL)
                prefs.setModels(c, list)
                if (list.none { it.id == prefs.model(c) }) prefs.setModel(c, list[0].id)
                val first = AiCompany.entries.none { AiKey(this, it).present }
                AiKey(this, c).put(text)
                if (first) prefs.company = c
            } catch (e: AiException) {
                wrong = e.fault
            }
            runOnUiThread {
                trying = false
                if (isDestroyed) return@runOnUiThread
                button.yukleniyor(false, getString(R.string.set_key_save))
                if (wrong != null) field.hata(getString(faultText(wrong))) else build()
            }
        }
    }

    private companion object {
        const val COMPANY = "company"
    }
}
