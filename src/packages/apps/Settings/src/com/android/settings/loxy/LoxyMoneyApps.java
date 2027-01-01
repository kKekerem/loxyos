/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.nfc.cardemulation.ApduServiceInfo;
import android.nfc.cardemulation.CardEmulation;
import android.nfc.cardemulation.HostApduService;

import org.xmlpull.v1.XmlPullParserException;

import java.io.IOException;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Whether an app is one for money: a bank, a wallet, an exchange (item 411.2). Root is asked for twice there. Nothing in
 * Android says so about an app, so it is read from what the app can do (pay at a till) and from its name. One too many only
 * costs one more question.
 */
final class LoxyMoneyApps {
    private static final Pattern WORDS = Pattern.compile(
            "bank|cüzdan|wallet|payment|ödeme|yatırım|borsa|kripto|crypto|finans|financ|kredi|(^|[^\\p{L}])pay([^\\p{L}]|$)");

    /** Apps for money whose names do not say it. */
    private static final Set<String> KNOWN = Set.of(
            "com.pozitron.iscep",
            "com.garanti.cepsubesi",
            "com.ziraat.ziraatmobil",
            "com.ykb.android",
            "com.teb",
            "com.kuveytturk.mobil",
            "com.mobillium.papara",
            "com.turkcell.paycell",
            "com.paypal.android.p2pmobile",
            "com.revolut.revolut",
            "com.transferwise.android",
            "com.binance.dev");

    private LoxyMoneyApps() {}

    static boolean has(Context context, String pkg, CharSequence label) {
        return KNOWN.contains(pkg) || WORDS.matcher(pkg.toLowerCase(Locale.ROOT)).find()
                || WORDS.matcher(label.toString().toLowerCase(Locale.forLanguageTag("tr"))).find()
                || WORDS.matcher(label.toString().toLowerCase(Locale.ROOT)).find()
                || paysAtTill(context.getPackageManager(), pkg);
    }

    private static boolean paysAtTill(PackageManager pm, String pkg) {
        Intent card = new Intent(HostApduService.SERVICE_INTERFACE).setPackage(pkg);
        for (ResolveInfo r : pm.queryIntentServices(card, PackageManager.GET_META_DATA)) {
            try {
                if (new ApduServiceInfo(pm, r, true).hasCategory(CardEmulation.CATEGORY_PAYMENT)) return true;
            } catch (XmlPullParserException | IOException e) {
                // a service without a readable description takes no payments
            }
        }
        return false;
    }
}
