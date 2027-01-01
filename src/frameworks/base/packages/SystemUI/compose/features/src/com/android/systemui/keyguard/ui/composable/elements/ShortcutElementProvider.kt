/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.systemui.keyguard.ui.composable.elements

import android.annotation.DrawableRes
import android.content.Context
import android.content.res.Resources
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector2D
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.graphics.ExperimentalAnimationGraphicsApi
import androidx.compose.animation.graphics.res.animatedVectorResource
import androidx.compose.animation.graphics.res.rememberAnimatedVectorPainter
import androidx.compose.animation.graphics.vector.AnimatedImageVector
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.compose.animation.Expandable
import com.android.compose.animation.rememberExpandableController
import com.android.compose.animation.scene.ElementContentScope
import com.android.compose.animation.scene.ElementKey
import com.android.compose.theme.LocalAndroidColorScheme
import com.android.compose.ui.graphics.painter.rememberDrawablePainter
import com.android.keyguard.logging.KeyguardQuickAffordancesLogger
import com.android.systemui.Flags.enableLockscreenBlur
import com.android.systemui.animation.Expandable
import com.android.systemui.common.shared.model.ContentDescription.Companion.loadContentDescription
import com.android.systemui.common.shared.model.Icon as SysUiIcon
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.keyguard.ui.viewmodel.KeyguardQuickAffordanceHapticViewModel
import com.android.systemui.keyguard.ui.viewmodel.KeyguardQuickAffordanceViewModel
import com.android.systemui.keyguard.ui.viewmodel.KeyguardQuickAffordancesCombinedViewModel
import com.android.systemui.loxy.lockscreen.LoxyCanvasSquares
import com.android.systemui.loxy.lockscreen.LoxyLockShortcuts
import com.android.systemui.loxy.lockscreen.loxyLockInk
import com.android.systemui.loxy.lockscreen.rememberLoxyCanvas
import com.android.systemui.loxy.qs.LoxyPlaceSystemGlass
import com.android.systemui.loxy.qs.rememberLoxyPlaceSystemGlass
import com.android.systemui.plugins.FalsingManager
import com.android.systemui.plugins.keyguard.ui.composable.elements.BaseLockscreenElement.ElementSource
import com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenElement
import com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenElementKeys.Shortcuts
import com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenElementProvider
import com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenScope
import com.android.systemui.res.R
import com.android.systemui.shade.ShadeDisplayAware
import com.android.systemui.statusbar.KeyguardIndicationController
import com.android.systemui.statusbar.VibratorHelper
import com.android.systemui.window.domain.interactor.WindowRootViewBlurInteractor
import com.loxy.common.LoxyCanvasLayout
import com.loxy.common.LoxyShortcutIcon
import javax.inject.Inject
import kotlin.math.sqrt
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException

@SysUISingleton
class ShortcutElementProvider
@Inject
constructor(
    @ShadeDisplayAware private val context: Context,
    private val viewModel: KeyguardQuickAffordancesCombinedViewModel,
    private val indicationController: KeyguardIndicationController,
    private val falsingManager: FalsingManager,
    private val vibratorHelper: VibratorHelper,
    private val hapticsViewModelFactory: KeyguardQuickAffordanceHapticViewModel.Factory,
    private val windowRootViewBlurInteractor: WindowRootViewBlurInteractor,
    private val logger: KeyguardQuickAffordancesLogger,
    private val loxyShortcuts: LoxyLockShortcuts,
) : LockscreenElementProvider {

    override val elements: List<LockscreenElement> by lazy {
        listOf(
            ShortcutElement(Shortcuts.Start, isStart = true),
            ShortcutElement(Shortcuts.End, isStart = false),
        )
    }

    private inner class ShortcutElement(
        override val key: ElementKey,
        private val isStart: Boolean,
    ) : LockscreenElement {
        override val context = this@ShortcutElementProvider.context
        override val source = ElementSource.STANDARD

        @Composable
        override fun LockscreenScope<ElementContentScope>.LockscreenElement() {
            KeyguardShortcut(
                viewModel = if (isStart) viewModel.startButton else viewModel.endButton,
                alphaFlow = viewModel.transitionAlpha,
                messageDisplayer = { indicationController.showTransientIndication(it) },
            )
        }
    }

    /**
     * Loxy (item 285): the shortcuts the user placed on the lock screen, each in its own cells. They are the two bottom
     * buttons' twins: the same glass, the same press, the same launch.
     */
    @Composable
    fun LoxyCanvasShortcuts(modifier: Modifier = Modifier) {
        val layout = rememberLoxyCanvas() ?: return
        val placed =
            remember(layout) {
                layout.canvas(LoxyCanvasLayout.LOCK).filter { it.type == LoxyCanvasLayout.SHORTCUT }
            }
        if (placed.isEmpty()) return
        LoxyCanvasSquares(placed, modifier) { e ->
            val button =
                remember(e.id, e.props.optString("action"), e.props.optString("target")) {
                    loxyShortcuts.of(e)?.let { viewModel.loxyShortcut(e.id, it) } ?: emptyFlow()
                }
            val alpha = remember(e.alpha) { viewModel.transitionAlpha.map { it * e.alpha } }
            KeyguardShortcut(
                viewModel = button,
                alphaFlow = alpha,
                messageDisplayer = { indicationController.showTransientIndication(it) },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }

    // TODO b/450929769 convert flows here to hydratedState
    @Composable
    private fun KeyguardShortcut(
        viewModel: Flow<KeyguardQuickAffordanceViewModel>,
        alphaFlow: Flow<Float>,
        messageDisplayer: (Int) -> Unit,
        modifier: Modifier = Modifier,
    ) {
        val hapticsViewModel = remember { hapticsViewModelFactory.create() }
        val quickAffordanceViewModel by
            viewModel.collectAsStateWithLifecycle(
                initialValue = KeyguardQuickAffordanceViewModel(slotId = "")
            )

        // If this shortcut is NOT visible, render a placeholder to retain
        // symmetry for things relying on shortcuts for layout. This includes indication area.
        if (!quickAffordanceViewModel.isVisible) {
            Box(modifier)
            return
        }

        onViewModelUpdated(quickAffordanceViewModel, hapticsViewModel)

        // Responsible for the x positioning during the "shake" animation
        val xAnimation = remember { Animatable(Offset(0f, 0f), Offset.VectorConverter) }

        // Used to trigger the shake animation after a failed trigger
        val (triggerFailed, setTriggerFailed) = remember { mutableStateOf(false) }

        val (pressed, setPressed) = remember { mutableStateOf(false) }

        // Loxy (items 36, 259c): the button is the system's glass; lit (the torch on) it has white inside and a dark
        // icon, as Apple's. Only the picker's selected one, and glass switched off for this place, keep Android's disc.
        val glass =
            rememberLoxyPlaceSystemGlass(LOXY_GLASS_PLACE) && !quickAffordanceViewModel.isSelected

        // Tint of the foreground drawable
        val foregroundTint =
            when {
                (quickAffordanceViewModel.icon as? SysUiIcon.Loaded)?.drawable is LoxyShortcutIcon.OwnColours ->
                    Color.Unspecified
                glass && quickAffordanceViewModel.isActivated -> Color.Black
                glass -> loxyLockInk()
                quickAffordanceViewModel.isActivated -> MaterialTheme.colorScheme.onPrimaryFixed
                else -> MaterialTheme.colorScheme.onSurface
            }

        failureAnimation(triggerFailed, setTriggerFailed, hapticsViewModel, xAnimation)

        val scale by
            animateFloatAsState(
                targetValue =
                    when {
                        pressed -> PRESSED_SCALE
                        quickAffordanceViewModel.isSelected -> SCALE_SELECTED_BUTTON
                        else -> 1f
                    },
                // Loxy: it swells while it is held and springs back when it is let go
                animationSpec =
                    if (pressed) spring(PRESS_DAMPING, PRESS_STIFFNESS)
                    else spring(RELEASE_DAMPING, RELEASE_STIFFNESS),
                label = "",
            )

        val alpha by alphaFlow.collectAsStateWithLifecycle(initialValue = 1f)

        val painter =
            painterResource(
                icon = quickAffordanceViewModel.icon,
                atEnd = quickAffordanceViewModel.isActivated,
            )

        if (painter == null) return

        val strength = if (quickAffordanceViewModel.isDimmed) DIM_ALPHA else alpha
        val ground =
            if (glass) Modifier
            else
                Modifier.graphicsLayer { this.alpha = strength }
                    .drawBlurBehind(quickAffordanceViewModel, alpha)
                    .shortcutBackground(quickAffordanceViewModel)
        // How much of the button its icon fills (24 of 48 dp for Android's glyphs), whatever size the button has.
        val button = with(LocalDensity.current) { ICON_BUTTON.toPx() }
        val share =
            painter.intrinsicSize.let {
                if (it == Size.Unspecified || !it.maxDimension.isFinite()) 0.5f
                else (it.maxDimension / button).coerceIn(0.3f, 1f)
            }

        Expandable(
            controller =
                rememberExpandableController(color = Color.Transparent, shape = RectangleShape)
        ) { expandable ->
            Box(
                contentAlignment = Alignment.Center,
                modifier =
                    modifier
                        .semantics(mergeDescendants = true) {
                            // This only overrides onClick for Accessibility
                            onClick {
                                triggerQuickAffordance(quickAffordanceViewModel, expandable)
                                true
                            }
                        }
                        .size(
                            height = dimensionResource(R.dimen.keyguard_affordance_fixed_height),
                            width = dimensionResource(R.dimen.keyguard_affordance_fixed_width),
                        )
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationX = xAnimation.value.x
                        }
                        .then(ground)
                        .clickableShortcut(
                            expandable,
                            quickAffordanceViewModel,
                            setPressed,
                            setTriggerFailed,
                            messageDisplayer,
                            hapticsViewModel,
                        ),
            ) {
                if (glass) {
                    LoxyPlaceSystemGlass(
                        LOXY_GLASS_PLACE,
                        1000.dp,
                        Modifier.matchParentSize(),
                        tint =
                            if (quickAffordanceViewModel.isActivated) android.graphics.Color.WHITE
                            else 0,
                        strength = { strength },
                    )
                }
                Icon(
                    painter = painter,
                    contentDescription =
                        quickAffordanceViewModel.icon.contentDescription?.loadContentDescription(
                            context
                        ),
                    modifier =
                        Modifier.fillMaxSize(share).graphicsLayer {
                            this.alpha = if (glass) strength else 1f
                        },
                    tint = foregroundTint,
                )
            }
        }
    }

    @Composable
    private fun failureAnimation(
        triggerFailed: Boolean,
        setTriggerFailed: (Boolean) -> Unit,
        hapticsViewModel: KeyguardQuickAffordanceHapticViewModel,
        xAnimation: Animatable<Offset, AnimationVector2D>,
    ) {
        val shake =
            with(LocalDensity.current) {
                dimensionResource(R.dimen.keyguard_affordance_shake_amplitude).toPx()
            }

        LaunchedEffect(triggerFailed) {
            if (triggerFailed) {
                hapticsViewModel.onQuickAffordanceClick()
                // Loxy: pushed aside once, it swings to rest on its own spring
                xAnimation.animateTo(
                    targetValue = Offset.Zero,
                    animationSpec = spring(SHAKE_DAMPING, SHAKE_STIFFNESS, Offset(0.5f, 0.5f)),
                    initialVelocity = Offset(1.25f * shake * sqrt(SHAKE_STIFFNESS), 0f),
                )
                setTriggerFailed(false)
            }
        }
    }

    @Composable
    private fun Modifier.drawBlurBehind(
        viewModel: KeyguardQuickAffordanceViewModel,
        alpha: Float,
    ): Modifier {
        if (enableLockscreenBlur()) {
            val viewRootImpl = LocalView.current.viewRootImpl
            val drawable = remember {
                viewRootImpl.createBackgroundBlurDrawable().apply { setBlurRadius(0) }
            }
            val cornerRadius = dimensionResource(R.dimen.keyguard_affordance_fixed_height)
            val blurRadius = dimensionResource(R.dimen.keyguard_shortcuts_blur_radius)
            val isBlurSupported by
                windowRootViewBlurInteractor.isBlurCurrentlySupported.collectAsStateWithLifecycle()

            if (isBlurSupported) {
                return drawBehind {
                    drawable.apply {
                        setBlurRadius(blurRadius.roundToPx())
                        setCornerRadius(cornerRadius.toPx())
                        val backgroundAlpha = if (viewModel.isDimmed) DIM_ALPHA else alpha
                        setAlpha((backgroundAlpha * 255).toInt())
                    }
                    drawIntoCanvas { canvas ->
                        drawable.setBounds(0, 0, size.width.toInt(), size.height.toInt())
                        drawable.draw(canvas.nativeCanvas)
                    }
                }
            } else {
                SideEffect {
                    drawable.apply {
                        // Stop BackgroundBlurDrawable from dispatching blur regions
                        // to SF since now blur radius is set to 0.
                        setBlurRadius(0)
                    }
                }
            }
        }
        return this
    }

    @Composable
    private fun Modifier.shortcutBackground(viewModel: KeyguardQuickAffordanceViewModel): Modifier {
        if (!viewModel.isSelected) {
            val isBlurSupported by
                windowRootViewBlurInteractor.isBlurCurrentlySupported.collectAsStateWithLifecycle()
            return this.background(
                color =
                    if (viewModel.isActivated) {
                        MaterialTheme.colorScheme.primaryFixed
                    } else if (enableLockscreenBlur() && isBlurSupported) {
                        LocalAndroidColorScheme.current.surfaceEffect1
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                shape = CircleShape,
            )
        }
        return this
    }

    @OptIn(ExperimentalAnimationGraphicsApi::class)
    @Composable
    private fun painterResource(icon: SysUiIcon, atEnd: Boolean): Painter? {
        return when (icon) {
            is SysUiIcon.Loaded -> {
                rememberDrawablePainter(icon.drawable)
            }
            is SysUiIcon.Resource -> {
                val res = icon.resId
                if (res == 0) {
                    return null
                }
                if (isAnimatedVectorDrawable(res, LocalContext.current.resources)) {
                    rememberAnimatedVectorPainter(
                        AnimatedImageVector.animatedVectorResource(res),
                        !atEnd,
                    )
                } else {
                    painterResource(res)
                }
            }
        }
    }

    private fun triggerQuickAffordance(
        viewModel: KeyguardQuickAffordanceViewModel,
        expandable: Expandable,
    ) {
        val key = viewModel.configKey ?: return
        viewModel.onClicked(
            KeyguardQuickAffordanceViewModel.OnClickedParameters(
                configKey = key,
                expandable = expandable,
                slotId = viewModel.slotId,
            )
        )
    }

    @Composable
    private fun onViewModelUpdated(
        viewModel: KeyguardQuickAffordanceViewModel,
        hapticsViewModel: KeyguardQuickAffordanceHapticViewModel,
    ) {
        SideEffect {
            hapticsViewModel.updateActivatedHistory(viewModel.isActivated)
            logger.logUpdate(viewModel)
        }
    }

    @Composable
    private fun Modifier.clickableShortcut(
        expandable: Expandable,
        quickAffordanceViewModel: KeyguardQuickAffordanceViewModel,
        setPressed: (Boolean) -> Unit,
        setTriggerFailed: (Boolean) -> Unit,
        messageDisplayer: (Int) -> Unit,
        hapticsViewModel: KeyguardQuickAffordanceHapticViewModel,
    ): Modifier {
        var isTouchInput = true

        return if (quickAffordanceViewModel.useLongPress) {
            this.pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            if (!falsingManager.isFalseTap(FalsingManager.LOW_PENALTY)) {
                                val change = event.changes.firstOrNull()
                                isTouchInput = change?.type == PointerType.Touch
                                when (event.type) {
                                    PointerEventType.Press -> {
                                        setPressed(true)
                                    }
                                    PointerEventType.Release -> {
                                        // Trigger quick affordance if the pointer type is
                                        // anything besides touch
                                        if (change?.type != PointerType.Touch) {
                                            hapticsViewModel.onQuickAffordanceLongPress(
                                                quickAffordanceViewModel.isActivated
                                            )
                                            triggerQuickAffordance(
                                                quickAffordanceViewModel,
                                                expandable,
                                            )
                                        }

                                        setPressed(false)
                                    }
                                    PointerEventType.Exit,
                                    PointerEventType.Scroll -> {
                                        setPressed(false)
                                    }
                                }
                            }
                        }
                    }
                }
                .pointerInput(quickAffordanceViewModel.isClickable) {
                    if (!quickAffordanceViewModel.isClickable) return@pointerInput

                    detectTapGestures(
                        onTap = {
                            // Intentionally do not check falsing here. If this action happens
                            // repeatedly, we want falsing to eventually ignore touches.
                            messageDisplayer(R.string.keyguard_affordance_press_too_short)

                            setTriggerFailed(true)

                            logger.logQuickAffordanceTapped(quickAffordanceViewModel.configKey)
                        },
                        onLongPress = {
                            if (
                                !falsingManager.isFalseLongTap(FalsingManager.MODERATE_PENALTY) &&
                                    isTouchInput
                            ) {
                                hapticsViewModel.onQuickAffordanceLongPress(
                                    quickAffordanceViewModel.isActivated
                                )
                                triggerQuickAffordance(quickAffordanceViewModel, expandable)
                                setPressed(false)
                            }
                        },
                    )
                }
        } else {
            this.clickable {
                if (!falsingManager.isFalseTap(FalsingManager.LOW_PENALTY)) {
                    triggerQuickAffordance(quickAffordanceViewModel, expandable)
                }
            }
        }
    }

    companion object {
        private const val DIM_ALPHA = 0.3f
        private const val SCALE_SELECTED_BUTTON = 1.23f
        private const val PRESSED_SCALE = 1.3f

        /** Loxy UI glass place of the lock screen buttons (com.android.internal.loxy.LoxyMaterial.PLACES). */
        private const val LOXY_GLASS_PLACE = "kilit_dugme"
        private val ICON_BUTTON = 48.dp
        private const val PRESS_DAMPING = 1f
        private const val PRESS_STIFFNESS = 110f
        private const val RELEASE_DAMPING = 0.55f
        private const val RELEASE_STIFFNESS = 420f
        private const val SHAKE_DAMPING = 0.18f
        private const val SHAKE_STIFFNESS = 1300f

        private fun isAnimatedVectorDrawable(@DrawableRes res: Int, resources: Resources): Boolean {
            /**
             * Helper method to seek to the first tag within the VectorDrawable XML asset.
             *
             * From XmlVectorParser.android.kt
             */
            @Throws(XmlPullParserException::class)
            fun XmlPullParser.seekToStartTag(): XmlPullParser {
                var type = next()
                while (type != XmlPullParser.START_TAG && type != XmlPullParser.END_DOCUMENT) {
                    // Empty loop
                    type = next()
                }
                if (type != XmlPullParser.START_TAG) {
                    throw XmlPullParserException("No start tag found")
                }
                return this
            }

            return try {
                @Suppress("ResourceType") val parser: XmlPullParser = resources.getXml(res)
                parser.seekToStartTag().name == "animated-vector"
            } catch (_: Exception) {
                false
            }
        }
    }
}
