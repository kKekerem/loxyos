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

package com.android.systemui.loxy

import android.content.Context
import android.util.Log
import com.android.systemui.CoreStartable
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.keyguard.WakefulnessLifecycle
import com.android.systemui.loxy.edgelight.LoxyEdgeLightController
import com.android.systemui.loxy.fx.LoxyBiometricFx
import com.android.systemui.loxy.fx.LoxyButtonFx
import com.android.systemui.loxy.fx.LoxyClockTravel
import com.android.systemui.loxy.fx.LoxyUnlockFx
import com.android.systemui.loxy.island.LoxyIsland
import com.android.systemui.loxy.lockscreen.LoxyLockNotices
import com.android.systemui.loxy.lockscreen.LoxyWake
import com.android.systemui.loxy.lockscreen.LoxyWallFlow
import com.android.systemui.loxy.perf.LoxyPoolWatch
import com.android.systemui.loxy.power.LoxyBootDoor
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.statusbar.notification.domain.interactor.ActiveNotificationsInteractor
import com.android.systemui.statusbar.notification.headsup.HeadsUpManager
import dagger.Binds
import dagger.Module
import dagger.multibindings.ClassKey
import dagger.multibindings.IntoMap
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope

/**
 * Starts the Loxy SystemUI services: initialises the [LoxyPrefs] cache early (so every hook sees
 * the user's choices from the first frame) and starts edge lighting, the fingerprint / face and
 * hardware key effects and the lock screen unlock effects.
 */
@SysUISingleton
class LoxyCoreStartable
@Inject
constructor(
    private val context: Context,
    private val edgeLightController: LoxyEdgeLightController,
    private val biometricFx: LoxyBiometricFx,
    private val buttonFx: LoxyButtonFx,
    private val unlockFx: LoxyUnlockFx,
    private val clockTravel: LoxyClockTravel,
    private val wallFlow: LoxyWallFlow,
    private val island: LoxyIsland,
    private val activityStarter: ActivityStarter,
    private val headsUp: HeadsUpManager,
    private val notifications: ActiveNotificationsInteractor,
    private val wakefulness: WakefulnessLifecycle,
    @Application private val scope: CoroutineScope,
    @Background private val workers: CoroutineDispatcher,
) : CoreStartable {
    override fun start() {
        LoxyPrefs.init(context)
        LoxySecure.start(context, activityStarter)
        try {
            LoxyBootDoor.start(context)
        } catch (e: RuntimeException) {
            Log.e("LoxyCoreStartable", "First picture after the boot animation unavailable", e)
        }
        try {
            island.start()
            LoxyIslandBridge.start(context)
            LoxyIslandBridge.watchHeadsUp(headsUp)
        } catch (e: RuntimeException) {
            Log.e("LoxyCoreStartable", "Island unavailable", e)
        }
        try {
            edgeLightController.start()
        } catch (e: RuntimeException) {
            Log.e("LoxyCoreStartable", "Edge lighting unavailable", e)
        }
        try {
            biometricFx.start()
        } catch (e: RuntimeException) {
            Log.e("LoxyCoreStartable", "Fingerprint / face effects unavailable", e)
        }
        try {
            buttonFx.start()
        } catch (e: RuntimeException) {
            Log.e("LoxyCoreStartable", "Button effects unavailable", e)
        }
        try {
            unlockFx.start()
        } catch (e: RuntimeException) {
            Log.e("LoxyCoreStartable", "Unlock effects unavailable", e)
        }
        try {
            clockTravel.start()
        } catch (e: RuntimeException) {
            Log.e("LoxyCoreStartable", "The lock screen's clock does not travel", e)
        }
        try {
            wallFlow.start()
        } catch (e: RuntimeException) {
            Log.e("LoxyCoreStartable", "The wallpaper stays where it is", e)
        }
        LoxyWake.start(wakefulness)
        LoxyLockNotices.start(scope, notifications)
        LoxyPoolWatch(context, workers).start()
    }
}

/** Included from ReferenceSystemUIModule. */
@Module
interface LoxyModule {
    @Binds
    @IntoMap
    @ClassKey(LoxyCoreStartable::class)
    fun bindLoxyCoreStartable(impl: LoxyCoreStartable): CoreStartable
}
