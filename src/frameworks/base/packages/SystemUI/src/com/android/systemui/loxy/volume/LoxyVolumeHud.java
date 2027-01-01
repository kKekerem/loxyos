/*
 * Copyright (C) 2026 Loxy OS
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.systemui.loxy.volume;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Region;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemProperties;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.ViewTreeObserver;
import android.view.WindowManager;
import android.widget.FrameLayout;

import com.android.systemui.res.R;
import com.loxy.common.LoxyHaptics;
import com.loxy.common.LoxyKeys;
import com.loxy.common.LoxySpringValue;
import com.loxy.common.LoxySquircle;
import com.loxy.drawing.volume.VolumePainter;
import com.loxy.drawing.volume.VolumePlan;

/**
 * Item 209b (16 Dec): the volume indicator types of the Studio round "hud" v2 (B, C, D; A is the notch type that
 * already exists), chosen in Loxy UI > Ses paneli ve güç menüsü > Tür ve konum ({@link LoxyKeys#VOLUME_POSITION},
 * one setting together with the panel's places). User, 10 Dec: "ses panelinin türünü … her ne tasarladıysan hepsi
 * özelleştirilebilecek".
 *
 * <ul>
 *   <li>B {@link #CAPSULE}: a glass capsule out of the edge next to the volume rocker; left alone it slims to a
 *       sliver, then goes; past the top or the bottom it stretches like rubber and springs back.</li>
 *   <li>C {@link #DROP}: a drop of glass swelling out of the edge at the key.</li>
 *   <li>D {@link #STREAMS}: the capsule plus "…": media, ring, notification and alarm open side by side, each set by
 *       touch.</li>
 * </ul>
 * Made of the system glass (place "ses_paneli"; the opaque acrylic when the place has no glass), springs only. It
 * grows out of the real rocker (item 52 key places). A tap on B or C opens the full panel.
 */
public final class LoxyVolumeHud {
    private static final String TAG = "LoxyVolumeHud";
    public static final String CAPSULE = "kapsul";
    public static final String DROP = "damla";
    public static final String STREAMS = "sesler";
    private static final String GLASS_PLACE = "ses_paneli";

    // {stiffness, damping ratio}: the springs the Studio round was approved with (ParcaYay)
    private static final float[] LEVEL_SPRING = {900f, 0.85f};
    private static final float[] BOUNCY = spring(0.5f, 0.7f);
    private static final float[] SMOOTH = spring(0.5f, 1.0f);
    private static final float[] SLIM_SPRING = spring(0.5f, 0.9f);
    private static final float[] RUBBER = {420f, 0.42f};

    private static final long SLIM_MS = 1500L;
    private static final long HIDE_MS = 2600L;
    /** D opened: it stays while the user may still be choosing. */
    private static final long HIDE_OPEN_MS = 6000L;

    private static final int[] D_STREAMS = {AudioManager.STREAM_MUSIC, AudioManager.STREAM_RING,
            AudioManager.STREAM_NOTIFICATION, AudioManager.STREAM_ALARM};
    private static final String[] D_NAMES = {"Medya", "Zil", "Bildirim", "Alarm"};

    /** True for the HUD types (the keys show this indicator instead of the panel). */
    public static boolean isHud(String position) {
        return CAPSULE.equals(position) || DROP.equals(position) || STREAMS.equals(position);
    }

    private static LoxyVolumeHud sHud;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    /** When a tap on the indicator asked for the full panel (uptime); the next show request opens it. */
    private static volatile long sPanelAskedAt;
    private static final long PANEL_WINDOW_MS = 4000L;

    /** A volume key was pressed while a HUD type is chosen (the panel stays closed). Any thread. */
    public static void onKey(Context context, String type) {
        if (context == null) return;
        Context app = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        Runnable r = () -> {
            if (sHud == null) sHud = new LoxyVolumeHud(app);
            sHud.key(type);
        };
        if (Looper.myLooper() == Looper.getMainLooper()) r.run(); else MAIN.post(r);
    }

    /** True for a moment after a tap on the indicator asked for the full panel. */
    public static boolean panelAsked() {
        return android.os.SystemClock.uptimeMillis() - sPanelAskedAt < PANEL_WINDOW_MS;
    }

    private static float[] spring(float response, float damping) {
        float w = (float) (2.0 * Math.PI / response);
        return new float[] {w * w, damping};
    }

    private final Context mContext;
    private final WindowManager mWm;
    private final AudioManager mAm;
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private HudView mView;
    private String mType = CAPSULE;
    private int mStream = AudioManager.STREAM_MUSIC;
    /** The level shown (0..1) of mStream; -1 unknown. */
    private float mLevel = -1f;

    private LoxyVolumeHud(Context c) {
        mContext = c;
        mWm = c.getSystemService(WindowManager.class);
        mAm = c.getSystemService(AudioManager.class);
    }

    private void key(String type) {
        if (mWm == null || mAm == null) return;
        mType = type;
        int stream = mAm.isMusicActive() ? AudioManager.STREAM_MUSIC : AudioManager.STREAM_RING;
        float before = stream == mStream ? mLevel : -1f;
        mStream = stream;
        boolean fresh = ensureShown();
        if (mView == null) return;
        if (fresh || before < 0f) {
            mLevel = level(stream);
            mView.snapLevel(mLevel);
            before = mLevel;
        }
        mView.press();
        // the key changes the level right after the show request: compare a moment later
        final float was = before;
        mHandler.postDelayed(() -> {
            HudView v = mView;
            if (v == null) return;
            float now = level(mStream);
            if (Math.abs(now - was) > 0.001f) {
                mLevel = now;
                v.level(now, true);
            } else if (now >= 0.999f) {
                v.stretch(+1);
            } else if (now <= 0.001f) {
                v.stretch(-1);
            }
        }, 60L);
    }

    private float level(int stream) {
        try {
            if (mAm.isStreamMute(stream)) return 0f;
            int max = mAm.getStreamMaxVolume(stream);
            int min = mAm.getStreamMinVolume(stream);
            int v = mAm.getStreamVolume(stream);
            return Math.max(0f, Math.min(1f, (v - min) / (float) Math.max(1, max - min)));
        } catch (RuntimeException e) {
            return 0f;
        }
    }

    private void setLevel(int stream, float f) {
        try {
            int max = mAm.getStreamMaxVolume(stream);
            int min = mAm.getStreamMinVolume(stream);
            mAm.setStreamVolume(stream, min + Math.round(f * (max - min)), 0);
        } catch (RuntimeException e) {
            // DND / ringer policy: the system keeps its own level
            Log.w(TAG, "Unable to set stream " + stream, e);
        }
    }

    /** Adds the window when it is not on screen; true when it was just added. */
    private boolean ensureShown() {
        if (mView != null) return false;
        DisplayMetrics dm = mContext.getResources().getDisplayMetrics();
        int sw = dm.widthPixels;
        int sh = dm.heightPixels;
        float u = Math.min(sw, sh) / 393f;
        boolean portrait = mContext.getResources().getConfiguration().orientation
                != Configuration.ORIENTATION_LANDSCAPE;
        String defaults = SystemProperties.get(LoxyKeys.KEY_POS_PROP, "");
        float up = LoxyKeys.keyPos(mContext.getContentResolver(), "vol_up", defaults, 0.26f);
        float down = LoxyKeys.keyPos(mContext.getContentResolver(), "vol_down", defaults, 0.32f);
        float keyY = portrait ? (up + down) / 2f * sh : sh * 0.3f;
        int w = Math.round(330 * u);
        int h = Math.round(380 * u);
        int top = Math.max(0, Math.min(sh - h, Math.round(keyY - 180 * u)));
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(w, h,
                WindowManager.LayoutParams.TYPE_VOLUME_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.END;
        lp.x = 0;
        lp.y = top;
        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        lp.setFitInsetsTypes(0);
        lp.privateFlags |= WindowManager.LayoutParams.SYSTEM_FLAG_SHOW_FOR_ALL_USERS;
        lp.setTitle("LoxyVolumeHud");
        HudView v = new HudView(mContext, u, keyY - top);
        try {
            mWm.addView(v, lp);
        } catch (RuntimeException e) {
            Log.w(TAG, "Unable to show the volume indicator", e);
            return false;
        }
        mView = v;
        return true;
    }

    private void removeWindow(HudView v) {
        if (mView == v) mView = null;
        try {
            v.setGlass(false);
            mWm.removeView(v);
        } catch (RuntimeException e) {
            // already gone
        }
    }

    /** The full panel, asked for by a tap: it opens where the panel lives (the right edge). */
    private void openPanel() {
        sPanelAskedAt = android.os.SystemClock.uptimeMillis();
        try {
            mAm.adjustStreamVolume(mStream, AudioManager.ADJUST_SAME, AudioManager.FLAG_SHOW_UI);
        } catch (RuntimeException e) {
            Log.w(TAG, "Unable to open the volume panel", e);
        }
    }

    private final class HudView extends FrameLayout {
        private final float u;
        private final float mKeyY;
        private final View mGlass;
        private final View mMore;
        private final LoxySpringValue mLevelS;
        // not final: field-initialiser lambdas (mSlim, mInsets) read them; javac's definite assignment check
        /** 0 hidden .. 1 out. */
        private LoxySpringValue mShow;
        /** 1 full .. 0 slimmed to a sliver (left alone). */
        private LoxySpringValue mFull;
        /** Rubber past the ends: + up, − down. */
        private final LoxySpringValue mRubber;
        /** D: the other streams opened. */
        private final LoxySpringValue mOpen;
        /** D: the three other streams' levels (media is mLevelS). */
        private final LoxySpringValue[] mOther = new LoxySpringValue[4];
        private final VolumePainter mArt = new VolumePainter(this::picture);
        private final Typeface mFace = Typeface.create(
                Typeface.create(com.loxy.common.LoxyDesign.FONT_FAMILY, Typeface.NORMAL), 600, false);
        private final RectF mGlassRect = new RectF();
        private float mGlassRadius;
        private final RectF mMoreRect = new RectF();
        private boolean mMoreShown;
        private final RectF mR = new RectF();
        private final RectF mCol = new RectF();
        private final Paint mP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private boolean mGlassOn;
        private boolean mMoreGlass;
        private final android.util.SparseArray<Drawable> mIcons = new android.util.SparseArray<>();
        private final Runnable mSlim = () -> mFull.animateTo(0f);
        private final Runnable mHide = this::hide;

        private final ViewTreeObserver.OnComputeInternalInsetsListener mInsets = info -> {
            info.setTouchableInsets(ViewTreeObserver.InternalInsetsInfo.TOUCHABLE_INSETS_REGION);
            info.touchableRegion.setEmpty();
            if (mShow.value() < 0.3f) return;
            info.touchableRegion.set(Math.round(mGlassRect.left), Math.round(mGlassRect.top),
                    Math.round(Math.min(getWidth(), mGlassRect.right)), Math.round(mGlassRect.bottom));
            if (mMoreShown) {
                info.touchableRegion.op(Math.round(mMoreRect.left), Math.round(mMoreRect.top),
                        Math.round(mMoreRect.right), Math.round(mMoreRect.bottom), Region.Op.UNION);
            }
        };

        HudView(Context c, float unit, float keyY) {
            super(c);
            u = unit;
            mKeyY = keyY;
            setWillNotDraw(false);
            setClipChildren(false);
            mGlass = new View(c);
            mGlass.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline o) {
                    if (mGlassRect.width() < 1f || mGlassRect.height() < 1f) {
                        o.setRoundRect(0, 0, 1, 1, 0.5f);
                        o.setAlpha(0f);
                        return;
                    }
                    o.setRoundRect(Math.round(mGlassRect.left), Math.round(mGlassRect.top),
                            Math.round(mGlassRect.right), Math.round(mGlassRect.bottom), mGlassRadius);
                }
            });
            addView(mGlass, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
            mMore = new View(c);
            mMore.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline o) {
                    if (!mMoreShown || mMoreRect.width() < 1f) {
                        o.setRoundRect(0, 0, 1, 1, 0.5f);
                        o.setAlpha(0f);
                        return;
                    }
                    o.setRoundRect(Math.round(mMoreRect.left), Math.round(mMoreRect.top),
                            Math.round(mMoreRect.right), Math.round(mMoreRect.bottom), mMoreRect.width() / 2f);
                }
            });
            addView(mMore, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
            mLevelS = new LoxySpringValue(0f, LEVEL_SPRING, (v, vel, settled) -> update());
            mShow = new LoxySpringValue(0f, BOUNCY, (v, vel, settled) -> {
                update();
                if (settled && v < 0.01f) post(() -> removeWindow(this));
            });
            mFull = new LoxySpringValue(1f, SLIM_SPRING, (v, vel, settled) -> update());
            mRubber = new LoxySpringValue(0f, RUBBER, (v, vel, settled) -> update());
            mOpen = new LoxySpringValue(0f, BOUNCY, (v, vel, settled) -> update());
            for (int i = 0; i < mOther.length; i++) {
                mOther[i] = new LoxySpringValue(0f, LEVEL_SPRING, (v, vel, settled) -> invalidate());
            }
        }

        void setGlass(boolean on) {
            if (on == mGlassOn) return;
            mGlassOn = on;
            mGlass.setLoxyGlassPlace(on ? GLASS_PLACE : null);
            if (!on && mMoreGlass) {
                mMoreGlass = false;
                mMore.setLoxyGlassPlace(null);
            }
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            getViewTreeObserver().addOnComputeInternalInsetsListener(mInsets);
            setGlass(true);
        }

        @Override
        protected void onDetachedFromWindow() {
            getViewTreeObserver().removeOnComputeInternalInsetsListener(mInsets);
            mLevelS.stop();
            mShow.stop();
            mFull.stop();
            mRubber.stop();
            mOpen.stop();
            for (LoxySpringValue o : mOther) o.stop();
            removeCallbacks(mSlim);
            removeCallbacks(mHide);
            super.onDetachedFromWindow();
        }

        void snapLevel(float f) {
            mLevelS.snapTo(f);
            update();
        }

        void level(float f, boolean tick) {
            mLevelS.animateTo(f);
            if (tick) LoxyHaptics.tick(this);
        }

        /** One key press: out, full, timers again. */
        void press() {
            mShow.setSpring(BOUNCY);
            mShow.animateTo(1f);
            mFull.animateTo(1f);
            schedule();
        }

        /** Past the end ([dir] +1 top, -1 bottom): the indicator stretches that way and springs back. */
        void stretch(int dir) {
            LoxyHaptics.edge(this);
            mRubber.kick(dir * 9f);
            mRubber.animateTo(0f);
        }

        private void schedule() {
            removeCallbacks(mHide);
            removeCallbacks(mSlim);
            boolean open = mOpen.value() > 0.5f;
            if (!open && !DROP.equals(mType)) postDelayed(mSlim, SLIM_MS);
            postDelayed(mHide, open ? HIDE_OPEN_MS : HIDE_MS);
        }

        private void hide() {
            mOpen.animateTo(0f);
            mShow.setSpring(SMOOTH);
            mShow.animateTo(0f);
        }

        /** B and D: the capsule's frame (slims towards the edge when left alone; stretches past the ends). */
        private void capsule(RectF out) {
            VolumePlan.capsule(out, mShow.value(), mFull.value(), mRubber.value(), u, getWidth(), mKeyY);
        }

        private void update() {
            float g = mShow.value();
            switch (mType) {
                case DROP:
                    VolumePlan.drop(mGlassRect, g, mRubber.value(), u, getWidth(), mKeyY);
                    mGlassRadius = mGlassRect.width() / 2f;
                    mMoreShown = false;
                    break;
                case STREAMS:
                    capsule(mR);
                    VolumePlan.card(mGlassRect, mR, mOpen.value(), u);
                    mGlassRadius = VolumePlan.cardRadius(mGlassRect, mOpen.value(), u);
                    VolumePlan.more(mMoreRect, mR, g, mOpen.value(), mFull.value(), u);
                    mMoreShown = !mMoreRect.isEmpty();
                    break;
                default:
                    capsule(mGlassRect);
                    mGlassRadius = mGlassRect.width() / 2f;
                    mMoreShown = false;
                    break;
            }
            if (g < 0.01f) mGlassRect.setEmpty();
            // the "…" glass only while it is shown (a state change, not every frame)
            boolean more = mGlassOn && mMoreShown;
            if (more != mMoreGlass) {
                mMoreGlass = more;
                mMore.setLoxyGlassPlace(more ? GLASS_PLACE : null);
            }
            mGlass.invalidateOutline();
            mMore.invalidateOutline();
            invalidate();
        }

        @Override
        protected void dispatchDraw(Canvas c) {
            float g = Math.max(0f, Math.min(1f, mShow.value()));
            if (g >= 0.01f && !mGlassRect.isEmpty()
                    && !com.android.internal.loxy.LoxyMaterial.Surface.isGlass(getContext(), GLASS_PLACE)) {
                // the place has no glass (Loxy UI > Malzemeler): the opaque acrylic, never nothing
                boolean night = (getResources().getConfiguration().uiMode
                        & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
                mP.setColor(night ? 0xF0242427 : 0xF0F2F2F7);
                LoxySquircle.draw(c, mGlassRect, mGlassRadius, mP);
                if (mMoreShown) LoxySquircle.draw(c, mMoreRect, mMoreRect.width() / 2f, mP);
            }
            super.dispatchDraw(c);
            if (g < 0.01f || mGlassRect.isEmpty()) return;
            // 336.3: the glass is light with the theme, so what stands on it turns dark
            mArt.light = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                    != Configuration.UI_MODE_NIGHT_YES;
            float lvl = Math.max(0f, Math.min(1f, mLevelS.value()));
            float open = Math.min(1f, Math.max(0f, mOpen.value()));
            if (DROP.equals(mType)) {
                mArt.drop(c, mGlassRect, u, getWidth(), lvl, mStream, mShow.value());
            } else if (!STREAMS.equals(mType) || open < 0.02f) {
                mArt.level(c, mGlassRect, u, lvl, mStream, mFull.value(), 1f, true);
                if (mMoreShown) mArt.more(c, mMoreRect, mMoreRect.width() / (40f * u));
            } else {
                for (int k = 0; k < D_STREAMS.length; k++) {
                    VolumePlan.column(mCol, mGlassRect, k, D_STREAMS.length, u);
                    int stream = D_STREAMS[k];
                    mArt.stream(c, mCol, u, stream == mStream ? lvl : mOther[k].value(), stream, D_NAMES[k], mFace, open);
                }
            }
        }

        /** The system's picture of a stream: 0 silent, 1 low, 2 loud. */
        private void picture(Canvas c, int stream, int step, RectF r, int color) {
            int id;
            switch (stream) {
                case AudioManager.STREAM_RING:
                case AudioManager.STREAM_NOTIFICATION:
                    if (step > 0) {
                        id = R.drawable.ic_volume_ringer;
                    } else {
                        id = mAm.getRingerMode() == AudioManager.RINGER_MODE_VIBRATE
                                ? R.drawable.ic_volume_ringer_vibrate : R.drawable.ic_volume_ringer_mute;
                    }
                    break;
                case AudioManager.STREAM_ALARM:
                    id = step > 0 ? R.drawable.ic_volume_alarm : R.drawable.ic_volume_alarm_mute;
                    break;
                default:
                    id = step == 0 ? R.drawable.ic_volume_media_mute
                            : step == 1 ? R.drawable.ic_volume_media_low : R.drawable.ic_volume_media;
                    break;
            }
            Drawable d = mIcons.get(id);
            if (d == null) {
                // own copy: tinting the shared state would recolour the panel's icons too
                d = getContext().getDrawable(id).mutate();
                mIcons.put(id, d);
            }
            d.setBounds(Math.round(r.left), Math.round(r.top), Math.round(r.right), Math.round(r.bottom));
            d.setTint(color | 0xFF000000);
            d.setAlpha(color >>> 24);
            d.draw(c);
        }

        private void openStreams() {
            for (int k = 0; k < 4; k++) mOther[k].snapTo(LoxyVolumeHud.this.level(D_STREAMS[k]));
            removeCallbacks(mHide);
            removeCallbacks(mSlim);
            mFull.animateTo(1f);
            mOpen.animateTo(1f);
            LoxyHaptics.tick(this);
            postDelayed(mHide, HIDE_OPEN_MS);
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            if (mShow.value() < 0.5f) return false;
            int act = e.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) {
                removeCallbacks(mHide);
                removeCallbacks(mSlim);
                return true;
            }
            if (act == MotionEvent.ACTION_CANCEL) {
                schedule();
                return true;
            }
            if (act != MotionEvent.ACTION_UP && act != MotionEvent.ACTION_MOVE) return true;
            float x = e.getX();
            float y = e.getY();
            float slop = 8 * u;
            boolean inGlass = x > mGlassRect.left - slop && x < mGlassRect.right + slop
                    && y > mGlassRect.top - slop && y < mGlassRect.bottom + slop;
            if (!STREAMS.equals(mType)) {
                if (act == MotionEvent.ACTION_UP && inGlass) {
                    // B, C: the full panel
                    hide();
                    openPanel();
                } else if (act == MotionEvent.ACTION_UP) {
                    schedule();
                }
                return true;
            }
            if (mOpen.value() < 0.5f) {
                boolean inMore = mMoreShown && x > mMoreRect.left - slop && x < mMoreRect.right + slop
                        && y > mMoreRect.top - slop && y < mMoreRect.bottom + slop;
                if (act == MotionEvent.ACTION_UP && (inMore || inGlass)) {
                    openStreams();
                } else if (act == MotionEvent.ACTION_UP) {
                    schedule();
                }
                return true;
            }
            RectF r = mGlassRect;
            if (!r.contains(x, y)) {
                if (act == MotionEvent.ACTION_UP) {
                    mOpen.animateTo(0f);
                    schedule();
                }
                return true;
            }
            int k = (int) ((x - r.left) / (r.width() / 4f));
            if (k < 0 || k > 3) return true;
            VolumePlan.column(mCol, r, k, 4, u);
            float v = Math.max(0f, Math.min(1f, (mCol.bottom - y) / mCol.height()));
            int stream = D_STREAMS[k];
            setLevel(stream, v);
            float real = LoxyVolumeHud.this.level(stream);
            if (stream == mStream) {
                mLevel = real;
                mLevelS.animateTo(real);
            } else {
                mOther[k].animateTo(real);
            }
            if (act == MotionEvent.ACTION_UP) {
                LoxyHaptics.tick(this);
                removeCallbacks(mHide);
                postDelayed(mHide, HIDE_OPEN_MS);
            }
            invalidate();
            return true;
        }
    }
}
