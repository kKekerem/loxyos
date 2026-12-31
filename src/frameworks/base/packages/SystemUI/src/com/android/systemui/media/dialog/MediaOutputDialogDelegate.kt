/*
 * Copyright (C) 2020 The Android Open Source Project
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
package com.android.systemui.media.dialog

import android.app.Dialog
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.WindowInsets
import android.view.WindowManager
import androidx.annotation.VisibleForTesting
import com.android.internal.logging.UiEvent
import com.android.internal.logging.UiEventLogger
import com.android.systemui.broadcast.BroadcastSender
import com.android.systemui.loxy.qs.LoxyTileSheet
import com.android.systemui.loxy.volume.LoxyOutputPage
import com.android.systemui.res.R
import com.android.systemui.statusbar.phone.SystemUIDialog
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject

/** The Output Switcher dialog */
class MediaOutputDialogDelegate
@AssistedInject
constructor(
    @Assisted(ABOVE_STATUS_BAR) private val aboveStatusBar: Boolean,
    @Assisted private val mMediaSwitchingController: MediaSwitchingController,
    /**
     * Signals whether the dialog should NOT show app-related metadata. A metadata-less dialog hides
     * the title, subtitle, and app icon in the header.
     */
    @Assisted(INCLUDE_PLAYBACK_AND_APP_METADATA)
    private val mIncludePlaybackAndAppMetadata: Boolean,
    @Assisted private val mOnDialogEventListener: OnDialogEventListener?,
    @Assisted(USE_SYSTEM_COLORS) private val mUseSystemColors: Boolean = false,
    private val context: Context,
    private val mBroadcastSender: BroadcastSender,
    private val mUiEventLogger: UiEventLogger,
    private val systemUIDialogFactory: SystemUIDialog.Factory,
) : SystemUIDialog.Delegate, MediaSwitchingController.Callback {

    private val mMainThreadHandler: Handler = Handler(Looper.getMainLooper())
    private lateinit var mPage: LoxyOutputPage
    private var mDismissing = false
    private var currentDialog: SystemUIDialog? = null

    private val mShow = Runnable { if (!mDismissing) mPage.show() }
    private val mShowSong = Runnable { if (!mDismissing) mPage.showSong() }
    private val mShowShelf = Runnable { if (!mDismissing) mPage.showShelf() }

    override fun createDialog(): SystemUIDialog {
        val dialog = systemUIDialogFactory.create(this, context)
        if (!aboveStatusBar) {
            dialog.window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
        }
        currentDialog = dialog
        return dialog
    }

    override fun onCreate(dialog: SystemUIDialog, savedInstanceState: Bundle?) {
        val context = dialog.context
        val lp = dialog.window?.attributes
        lp?.gravity = Gravity.CENTER
        // Config insets to make sure the layout is above the navigation bar
        lp?.setFitInsetsTypes(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
        lp?.setFitInsetsSides(WindowInsets.Side.all())
        lp?.setFitInsetsIgnoringVisibility(true)
        dialog.window?.setAttributes(lp)

        // Loxy 384.11: the page of the panel's tiles, in a window of its own
        mPage =
            LoxyOutputPage(context, mMediaSwitchingController, mIncludePlaybackAndAppMetadata) {
                currentDialog?.dismissWithoutAnimation()
            }
        val sheet = LoxyTileSheet(context, mPage, dialog::dismiss, settings = null)
        sheet.title =
            context.getString(
                if (mMediaSwitchingController.isAboutInput()) R.string.loxy_sound_mic else R.string.loxy_sound_output
            )
        dialog.setContentView(sheet)
        dialog.window?.setTitle(context.getString(R.string.media_output_dialog_accessibility_title))
        dialog.window?.setType(WindowManager.LayoutParams.TYPE_STATUS_BAR_SUB_PANEL)

        mDismissing = false
        mUiEventLogger.log(MediaOutputEvent.MEDIA_OUTPUT_DIALOG_SHOW)
        mOnDialogEventListener?.onCreate(dialog)
    }

    override fun beforeDismiss(dialog: SystemUIDialog) {
        // The lines ask the system about each device; a window that is going away does not need them.
        mDismissing = true
    }

    fun dismiss() {
        currentDialog?.dismiss()
    }

    override fun onStart(dialog: SystemUIDialog) {
        mMediaSwitchingController.start(this)
        // the devices come with the first callback
        mPage.showSong()
    }

    override fun onStop(dialog: SystemUIDialog) {
        mMainThreadHandler.removeCallbacksAndMessages(null)
        mMediaSwitchingController.stop()
        mOnDialogEventListener?.onStop(dialog)
        currentDialog = null
    }

    /** Several changes at once are one look at the devices. */
    private fun soon(what: Runnable) {
        mMainThreadHandler.removeCallbacks(what)
        mMainThreadHandler.post(what)
    }

    override fun onMediaChanged() {
        soon(mShowSong)
        soon(mShow)
    }

    override fun onMediaStoppedOrPaused() {
        if (currentDialog?.isShowing == true) {
            currentDialog?.dismiss()
        }
    }

    override fun onRouteChanged() = soon(mShow)

    override fun onDeviceListChanged() = soon(mShow)

    override fun dismissDialog() {
        // Explicitly use dismiss() to dismiss the dialog, as relying on closeSystemDialogs() for
        // dismissal is unstable on desktop.
        // TODO(b/457526674): Remove the dismiss() call once the issue with closeSystemDialogs() is
        // fixed on desktop.
        currentDialog?.dismiss()
        mBroadcastSender.closeSystemDialogs()
    }

    override fun onQuickAccessButtonsChanged() = soon(mShowShelf)

    @VisibleForTesting
    enum class MediaOutputEvent(private val mId: Int) : UiEventLogger.UiEventEnum {
        @UiEvent(doc = "The MediaOutput dialog became visible on the screen.")
        MEDIA_OUTPUT_DIALOG_SHOW(655);

        override fun getId(): Int = mId
    }

    /** Callback for dialog events. */
    interface OnDialogEventListener {
        /** Will be called when the dialog is created. */
        fun onCreate(dialog: Dialog)

        /** Will be called when the dialog is stopping. */
        fun onStop(dialog: Dialog)
    }

    @AssistedFactory
    interface Factory {

        fun create(
            @Assisted(ABOVE_STATUS_BAR) aboveStatusBar: Boolean,
            mMediaSwitchingController: MediaSwitchingController,
            @Assisted(INCLUDE_PLAYBACK_AND_APP_METADATA) includePlaybackAndAppMetadata: Boolean,
            onDialogEventListener: OnDialogEventListener?,
            @Assisted(USE_SYSTEM_COLORS) useSystemColors: Boolean,
        ): MediaOutputDialogDelegate
    }

    companion object {
        private const val ABOVE_STATUS_BAR = "above_status_bar"
        private const val INCLUDE_PLAYBACK_AND_APP_METADATA = "include_playback_and_app_metadata"
        private const val USE_SYSTEM_COLORS = "use_system_colors"
    }
}
