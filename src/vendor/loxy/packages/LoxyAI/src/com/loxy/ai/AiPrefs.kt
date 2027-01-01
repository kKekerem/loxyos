/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.loxy.ai

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** What the user chose in Settings > Loxy AI (the key itself is in [AiKey]). */
class AiPrefs(context: Context) {
    private val store = context.getSharedPreferences("ai", Context.MODE_PRIVATE)

    /** Who answers. */
    var company: AiCompany
        get() = AiCompany.of(store.getString("company", null))
        set(v) = store.edit().putString("company", v.id).apply()

    private fun of(c: AiCompany, name: String) = if (c == AiCompany.CLAUDE) name else name + "." + c.id

    /** The model of [c] that answers; empty while none was chosen. */
    fun model(c: AiCompany): String = store.getString(of(c, "model"), "").orEmpty()

    fun setModel(c: AiCompany, id: String) = store.edit().putString(of(c, "model"), id).apply()

    /** The models the key of [c] may use, as the company last listed them. */
    fun models(c: AiCompany): List<AiModel> {
        val a = JSONArray(store.getString(of(c, "models"), "[]"))
        return (0 until a.length()).map { a.getJSONObject(it) }.map { AiModel(it.getString("id"), it.getString("name")) }
    }

    fun setModels(c: AiCompany, list: List<AiModel>) {
        val a = JSONArray()
        for (m in list) a.put(JSONObject().put("id", m.id).put("name", m.name))
        store.edit().putString(of(c, "models"), a.toString()).apply()
    }

    /** Whether what is on the screen goes along with every question, or only when the user adds it. */
    var screenAlways: Boolean
        get() = store.getBoolean("screen", false)
        set(v) = store.edit().putBoolean("screen", v).apply()

    /** Whether it listens as soon as it opens. */
    var listen: Boolean
        get() = store.getBoolean("listen", true)
        set(v) = store.edit().putBoolean("listen", v).apply()

    /** Who was the assistant, and what the keys did, before Loxy AI took over: given back when it is switched off. */
    var before: String?
        get() = store.getString("before", null)
        set(v) = store.edit().putString("before", v).apply()

    var keysBefore: String?
        get() = store.getString("keys", null)
        set(v) = store.edit().putString("keys", v).apply()

    var powerBefore: String?
        get() = store.getString("holding", null)
        set(v) = store.edit().putString("holding", v).apply()
}
