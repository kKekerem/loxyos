/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.loxy.lockscreen

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.os.RemoteException
import android.util.Log
import com.loxy.common.LoxyWallMotion
import com.loxy.common.LoxyWallPace

/** SystemUI's end of the line to the wallpaper's process, see [LoxyWallLinkService]. Main thread. */
class LoxyWallLink(private val context: Context) {
    private var far: IBinder? = null
    private var pace = LoxyWallPace.FULL

    private val ear =
        object : Binder() {
            override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
                when (code) {
                    LoxyWallLinkService.TILT -> {
                        data.enforceInterface(LoxyWallLinkService.NAME)
                        LoxyWallMotion.tilt(data.readFloat(), data.readFloat(), data.readFloat())
                    }
                    LoxyWallLinkService.SURFACE -> {
                        data.enforceInterface(LoxyWallLinkService.NAME)
                        LoxyWallMotion.surface(data.readInt(), data.readInt())
                    }
                    else -> return super.onTransact(code, data, reply, flags)
                }
                return true
            }
        }

    private val connection =
        object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, service: IBinder) {
                far = service
                say(LoxyWallLinkService.HEAR) { it.writeStrongBinder(ear) }
                if (pace != LoxyWallPace.FULL) say(LoxyWallLinkService.PACE) { it.writeInt(pace) }
            }

            /** The wallpaper's process ended; the system starts it and connects again by itself. */
            override fun onServiceDisconnected(name: ComponentName) {
                far = null
            }
        }

    fun start() {
        val there = Intent(context, LoxyWallLinkService::class.java)
        if (!context.bindService(there, connection, Context.BIND_AUTO_CREATE)) {
            Log.w(TAG, "No line to the wallpaper")
        }
    }

    /** The panel is over the wallpaper: its weather stands still. */
    fun panel(open: Boolean) {
        val next = if (open) LoxyWallPace.STILL else LoxyWallPace.FULL
        if (next == pace) return
        pace = next
        say(LoxyWallLinkService.PACE) { it.writeInt(next) }
    }

    private fun say(code: Int, what: (Parcel) -> Unit) {
        val to = far ?: return
        val p = Parcel.obtain()
        try {
            p.writeInterfaceToken(LoxyWallLinkService.NAME)
            what(p)
            to.transact(code, p, null, IBinder.FLAG_ONEWAY)
        } catch (e: RemoteException) {
            Log.w(TAG, "The wallpaper does not hear", e)
        } finally {
            p.recycle()
        }
    }

    private companion object {
        const val TAG = "LoxyWallLink"
    }
}
