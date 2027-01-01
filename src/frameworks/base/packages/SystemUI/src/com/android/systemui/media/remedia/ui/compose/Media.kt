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

@file:OptIn(ExperimentalMaterial3Api::class)

package com.android.systemui.media.remedia.ui.compose

import android.util.Log
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.graphics.res.animatedVectorResource
import androidx.compose.animation.graphics.res.rememberAnimatedVectorPainter
import androidx.compose.animation.graphics.vector.AnimatedImageVector
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SliderDefaults.colors
import androidx.compose.material3.Text
import androidx.compose.material3.carousel.HorizontalCenteredHeroCarousel
import androidx.compose.material3.carousel.rememberCarouselState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.node.Ref
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.fastCoerceIn
import androidx.compose.ui.util.fastRoundToInt
import com.android.compose.PlatformButton
import com.android.compose.PlatformIconButton
import com.android.compose.PlatformOutlinedButton
import com.android.compose.animation.Expandable
import com.android.compose.animation.rememberExpandableController
import com.android.compose.animation.scene.ContentScope
import com.android.compose.animation.scene.ElementKey
import com.android.compose.animation.scene.SceneKey
import com.android.compose.animation.scene.SceneTransitionLayout
import com.android.compose.animation.scene.TransitionBuilder
import com.android.compose.animation.scene.rememberMutableSceneTransitionLayoutState
import com.android.compose.animation.scene.transitions
import com.android.compose.gesture.effect.rememberOffsetOverscrollEffect
import com.android.compose.gesture.overscrollToDismiss
import com.android.compose.modifiers.height
import com.android.compose.ui.graphics.painter.rememberDrawablePainter
import com.android.systemui.animation.Expandable
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.common.shared.model.asImageBitmap
import com.android.systemui.common.ui.compose.Icon
import com.android.systemui.common.ui.compose.byLayoutId
import com.android.systemui.common.ui.compose.load
import com.android.systemui.common.ui.compose.singleton
import com.android.systemui.compose.modifiers.sysuiResTag
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.loxy.lockscreen.loxyLockInk
import com.android.systemui.loxy.media.LoxyMediaCover
import com.android.systemui.loxy.media.LoxyMediaPlayer
import com.android.systemui.loxy.qs.LoxyPlaceSystemGlass
import com.android.systemui.loxy.qs.rememberLoxyPlaceSystemGlass
import com.android.systemui.loxy.ui.LoxySettle
import com.android.systemui.loxy.ui.loxyEdge
import com.android.systemui.loxy.ui.rememberLoxyColors
import com.android.systemui.media.remedia.shared.model.MediaColorScheme
import com.android.systemui.media.remedia.shared.model.MediaSessionState
import com.android.systemui.media.remedia.ui.viewmodel.MediaCardGutsViewModel
import com.android.systemui.media.remedia.ui.viewmodel.MediaCardViewModel
import com.android.systemui.media.remedia.ui.viewmodel.MediaCarouselVisibility
import com.android.systemui.media.remedia.ui.viewmodel.MediaPlayPauseActionViewModel
import com.android.systemui.media.remedia.ui.viewmodel.MediaSecondaryActionViewModel
import com.android.systemui.media.remedia.ui.viewmodel.MediaSettingsButtonViewModel
import com.android.systemui.media.remedia.ui.viewmodel.MediaViewModel
import com.android.systemui.qs.panels.ui.compose.infinitegrid.verticalSquish
import com.android.systemui.res.R
import com.loxy.kit.Sign
import com.loxy.kit.rememberInk
import com.loxy.parca.ParcaSembol
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.launch

/**
 * Renders a media controls UI element.
 *
 * This composable supports a multitude of presentation styles/layouts controlled by the
 * [presentationStyle] parameter. If the card carousel can be swiped away to dismiss by the user,
 * the [onDismissed] callback will be invoked when/if that happens.
 */
@Composable
fun Media(
    viewModelFactory: MediaViewModel.Factory,
    presentationStyle: MediaPresentationStyle,
    behavior: MediaUiBehavior,
    onDismissed: () -> Unit,
    modifier: Modifier = Modifier,
    visible: () -> Boolean = { true },
    mediaSquishiness: () -> Float = { 1f },
    location: Media.Location,
    expansion: () -> Float = { 0F },
) {
    val context = LocalContext.current
    val viewModel: MediaViewModel =
        rememberViewModel("Media.viewModel") {
            viewModelFactory.create(
                context = context,
                carouselVisibility = behavior.carouselVisibility,
            )
        }

    LaunchedEffect(visible) { viewModel.setVisibility(visible) }

    viewModel.mediaUiEventLogger.logCarouselLocation(location)

    // Loxy 372: on the glass the card is written in the ink of what lies under it, on its artwork in white
    val ink =
        when {
            !rememberLoxyPlaceSystemGlass(LOXY_MEDIA_GLASS_PLACE) -> Color.White
            location == Media.Location.LOCKSCREEN -> loxyLockInk()
            else -> rememberLoxyColors().text1
        }
    CompositionLocalProvider(LocalLoxyMediaInk provides ink) {
        CardCarousel(
            viewModel = viewModel,
            presentationStyle = presentationStyle,
            behavior = behavior,
            onDismissed = onDismissed,
            modifier = modifier,
            mediaSquishiness = mediaSquishiness,
            expansion = expansion,
        )
    }
}

/** Loxy 372: what the media card is written in. */
private val LocalLoxyMediaInk = compositionLocalOf { Color.White }

/**
 * Renders a media controls carousel of cards.
 *
 * This composable supports a multitude of presentation styles/layouts controlled by the
 * [presentationStyle] parameter. The behavior is controlled by [behavior]. If
 * [MediaUiBehavior.isCarouselDismissible] is `true`, the [onDismissed] callback will be invoked
 * when/if that happens.
 */
@Composable
private fun CardCarousel(
    viewModel: MediaViewModel,
    presentationStyle: MediaPresentationStyle,
    behavior: MediaUiBehavior,
    onDismissed: () -> Unit,
    modifier: Modifier = Modifier,
    mediaSquishiness: () -> Float,
    expansion: () -> Float,
) {
    AnimatedVisibility(
        visible = viewModel.isCarouselVisible,
        modifier = modifier,
        enter = expandVertically(expandFrom = Alignment.Top),
        exit = shrinkVertically(shrinkTowards = Alignment.Top),
    ) {
        CardCarouselContent(
            viewModel = viewModel,
            presentationStyle = presentationStyle,
            behavior = behavior,
            onDismissed = onDismissed,
            mediaSquishiness = mediaSquishiness,
            expansion = expansion,
        )
    }
}

@Composable
private fun CardCarouselContent(
    viewModel: MediaViewModel,
    presentationStyle: MediaPresentationStyle,
    behavior: MediaUiBehavior,
    onDismissed: () -> Unit,
    modifier: Modifier = Modifier,
    mediaSquishiness: () -> Float,
    expansion: () -> Float,
) {
    val carouselState = rememberCarouselState {
        if (behavior.isCarouselScrollingEnabled) {
            viewModel.cards.size
        } else {
            1
        }
    }
    var userTappedIndex by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(viewModel.currentIndex) {
        if (viewModel.currentIndex != carouselState.currentItem) {
            userTappedIndex = viewModel.currentIndex
            carouselState.animateScrollToItem(viewModel.currentIndex)
        }
    }
    LaunchedEffect(carouselState.currentItem, viewModel.cards.size) {
        if (carouselState.currentItem < viewModel.cards.size) {
            // This effect is triggered from both a swipe between items in the carousel, and the
            // user tapping on a thumbnail, which could animate more than one index away.
            // In the second case, we need to ignore the intermediate events caused by
            // `animateScrollToItem`, so that scrolling can fully complete.
            if (userTappedIndex == null || carouselState.currentItem == userTappedIndex) {
                viewModel.onCardSelected(carouselState.currentItem)

                val areDeviceChipsVisible =
                    presentationStyle !in
                        listOf(MediaPresentationStyle.Thumbnail, MediaPresentationStyle.Compact)
                viewModel.onCardVisible(carouselState.currentItem, areDeviceChipsVisible)

                userTappedIndex = null
            }
        }
    }
    var isFalseTouchDetected: Boolean by
        remember(behavior.isCarouselScrollFalseTouch) { mutableStateOf(false) }
    val isSwipingEnabled = behavior.isCarouselScrollingEnabled && !isFalseTouchDetected

    val roundedCornerShape = remember { RoundedCornerShape(32.dp) }

    Box(
        modifier =
            modifier
                .pointerInput(behavior) {
                    if (behavior.isCarouselScrollFalseTouch != null) {
                        awaitEachGesture {
                            awaitFirstDown(false, PointerEventPass.Initial)
                            isFalseTouchDetected = behavior.isCarouselScrollFalseTouch.invoke()
                        }
                    }
                }
                .graphicsLayer {
                    shape = roundedCornerShape
                    clip = true
                }
    ) {
        @Composable
        fun PagerContent() {
            Box(modifier = Modifier.sysuiResTag(MediaRes.MEDIA_CAROUSEL_SCROLLER)) {
                HorizontalCenteredHeroCarousel(
                    state = carouselState,
                    modifier = Modifier.sysuiResTag(MediaRes.MEDIA_CAROUSEL),
                    userScrollEnabled = isSwipingEnabled,
                    itemSpacing = 8.dp,
                    minSmallItemWidth = 48.dp,
                    maxSmallItemWidth = 48.dp,
                    contentPadding = PaddingValues.Zero,
                ) { pageIndex: Int ->
                    if (behavior.isCarouselScrollingEnabled || pageIndex == 0) {
                        if (Media.DEBUG) {
                            Log.d(
                                Media.TAG,
                                "composing media card ${viewModel.cards[pageIndex].key}",
                            )
                        }
                        val presentation =
                            if (
                                pageIndex == viewModel.currentIndex ||
                                    !behavior.isCarouselScrollingEnabled
                            ) {
                                presentationStyle
                            } else {
                                MediaPresentationStyle.Thumbnail
                            }
                        Card(
                            mediaViewModel = viewModel,
                            cardIndex = pageIndex,
                            cardStyle = presentation,
                            carouselStyle = presentationStyle,
                            mediaSquishiness = mediaSquishiness,
                            expansion = expansion,
                            modifier =
                                Modifier.maskClip(roundedCornerShape)
                                    .fillMaxWidth()
                                    .sysuiResTag(MediaRes.MEDIA_CONTROLS),
                        )
                    }
                }
            }
        }

        if (behavior.isCarouselDismissible) {
            Box(
                modifier =
                    Modifier.overscrollToDismiss(
                        orientation = Orientation.Horizontal,
                        enabled = isSwipingEnabled,
                        onDismissed = onDismissed,
                    )
            ) {
                PagerContent()
            }
        } else {
            val overscrollEffect = rememberOffsetOverscrollEffect()
            SwipeToReveal(
                foregroundContent = { PagerContent() },
                foregroundContentEffect = overscrollEffect,
                revealedContent = { revealAmount ->
                    RevealedContent(
                        viewModel = viewModel.settingsButtonViewModel,
                        revealAmount = revealAmount,
                    )
                },
                isSwipingEnabled = isSwipingEnabled,
            )
        }
    }

    LaunchedEffect(viewModel.scrollToFirst) {
        if (viewModel.scrollToFirst && viewModel.cards.isNotEmpty()) {
            carouselState.animateScrollToItem(0)
            viewModel.onScrollToFirstCard()
        }
    }
}

/** Renders the UI of a single media card. */
@Composable
private fun Card(
    mediaViewModel: MediaViewModel,
    cardIndex: Int,
    cardStyle: MediaPresentationStyle,
    carouselStyle: MediaPresentationStyle,
    modifier: Modifier = Modifier,
    mediaSquishiness: () -> Float,
    expansion: () -> Float,
) {
    val viewModel = mediaViewModel.cards[cardIndex]
    val stlState =
        rememberMutableSceneTransitionLayoutState(
            initialScene = cardStyle.toScene(),
            transitions = Media.Transitions,
        )

    val colorScheme = rememberAnimatedColorScheme(viewModel.colorScheme)

    // Each time the presentation style changes, animate to the corresponding scene.
    LaunchedEffect(cardStyle) {
        stlState.setTargetScene(targetScene = cardStyle.toScene(), animationScope = this)
    }

    // Loxy 215e-6h: with the "medya_kontrol" place on, the card is THE system glass (lens, the real backdrop, the
    // edge strip) instead of the full-bleed artwork; the artwork stands beside the title (LoxyMediaPlayer).
    val loxyGlass = rememberLoxyPlaceSystemGlass(LOXY_MEDIA_GLASS_PLACE)
    Box(modifier) {
        if (carouselStyle != MediaPresentationStyle.Compact && loxyGlass) {
            LoxyPlaceSystemGlass(
                place = LOXY_MEDIA_GLASS_PLACE,
                radius = 32.dp,
                modifier = Modifier.matchParentSize().sysuiResTag(MediaRes.BACKGROUND),
                appHue = viewModel.colorScheme?.background?.toArgb() ?: 0,
            )
            // Loxy 372: a card that only peeks in from the side is its artwork, not an empty pane
            val peek by
                animateFloatAsState(
                    if (cardStyle == MediaPresentationStyle.Thumbnail) 1f else 0f,
                    LoxySettle.quick(),
                    label = "peek",
                )
            if (peek > 0f) {
                LoxyMediaCover(
                    viewModel.background,
                    Modifier.matchParentSize().graphicsLayer { alpha = peek }.clip(RoundedCornerShape(32.dp)),
                )
            }
        } else if (carouselStyle != MediaPresentationStyle.Compact) {
            CardBackground(
                image = viewModel.background,
                colorScheme = colorScheme,
                modifier =
                    Modifier.matchParentSize()
                        .sysuiResTag(MediaRes.BACKGROUND)
                        .clip(RoundedCornerShape(32.dp)),
            )
        }

        Expandable(
            controller =
                rememberExpandableController(color = Color.Transparent, shape = RectangleShape),
            useModifierBasedImplementation = true,
            modifier = Modifier.verticalSquish(mediaSquishiness),
        ) {
            key(stlState) {
                SceneTransitionLayout(state = stlState, debugName = "Media Card") {
                    scene(Media.Scenes.Default) {
                        CardForeground(
                            expandable = it,
                            mediaViewModel = mediaViewModel,
                            cardIndex = cardIndex,
                            colorScheme = colorScheme,
                            threeRows = true,
                            fillHeight = false,
                        )
                    }

                    scene(Media.Scenes.Large) {
                        CardForeground(
                            expandable = it,
                            mediaViewModel = mediaViewModel,
                            cardIndex = cardIndex,
                            colorScheme = colorScheme,
                            threeRows = true,
                            fillHeight = true,
                        )
                    }

                    scene(Media.Scenes.Compressed) {
                        CardForeground(
                            expandable = it,
                            mediaViewModel = mediaViewModel,
                            cardIndex = cardIndex,
                            colorScheme = colorScheme,
                            threeRows = false,
                            fillHeight = false,
                        )
                    }

                    scene(Media.Scenes.Compact) {
                        CompactCardForeground(expandable = it, viewModel = viewModel)
                    }

                    scene(Media.Scenes.Thumbnail) {
                        // Thumbnail is album art only, no foreground elements
                        var thumbnailModifier =
                            Modifier.clickable(onClick = { viewModel.onClick(it) }).height {
                                when (carouselStyle) {
                                    MediaPresentationStyle.Default -> Media.DEFAULT_HEIGHT
                                    // Large is only used for communal, which isn't scrollable
                                    MediaPresentationStyle.Large -> Dp.Unspecified
                                    MediaPresentationStyle.Compressed ->
                                        lerp(
                                            Media.COMPRESSED_HEIGHT,
                                            Media.DEFAULT_HEIGHT,
                                            expansion(),
                                        )
                                    MediaPresentationStyle.Compact -> Media.COMPACT_HEIGHT
                                    else ->
                                        throw IllegalArgumentException(
                                            "Invalid carousel presentation"
                                        )
                                }.roundToPx()
                            }
                        if (carouselStyle == MediaPresentationStyle.Compact) {
                            thumbnailModifier =
                                thumbnailModifier.then(
                                    Modifier.background(MaterialTheme.colorScheme.surfaceContainer)
                                )
                        }
                        Spacer(modifier = modifier.then(thumbnailModifier))
                    }
                }
            }
        }

        LaunchedEffect(cardStyle) {
            launch {
                if (
                    cardStyle != MediaPresentationStyle.Thumbnail &&
                        carouselStyle == MediaPresentationStyle.Compressed
                ) {
                    synchronizeMediaState(
                        stlState,
                        expansion,
                        Media.Scenes.Compressed,
                        Media.Scenes.Default,
                    )
                }
            }
        }
    }
}

@Composable
private fun rememberAnimatedColorScheme(colorScheme: MediaColorScheme?): AnimatedColorScheme {
    val primaryColor = colorScheme?.primary ?: MaterialTheme.colorScheme.primaryFixed
    val onPrimaryColor = colorScheme?.onPrimary ?: MaterialTheme.colorScheme.onPrimaryFixed
    val backgroundColor = colorScheme?.background ?: MaterialTheme.colorScheme.onSurface
    val animatedPrimary by animateColorAsState(targetValue = primaryColor)
    val animatedOnPrimary by animateColorAsState(targetValue = onPrimaryColor)
    val animatedBackground by animateColorAsState(targetValue = backgroundColor)

    return remember {
        object : AnimatedColorScheme {
            override val primary: Color
                get() = animatedPrimary

            override val onPrimary: Color
                get() = animatedOnPrimary

            override val background: Color
                get() = animatedBackground
        }
    }
}

/**
 * Renders the foreground of a card, including all UI content and the internal "guts".
 *
 * If [threeRows] is `true`, the layout will be organized as three horizontal rows; if `false`, two
 * rows will be used, resulting in a more compact layout.
 *
 * If [fillHeight] is `true`, the card will grow vertically to fill all available space in its
 * parent. If not, it'll only be as tall as needed to show its UI.
 */
@Composable
private fun ContentScope.CardForeground(
    expandable: Expandable,
    mediaViewModel: MediaViewModel,
    cardIndex: Int,
    colorScheme: AnimatedColorScheme,
    threeRows: Boolean,
    fillHeight: Boolean,
    modifier: Modifier = Modifier,
) {
    val viewModel = mediaViewModel.cards[cardIndex]
    // Can't use a Crossfade composable because of the custom layout logic below. Animate the alpha
    // of the guts (and, indirectly, of the content) from here.
    val gutsAlphaAnimatable = remember { Animatable(0f) }
    val isGutsVisible = viewModel.guts.isVisible
    LaunchedEffect(isGutsVisible) { gutsAlphaAnimatable.animateTo(if (isGutsVisible) 1f else 0f) }

    // Use a custom layout to measure the content even if the content is being hidden because the
    // internal guts are showing. This is needed because only the content knows the size the of the
    // card and the guts are set to be the same size of the content.
    Layout(
        content = {
            CardForegroundContent(
                expandable = expandable,
                mediaViewModel = mediaViewModel,
                cardIndex = cardIndex,
                threeRows = threeRows,
                fillHeight = fillHeight,
                modifier =
                    Modifier.layoutId(Media.LayoutId.CardForeground).graphicsLayer {
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                        alpha = 1f - gutsAlphaAnimatable.value
                    },
            )

            CardGuts(
                viewModel = viewModel.guts,
                modifier =
                    Modifier.layoutId(Media.LayoutId.CardGuts).graphicsLayer {
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                        alpha = gutsAlphaAnimatable.value
                    },
            )
        },
        modifier = modifier,
    ) { measurables, constraints ->
        val measurableByLayoutId = measurables.byLayoutId<Media.LayoutId>()
        val contentPlaceable =
            measurableByLayoutId[Media.LayoutId.CardForeground]!!.measure(constraints)
        // Guts should always have the exact dimensions as the content, even if we don't show the
        // content.
        val gutsPlaceable =
            measurableByLayoutId[Media.LayoutId.CardGuts]!!.measure(
                Constraints.fixed(contentPlaceable.width, contentPlaceable.height)
            )

        layout(contentPlaceable.measuredWidth, contentPlaceable.measuredHeight) {
            // Place content so its modifiers stay active and don't wait for previous pointer events
            // after the switch from guts to content.
            contentPlaceable.place(0, 0)
            if (viewModel.guts.isVisible || gutsAlphaAnimatable.isRunning) {
                gutsPlaceable.place(0, 0)
            }
        }
    }
}

@Composable
private fun ContentScope.CardForegroundContent(
    expandable: Expandable,
    mediaViewModel: MediaViewModel,
    cardIndex: Int,
    threeRows: Boolean,
    fillHeight: Boolean,
    modifier: Modifier = Modifier,
) {
    val viewModel = mediaViewModel.cards[cardIndex]
    // Loxy 372: Stüdyo's player, one drawing for both heights
    Box(
        modifier
            .fillMaxWidth()
            .then(
                if (fillHeight) Modifier.fillMaxHeight()
                else Modifier.height { (if (threeRows) Media.DEFAULT_HEIGHT else Media.COMPRESSED_HEIGHT).roundToPx() }
            )
            .combinedClickable(
                onClick = { viewModel.onClick(expandable) },
                onLongClick = viewModel.onLongClick,
            )
            .semantics { contentDescription = viewModel.contentDescription }
    ) {
        Element(key = Media.Elements.Player, modifier = Modifier.fillMaxSize()) {
            LoxyMediaPlayer(viewModel, expandable, LocalLoxyMediaInk.current, Modifier.fillMaxSize())
        }
    }
}

/**
 * Renders a simplified version of [CardForeground] that puts everything on a single row and doesn't
 * support the guts.
 */
@Composable
private fun ContentScope.CompactCardForeground(
    expandable: Expandable,
    viewModel: MediaCardViewModel,
    modifier: Modifier = Modifier,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            modifier
                .clickable(onClick = { viewModel.onClick(expandable) })
                .semantics { contentDescription = viewModel.contentDescription }
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(16.dp),
    ) {
        Icon(
            icon = viewModel.icon,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(24.dp),
        )

        Metadata(
            title = viewModel.title,
            subtitle = viewModel.subtitle,
            isExplicit = viewModel.isExplicit,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )

        SecondaryAction(
            viewModel = viewModel.outputSwitcherChipButton,
            resId = MediaRes.OUTPUT_CHIP,
            element = Media.Elements.OutputSwitcherButton,
            iconColor = MaterialTheme.colorScheme.onSurface,
        )

        val rightAction = viewModel.navigation.right
        if (rightAction !is MediaSecondaryActionViewModel.None) {
            SecondaryAction(
                viewModel = rightAction,
                resId = MediaRes.NEXT_BTN,
                element = Media.Elements.NextButton,
                iconColor = MaterialTheme.colorScheme.onSurface,
            )
        }

        AnimatedVisibility(visible = viewModel.playPauseAction != null) {
            PlayPauseAction(
                viewModel = viewModel.playPauseAction,
                buttonColor = MaterialTheme.colorScheme.primaryContainer,
                iconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                buttonCornerRadius = { isPlaying -> if (isPlaying) 16.dp else 24.dp },
            )
        }
    }
}

/** Loxy 215e-6h: the Loxy UI glass place of the media card. */
private const val LOXY_MEDIA_GLASS_PLACE = "medya_kontrol"

/** Renders the background of a card, loading the artwork and showing an overlay on top of it. */
@Composable
private fun CardBackground(
    image: Icon?,
    colorScheme: AnimatedColorScheme,
    modifier: Modifier = Modifier,
) {
    Crossfade(targetState = image, modifier = modifier) { imageOrNull ->
        val backgroundImage =
            remember(imageOrNull) { imageOrNull?.let { (it as Icon.Loaded).asImageBitmap() } }
        if (backgroundImage != null) {
            // Loaded art.
            val gradientBaseColor = colorScheme.background
            Image(
                bitmap = backgroundImage,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier =
                    Modifier.fillMaxSize().drawWithContent {
                        // Draw the content (loaded art).
                        drawContent()

                        if (image != null) {
                            // Then draw the overlay.
                            drawRect(
                                brush =
                                    Brush.radialGradient(
                                        0f to gradientBaseColor.copy(alpha = 0.65f),
                                        1f to gradientBaseColor.copy(alpha = 0.75f),
                                        center = size.center,
                                        radius = max(size.width, size.height) / 2,
                                    )
                            )
                        }
                    },
            )
        } else {
            // Placeholder.
            Box(Modifier.background(colorScheme.background).fillMaxSize())
        }
    }
}

/**
 * Renders the internal "guts" of a card, which has settings for the user (shown on a long press).
 */
@Composable
private fun CardGuts(viewModel: MediaCardGutsViewModel, modifier: Modifier = Modifier) {
    val text = LocalLoxyMediaInk.current
    Box(
        modifier =
            modifier.pointerInput(Unit) {
                detectTapGestures(onTap = {}, onLongPress = { viewModel.onLongClick() })
            }
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.align(Alignment.Center).fillMaxWidth().padding(horizontal = 60.dp),
        ) {
            Text(
                text = viewModel.text,
                color = text,
                fontSize = 15.sp,
                lineHeight = 20.sp,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PlatformButton(
                    onClick = viewModel.primaryAction.onClick,
                    modifier = Modifier.sysuiResTag(MediaRes.HIDE_BTN),
                ) {
                    Text(checkNotNull(viewModel.primaryAction.text))
                }
                viewModel.secondaryAction?.let { button ->
                    PlatformOutlinedButton(onClick = button.onClick) {
                        Text(checkNotNull(button.text), color = text)
                    }
                }
            }
        }

        Box(
            contentAlignment = Alignment.Center,
            modifier =
                Modifier.align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable { viewModel.settingsButton.onClick() },
        ) {
            Sign(ParcaSembol.AYARLAR, 24.dp, text, says = stringResource(R.string.controls_media_settings_button))
        }
    }
}

/** Renders the metadata labels of a track. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ContentScope.Metadata(
    title: String,
    subtitle: String,
    isExplicit: Boolean,
    color: Color,
    modifier: Modifier = Modifier,
) {
    // This element can be animated when switching between scenes inside a media card.
    Element(key = Media.Elements.Metadata, modifier = modifier) {
        // When the title and/or subtitle change, crossfade between the old and the new.
        Crossfade(targetState = title to subtitle, label = "Labels.crossfade") { (title, subtitle)
            ->
            Column {
                Text(
                    text = title,
                    modifier = Modifier.sysuiResTag(MediaRes.TITLE),
                    style = MaterialTheme.typography.titleMediumEmphasized,
                    color = color,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (isExplicit) {
                        Icon(
                            icon =
                                Icon.Resource(
                                    resId = R.drawable.ic_media_explicit_indicator,
                                    contentDescription = null,
                                ),
                            modifier =
                                Modifier.sysuiResTag(MediaRes.EXPLICIT_INDICATOR)
                                    .padding(end = 8.dp)
                                    .size(13.dp),
                            tint = color,
                        )
                    }

                    Text(
                        text = subtitle,
                        modifier = Modifier.sysuiResTag(MediaRes.ARTIST),
                        style = MaterialTheme.typography.bodyMedium,
                        color = color,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** Renders the primary action of media controls: the play/pause button. */
@Composable
private fun ContentScope.PlayPauseAction(
    viewModel: MediaPlayPauseActionViewModel?,
    buttonColor: Color,
    iconColor: Color,
    buttonCornerRadius: (isPlaying: Boolean) -> Dp,
    modifier: Modifier = Modifier,
) {
    if (viewModel == null) return

    val buttonSize = DpSize(width = 72.dp, height = 48.dp)
    val cornerRadius: Dp by
        animateDpAsState(
            targetValue = buttonCornerRadius(viewModel.state != MediaSessionState.Paused),
            label = "PlayPauseAction.cornerRadius",
        )

    val scaleAnimatable = remember { Animatable(1.0f) }
    val scope = rememberCoroutineScope()

    // This element can be animated when switching between scenes inside a media card.
    Element(key = Media.Elements.PlayPauseButton, modifier = modifier) {
        PlatformButton(
            onClick = {
                viewModel.onClick?.let {
                    it()
                    scope.launch {
                        // Pushed out by the tap, back on its own
                        scaleAnimatable.animateTo(
                            targetValue = 1.0f,
                            animationSpec =
                                androidx.compose.animation.core.spring(
                                    dampingRatio = 0.6f,
                                    stiffness = 400f,
                                ),
                            initialVelocity = 5f,
                        )
                    }
                }
            },
            enabled = viewModel.onClick != null,
            colors = ButtonDefaults.buttonColors(containerColor = buttonColor),
            shape = RoundedCornerShape(cornerRadius),
            modifier = Modifier.size(buttonSize).scale(scaleAnimatable.value),
        ) {
            when (viewModel.state) {
                is MediaSessionState.Playing,
                is MediaSessionState.Paused -> {
                    val painterOrNull =
                        when (viewModel.icon) {
                            is Icon.Resource ->
                                rememberAnimatedVectorPainter(
                                    animatedImageVector =
                                        AnimatedImageVector.animatedVectorResource(
                                            id = viewModel.icon.resId
                                        ),
                                    atEnd = viewModel.state == MediaSessionState.Playing,
                                )
                            is Icon.Loaded -> rememberDrawablePainter(viewModel.icon.drawable)
                            null -> null
                        }
                    painterOrNull?.let { painter ->
                        Icon(
                            painter = painter,
                            contentDescription = viewModel.icon?.contentDescription?.load(),
                            tint = iconColor,
                            modifier = Modifier.size(24.dp).sysuiResTag(MediaRes.PLAY_PAUSE_BTN),
                        )
                    }
                }
                is MediaSessionState.Buffering -> {
                    CircularProgressIndicator(color = iconColor, modifier = Modifier.size(24.dp))
                }
            }
        }
    }
}

/**
 * Renders an icon button for an action that's not the play/pause action.
 *
 * If [element] is provided, the secondary action element will be able to animate when switching
 * between scenes inside a media card.
 */
@Composable
private fun ContentScope.SecondaryAction(
    viewModel: MediaSecondaryActionViewModel,
    modifier: Modifier = Modifier,
    resId: String = MediaRes.EMPTY_STRING,
    element: ElementKey? = null,
    iconColor: Color = Color.White,
) {
    if (viewModel !is MediaSecondaryActionViewModel.None && element != null) {
        Element(key = element, modifier = modifier) {
            SecondaryActionContent(viewModel = viewModel, iconColor = iconColor, resId = resId)
        }
    } else {
        SecondaryActionContent(
            viewModel = viewModel,
            iconColor = iconColor,
            resId = resId,
            modifier = modifier,
        )
    }
}

/** The content of a [SecondaryAction]. */
@Composable
private fun SecondaryActionContent(
    viewModel: MediaSecondaryActionViewModel,
    iconColor: Color,
    resId: String,
    modifier: Modifier = Modifier,
) {
    val sharedModifier = modifier.size(48.dp).padding(13.dp)
    when (viewModel) {
        is MediaSecondaryActionViewModel.Action ->
            when (viewModel.icon) {
                is Icon.Resource ->
                    PlatformIconButton(
                        onClick = viewModel.onClick ?: {},
                        modifier = sharedModifier.sysuiResTag(resId),
                        enabled = viewModel.onClick != null,
                        colors = IconButtonDefaults.iconButtonColors(contentColor = iconColor),
                        iconResource = viewModel.icon.resId,
                        contentDescription = viewModel.icon.contentDescription?.load(),
                    )

                is Icon.Loaded ->
                    PlatformIconButton(
                        onClick = viewModel.onClick ?: {},
                        modifier = sharedModifier.sysuiResTag(resId),
                        enabled = viewModel.onClick != null,
                        colors = IconButtonDefaults.iconButtonColors(contentColor = iconColor),
                        iconDrawable = viewModel.icon.drawable,
                        contentDescription = viewModel.icon.contentDescription?.load(),
                    )
            }

        is MediaSecondaryActionViewModel.ReserveSpace -> Spacer(modifier = sharedModifier)

        is MediaSecondaryActionViewModel.None -> Unit
    }
}

/**
 * Renders the revealed content on the sides of the horizontal pager.
 *
 * @param revealAmount A callback that can return the amount of revealing done. This value will be
 *   in a range slightly larger than `-1` to `+1` where `1` is fully revealed on the left-hand side,
 *   `-1` is fully revealed on the right-hand side, and `0` is not revealed at all. Numbers lower
 *   than `-1` or greater than `1` are possible when the overscroll effect adds additional pixels of
 *   offset.
 */
@Composable
private fun RevealedContent(
    viewModel: MediaSettingsButtonViewModel,
    revealAmount: () -> Float,
    modifier: Modifier = Modifier,
) {
    val horizontalPadding = 18.dp

    // This custom layout's purpose is only to place the icon in the center of the revealed content,
    // taking into account the amount of reveal.
    Layout(
        content = {
            val revealAlpha =
                revealAmount().let { if (it.isNaN()) 0f else abs(it).fastCoerceIn(0f, 1f) }
            val ink = rememberInk()
            Sign(
                ParcaSembol.AYARLAR,
                24.dp,
                ink.text,
                modifier =
                    Modifier.background(ink.card.copy(alpha = revealAlpha), CircleShape)
                        .loxyEdge(CircleShape, ink.card)
                        .layoutId(Media.LayoutId.CardRevealedContent)
                        .size(48.dp)
                        .padding(12.dp)
                        .graphicsLayer {
                            alpha = revealAlpha
                            rotationZ = revealAmount() * 90
                        }
                        .clickable { viewModel.onClick() },
                says = stringResource(R.string.controls_media_settings_button),
            )
        },
        modifier = modifier,
    ) { measurables, constraints ->
        val placeable =
            measurables.singleton(Media.LayoutId.CardRevealedContent).measure(constraints)

        val totalWidth =
            min(horizontalPadding.roundToPx() * 2 + placeable.measuredWidth, constraints.maxWidth)

        layout(totalWidth, constraints.maxHeight) {
            coordinates?.size?.let { size ->
                val reveal = revealAmount()
                val x =
                    if (reveal >= 0f) {
                        ((size.width * abs(reveal)) - placeable.measuredWidth) / 2
                    } else {
                        size.width * (1 - abs(reveal) / 2) - placeable.measuredWidth / 2
                    }

                placeable.place(
                    x = x.fastRoundToInt(),
                    y = (size.height - placeable.measuredHeight) / 2,
                )
            }
        }
    }
}

/** Enumerates all supported media presentation styles. */
enum class MediaPresentationStyle {
    /** The "normal" 3-row carousel look. */
    Default,
    /** Similar to [Default] but with full height. Used in communal hub. */
    Large,
    /** Similar to [Default] but not as tall (2-row carousel look). */
    Compressed,
    /** A special single-row treatment that fits nicely in quick settings. */
    Compact,
    /** A minimal, non-interactive layout. Used for secondary cards in carousel view */
    Thumbnail,
}

data class MediaUiBehavior(
    val isCarouselDismissible: Boolean = true,
    /** If false, carousel will not be scrollable and will only show the first item */
    val isCarouselScrollingEnabled: Boolean = true,
    val carouselVisibility: MediaCarouselVisibility = MediaCarouselVisibility.WhenNotEmpty,
    /**
     * If provided, this callback will be consulted at the beginning of each carousel scroll gesture
     * to see if the falsing system thinks that it's a false touch. If it then returns `true`, the
     * scroll will be canceled.
     */
    val isCarouselScrollFalseTouch: (() -> Boolean)? = null,
)

@Stable
private interface AnimatedColorScheme {
    val primary: Color
    val onPrimary: Color
    val background: Color
}

private object MediaRes {
    const val EMPTY_STRING = ""
    const val BACKGROUND = "album_art"
    const val PLAY_PAUSE_BTN = "actionPlayPause"
    const val NEXT_BTN = "actionNext"
    const val PREV_BTN = "actionPrev"
    const val MEDIA_CAROUSEL_SCROLLER = "media_carousel_scroller"
    const val MEDIA_CAROUSEL = "media_carousel"
    const val MEDIA_CONTROLS = "qs_media_controls"
    const val OUTPUT_CHIP = "media_seamless"
    const val SUGGESTED_DEVICE_CHIP = "device_suggestion_button"
    const val TITLE = "header_title"
    const val ARTIST = "header_artist"
    const val EXPLICIT_INDICATOR = "media_explicit_indicator"
    const val HIDE_BTN = "dismiss"
}

object Media {

    /**
     * Scenes.
     *
     * The implementation uses a [SceneTransitionLayout] to smoothly animate transitions between
     * different card layouts. Each card layout is identified as its own "scene" and the STL
     * framework takes care of animating the layouts and their elements as the card morphs between
     * scenes.
     */
    object Scenes {
        /** The "normal" 3-row carousel look. */
        val Default = SceneKey("default")
        /** Similar to [Default] but with full height. Used in communal hub. */
        val Large = SceneKey("large")
        /** Similar to [Default] but not as tall (2-row carousel look). */
        val Compressed = SceneKey("compressed")
        /** A special single-row treatment that fits nicely in quick settings. */
        val Compact = SceneKey("compact")
        /** A minimal, non-interactive layout. Used for secondary cards in carousel view */
        val Thumbnail = SceneKey("thumbnail")
    }

    private fun TransitionBuilder.fadeAll() {
        fade(Elements.AppIcon)
        fade(Elements.PlayPauseButton)
        fade(Elements.Metadata)
        fade(Elements.PrevButton)
        fade(Elements.NextButton)
        fade(Elements.Player)
        fade(Elements.OutputSwitcherButton)
        for (i in 0..5) {
            fade(Elements.additionalActionButton(i))
        }
    }

    /** Definitions of how scene changes are transition-animated. */
    val Transitions = transitions {
        from(Scenes.Default, to = Scenes.Compact) {}
        from(Scenes.Default, to = Scenes.Large) {}
        // Loxy 372: the player is one thing in both heights; it draws what lies between them itself
        from(Scenes.Default, to = Scenes.Compressed) {}
        from(Scenes.Compressed, to = Scenes.Default) {}
        from(Scenes.Compact, to = Scenes.Compressed) {}
        from(Scenes.Thumbnail, to = Scenes.Default) { fadeAll() }
        from(Scenes.Thumbnail, to = Scenes.Compact) { fadeAll() }
        from(Scenes.Thumbnail, to = Scenes.Large) { fadeAll() }
        from(Scenes.Thumbnail, to = Scenes.Compressed) { fadeAll() }
    }

    /**
     * Element keys.
     *
     * Composables that are wrapped in [ContentScope.Element] with one of these as their `key`
     * parameter will automatically be picked up by the STL transition animation framework and will
     * be animated from their bounds in the original scene to their bounds in the destination scene.
     *
     * In addition, tagging such elements with a key allows developers to customize the transition
     * animations even further.
     */
    object Elements {
        val AppIcon = ElementKey("app_icon")
        val PlayPauseButton = ElementKey("play_pause")
        val Metadata = ElementKey("metadata")
        val PrevButton = ElementKey("prev")
        val NextButton = ElementKey("next")
        val Player = ElementKey("loxy_player")
        val OutputSwitcherButton = ElementKey("output_switcher")
        val MediaCarousel = ElementKey("media_carousel")

        fun additionalActionButton(index: Int): ElementKey {
            val name = "additional_action_$index"
            return ElementKey(debugName = name, identity = name)
        }
    }

    enum class LayoutId {
        CardForeground,
        CardGuts,
        CardRevealedContent,
    }

    enum class Location {
        QS,
        SHADE,
        LOCKSCREEN,
        COMMUNAL_HUB,
        STATUS_BAR_POPUP,
    }

    const val TAG = "Media"
    val DEBUG = Log.isLoggable(TAG, Log.DEBUG)
    val DEFAULT_HEIGHT = 176.dp
    val COMPRESSED_HEIGHT = 128.dp
    val COMPACT_HEIGHT = 80.dp
}

private fun MediaPresentationStyle.toScene(): SceneKey {
    return when (this) {
        MediaPresentationStyle.Default -> Media.Scenes.Default
        MediaPresentationStyle.Large -> Media.Scenes.Large
        MediaPresentationStyle.Compressed -> Media.Scenes.Compressed
        MediaPresentationStyle.Compact -> Media.Scenes.Compact
        MediaPresentationStyle.Thumbnail -> Media.Scenes.Thumbnail
    }
}

@Composable
fun <T> rememberLastNonNull(value: T?): T? {
    val ref = remember { Ref<T?>() }
    ref.value = value ?: ref.value
    return ref.value
}

