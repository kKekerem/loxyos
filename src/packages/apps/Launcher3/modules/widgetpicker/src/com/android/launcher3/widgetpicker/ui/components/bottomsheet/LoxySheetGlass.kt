/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.widgetpicker.ui.components.bottomsheet

import android.content.Context
import android.graphics.Outline
import android.view.View
import android.view.ViewOutlineProvider

/**
 * Item 251b (16 Dec): the widget picker's sheet is the system glass of the "alt_sayfa" place, as Apple's sheets
 * are Liquid Glass (LOXY_SIVI_CAM_YERLERI.md B1 #8). Compose has no per-node glass flag, so the sheet carries a plain
 * View for it; View.setLoxyGlassPlace is the Loxy framework's (hidden), reached by reflection because this library is
 * built against the public SDK. On a system without it, or with the place "Kapalı" in Loxy UI, nothing changes.
 */
internal object LoxySheetGlass {
    private const val PLACE = "alt_sayfa"

    /** Whether the sheet place is glass now (a throwaway probe view; read once per sheet). */
    fun isOn(context: Context): Boolean {
        val probe = View(context)
        return try {
            View::class.java.getMethod("setLoxyGlassPlace", String::class.java).invoke(probe, PLACE)
            val on = View::class.java.getMethod("isLoxyGlass").invoke(probe) as Boolean
            View::class.java.getMethod("setLoxyGlassPlace", String::class.java).invoke(probe, null)
            on
        } catch (e: ReflectiveOperationException) {
            false
        } catch (e: RuntimeException) {
            false
        }
    }

    /** The glass body of the sheet: a rounded rectangle of [radiusPx] over the whole view. */
    fun create(context: Context, radiusPx: Float): View {
        val v = View(context)
        v.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        v.outlineProvider =
            object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    if (view.width < 1 || view.height < 1) {
                        outline.setRoundRect(0, 0, 1, 1, 0.5f)
                        outline.alpha = 0f
                        return
                    }
                    outline.setRoundRect(0, 0, view.width, view.height, radiusPx)
                }
            }
        try {
            View::class.java.getMethod("setLoxyGlassPlace", String::class.java).invoke(v, PLACE)
        } catch (e: ReflectiveOperationException) {
            // no system glass: a plain transparent view
        } catch (e: RuntimeException) {
        }
        return v
    }
}
