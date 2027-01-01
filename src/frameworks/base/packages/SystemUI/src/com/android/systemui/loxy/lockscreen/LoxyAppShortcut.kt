/*
 * Copyright (C) 2026 Loxy OS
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

package com.android.systemui.loxy.lockscreen

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.util.Log
import com.android.systemui.animation.Expandable
import com.android.systemui.common.shared.model.ContentDescription
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.keyguard.data.quickaffordance.KeyguardQuickAffordanceConfig
import com.android.systemui.keyguard.data.quickaffordance.KeyguardQuickAffordanceConfig.LockScreenState
import com.android.systemui.keyguard.data.quickaffordance.KeyguardQuickAffordanceConfig.OnTriggeredResult
import com.android.systemui.res.R
import com.loxy.common.LoxyShortcutIcon
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate

/**
 * An app as a lock screen shortcut. [app] is a launcher activity ("pkg/.Activity") or a package; when it is not
 * installed (any more) the shortcut is not there.
 */
class LoxyAppShortcut(
    private val context: Context,
    override val key: String,
    private val name: String,
    /** Calls back when [app] has changed, and gives what ends that. */
    private val watch: ((() -> Unit) -> (() -> Unit))? = null,
    private val app: () -> String,
) : KeyguardQuickAffordanceConfig {
    override val pickerIconResourceId: Int = R.drawable.ic_open_in_new

    override fun pickerName(): String = name

    override val lockScreenState: Flow<LockScreenState> =
        callbackFlow {
                val apps = context.getSystemService(LauncherApps::class.java)
                val installed =
                    object : LauncherApps.Callback() {
                        private fun changed(packageName: String?) {
                            if (app().substringBefore('/') == packageName) trySend(state())
                        }

                        override fun onPackageRemoved(packageName: String?, user: UserHandle?) = changed(packageName)

                        override fun onPackageAdded(packageName: String?, user: UserHandle?) = changed(packageName)

                        override fun onPackageChanged(packageName: String?, user: UserHandle?) = changed(packageName)

                        override fun onPackagesAvailable(names: Array<out String>?, user: UserHandle?, replacing: Boolean) =
                            names?.forEach { changed(it) } ?: Unit

                        override fun onPackagesUnavailable(names: Array<out String>?, user: UserHandle?, replacing: Boolean) =
                            names?.forEach { changed(it) } ?: Unit
                    }
                apps?.registerCallback(installed, Handler(Looper.getMainLooper()))
                val stop = watch?.invoke { trySend(state()) }
                trySend(state())
                awaitClose {
                    apps?.unregisterCallback(installed)
                    stop?.invoke()
                }
            }
            .conflate()

    override fun onTriggered(expandable: Expandable?): OnTriggeredResult {
        val intent = intent() ?: return OnTriggeredResult.Handled(false)
        return OnTriggeredResult.StartActivity(intent = intent, canShowWhileLocked = false)
    }

    private fun intent(): Intent? {
        val raw = app().trim()
        if (raw.isEmpty()) return null
        return try {
            val pm = context.packageManager
            val component = ComponentName.unflattenFromString(raw)
            val intent =
                if (component != null) {
                    Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(component)
                } else {
                    pm.getLaunchIntentForPackage(raw)
                }
            intent?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            intent?.takeIf { it.resolveActivity(pm) != null }
        } catch (e: RuntimeException) {
            Log.w(TAG, "Unable to resolve $raw", e)
            null
        }
    }

    private fun state(): LockScreenState {
        val intent = intent() ?: return LockScreenState.Hidden
        return try {
            val pm = context.packageManager
            val info = pm.resolveActivity(intent, 0)?.activityInfo ?: return LockScreenState.Hidden
            LockScreenState.Visible(
                icon =
                    Icon.Loaded(
                        LoxyShortcutIcon.of(info.loadIcon(pm), context.resources.displayMetrics.density),
                        ContentDescription.Loaded(info.loadLabel(pm).toString()),
                    )
            )
        } catch (e: RuntimeException) {
            Log.w(TAG, "Unable to load shortcut icon", e)
            LockScreenState.Hidden
        }
    }

    private companion object {
        const val TAG = "LoxyAppShortcut"
    }
}
