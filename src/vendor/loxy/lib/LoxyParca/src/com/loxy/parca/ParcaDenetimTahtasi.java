/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.loxy.parca;

import android.content.Context;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;

import com.loxy.common.LoxySpringValue;
import com.loxy.common.LoxySquircle;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The Control Center's board (item 340.4, after the approved Studio round "denetim"): every control in square cells, a
 * part covers one or more of them ({@link ParcaTahta}). A part that is added, taken away or changes its size makes the
 * others glide to their new places.
 *
 * <p>Over other windows the board has ONE glass under all of its parts, however many there are ({@link #tekCam}): a
 * window has room for twelve glass layers, and one layer reads and blurs what lies behind it once instead of twenty
 * times. The glass follows the parts every frame: pressed, pulled, moved, faded.
 */
public class ParcaDenetimTahtasi extends ViewGroup {

    /** A part on the board. The same key keeps the same part. */
    public static final class Oge {
        public final Object anahtar;
        public final View gorunum;
        final int en;
        final int boy;
        final boolean sag;

        /**
         * @param en cells it is wide
         * @param boy cells it is high
         * @param sag it looks for its place from the right side
         */
        public Oge(Object anahtar, View gorunum, int en, int boy, boolean sag) {
            this.anahtar = anahtar;
            this.gorunum = gorunum;
            this.en = en;
            this.boy = boy;
            this.sag = sag;
        }
    }

    /** Where a part is while the panel opens. */
    public interface Durus {
        /** Asked before every frame: whether the panel is on its way (false: everything is at rest). */
        boolean yolda();

        /** The part's place at rest on the board (px) → [p]: move x, move y, scale about its middle, strength. */
        void ver(float x, float y, float en, float boy, float[] p);

        /**
         * How strong the whole board is, for its glass only: a host that fades the board as one picture fades its
         * drawing, but the glass lies outside of that picture.
         */
        default float cam() {
            return 1f;
        }
    }

    /** What the board keeps about a part. */
    private static final class Yer extends LayoutParams {
        Oge oge;
        boolean yerlesti;
        /** The way it still has to glide to its new place. */
        float yolX;
        float yolY;
        LoxySpringValue yol;
        /** 0 not there, 1 there: a new part grows in. */
        LoxySpringValue var;
        float x;
        float y;
        float olcek = 1f;
        float guc = 1f;

        Yer(Oge o) {
            super(WRAP_CONTENT, WRAP_CONTENT);
            oge = o;
        }
    }

    private static final String TAG = "ParcaDenetimTahtasi";
    /** LoxyMaterial.PIECE_FLOATS: scale centre x, y; move x, y; scale; opacity. */
    private static final int SAYI = 6;
    private static final Method DAMGA = damga();

    private final float d;
    private final View mCam;
    private final float[] mDurusSonuc = new float[4];
    private final RectF mR = new RectF();
    private List<Oge> mOgeler = Collections.emptyList();
    private ParcaTahta mTahta;
    private int mIstenen = 4;
    private int mSutun = 4;
    private float mHucre;
    private float mAra;
    private float mKoseOrani = 0.5f;
    private boolean mKoyu = true;
    private boolean mTekCam;
    private boolean mCamli = true;
    private String mCamYeri = "denetim_merkezi";
    private boolean mCamKuruldu;
    private boolean mCamGorunuyor;
    private Durus mDurus;
    private boolean mYolda;
    private int mEnCok;
    private ViewTreeObserver mIzlenen;
    private final ViewTreeObserver.OnPreDrawListener mCizimden = () -> {
        boolean yolda = mDurus != null && mDurus.yolda();
        if (yolda || mYolda) {
            mYolda = yolda;
            for (Oge o : mOgeler) yerlestir(o.gorunum);
        }
        camiGonder();
        return true;
    };

    /** The glass shapes by size: the system keeps a shape by its path object. */
    private final Map<Long, Integer> mBicimSira = new HashMap<>();
    private Path[] mBicimler = new Path[0];
    private float mBicimKose = -1f;
    private int[] mHangi = new int[0];
    private float[] mSayilar = new float[0];

    public ParcaDenetimTahtasi(Context c) {
        super(c);
        d = getResources().getDisplayMetrics().density;
        setClipChildren(false);
        setClipToPadding(false);
        mCam = new View(c);
        mCam.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        mCam.setVisibility(GONE);
        addView(mCam, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    }

    // ------------------------------------------------------------------ API

    /** Columns of cells (2..6); where the screen is wide enough up to [enCok] of them. */
    public void sutun(int n, int enCok) {
        int s = Math.max(2, Math.min(6, n));
        if (s == mIstenen && enCok == mEnCok) return;
        mIstenen = s;
        mEnCok = enCok;
        requestLayout();
    }

    /** Corner as a share of a cell: 0.5 circles and capsules, less is softer square. */
    public void koseOrani(float o) {
        if (o == mKoseOrani) return;
        mKoseOrani = o;
        requestLayout();
    }

    /** Whether what lies behind the board is dark. */
    public void zemin(boolean koyu) {
        if (koyu == mKoyu) return;
        mKoyu = koyu;
        zeminleriSoyle();
    }

    /**
     * One glass for the whole board: the window shows what lies behind it. [acik] false: every part has its own glass
     * (inside an app's own window).
     */
    public void tekCam(boolean acik) {
        if (acik == mTekCam) return;
        mTekCam = acik;
        camiKur();
    }

    /** Whether the controls are glass at all (the user's choice for the place in Loxy UI). */
    public void camli(boolean acik) {
        if (acik == mCamli) return;
        mCamli = acik;
        camiKur();
    }

    /** How the parts come with the panel; null: they are always at rest. */
    public void durus(Durus v) {
        if (v == mDurus) return;
        mDurus = v;
        mYolda = true;
        invalidate();
    }

    /**
     * A part in a picture of the board, away from it: whoever draws the picture draws the glass under the part too.
     *
     * @param kose the corner of the board's parts, px of the part
     */
    public static void resimde(View parca, float kose, boolean koyu) {
        TahtaParcasi.Govde b = govde(parca);
        if (b != null) b.ayarla(TahtaParcasi.Zemin.CAMDA, kose, koyu);
    }

    /** What lies on the board, in the order in which the parts take their places. */
    public void ogeler(List<Oge> yeni) {
        Set<View> kalan = new HashSet<>();
        for (Oge o : yeni) kalan.add(o.gorunum);
        for (int i = getChildCount() - 1; i >= 0; i--) {
            View g = getChildAt(i);
            if (g == mCam || kalan.contains(g)) continue;
            Yer y = (Yer) g.getLayoutParams();
            if (y.yol != null) y.yol.stop();
            if (y.var != null) y.var.stop();
            removeViewAt(i);
        }
        boolean ilk = !isLaidOut() || mOgeler.isEmpty();
        boolean ayni = yeni.size() == mOgeler.size();
        for (int i = 0; i < yeni.size(); i++) {
            Oge o = yeni.get(i);
            if (ayni) {
                Oge e = mOgeler.get(i);
                ayni = e.gorunum == o.gorunum && e.en == o.en && e.boy == o.boy && e.sag == o.sag;
            }
            if (o.gorunum.getParent() == this) {
                ((Yer) o.gorunum.getLayoutParams()).oge = o;
                continue;
            }
            Yer y = new Yer(o);
            if (!ilk) {
                y.var = new LoxySpringValue(0f, ParcaYay.uygun(getContext(), ParcaYay.APPLE_BOUNCY),
                        (v, h, s) -> yerlestir(o.gorunum));
            }
            soyle(o.gorunum);
            addView(o.gorunum, y);
            if (y.var != null) y.var.animateTo(1f);
        }
        mOgeler = new ArrayList<>(yeni);
        if (!ayni) {
            mTahta = null;
            requestLayout();
        }
    }

    // ------------------------------------------------------------------ places

    private ParcaTahta tahta() {
        if (mTahta != null) return mTahta;
        int n = mOgeler.size();
        int[] en = new int[n];
        int[] boy = new int[n];
        boolean[] sag = new boolean[n];
        for (int i = 0; i < n; i++) {
            en[i] = mOgeler.get(i).en;
            boy[i] = mOgeler.get(i).boy;
            sag[i] = mOgeler.get(i).sag;
        }
        mTahta = new ParcaTahta(en, boy, sag, mSutun);
        return mTahta;
    }

    /** Length of [n] cells with the gaps between them, px. */
    private int uzunluk(int n) {
        return Math.round(n * mHucre + (n - 1) * mAra);
    }

    /** Start of the cell [i], px. */
    private int bas(int i) {
        return Math.round(i * (mHucre + mAra));
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int s = mIstenen;
        if (mEnCok > s && MeasureSpec.getMode(wSpec) != MeasureSpec.UNSPECIFIED) {
            float adim = (ParcaTahta.HUCRE + ParcaTahta.ARA) * d;
            s = Math.max(s, Math.min(mEnCok, (int) ((MeasureSpec.getSize(wSpec) + ParcaTahta.ARA * d) / adim)));
        }
        if (s != mSutun) {
            mSutun = s;
            mTahta = null;
        }
        float tam = (mSutun * ParcaTahta.HUCRE + (mSutun - 1) * ParcaTahta.ARA) * d;
        float w = MeasureSpec.getMode(wSpec) == MeasureSpec.UNSPECIFIED ? tam
                : Math.min(tam, MeasureSpec.getSize(wSpec));
        // on a narrow screen or with more columns cells and gaps shrink together
        float k = w / tam;
        mHucre = ParcaTahta.HUCRE * d * k;
        mAra = ParcaTahta.ARA * d * k;
        int satir = tahta().satirSayisi();
        for (Oge o : mOgeler) {
            o.gorunum.measure(MeasureSpec.makeMeasureSpec(uzunluk(Math.min(o.en, mSutun)), MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(uzunluk(o.boy), MeasureSpec.EXACTLY));
        }
        int gen = MeasureSpec.getMode(wSpec) == MeasureSpec.EXACTLY ? MeasureSpec.getSize(wSpec) : Math.round(w);
        int yuk = satir == 0 ? 0 : uzunluk(satir);
        mCam.measure(MeasureSpec.makeMeasureSpec(gen + 2 * tasma(), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(yuk + 2 * tasma(), MeasureSpec.EXACTLY));
        setMeasuredDimension(gen, yuk);
    }

    /** Room around the board for a part that is pressed or pulled, px: the glass is a picture of this size. */
    private int tasma() {
        return Math.round(16 * d);
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        ParcaTahta yer = tahta();
        int sol = (r - l - uzunluk(mSutun)) / 2;
        boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
        for (int i = 0; i < mOgeler.size(); i++) {
            View g = mOgeler.get(i).gorunum;
            Yer y = (Yer) g.getLayoutParams();
            int x = sol + bas(yer.sutun(i));
            if (rtl) x = r - l - x - g.getMeasuredWidth();
            int ust = bas(yer.satir(i));
            if (y.yerlesti && (g.getLeft() != x || g.getTop() != ust)) {
                kay(g, y, g.getLeft() + kalanX(y) - x, g.getTop() + kalanY(y) - ust);
            }
            y.yerlesti = true;
            g.layout(x, ust, x + g.getMeasuredWidth(), ust + g.getMeasuredHeight());
        }
        int p = tasma();
        mCam.layout(-p, -p, r - l + p, b - t + p);
        zeminleriSoyle();
        for (Oge o : mOgeler) yerlestir(o.gorunum);
    }

    private static float kalanX(Yer y) {
        return y.yol == null ? 0f : y.yolX * y.yol.value();
    }

    private static float kalanY(Yer y) {
        return y.yol == null ? 0f : y.yolY * y.yol.value();
    }

    /** Lets a part glide from ([x], [y]) away from its new place to it. */
    private void kay(View g, Yer y, float x, float yy) {
        y.yolX = x;
        y.yolY = yy;
        if (y.yol == null) {
            y.yol = new LoxySpringValue(1f, ParcaYay.uygun(getContext(), ParcaYay.APPLE_SNAPPY),
                    (v, h, s) -> yerlestir(g));
        }
        y.yol.snapTo(1f);
        y.yol.animateTo(0f);
    }

    /** Puts a part where the gliding, the opening, the press and the pull have it now. */
    void yerlestir(View g) {
        if (!(g.getLayoutParams() instanceof Yer)) return;
        Yer y = (Yer) g.getLayoutParams();
        TahtaParcasi.Govde govde = govde(g);
        float x = kalanX(y);
        float yy = kalanY(y);
        float olcek = 1f;
        float guc = 1f;
        if (y.var != null) {
            float v = y.var.value();
            olcek = 0.6f + 0.4f * v;
            guc = Math.max(0f, Math.min(1f, 2f * v));
        }
        if (mYolda && mDurus != null) {
            mDurusSonuc[0] = 0f;
            mDurusSonuc[1] = 0f;
            mDurusSonuc[2] = 1f;
            mDurusSonuc[3] = 1f;
            mDurus.ver(g.getLeft(), g.getTop(), g.getWidth(), g.getHeight(), mDurusSonuc);
            x += mDurusSonuc[0];
            yy += mDurusSonuc[1];
            olcek *= mDurusSonuc[2];
            guc *= mDurusSonuc[3];
        }
        if (govde != null) {
            x += govde.kaymaX;
            yy += govde.kaymaY;
            olcek *= govde.olcek;
        }
        y.x = x;
        y.y = yy;
        y.olcek = olcek;
        y.guc = guc;
        g.setTranslationX(x);
        g.setTranslationY(yy);
        g.setScaleX(olcek);
        g.setScaleY(olcek);
        g.setAlpha(guc);
    }

    private static TahtaParcasi.Govde govde(View g) {
        return g instanceof TahtaParcasi ? ((TahtaParcasi) g).tahtaGovdesi() : null;
    }

    // ------------------------------------------------------------------ the one glass

    private static Method damga() {
        try {
            return View.class.getMethod("setLoxyGlassStamps", Path[].class, int[].class, float[].class);
        } catch (Throwable t) {
            return null;
        }
    }

    private boolean damgala(Path[] bicim, int[] hangi, float[] sayi) {
        if (DAMGA == null) return false;
        try {
            return (Boolean) DAMGA.invoke(mCam, bicim, hangi, sayi);
        } catch (Throwable t) {
            Log.w(TAG, "setLoxyGlassStamps: " + t);
            return false;
        }
    }

    private boolean camIstenir() {
        return mTekCam && mCamli && DAMGA != null;
    }

    /** What the parts lie on. */
    private TahtaParcasi.Zemin zemin() {
        if (!mCamli) return TahtaParcasi.Zemin.MAT;
        if (!mTekCam) return TahtaParcasi.Zemin.KENDI;
        if (DAMGA == null) return TahtaParcasi.Zemin.MAT;
        return mCamGorunuyor ? TahtaParcasi.Zemin.CAMDA : TahtaParcasi.Zemin.BEKLIYOR;
    }

    private void soyle(View g) {
        TahtaParcasi.Govde b = govde(g);
        if (b != null) b.ayarla(zemin(), mHucre * mKoseOrani, mKoyu);
    }

    private void zeminleriSoyle() {
        for (Oge o : mOgeler) soyle(o.gorunum);
    }

    private void camiKur() {
        boolean ist = camIstenir() && isAttachedToWindow();
        if (ist != mCamKuruldu) {
            mCamKuruldu = ist;
            mCamGorunuyor = false;
            if (ist) {
                // the shapes first: without them the whole board would be glass for a frame
                damgala(mBicimler, null, null);
                SistemCam.yer(mCam, mCamYeri);
                mCam.setVisibility(VISIBLE);
            } else {
                mCam.setVisibility(GONE);
                SistemCam.yer(mCam, null);
            }
        }
        zeminleriSoyle();
        invalidate();
    }

    private void birakIzleme() {
        if (mIzlenen != null && mIzlenen.isAlive()) mIzlenen.removeOnPreDrawListener(mCizimden);
        else getViewTreeObserver().removeOnPreDrawListener(mCizimden);
        mIzlenen = null;
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        mIzlenen = getViewTreeObserver();
        mIzlenen.addOnPreDrawListener(mCizimden);
        mYolda = true;
        camiKur();
    }

    @Override
    protected void onDetachedFromWindow() {
        birakIzleme();
        if (mCamKuruldu) {
            mCamKuruldu = false;
            mCamGorunuyor = false;
            mCam.setVisibility(GONE);
            SistemCam.yer(mCam, null);
        }
        super.onDetachedFromWindow();
    }

    /** The glass shape of a part of this size, made once. */
    private int bicim(int w, int h, float kose) {
        if (kose != mBicimKose) {
            mBicimKose = kose;
            mBicimSira.clear();
            mBicimler = new Path[0];
        }
        long k = ((long) w << 32) | h;
        Integer i = mBicimSira.get(k);
        if (i != null) return i;
        Path p = new Path();
        mR.set(-w / 2f, -h / 2f, w / 2f, h / 2f);
        LoxySquircle.addRect(p, mR, Math.min(kose, Math.min(w, h) / 2f), LoxySquircle.N_CARD);
        // a new array: the glass takes the same array for the same shapes
        Path[] hepsi = java.util.Arrays.copyOf(mBicimler, mBicimler.length + 1);
        hepsi[mBicimler.length] = p;
        mBicimler = hepsi;
        mBicimSira.put(k, mBicimler.length - 1);
        return mBicimler.length - 1;
    }

    /** Every piece of glass where its part is in this frame. */
    private void camiGonder() {
        if (!mCamKuruldu || mOgeler.isEmpty() || getWidth() == 0) return;
        int n = mOgeler.size();
        if (mHangi.length != n) {
            mHangi = new int[n];
            mSayilar = new float[n * SAYI];
        }
        int pay = tasma();
        float kose = mHucre * mKoseOrani;
        float cam = mYolda && mDurus != null ? mDurus.cam() : 1f;
        for (int i = 0; i < n; i++) {
            View g = mOgeler.get(i).gorunum;
            Yer y = (Yer) g.getLayoutParams();
            int o = i * SAYI;
            if (g.getWidth() == 0) {
                mSayilar[o + 5] = 0f;
                continue;
            }
            mHangi[i] = bicim(g.getWidth(), g.getHeight(), kose);
            mSayilar[o] = 0f;
            mSayilar[o + 1] = 0f;
            mSayilar[o + 2] = pay + g.getLeft() + g.getWidth() / 2f + y.x;
            mSayilar[o + 3] = pay + g.getTop() + g.getHeight() / 2f + y.y;
            mSayilar[o + 4] = y.olcek;
            mSayilar[o + 5] = g.getVisibility() == VISIBLE ? y.guc * cam : 0f;
        }
        boolean var = damgala(mBicimler, mHangi, mSayilar);
        if (var != mCamGorunuyor) {
            mCamGorunuyor = var;
            zeminleriSoyle();
        }
    }

    @Override
    protected boolean checkLayoutParams(LayoutParams p) {
        return p != null;
    }

    @Override
    public boolean shouldDelayChildPressedState() {
        return false;
    }
}
