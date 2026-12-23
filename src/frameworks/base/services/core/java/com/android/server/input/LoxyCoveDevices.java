/*
 * Copyright (C) 2026 Loxy OS
 */
package com.android.server.input;

import android.annotation.Nullable;
import android.view.InputDevice;

/**
 * Loxy (item 289.2): the mouse and the keyboard of the user's computer, lent to the phone by Cove. They come when the pointer
 * crosses over from the computer and go when it goes back, many times a day. Taken for a keyboard that was plugged in, each
 * of those times would start the running app anew, hide the on-screen keyboard and post a notification.
 */
public final class LoxyCoveDevices {
    /** PcHands.kt in LoxyCove gives its devices this vendor; the USB forum has given it to nobody. */
    private static final int VENDOR = 0xC0FE;

    private LoxyCoveDevices() {}

    public static boolean isOne(@Nullable InputDevice device) {
        return device != null && device.getVendorId() == VENDOR;
    }
}
