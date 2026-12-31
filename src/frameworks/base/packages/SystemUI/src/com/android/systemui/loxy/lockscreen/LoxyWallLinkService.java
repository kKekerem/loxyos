/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.loxy.lockscreen;

import android.app.Service;
import android.content.Intent;
import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;

import com.loxy.common.LoxyWallMotion;
import com.loxy.common.LoxyWallPace;

/**
 * Items 356.10 and 356.11: the wallpaper's end of the line between the wallpaper's process and the rest of SystemUI
 * ({@link LoxyWallLink}). SystemUI says how fast the weather may run; the wallpaper says where its picture is, which
 * the clock behind the picture's subject has to know.
 */
public class LoxyWallLinkService extends Service {
    static final String NAME = "com.android.systemui.loxy.lockscreen.LoxyWallLink";
    /** To the wallpaper: a binder that hears {@link #TILT} and {@link #SURFACE}. */
    static final int HEAR = IBinder.FIRST_CALL_TRANSACTION;
    /** To the wallpaper: the pace the panel asks for. */
    static final int PACE = IBinder.FIRST_CALL_TRANSACTION + 1;
    /** From the wallpaper: x, y, zoom. */
    static final int TILT = IBinder.FIRST_CALL_TRANSACTION + 2;
    /** From the wallpaper: width, height. */
    static final int SURFACE = IBinder.FIRST_CALL_TRANSACTION + 3;

    private final Binder mEnd = new Binder() {
        @Override
        protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
            switch (code) {
                case HEAR:
                    data.enforceInterface(NAME);
                    LoxyWallMotion.relay(new Far(data.readStrongBinder()));
                    return true;
                case PACE:
                    data.enforceInterface(NAME);
                    LoxyWallPace.set(LoxyWallPace.PANEL, data.readInt());
                    return true;
                default:
                    return super.onTransact(code, data, reply, flags);
            }
        }
    };

    @Override
    public IBinder onBind(Intent intent) {
        return mEnd;
    }

    /** SystemUI is gone (it starts again and binds again): nothing waits for a panel that is no longer there. */
    @Override
    public boolean onUnbind(Intent intent) {
        LoxyWallMotion.relay(null);
        LoxyWallPace.set(LoxyWallPace.PANEL, LoxyWallPace.FULL);
        return super.onUnbind(intent);
    }

    private static final class Far implements LoxyWallMotion.Relay {
        private final IBinder mTo;

        Far(IBinder to) {
            mTo = to;
        }

        @Override
        public void tilt(float x, float y, float zoom) {
            final Parcel p = Parcel.obtain();
            p.writeInterfaceToken(NAME);
            p.writeFloat(x);
            p.writeFloat(y);
            p.writeFloat(zoom);
            say(TILT, p);
        }

        @Override
        public void surface(int width, int height) {
            final Parcel p = Parcel.obtain();
            p.writeInterfaceToken(NAME);
            p.writeInt(width);
            p.writeInt(height);
            say(SURFACE, p);
        }

        private void say(int code, Parcel p) {
            try {
                mTo.transact(code, p, null, IBinder.FLAG_ONEWAY);
            } catch (RemoteException e) {
                // SystemUI is starting again: it asks anew
            } finally {
                p.recycle();
            }
        }
    }
}
