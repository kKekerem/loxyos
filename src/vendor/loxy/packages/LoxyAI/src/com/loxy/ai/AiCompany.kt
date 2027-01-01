/*
 * Copyright (C) 2027 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.loxy.ai

import android.content.Context

/**
 * Who can answer (item 351, the user's choice of 23 Dec 2026: every company's key can be added). Each has its own key and
 * its own model; one of them answers.
 *
 * @param title what people call it
 * @param maker the company questions go to
 * @param keys where its keys are made
 * @param host its chat interface; null for Claude, which has its own
 */
enum class AiCompany(val id: String, val title: String, val maker: String, val keys: String, private val host: String?) {
    CLAUDE("claude", "Claude", "Anthropic", "platform.claude.com", null),
    CHATGPT("openai", "ChatGPT", "OpenAI", "platform.openai.com", "https://api.openai.com/v1"),
    GEMINI("gemini", "Gemini", "Google", "aistudio.google.com", "https://generativelanguage.googleapis.com/v1beta/openai"),
    GROK("grok", "Grok", "xAI", "console.x.ai", "https://api.x.ai/v1"),
    MISTRAL("mistral", "Mistral", "Mistral AI", "console.mistral.ai", "https://api.mistral.ai/v1"),
    DEEPSEEK("deepseek", "DeepSeek", "DeepSeek", "platform.deepseek.com", "https://api.deepseek.com"),
    OPENROUTER("openrouter", "OpenRouter", "OpenRouter", "openrouter.ai", "https://openrouter.ai/api/v1");

    fun engine(key: String, model: String): AiEngine =
        if (host == null) ClaudeEngine(key, model.ifEmpty { ClaudeEngine.FIRST_MODEL }) else OpenEngine(key, model, host)

    companion object {
        fun of(id: String?) = entries.firstOrNull { it.id == id } ?: CLAUDE

        /** The one that answers now; null while it has no key. */
        fun answering(context: Context): AiEngine? {
            val prefs = AiPrefs(context)
            val c = prefs.company
            return AiKey(context, c).get()?.let { c.engine(it, prefs.model(c)) }
        }
    }
}
