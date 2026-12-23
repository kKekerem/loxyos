/*
 * Copyright (C) 2024 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.launcher3.graphics

import android.app.WallpaperManager
import android.content.ComponentCallbacks
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Handler
import android.os.Looper
import androidx.annotation.AnyThread
import com.android.launcher3.LauncherPrefChangeListener
import com.android.launcher3.LauncherPrefs
import com.android.launcher3.LauncherPrefs.Companion.backedUpItem
import com.android.launcher3.R
import com.android.launcher3.concurrent.annotations.Ui
import com.android.launcher3.dagger.ApplicationContext
import com.android.launcher3.dagger.LauncherAppComponent
import com.android.launcher3.dagger.LauncherAppSingleton
import com.android.launcher3.display.OverlayChangeHandler
import com.android.launcher3.graphics.ShapeDelegate.Companion.DEFAULT_PATH_SIZE_INT
import com.android.launcher3.graphics.ShapeDelegate.Companion.pickBestShape
import com.android.launcher3.graphics.theme.IconThemeFactory
import com.android.launcher3.graphics.theme.ThemePreference
import com.android.launcher3.graphics.theme.ThemePreference.Companion.MONO_THEME_VALUE
import com.android.launcher3.icons.DotRenderer.IconShapeInfo
import com.android.launcher3.icons.GraphicsUtils.generateIconShape
import com.android.launcher3.icons.IconShape
import com.android.launcher3.icons.IconThemeController
import com.android.launcher3.loxy.LoxyGlassIconThemeController
import com.android.launcher3.loxy.LoxyIconStyle
import com.android.launcher3.loxy.LoxyLauncherSettings
import com.android.launcher3.shapes.IconShapeModel.Companion.DEFAULT_ICON_RADIUS
import com.android.launcher3.shapes.ShapesProvider
import com.android.launcher3.util.DaggerSingletonObject
import com.android.launcher3.util.DaggerSingletonTracker
import com.android.launcher3.util.ListenableRef
import com.android.launcher3.util.LooperExecutor
import com.android.launcher3.util.MutableListenableRef
import com.android.launcher3.util.SafeCloseable
import com.loxy.common.LoxyIconColors
import com.loxy.common.LoxyKeys
import java.util.concurrent.CopyOnWriteArrayList
import javax.inject.Inject
import javax.inject.Named

/** Centralized class for managing Launcher icon theming */
@LauncherAppSingleton
class ThemeManager
@Inject
constructor(
    @ApplicationContext private val context: Context,
    private val prefs: LauncherPrefs,
    private val themePreference: ThemePreference,
    @Named(ICON_FACTORY_DAGGER_KEY)
    private val iconThemeFactories: Map<String, @JvmSuppressWildcards IconThemeFactory>,
    @Ui mainExecutor: LooperExecutor,
    overlayChangeHandler: OverlayChangeHandler,
    lifecycle: DaggerSingletonTracker,
) {

    private val _iconShapeData = MutableListenableRef(IconShape.EMPTY)

    /** listenable value holder for current IconShape */
    val iconShapeData: ListenableRef<IconShape> = _iconShapeData.asListenable()
    /** Representation of the current icon state */
    var iconState = parseIconState(null)
        private set

    @Deprecated("Use [ThemePreference] instead")
    var isMonoThemeEnabled
        set(value) = themePreference.setValue(if (value) MONO_THEME_VALUE else null)
        get() = MONO_THEME_VALUE == themePreference.value

    val themeController
        get() = iconState.themeController

    val isIconThemeEnabled
        get() = themeController != null

    val iconShape
        get() = iconState.iconShape

    val folderShape
        get() = iconState.folderShape

    val fileShape
        get() = iconState.fileShape

    var fileShapeData = fileShape.createIconShape(DEFAULT_PATH_SIZE_INT)
        private set

    private val listeners = CopyOnWriteArrayList<ThemeChangeListener>()

    init {
        lifecycle.addCloseable(overlayChangeHandler.addCallback { verifyIconState() })

        val prefListener = LauncherPrefChangeListener {
            if (it == PREF_ICON_SHAPE.sharedPrefKey) verifyIconState()
        }
        prefs.addListener(prefListener, PREF_ICON_SHAPE)
        lifecycle.addCloseable(themePreference.forEach(mainExecutor) { verifyIconState() })
        lifecycle.addCloseable {
            prefs.removeListener(prefListener, PREF_ICON_SHAPE)
            iconState.closeController()
        }

        // Loxy: icon mode / glass values and icon pack are part of the icon theme, a change goes
        // through the regular theme change path (icon cache cleared, model reloaded). Values
        // that are only drawn live (clear modes, tilt) leave the theme code as it is and are
        // applied by LoxyLayeredIconDrawable.
        val loxySettings = LoxyLauncherSettings.get(context)
        val loxyListener =
            LoxyLauncherSettings.Listener { key ->
                if (
                    LoxyIconStyle.isStyleKey(key) ||
                        key == LoxyKeys.ICON_PACK ||
                        key == LoxyKeys.ICON_ANIM ||
                        key == LoxyKeys.ACCENT_COLOR ||
                        key == LoxyKeys.THEME_MODE ||
                        key == LoxyKeys.EXTRA_DARK_ACTIVE
                ) {
                    com.android.launcher3.loxy.LoxyLiveIcons.invalidateColors()
                    verifyIconState()
                }
            }
        loxySettings.addListener(loxyListener)
        lifecycle.addCloseable { loxySettings.removeListener(loxyListener) }

        // Loxy: the baked icon colours follow light / dark, which is a configuration change.
        val loxyConfigCallbacks =
            object : ComponentCallbacks {
                override fun onConfigurationChanged(newConfig: Configuration) = verifyIconState()

                @Deprecated("Deprecated in Java") override fun onLowMemory() {}
            }
        context.registerComponentCallbacks(loxyConfigCallbacks)
        lifecycle.addCloseable { context.unregisterComponentCallbacks(loxyConfigCallbacks) }

        // Loxy: duo / trio icons can take their colours from the wallpaper (LoxyIconColors).
        val wallpaperManager = context.getSystemService(WallpaperManager::class.java)
        val loxyWallpaperColors =
            WallpaperManager.OnColorsChangedListener { _, which ->
                if (which and WallpaperManager.FLAG_SYSTEM != 0) {
                    LoxyIconColors.invalidate()
                    com.android.launcher3.loxy.LoxyLiveIcons.invalidateColors()
                    verifyIconState()
                }
            }
        wallpaperManager?.addOnColorsChangedListener(
            loxyWallpaperColors,
            Handler(Looper.getMainLooper()),
        )
        lifecycle.addCloseable {
            wallpaperManager?.removeOnColorsChangedListener(loxyWallpaperColors)
        }
    }

    private fun verifyIconState() {
        val newState = parseIconState(iconState)
        val oldState = iconState
        if (newState == oldState) return
        val hasThemedChanged =
            newState.themeCode != oldState.themeCode || newState.isCircle != oldState.isCircle
        iconState = newState
        if (hasThemedChanged) {
            // trigger listeners only for theme change, not shape change
            listeners.forEach { it.onThemeChanged() }
        }
        if (newState.iconShape != oldState.iconShape) {
            _iconShapeData.dispatchValue(iconShape.createIconShape(iconShapeData.value.pathSize))
        }
    }

    @AnyThread fun addChangeListener(listener: ThemeChangeListener) = listeners.add(listener)

    @AnyThread fun removeChangeListener(listener: ThemeChangeListener) = listeners.remove(listener)

    /**
     * Generates new IconShape based given [iconSize] and current [iconShape] Allocates new Bitmap
     * via [createIconShape]
     */
    fun generateIconShape(iconSize: Int) {
        if (iconShapeData.value.pathSize != iconSize) {
            _iconShapeData.dispatchValue(iconShape.createIconShape(iconSize))
        }
        if (fileShapeData.pathSize != iconSize) {
            fileShapeData = fileShape.createIconShape(iconSize)
        }
    }

    private fun parseIconState(oldState: IconState?): IconState {
        val shapeModel =
            prefs.get(PREF_ICON_SHAPE).let { shapeOverride ->
                ShapesProvider.iconShapes.firstOrNull { it.key == shapeOverride }
            }
        val iconMask =
            when {
                shapeModel != null -> shapeModel.pathString
                CONFIG_ICON_MASK_RES_ID == Resources.ID_NULL -> ""
                else -> context.resources.getString(CONFIG_ICON_MASK_RES_ID)
            }

        val iconShape =
            if (oldState != null && oldState.iconMask == iconMask) {
                oldState.iconShape
            } else {
                pickBestShape(iconMask)
            }

        val folderRadius = shapeModel?.folderRadiusRatio ?: 1f
        val folderShape =
            if (oldState != null && oldState.folderRadius == folderRadius) {
                oldState.folderShape
            } else if (folderRadius == 1f) {
                ShapeDelegate.Circle()
            } else {
                ShapeDelegate.RoundedSquare(folderRadius)
            }

        val fileShape =
            oldState?.fileShape
                ?: run {
                    val res = context.resources
                    val path = res.getString(R.string.home_screen_files_file_icon_path_data)
                    ShapeDelegate.GenericPathShape(path)
                }

        val themeKey = themePreference.value
        // Loxy: the glass icon renderer (loxy_icon_mode and the glass keys, legacy
        // loxy_icon_recolor values map onto its modes) replaces the user icon theme. Its theme
        // id carries the hash of every baked value, the colours, light / dark and the shape, so
        // the icon cache (LauncherIconProvider.updateSystemState) is rebuilt when one changes.
        // The icon pack is appended for the same reason.
        val loxySettings = LoxyLauncherSettings.get(context)
        val loxyStyle =
            try {
                LoxyIconStyle.read(context.contentResolver)
            } catch (e: RuntimeException) {
                LoxyIconStyle.DEFAULT
            }
        val loxyGlass = loxyStyle.isActive(themeKey != null)
        val loxyPack = loxySettings.iconPack
        var themeCode =
            if (loxyGlass) LoxyGlassIconThemeController.themeIdFor(context, loxyStyle, iconMask)
            else themeKey?.toString() ?: "no-theme"
        if (loxyPack.isNotEmpty()) themeCode = "$themeCode|pack:$loxyPack"
        // the live clock and calendar turned off: the icons are made again, with their own pictures
        if (!loxySettings.isIconAnimEnabled) themeCode = "$themeCode|still"
        // Loxy: the built-in icon set is drawn with the accent and the light / dark surface.
        if (loxyPack == com.android.launcher3.loxy.LoxySystemIcons.PACK_ID) {
            themeCode = "$themeCode|" + com.android.launcher3.loxy.LoxySystemIcons.stateCode(context)
        }

        val iconControllerFactory =
            if (oldState?.themeCode == themeCode) {
                oldState.themeController
            } else {
                oldState?.closeController()
                if (loxyGlass) {
                    LoxyGlassIconThemeController.create(context, loxyStyle, iconShape, themeCode)
                } else {
                    themeKey?.run { iconThemeFactories[factoryId]?.createController(themeId) }
                }
            }

        return IconState(
            iconMask = iconMask,
            folderRadius = folderRadius,
            themeController = iconControllerFactory,
            iconShape = iconShape,
            folderShape = folderShape,
            shapeRadius = shapeModel?.shapeRadius ?: DEFAULT_ICON_RADIUS,
            themeCode = themeCode,
            fileShape = fileShape,
        )
    }

    data class IconState(
        val iconMask: String,
        val folderRadius: Float,
        val themeController: IconThemeController?,
        val themeCode: String,
        val iconShape: ShapeDelegate,
        /* Icon content may change when using Circle shape due to android:roundIcon property */
        val isCircle: Boolean = iconShape is ShapeDelegate.Circle,
        val folderShape: ShapeDelegate,
        val shapeRadius: Float,
        val fileShape: ShapeDelegate,
    ) {
        val iconShapeInfo = IconShapeInfo.fromPath(iconShape.getPath(), DEFAULT_PATH_SIZE_INT)
    }

    private fun IconState.closeController() {
        if (themeController is SafeCloseable) {
            themeController.close()
        }
    }

    /** Interface for receiving theme change events */
    fun interface ThemeChangeListener {
        fun onThemeChanged()
    }

    companion object {

        @JvmField val INSTANCE = DaggerSingletonObject(LauncherAppComponent::getThemeManager)
        @JvmField val PREF_ICON_SHAPE = backedUpItem("icon_shape_model", "")

        @JvmField val DEFAULT_SHAPE_DELEGATE = pickBestShape(shapeStr = "")

        private val CONFIG_ICON_MASK_RES_ID: Int =
            Resources.getSystem().getIdentifier("config_icon_mask", "string", "android")

        private fun ShapeDelegate.createIconShape(size: Int) =
            generateIconShape(size, getPath(size.toFloat()))

        const val ICON_FACTORY_DAGGER_KEY = "ICON_FACTORIES"
    }
}
