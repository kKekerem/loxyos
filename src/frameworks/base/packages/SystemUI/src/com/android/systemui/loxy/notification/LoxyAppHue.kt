package com.android.systemui.loxy.notification

import android.app.Notification
import android.content.Context
import android.content.pm.PackageManager
import android.os.AsyncTask
import android.os.Handler
import android.os.Looper
import com.android.internal.loxy.LoxyGlassHue
import com.loxy.common.LoxyIconHue
import java.util.concurrent.ConcurrentHashMap
import java.util.function.IntConsumer

/** 404.2: the colour of the app a card comes from: the one it gave its notification, else the one of its icon. */
object LoxyAppHue {
    /** Package to colour, 0 = an icon without one. */
    private val known = ConcurrentHashMap<String, Int>()
    private val main = Handler(Looper.getMainLooper())

    /** Main thread. [then] hears it at once when it is known, else as soon as the icon has been looked at. */
    @JvmStatic
    fun of(context: Context, pkg: String?, user: Int, given: Int, then: IntConsumer) {
        if (given != Notification.COLOR_DEFAULT && LoxyGlassHue.hasHue(given or OPAQUE)) return then.accept(given or OPAQUE)
        if (pkg == null) return then.accept(0)
        known[pkg]?.let { return then.accept(it) }
        val packages = context.applicationContext.packageManager
        AsyncTask.THREAD_POOL_EXECUTOR.execute {
            val hue =
                try {
                    LoxyIconHue.of(packages.getApplicationIcon(packages.getApplicationInfoAsUser(pkg, 0, user)))
                } catch (e: PackageManager.NameNotFoundException) {
                    0
                }
            main.post {
                known[pkg] = hue
                then.accept(hue)
            }
        }
    }

    private const val OPAQUE = 0xFF shl 24
}
