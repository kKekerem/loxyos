/*
 * Copyright (C) 2027 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy.home;

import android.app.Activity;
import android.app.settings.SettingsEnums;
import android.content.Context;
import android.content.ContextWrapper;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceGroup;
import androidx.preference.PreferenceViewHolder;
import androidx.preference.TwoStatePreference;

import com.android.settings.R;
import com.android.settings.core.SubSettingLauncher;
import com.android.settings.location.LocationSettings;
import com.android.settings.network.MobileNetworkListFragment;
import com.android.settings.network.NetworkProviderSettings;
import com.android.settings.network.tether.TetherSettings;
import com.android.settingslib.PrimarySwitchPreference;
import com.android.settingslib.widget.GroupSectionDividerMixin;
import com.android.settingslib.widget.NormalPaddingMixin;
import com.loxy.common.LoxyColors;
import com.loxy.common.LoxyDesign;
import com.loxy.parca.ParcaDenetimKontrolu;
import com.loxy.parca.ParcaDugme;
import com.loxy.parca.ParcaGrafik;
import com.loxy.parca.ParcaSayfaUstu;
import com.loxy.parca.ParcaSembol;
import com.loxy.parca.ParcaSutunKaydirici;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * What stands on top of a page, or at its end, as it was drawn (item 417.3): the page's subject cut from ice with one
 * sentence, a large number, a chart, round buttons, a level. Every piece is the Stüdyo's ({@link ParcaSayfaUstu}) and
 * shows only what the telephone knows now; a piece with nothing to show is not there. Buttons press the row of
 * Android's they stand for, so that what happens then is Android's own.
 */
final class LoxyPageHead extends PreferenceCategory implements GroupSectionDividerMixin, NormalPaddingMixin {
    private static final String TAG = "LoxyPageHead";
    /** A line that starts so takes something away for good: it stands at the very end of a page. */
    static final String DANGER = "yikici";
    private static final long LOOK_AGAIN = 500;
    private static final int[] STREAMS =
            {AudioManager.STREAM_MUSIC, AudioManager.STREAM_RING, AudioManager.STREAM_NOTIFICATION, AudioManager.STREAM_ALARM};
    private static final int[] RINGER =
            {AudioManager.RINGER_MODE_NORMAL, AudioManager.RINGER_MODE_VIBRATE, AudioManager.RINGER_MODE_SILENT};

    private final Handler mMain = new Handler(Looper.getMainLooper());
    private final int[] mColor;
    private final boolean mDark;
    private final List<Piece> mPieces = new ArrayList<>();
    private final List<String> mKeys = new ArrayList<>();
    @Nullable private LoxySwitches mSwitches;
    @Nullable private FrameLayout mRoot;
    @Nullable private ParcaSayfaUstu mTop;
    private String mShape = "";
    private final Runnable mLook = new Runnable() {
        @Override
        public void run() {
            refresh();
            if (mRoot != null && mRoot.isAttachedToWindow()) mMain.postDelayed(this, LOOK_AGAIN);
        }
    };
    private final View.OnAttachStateChangeListener mSeen = new View.OnAttachStateChangeListener() {
        @Override
        public void onViewAttachedToWindow(@NonNull View v) {
            mMain.removeCallbacks(mLook);
            mMain.postDelayed(mLook, LOOK_AGAIN);
        }

        @Override
        public void onViewDetachedFromWindow(@NonNull View v) {
            mMain.removeCallbacks(mLook);
        }
    };

    LoxyPageHead(Context c, @Nullable int[] color) {
        super(c);
        setPersistent(false);
        setSelectable(false);
        setLayoutResource(R.layout.loxy_page_head);
        mColor = color == null ? LoxyColors.BLUE : color;
        mDark = LoxyDesign.theme(c) != LoxyDesign.THEME_LIGHT;
    }

    /** The rows of Android's that pieces of it stand for. */
    List<String> keys() {
        return mKeys;
    }

    /** One line of the page's plan. */
    void add(String line) {
        int space = line.indexOf(' ');
        String kind = space < 0 ? line : line.substring(0, space);
        String[] p = (space < 0 ? "" : line.substring(space + 1)).split("\\|", -1);
        for (int i = 0; i < p.length; i++) p[i] = p[i].trim();
        switch (kind) {
            case "buz": mPieces.add(new Ice(p[0], p[1])); break;
            case "sayi": mPieces.add(new Number(p[0])); break;
            case "grafik": mPieces.add(new Chart(p[0])); break;
            case "yanyana": mPieces.add(p[0].startsWith("@") ? new Values(p[0], null) : new Values(null, p[0].split(";"))); break;
            case "dugmeler": mPieces.add(new Buttons(p[0].split(";"))); break;
            case "eylem": mPieces.add(new Action(ParcaDugme.Tur.BIRINCIL, p)); break;
            case "ikincil": mPieces.add(new Action(ParcaDugme.Tur.IKINCIL, p)); break;
            case DANGER: mPieces.add(new Action(ParcaDugme.Tur.YIKICI, p)); break;
            case "duzey": mPieces.add(new Light()); break;
            case "sutunlar": mPieces.add(new Volumes()); break;
            case "kip": mPieces.add(new Ringer()); break;
            default: Log.w(TAG, "unknown piece: " + line);
        }
    }

    // ------------------------------------------------------------------ showing it

    @Override
    public void onBindViewHolder(@NonNull PreferenceViewHolder holder) {
        // not super's: it would switch off everything in here with the row, which is never a button itself
        FrameLayout root = (FrameLayout) holder.itemView;
        Object before = root.getTag(R.id.loxy_row);
        if (before instanceof LoxyPageHead && before != this) ((LoxyPageHead) before).leave();
        if (mRoot != root) leave();
        root.setTag(R.id.loxy_row, this);
        root.setClickable(false);
        root.setFocusable(false);
        mRoot = root;
        root.removeOnAttachStateChangeListener(mSeen);
        root.addOnAttachStateChangeListener(mSeen);
        mShape = "";
        refresh();
    }

    private void leave() {
        if (mRoot == null) return;
        mMain.removeCallbacks(mLook);
        mRoot.removeOnAttachStateChangeListener(mSeen);
        mRoot.removeAllViews();
        mRoot = null;
        mTop = null;
    }

    /** Looks at the telephone again: values move where they stand, and only when a piece came or went it is made anew. */
    void refresh() {
        StringBuilder s = new StringBuilder();
        boolean any = false;
        for (Piece p : mPieces) {
            p.now = p.shape();
            any |= p.now != null;
            s.append(p.now).append('\n');
        }
        if (any != isVisible()) setVisible(any);
        if (mRoot == null || !any) return;
        boolean anew = !s.toString().equals(mShape);
        for (Piece p : mPieces) if (!anew && p.now != null && !p.follow()) anew = true;
        if (!anew) return;
        mShape = s.toString();
        LoxyColors.extraDark(LoxyDesign.theme(getContext()) == LoxyDesign.THEME_EXTRA_DARK);
        mTop = new ParcaSayfaUstu(getContext(), mDark).ara(38f);
        for (Piece p : mPieces) {
            if (p.now == null) continue;
            p.view = p.make(mTop);
            mTop.satir(0f, p.view);
        }
        mRoot.removeAllViews();
        mRoot.addView(mTop, new FrameLayout.LayoutParams(-1, -2));
    }

    private abstract static class Piece {
        @Nullable String now;
        View view;

        /** What it is made of now, without the values that move inside it; null = there is nothing to show. */
        @Nullable
        abstract String shape();

        abstract View make(ParcaSayfaUstu top);

        /** The values that moved since; false = it has to be made anew. */
        boolean follow() {
            return true;
        }
    }

    // ------------------------------------------------------------------ what the pieces ask

    @Nullable
    private Preference row(String key) {
        PreferenceGroup page = getParent();
        Preference p = page == null ? null : page.findPreference(key);
        return p != null && p.isVisible() ? p : null;
    }

    @Nullable
    private LoxySwitches switches() {
        Context c = getContext();
        while (mSwitches == null && c instanceof ContextWrapper) {
            if (c instanceof Activity) mSwitches = new LoxySwitches((Activity) c);
            c = ((ContextWrapper) c).getBaseContext();
        }
        return mSwitches;
    }

    @Nullable
    private LoxyPageFacts.Fact fact(String name) {
        return LoxyPageFacts.get(getContext(), name, this::refresh);
    }

    private static int symbol(String name) {
        try {
            return ParcaSembol.class.getField(name).getInt(null);
        } catch (ReflectiveOperationException e) {
            Log.w(TAG, "no symbol " + name);
            return ParcaSembol.AYARLAR;
        }
    }

    private static String percent(float v) {
        return "%" + Math.round(v * 100);
    }

    // ------------------------------------------------------------------ the pieces

    /** The page's subject in ice, and what the page does. */
    private final class Ice extends Piece {
        private final String mSymbol;
        private final String mWords;

        Ice(String symbol, String words) {
            mSymbol = symbol;
            mWords = words;
        }

        @Override
        String shape() {
            return mSymbol;
        }

        @Override
        View make(ParcaSayfaUstu top) {
            return top.buz(symbol(mSymbol), mColor, mWords);
        }
    }

    private final class Number extends Piece {
        private final String mFact;

        Number(String fact) {
            mFact = fact;
        }

        @Nullable
        @Override
        String shape() {
            LoxyPageFacts.Fact f = fact(mFact);
            return f == null || f.number == null ? null : f.unit + "|" + f.words;
        }

        @Override
        View make(ParcaSayfaUstu top) {
            LoxyPageFacts.Fact f = fact(mFact);
            return top.buyukSayi(null, f.number, f.unit, f.words);
        }

        @Override
        boolean follow() {
            LoxyPageFacts.Fact f = fact(mFact);
            TextView t = view.findViewById(ParcaSayfaUstu.SAYI);
            if (f == null || t == null) return false;
            if (!TextUtils.equals(t.getText(), f.number)) t.setText(f.number);
            return true;
        }
    }

    private final class Chart extends Piece {
        private final String mFact;

        Chart(String fact) {
            mFact = fact;
        }

        @Nullable
        @Override
        String shape() {
            LoxyPageFacts.Fact f = fact(mFact);
            return f == null || f.bars == null ? null : Arrays.toString(f.bars) + Arrays.toString(f.days);
        }

        @Override
        View make(ParcaSayfaUstu top) {
            LoxyPageFacts.Fact f = fact(mFact);
            ParcaGrafik g = new ParcaGrafik(getContext()).tur(ParcaGrafik.Tur.CUBUK).renk(LoxyColors.pick(mColor, mDark))
                    .birim("").veri(f.bars, f.days).one(f.bars.length - 1);
            return top.grafikSayfada("Son " + f.bars.length + " gün", f.chartWords, g, 196f);
        }
    }

    /** Up to four values side by side: what rows of the page tell now, or what the telephone itself does. */
    private final class Values extends Piece {
        @Nullable private final String mFact;
        private final List<String[]> mRows = new ArrayList<>();

        Values(@Nullable String fact, @Nullable String[] rows) {
            mFact = fact;
            for (int i = 0; rows != null && i < rows.length; i++) {
                String[] x = rows[i].trim().split(":");
                mRows.add(x);
                mKeys.add(x[0]);
            }
        }

        @Nullable
        private LoxyPageFacts.Fact known() {
            if (mFact != null) return fact(mFact);
            List<String> v = new ArrayList<>();
            for (String[] x : mRows) {
                Preference p = row(x[0]);
                CharSequence s = p == null ? null : p.getSummary();
                v.add(s == null ? null : s.toString().trim());
                v.add(x[1]);
            }
            return LoxyPageFacts.Fact.values(v.toArray(new String[0]));
        }

        @Nullable
        @Override
        String shape() {
            LoxyPageFacts.Fact f = known();
            return f == null || f.values == null ? null : Arrays.toString(f.values);
        }

        @Override
        View make(ParcaSayfaUstu top) {
            LoxyPageFacts.Fact f = known();
            return top.yanyana(f.values, f.names);
        }
    }

    /** Round buttons: switches of the telephone itself (!wifi) or rows of the page. */
    private final class Buttons extends Piece {
        private final List<String[]> mAll = new ArrayList<>();
        private final List<String[]> mShown = new ArrayList<>();

        Buttons(String[] all) {
            for (String s : all) {
                String[] x = s.trim().split(":");
                mAll.add(x);
                if (x[2].charAt(0) != '!') mKeys.add(x[2]);
            }
        }

        @Nullable
        private Boolean on(String[] x) {
            if (x[2].charAt(0) == '!') return switches() == null ? null : switches().isOn(x[2].substring(1));
            Preference p = row(x[2]);
            if (p instanceof TwoStatePreference) return ((TwoStatePreference) p).isChecked();
            if (p instanceof PrimarySwitchPreference) return ((PrimarySwitchPreference) p).isChecked();
            return null;
        }

        private boolean there(String[] x) {
            return x[2].charAt(0) == '!' ? on(x) != null : row(x[2]) != null;
        }

        /** What stands under the name: how it is, or what it is connected with; nothing for something to do. */
        @Nullable
        private String state(String[] x) {
            Boolean on = on(x);
            if (on == null) return null;
            String name = on && x[2].charAt(0) == '!' ? switches().name(x[2].substring(1)) : null;
            return name != null ? name : on ? "Açık" : "Kapalı";
        }

        @Nullable
        @Override
        String shape() {
            StringBuilder s = new StringBuilder();
            for (String[] x : mAll) if (there(x)) s.append(x[2]).append(on(x) == null ? "-" : "+");
            return s.length() == 0 ? null : s.toString();
        }

        @Override
        View make(ParcaSayfaUstu top) {
            mShown.clear();
            for (String[] x : mAll) if (there(x)) mShown.add(x);
            ParcaSayfaUstu.Dugme[] b = new ParcaSayfaUstu.Dugme[mShown.size()];
            for (int i = 0; i < b.length; i++) {
                String[] x = mShown.get(i);
                int[] color = x.length > 3 ? LoxyPagePlan.pair(x[3]) : null;
                b[i] = new ParcaSayfaUstu.Dugme(symbol(x[0]), color == null ? mColor : color, x[1], state(x),
                        Boolean.TRUE.equals(on(x)), (k, wanted) -> press(x, k, wanted), page(x));
            }
            return top.dugmeler(b);
        }

        @Override
        boolean follow() {
            ViewGroup line = (ViewGroup) view;
            for (int i = 0; i < mShown.size(); i++) {
                ViewGroup one = (ViewGroup) line.getChildAt(i);
                ParcaDenetimKontrolu k = (ParcaDenetimKontrolu) one.getChildAt(0);
                boolean on = Boolean.TRUE.equals(on(mShown.get(i)));
                if (k.acik() != on) k.acik(on);
                String state = state(mShown.get(i));
                TextView t = one.findViewById(ParcaSayfaUstu.DEGER);
                if (t == null || state == null || TextUtils.equals(t.getText(), state)) continue;
                t.setText(state);
                k.ayrinti(state);
            }
            return true;
        }

        private void press(String[] x, ParcaDenetimKontrolu k, boolean wanted) {
            if (x[2].charAt(0) == '!') {
                if (switches().set(x[2].substring(1), wanted)) {
                    k.acik(wanted);
                } else {
                    page(x).run();
                }
                return;
            }
            Preference p = row(x[2]);
            if (p == null) return;
            if (p instanceof PrimarySwitchPreference) {
                PrimarySwitchPreference s = (PrimarySwitchPreference) p;
                if (!s.isSwitchEnabled()) {
                    s.performClick();
                } else if (s.callChangeListener(wanted)) {
                    s.setChecked(wanted);
                    k.acik(wanted);
                }
                return;
            }
            p.performClick();
            if (p instanceof TwoStatePreference) k.acik(((TwoStatePreference) p).isChecked());
        }

        /** The page behind it, opened when it is held and when the switch is not the user's now. */
        @Nullable
        private Runnable page(String[] x) {
            switch (x[2]) {
                case "!wifi": return () -> open(NetworkProviderSettings.class);
                case "!mobil": return () -> open(MobileNetworkListFragment.class);
                case "!paylasim": return () -> open(TetherSettings.class);
                case "!konum": return () -> open(LocationSettings.class);
                default: return () -> {
                    Preference p = row(x[2]);
                    if (p != null && !(p instanceof TwoStatePreference)) p.performClick();
                };
            }
        }

        private void open(Class<?> page) {
            new SubSettingLauncher(getContext()).setDestination(page.getName())
                    .setSourceMetricsCategory(SettingsEnums.PAGE_UNKNOWN).setTitleRes(-1).launch();
        }
    }

    /** One thing to do with the page, as a row of Android's would do it. */
    private final class Action extends Piece {
        private final ParcaDugme.Tur mKind;
        private final String mName;
        private final String mKey;
        @Nullable private final String mWords;

        Action(ParcaDugme.Tur kind, String[] p) {
            mKind = kind;
            mName = p[0];
            mKey = p[1];
            mWords = p.length > 2 && !p[2].isEmpty() ? p[2] : null;
            mKeys.add(mKey);
        }

        @Nullable
        @Override
        String shape() {
            Preference p = row(mKey);
            return p == null ? null : mKey + p.isEnabled();
        }

        @Override
        View make(ParcaSayfaUstu top) {
            Preference p = row(mKey);
            return top.eylem(mKind, mName, mColor, mWords, p != null && p.isEnabled(), () -> {
                Preference now = row(mKey);
                if (now != null) now.performClick();
            });
        }
    }

    /** The light of the screen, as thick as in the panel. */
    private final class Light extends Piece implements ParcaSutunKaydirici.Dinleyici {
        @Nullable private ParcaSutunKaydirici mLevel;

        @Nullable
        @Override
        String shape() {
            return switches() == null || switches().light() == null ? null : "light";
        }

        @Override
        View make(ParcaSayfaUstu top) {
            float v = switches().light();
            mLevel = (ParcaSutunKaydirici) top.duzey(ParcaSembol.GUNES, mColor, "Parlaklık", v, this);
            return top.basliyla("Parlaklık", percent(v), mLevel, 68f);
        }

        @Override
        boolean follow() {
            Float v = switches().light();
            if (v == null || mLevel == null) return false;
            if (mLevel.tutuluyor()) return true;
            if (Math.abs(mLevel.seviye() - v) > .005f) mLevel.seviye(v);
            words(v);
            return true;
        }

        private void words(float v) {
            TextView t = view.findViewById(ParcaSayfaUstu.DEGER);
            if (t != null && !TextUtils.equals(t.getText(), percent(v))) t.setText(percent(v));
        }

        @Override
        public void degisti(ParcaSutunKaydirici k, float level) {
            if (switches().light(level, false)) words(level);
        }

        @Override
        public void bitti(ParcaSutunKaydirici k, float level) {
            switches().light(level, true);
        }
    }

    /** The four volumes side by side. */
    private final class Volumes extends Piece {
        private final AudioManager mAudio = getContext().getSystemService(AudioManager.class);
        private final ParcaSutunKaydirici[] mLevels = new ParcaSutunKaydirici[STREAMS.length];
        @Nullable private Ringtone mSample;
        private final Runnable mQuiet = () -> {
            if (mSample != null) mSample.stop();
            mSample = null;
        };

        @Override
        String shape() {
            return "volumes";
        }

        private float level(int stream) {
            int min = mAudio.getStreamMinVolume(stream);
            return (mAudio.getStreamVolume(stream) - min) / (float) Math.max(1, mAudio.getStreamMaxVolume(stream) - min);
        }

        private boolean set(int stream, float level) {
            int min = mAudio.getStreamMinVolume(stream);
            int v = min + Math.round(level * (mAudio.getStreamMaxVolume(stream) - min));
            if (v == mAudio.getStreamVolume(stream)) return true;
            try {
                mAudio.setStreamVolume(stream, v, 0);
                return true;
            } catch (SecurityException e) {
                // do not disturb keeps the bell
                return false;
            }
        }

        @Override
        View make(ParcaSayfaUstu top) {
            int[] symbols = {ParcaSembol.MUZIK, ParcaSembol.TELEFON, ParcaSembol.ZIL, ParcaSembol.ALARM};
            String[] names = {"Medya", "Zil", "Bildirim", "Alarm"};
            ParcaSayfaUstu.Ayar[] a = new ParcaSayfaUstu.Ayar[STREAMS.length];
            ParcaSutunKaydirici.Dinleyici[] l = new ParcaSutunKaydirici.Dinleyici[STREAMS.length];
            for (int i = 0; i < STREAMS.length; i++) {
                int stream = STREAMS[i];
                a[i] = new ParcaSayfaUstu.Ayar(symbols[i], mColor, names[i], level(stream), null);
                l[i] = new ParcaSutunKaydirici.Dinleyici() {
                    @Override
                    public void degisti(ParcaSutunKaydirici k, float level) {
                        set(stream, level);
                    }

                    @Override
                    public void bitti(ParcaSutunKaydirici k, float level) {
                        if (set(stream, level) && level > 0f) sample(stream);
                    }
                };
            }
            View v = top.sutunlar(mColor, 216f, l, a);
            for (int i = 0; i < STREAMS.length; i++) {
                mLevels[i] = (ParcaSutunKaydirici) ((ViewGroup) ((ViewGroup) v).getChildAt(i)).getChildAt(0);
            }
            return v;
        }

        @Override
        boolean follow() {
            for (int i = 0; i < STREAMS.length; i++) {
                // the finger's place lies between two steps of the telephone: it stays where it was let go
                int steps = mAudio.getStreamMaxVolume(STREAMS[i]) - mAudio.getStreamMinVolume(STREAMS[i]);
                if (Math.abs(mLevels[i].seviye() - level(STREAMS[i])) > .51f / Math.max(1, steps)) mLevels[i].seviye(level(STREAMS[i]));
            }
            return true;
        }

        /** How loud that is, with the sound the telephone really uses for it. */
        private void sample(int stream) {
            mMain.removeCallbacks(mQuiet);
            mQuiet.run();
            Uri sound = stream == AudioManager.STREAM_MUSIC
                    ? new Uri.Builder().scheme("android.resource").authority(getContext().getPackageName())
                            .appendPath(Integer.toString(R.raw.media_volume)).build()
                    : RingtoneManager.getActualDefaultRingtoneUri(getContext(), stream == AudioManager.STREAM_ALARM
                            ? RingtoneManager.TYPE_ALARM
                            : stream == AudioManager.STREAM_RING ? RingtoneManager.TYPE_RINGTONE : RingtoneManager.TYPE_NOTIFICATION);
            if (sound == null) return;
            mSample = RingtoneManager.getRingtone(getContext(), sound);
            if (mSample == null) return;
            mSample.setAudioAttributes(new AudioAttributes.Builder().setLegacyStreamType(stream).build());
            mSample.play();
            mMain.postDelayed(mQuiet, 2000);
        }
    }

    /** Sound, vibration or silence. */
    private final class Ringer extends Piece {
        private final AudioManager mAudio = getContext().getSystemService(AudioManager.class);
        private int mShown;

        private int now() {
            for (int i = 0; i < RINGER.length; i++) if (mAudio.getRingerModeInternal() == RINGER[i]) return i;
            return 0;
        }

        @Override
        String shape() {
            return "ringer";
        }

        @Override
        View make(ParcaSayfaUstu top) {
            mShown = now();
            return top.kipler(new int[] {ParcaSembol.ZIL, ParcaSembol.AKILLI_TELEFON, ParcaSembol.ZIL_KAPALI},
                    new String[] {"Sesli", "Titreşim", "Sessiz"}, mShown, mColor, i -> {
                        mShown = i;
                        mAudio.setRingerModeInternal(RINGER[i]);
                    });
        }

        @Override
        boolean follow() {
            return Objects.equals(mShown, now());
        }
    }
}
