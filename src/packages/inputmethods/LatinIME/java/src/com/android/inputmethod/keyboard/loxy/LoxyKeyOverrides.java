/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.inputmethod.keyboard.loxy;

import android.util.Log;

import com.android.inputmethod.keyboard.Key;
import com.android.inputmethod.keyboard.KeyboardId;
import com.android.inputmethod.keyboard.internal.KeyboardParams;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * The Loxy key editor (Settings > Klavye > Tuş düzenleyici, loxy_kb_keymap) on top of a built
 * alphabet keyboard: per letter what it types and how wide it is, and the order of the letters
 * in each row. A row keeps its total width; the other keys of the row (shift, delete) keep their
 * place among the letters and scale with them.
 */
public final class LoxyKeyOverrides {
    private static final String TAG = "LoxyKeyOverrides";
    private static final float MIN_FACTOR = 0.5f;
    private static final float MAX_FACTOR = 2.5f;

    private LoxyKeyOverrides() {}

    /** A parsed key map; letters are lowercase. */
    static final class KeyMap {
        final Map<String, String> out = new HashMap<>();
        final Map<String, Float> width = new HashMap<>();
        /** Letter order per "<layout>:<row>" (Settings key editor) or plain "<row>". */
        final Map<String, List<String>> order = new HashMap<>();

        boolean isEmpty() {
            return out.isEmpty() && width.isEmpty() && order.isEmpty();
        }
    }

    static KeyMap parse(final String json) {
        final KeyMap m = new KeyMap();
        if (json == null || json.trim().isEmpty()) return m;
        try {
            final JSONObject o = new JSONObject(json);
            final JSONObject keys = o.optJSONObject("keys");
            if (keys != null) {
                for (final Iterator<String> it = keys.keys(); it.hasNext(); ) {
                    final String letter = it.next();
                    final JSONObject k = keys.optJSONObject(letter);
                    if (k == null) continue;
                    final String l = letter.toLowerCase(Locale.ROOT);
                    final String out = k.optString("out", "");
                    if (!out.isEmpty()) m.out.put(l, out);
                    final double w = k.optDouble("w", 1.0);
                    if (Math.abs(w - 1.0) > 0.01) {
                        m.width.put(l, (float) Math.max(MIN_FACTOR, Math.min(MAX_FACTOR, w)));
                    }
                }
            }
            final JSONObject order = o.optJSONObject("order");
            if (order != null) {
                for (final Iterator<String> it = order.keys(); it.hasNext(); ) {
                    final String row = it.next();
                    final JSONArray a = order.optJSONArray(row);
                    if (a == null) continue;
                    final List<String> letters = new ArrayList<>();
                    for (int i = 0; i < a.length(); i++) {
                        letters.add(a.optString(i, "").toLowerCase(Locale.ROOT));
                    }
                    m.order.put(row, letters);
                }
            }
        } catch (JSONException e) {
            Log.w(TAG, "Bad loxy_kb_keymap, ignored", e);
            return new KeyMap();
        }
        return m;
    }

    /** Applies the user's key map to {@code p} (alphabet keyboards only). */
    public static void apply(final KeyboardParams p) {
        final KeyMap map = LoxyKbSettings.keyMap();
        final KeyboardId id = p.mId;
        if (map == null || map.isEmpty() || id == null || !id.isAlphabetKeyboard()) return;
        final Locale locale = id.getLocale();
        final boolean shifted = id.mElementId != KeyboardId.ELEMENT_ALPHABET;
        final String layout = id.mSubtype.getKeyboardLayoutSetName();
        final TreeMap<Integer, List<Key>> rows = new TreeMap<>();
        for (final Key k : p.mSortedKeys) {
            rows.computeIfAbsent(k.getY(), y -> new ArrayList<>()).add(k);
        }
        final List<Key> result = new ArrayList<>(p.mSortedKeys.size());
        int letterRow = 0;
        for (final List<Key> row : rows.values()) {
            row.sort(Comparator.comparingInt(Key::getX));
            boolean letters = false;
            for (final Key k : row) letters |= letterOf(k, locale) != null;
            if (!letters) {
                result.addAll(row);
                continue;
            }
            List<String> order = map.order.get(layout + ":" + letterRow);
            if (order == null) order = map.order.get(String.valueOf(letterRow));
            letterRow++;
            result.addAll(applyRow(row, map, order, locale, shifted));
        }
        p.mSortedKeys.clear();
        p.mSortedKeys.addAll(result);
    }

    /** The lowercase letter of a plain letter key, null for other keys. */
    private static String letterOf(final Key k, final Locale locale) {
        final String label = k.getLabel();
        if (label == null || label.codePointCount(0, label.length()) != 1) return null;
        final int cp = label.codePointAt(0);
        if (!Character.isLetter(cp) || k.getCode() != cp) return null;
        // The keyboard's own locale: Turkish I / İ are ı / i.
        return label.toLowerCase(locale);
    }

    private static List<Key> applyRow(final List<Key> row, final KeyMap map,
            final List<String> order, final Locale locale, final boolean shifted) {
        // 1. The letters in the user's order; keys that are not letters keep their slot.
        final List<Key> letters = new ArrayList<>();
        for (final Key k : row) if (letterOf(k, locale) != null) letters.add(k);
        if (order != null) {
            final List<Key> ordered = new ArrayList<>();
            for (final String l : order) {
                for (final Key k : letters) {
                    if (l.equals(letterOf(k, locale)) && !ordered.contains(k)) {
                        ordered.add(k);
                        break;
                    }
                }
            }
            for (final Key k : letters) if (!ordered.contains(k)) ordered.add(k);
            letters.clear();
            letters.addAll(ordered);
        }
        final List<Key> seq = new ArrayList<>(row.size());
        int next = 0;
        for (final Key k : row) seq.add(letterOf(k, locale) != null ? letters.get(next++) : k);

        // 2. Widths: every slot (key + gap) scaled by its factor, the row keeps its span.
        float span = 0f;
        float scaled = 0f;
        final float[] slot = new float[seq.size()];
        for (int i = 0; i < seq.size(); i++) {
            final Key orig = row.get(i);
            span += orig.getWidth() + orig.getHorizontalGap();
            final Key k = seq.get(i);
            final String l = letterOf(k, locale);
            final Float f = l == null ? null : map.width.get(l);
            slot[i] = (k.getWidth() + k.getHorizontalGap()) * (f == null ? 1f : f);
            scaled += slot[i];
        }
        final float scale = scaled > 0f ? span / scaled : 1f;
        final Key first = row.get(0);
        float cursor = first.getX() - first.getHorizontalGap() / 2f;

        // 3. New keys at their place, typing what the user chose.
        final List<Key> out = new ArrayList<>(seq.size());
        for (int i = 0; i < seq.size(); i++) {
            final Key k = seq.get(i);
            final float w = slot[i] * scale;
            final int gap = k.getHorizontalGap();
            final String l = letterOf(k, locale);
            String output = l == null ? null : map.out.get(l);
            if (output != null && shifted) output = output.toUpperCase(locale);
            out.add(new Key(k, Math.round(cursor + gap / 2f), Math.round(w - gap), output));
            cursor += w;
        }
        return out;
    }
}
