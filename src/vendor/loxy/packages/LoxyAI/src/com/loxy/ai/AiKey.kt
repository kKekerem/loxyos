/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.loxy.ai

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Item 351.3: the user's API key. It is typed in Settings > Loxy AI and from then on only this app can use it: the text is
 * stored encrypted, and the key that opens it lies in the phone's Keystore and never comes out. Nothing here writes it to
 * a log, a backup or another app; the page shows its last four characters.
 */
class AiKey(context: Context, company: AiCompany) {
    private val store = context.getSharedPreferences("key", Context.MODE_PRIVATE)

    /** Claude's stand where they stood when it was the only one. */
    private val own = if (company == AiCompany.CLAUDE) "" else "." + company.id
    private val sealed = SEALED + own
    private val tailed = TAIL + own

    val present: Boolean
        get() = store.contains(sealed)

    /** The last four characters, to recognise it by. */
    val tail: String
        get() = store.getString(tailed, "").orEmpty()

    fun put(text: String) {
        val clean = text.trim()
        require(clean.isNotEmpty())
        val c = Cipher.getInstance(WAY)
        c.init(Cipher.ENCRYPT_MODE, key())
        val shut = c.doFinal(clean.toByteArray())
        store.edit()
            .putString(sealed, Base64.encodeToString(c.iv + shut, Base64.NO_WRAP))
            .putString(tailed, clean.takeLast(4))
            .apply()
    }

    /** Null when there is none, or when the Keystore no longer has its key (then it has to be typed again). */
    fun get(): String? {
        val all = store.getString(sealed, null) ?: return null
        return try {
            val b = Base64.decode(all, Base64.NO_WRAP)
            val c = Cipher.getInstance(WAY)
            c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, b, 0, IV))
            String(c.doFinal(b, IV, b.size - IV))
        } catch (e: java.security.GeneralSecurityException) {
            clear()
            null
        }
    }

    fun clear() {
        store.edit().remove(sealed).remove(tailed).commit()
        // the phone's own key opens all of them: it goes with the last one
        if (store.all.keys.any { it.startsWith(SEALED) }) return
        runCatching { KeyStore.getInstance(STORE).apply { load(null) }.deleteEntry(NAME) }
    }

    private fun key(): SecretKey {
        val s = KeyStore.getInstance(STORE).apply { load(null) }
        (s.getKey(NAME, null) as? SecretKey)?.let { return it }
        val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE)
        g.init(
            KeyGenParameterSpec.Builder(NAME, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return g.generateKey()
    }

    private companion object {
        const val STORE = "AndroidKeyStore"
        const val NAME = "loxy_ai"
        const val WAY = "AES/GCM/NoPadding"
        const val IV = 12
        const val SEALED = "sealed"
        const val TAIL = "tail"
    }
}
