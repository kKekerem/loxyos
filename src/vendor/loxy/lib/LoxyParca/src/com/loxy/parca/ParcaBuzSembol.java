/*
 * Copyright (C) 2027 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.loxy.parca;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;

import com.loxy.common.LoxyColors;
import com.loxy.common.LoxyTint;

/**
 * One of the system's symbols cut from ice (items 415 and 417): what a page is about, large, at its top.
 *
 * <p>A symbol has two layers ({@link ParcaSembol#katmanlar}); each is its own piece of ice. The one behind is thin and lets the
 * page through, the one in front holds the colour, frosts what lies behind it, is lit from the top, has milk along its edge
 * and the razor-thin line on it. The shadow is light that went through the colour. Everything is drawn once into a bitmap of
 * the view's size: nothing is blurred while the page scrolls.
 */
public final class ParcaBuzSembol extends View {
    /** Free room around the symbol for its light, as a share of the view. */
    private static final float PAY = 0.14f;

    private int mSembol = ParcaSembol.BILGI;
    private int[] mRenk = LoxyColors.BLUE;
    private boolean mKoyu;
    private Bitmap mResim;
    private final Paint mBoya = new Paint(Paint.FILTER_BITMAP_FLAG);

    public ParcaBuzSembol(Context c) {
        super(c);
    }

    public ParcaBuzSembol(Context c, AttributeSet a) {
        super(c, a);
    }

    public ParcaBuzSembol sembol(int id) {
        if (id != mSembol) {
            mSembol = id;
            mResim = null;
            invalidate();
        }
        return this;
    }

    public ParcaBuzSembol renk(int[] renk) {
        mRenk = renk;
        mResim = null;
        invalidate();
        return this;
    }

    public ParcaBuzSembol koyu(boolean koyu) {
        mKoyu = koyu;
        mResim = null;
        invalidate();
        return this;
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        mResim = null;
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        mResim = null;
    }

    @Override
    protected void onDraw(Canvas c) {
        int boy = Math.min(getWidth(), getHeight());
        if (boy <= 0) return;
        if (mResim == null) {
            mResim = resim(mSembol, boy, LoxyColors.pick(mRenk, mKoyu), mKoyu, getResources().getDisplayMetrics().density);
        }
        c.drawBitmap(mResim, (getWidth() - boy) / 2f, (getHeight() - boy) / 2f, mBoya);
    }

    /** The symbol of that colour as ice, in a square picture of [boy] pixels. */
    public static Bitmap resim(int id, int boy, int renk, boolean koyu, float d) {
        Bitmap b = Bitmap.createBitmap(boy, boy, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Path[] k = ParcaSembol.katmanlar(id, ParcaSembol.Agirlik.ORTA);
        Path tam = new Path(k[0]);
        tam.op(k[1], Path.Op.UNION);
        RectF kutu = new RectF();
        tam.computeBounds(kutu, true);
        float yer = boy * (1f - 2f * PAY);
        // the longer side fills the room; a slim symbol does not grow past a square one of the same weight
        float s = Math.min(yer / Math.max(kutu.width(), kutu.height()), yer / (float) Math.sqrt(kutu.width() * kutu.height()) * 1.04f);
        Matrix m = new Matrix();
        m.setTranslate(-kutu.centerX(), -kutu.centerY());
        m.postScale(s, s);
        m.postTranslate(boy / 2f, boy / 2f);
        Path on = new Path();
        Path arka = new Path();
        k[0].transform(m, on);
        k[1].transform(m, arka);
        tam.transform(m);
        tam.computeBounds(kutu, true);
        float u = boy / 100f;

        // light that went through the colour falls beside the symbol
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(LoxyTint.sunk(renk));
        p.setAlpha(koyu ? 150 : 92);
        p.setMaskFilter(new BlurMaskFilter(6.5f * u, BlurMaskFilter.Blur.NORMAL));
        c.save();
        c.translate(0f, 4f * u);
        c.drawPath(tam, p);
        c.restore();
        // the ice is clear: its own shadow does not shine through it
        Paint sil = new Paint(Paint.ANTI_ALIAS_FLAG);
        sil.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
        sil.setAlpha(koyu ? 150 : 205);
        c.drawPath(tam, sil);

        if (!arka.isEmpty()) {
            parca(c, arka, kutu, renk, koyu ? 0.50f : 0.44f, koyu ? 0.24f : 0.22f, koyu, u, d);
            // the front piece frosts the one behind it: its colour runs a little under the edge
            c.save();
            c.clipPath(on);
            Paint f = new Paint(Paint.ANTI_ALIAS_FLAG);
            f.setColor(renk);
            f.setAlpha(90);
            f.setMaskFilter(new BlurMaskFilter(2.6f * u, BlurMaskFilter.Blur.NORMAL));
            c.drawPath(arka, f);
            c.restore();
        }
        parca(c, on, kutu, renk, 1f, 0.90f, koyu, u, d);
        return b;
    }

    /** One piece: full at the top and thinner below, milk along its edge, the line on it. */
    private static void parca(Canvas c, Path yol, RectF kutu, int renk, float ust, float alt, boolean koyu, float u, float d) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        int acik = LoxyTint.lit(renk);
        int derin = LoxyTint.sunk(renk);
        p.setShader(new LinearGradient(kutu.left + kutu.width() * 0.3f, kutu.top, kutu.left + kutu.width() * 0.7f, kutu.bottom,
                new int[] {alfa(acik, ust), alfa(renk, (ust + alt) / 2f), alfa(derin, alt)}, new float[] {0f, 0.52f, 1f},
                Shader.TileMode.CLAMP));
        c.drawPath(yol, p);

        c.save();
        c.clipPath(yol);
        Paint ic = new Paint(Paint.ANTI_ALIAS_FLAG);
        ic.setStyle(Paint.Style.STROKE);
        ic.setStrokeWidth(3.4f * u);
        ic.setMaskFilter(new BlurMaskFilter(1.7f * u, BlurMaskFilter.Blur.NORMAL));
        int sut = LoxyTint.lit(LoxyTint.lit(acik));
        ic.setShader(new LinearGradient(0f, kutu.top, 0f, kutu.bottom,
                new int[] {alfa(sut, 0.85f), alfa(sut, 0.28f), alfa(sut, 0.50f)}, new float[] {0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        c.drawPath(yol, ic);
        // the line lies on the edge, half of the stroke is outside the clip
        Paint cizgi = new Paint(Paint.ANTI_ALIAS_FLAG);
        cizgi.setStyle(Paint.Style.STROKE);
        cizgi.setStrokeWidth(Math.max(1f, 0.55f * d) * 2f);
        cizgi.setShader(new LinearGradient(kutu.left, kutu.top, kutu.right, kutu.bottom,
                new int[] {0xF2FFFFFF, 0x4DFFFFFF, koyu ? 0x8CFFFFFF : 0xA6FFFFFF}, new float[] {0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        c.drawPath(yol, cizgi);
        c.restore();
    }

    private static int alfa(int renk, float a) {
        return (renk & 0x00FFFFFF) | (Math.round(255 * a) << 24);
    }
}
