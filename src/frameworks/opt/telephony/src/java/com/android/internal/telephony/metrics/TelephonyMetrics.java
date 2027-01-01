/*
 * Copyright (C) 2027 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.internal.telephony.metrics;

/**
 * Item 355. Android 17 has no TelephonyMetrics any more, but the phone maker's IMS service (com.mediatek.ims, built for
 * Android 11, only its binary exists) reports every answer of the modem to it and died at the first one: no VoLTE, and a
 * crash at every boot. Android keeps these numbers elsewhere now (PersistAtomsStorage), so there is nothing to record here.
 *
 * <p>These are all the methods it calls (Loxy-HQ/tools/teshis/dex_eksik.py).
 */
public class TelephonyMetrics {
    private static final TelephonyMetrics sInstance = new TelephonyMetrics();

    private TelephonyMetrics() { }

    public static TelephonyMetrics getInstance() {
        return sInstance;
    }

    public void writeOnRilSolicitedResponse(int phoneId, int rilSerial, int rilError, int rilRequest, Object ret) { }

    public void writeOnRilTimeoutResponse(int phoneId, int rilSerial, int rilRequest) { }

    public void writeRilAnswer(int phoneId, int rilSerial) { }

    public void writeRilSendSms(int phoneId, int rilSerial, int tech, int format, long messageId) { }
}
