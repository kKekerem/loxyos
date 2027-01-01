/*
 * Copyright (C) 2027 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.internal.telephony.cdma;

import android.hardware.radio.V1_0.CdmaSmsMessage;
import android.telephony.SmsMessage;

import com.android.internal.telephony.RILUtils;

/**
 * Item 355: where the phone maker's IMS service (com.mediatek.ims) still looks for what has moved to {@link RILUtils}; see
 * {@link com.android.internal.telephony.metrics.TelephonyMetrics}.
 */
public class SmsMessageConverter {
    private SmsMessageConverter() { }

    public static SmsMessage newSmsMessageFromCdmaSmsMessage(CdmaSmsMessage message) {
        return new SmsMessage(RILUtils.convertHalCdmaSmsMessage(message));
    }
}
