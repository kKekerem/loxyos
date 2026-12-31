/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.loxy;

import static com.android.launcher3.util.Executors.MAIN_EXECUTOR;
import static com.android.launcher3.util.Executors.UI_HELPER_EXECUTOR;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.SearchManager;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.database.Cursor;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.provider.ContactsContract;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsAnimation;
import android.view.inputmethod.InputMethodManager;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.launcher3.AbstractFloatingView;
import com.android.launcher3.BubbleTextView;
import com.android.launcher3.DeviceProfile;
import com.android.launcher3.Insettable;
import com.android.launcher3.Launcher;
import com.android.launcher3.R;
import com.android.launcher3.model.data.AppInfo;
import com.android.launcher3.views.BaseDragLayer;
import com.loxy.common.LoxyDesign;
import com.loxy.common.LoxyHarf;
import com.loxy.common.LoxySpringValue;
import com.loxy.common.LoxySquircle;
import com.loxy.parca.ParcaAramaAlani;
import com.loxy.parca.ParcaSatir;
import com.loxy.parca.ParcaSembol;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Loxy home search: pulled down from anywhere on the home screen, {@link LoxySearchCard} comes with the finger. Before
 * anything is typed it has the apps the launcher expects now; then apps, sums and units, settings pages, contacts and,
 * at the end, the same words in the browser and the app store.
 */
public class LoxySearchSheet extends AbstractFloatingView implements Insettable {

    private static final String TAG = "LoxySearchSheet";
    private static final int MAX_APPS = 8;
    private static final int MAX_SETTINGS = 5;
    private static final int MAX_CONTACTS = 6;
    private static final int REQUEST_CONTACTS = 0x10C5;
    private static final float SCRIM_MAX_ALPHA = 0.16f;
    /** From the sides of the screen and from the status bar to the card, dp. */
    private static final float MARGIN = 8f;

    /** Settings pages offered as results; labels come (localised) from the Settings app. */
    private static final String[] SETTINGS_ACTIONS = {
            Settings.ACTION_WIFI_SETTINGS,
            Settings.ACTION_BLUETOOTH_SETTINGS,
            Settings.ACTION_WIRELESS_SETTINGS,
            Settings.ACTION_DISPLAY_SETTINGS,
            Settings.ACTION_SOUND_SETTINGS,
            "android.intent.action.POWER_USAGE_SUMMARY",
            Settings.ACTION_APPLICATION_SETTINGS,
            Settings.ACTION_INTERNAL_STORAGE_SETTINGS,
            Settings.ACTION_LOCATION_SOURCE_SETTINGS,
            Settings.ACTION_SECURITY_SETTINGS,
            Settings.ACTION_PRIVACY_SETTINGS,
            Settings.ACTION_ACCESSIBILITY_SETTINGS,
            Settings.ACTION_DATE_SETTINGS,
            Settings.ACTION_LOCALE_SETTINGS,
            Settings.ACTION_NIGHT_DISPLAY_SETTINGS,
            Settings.ACTION_DATA_USAGE_SETTINGS,
            Settings.ACTION_DEVICE_INFO_SETTINGS,
            Settings.ACTION_SETTINGS,
    };

    private final Launcher mLauncher;
    private final Paint mScrimPaint = new Paint();
    private final Path mCardPath = new Path();
    private final Rect mCardRect = new Rect();
    private final RectF mCardHole = new RectF();
    private final Outline mCardOutline = new Outline();
    private final float mPullRange;
    private final int mTouchSlop;

    private final LoxySearchCard mCard;
    private final LoxySpringValue mProgress;
    /** What Enter opens when it is the only one: the results themselves, without the offers after them. */
    private final List<View> mHits = new ArrayList<>();
    @Nullable private View mEmptyView;

    private final Rect mInsets = new Rect();
    private float mValue;
    private boolean mClosing;
    private boolean mRemoved;
    private int mQueryGeneration;

    // Swipe up on the card to close.
    private float mDownY;
    private boolean mDraggingClose;
    @Nullable private VelocityTracker mVelocity;

    @Nullable private List<SettingEntry> mSettingEntries;

    private record SettingEntry(Intent intent, String label, String plain) { }

    public LoxySearchSheet(@NonNull Context context) {
        super(context, null);
        mLauncher = Launcher.getLauncher(context);
        setWillNotDraw(false);
        mPullRange = LoxyDesign.dp(context, 240f);
        mTouchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        mScrimPaint.setColor(Color.BLACK);

        mCard = new LoxySearchCard(context);
        mCard.onHeight(() -> {
            placeCard();
            invalidate();
        });
        addView(mCard, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        mCard.field().yerTutucu(context.getString(R.string.loxy_search_hint))
                .dinleyici(new ParcaAramaAlani.Dinleyici() {
                    @Override
                    public void metinDegisti(String text, List<String> tokens) {
                        runQuery(text);
                    }

                    @Override
                    public void arandi(String text, List<String> tokens) {
                        if (mHits.size() == 1) mHits.get(0).performClick();
                    }

                    @Override
                    public void vazgecildi() {
                        close(true);
                    }
                });
        mProgress = new LoxySpringValue(0f, LoxyLauncherStyle.RELEASE_SPRING, (value, velocity, settled) -> {
            applyProgress(value);
            if (settled && mClosing && value <= 0.001f) removeSelf();
        });
        // the card ends above the keyboard
        setWindowInsetsAnimationCallback(new WindowInsetsAnimation.Callback(
                WindowInsetsAnimation.Callback.DISPATCH_MODE_CONTINUE_ON_SUBTREE) {
            @NonNull
            @Override
            public WindowInsetsAnimation.Bounds onStart(@NonNull WindowInsetsAnimation animation,
                    @NonNull WindowInsetsAnimation.Bounds bounds) {
                requestLayout();
                return bounds;
            }

            @NonNull
            @Override
            public WindowInsets onProgress(@NonNull WindowInsets insets,
                    @NonNull List<WindowInsetsAnimation> running) {
                return insets;
            }

            @Override
            public void onEnd(@NonNull WindowInsetsAnimation animation) {
                requestLayout();
            }
        });
        showSuggestions();
    }

    // ------------------------------------------------------------------------------ opening

    /** Adds a closed sheet to the drag layer, ready to follow a pull. */
    @NonNull
    public static LoxySearchSheet attach(@NonNull Launcher launcher) {
        LoxySearchSheet sheet = new LoxySearchSheet(launcher);
        BaseDragLayer<?> dragLayer = launcher.getDragLayer();
        dragLayer.addView(sheet, new BaseDragLayer.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        sheet.mIsOpen = true;
        sheet.applyProgress(0f);
        return sheet;
    }

    /** Follows the finger: {@code distance} px pulled down from the gesture start. */
    public void setPullDistance(float distance) {
        float p = Math.max(0f, distance / mPullRange);
        // Rubber band past the open position.
        if (p > 1f) {
            p = 1f + (p - 1f) * 0.15f;
        }
        mProgress.snapTo(p);
    }

    /** Ends the pull: opens or closes with the spring, keeping the finger velocity. */
    public void release(float velocityY) {
        float velocity = velocityY / mPullRange;
        boolean open = velocity > 1.2f || (velocity > -1.2f && mValue > 0.35f);
        mClosing = !open;
        mProgress.animateTo(open ? 1f : 0f);
        if (velocity != 0f) mProgress.kick(velocity);
        // the keyboard comes with the card, not after it
        if (open) {
            mCard.field().alan().requestFocus();
            InputMethodManager imm = getContext().getSystemService(InputMethodManager.class);
            if (imm != null) imm.showSoftInput(mCard.field().alan(), InputMethodManager.SHOW_IMPLICIT);
        } else {
            hideKeyboard();
        }
    }

    private void applyProgress(float value) {
        mValue = value;
        placeCard();
        fadeHome(1f - 1.4f * value);
        invalidate();
    }

    /**
     * Icons and widgets go while the card comes: glass over them would mix them into the results. This is a factor of
     * its own beside the alpha that an opening app gives the home screen, so the two never write over each other.
     */
    private void fadeHome(float alpha) {
        float a = Math.max(0f, Math.min(1f, alpha));
        View marks = mLauncher.getWorkspace().getPageIndicator();
        for (View v : new View[] {mLauncher.getWorkspace(), mLauncher.getHotseat(), marks}) {
            if (v == null) continue;
            int layer = a > 0f && a < 1f ? LAYER_TYPE_HARDWARE : LAYER_TYPE_NONE;
            if (v.getLayerType() != layer) v.setLayerType(layer, null);
            v.setTransitionAlpha(a);
        }
    }

    private void placeCard() {
        float hidden = mCard.getTop() + mCard.shownHeight() + LoxyDesign.dp(getContext(), MARGIN);
        mCard.setTranslationY(-(1f - Math.min(1f, mValue)) * hidden + Math.max(0f, mValue - 1f) * mPullRange);
    }

    // ------------------------------------------------------------------------------ closing

    @Override
    protected void handleClose(boolean animate) {
        mClosing = true;
        hideKeyboard();
        if (animate && isAttachedToWindow()) {
            mProgress.animateTo(0f);
        } else {
            removeSelf();
        }
    }

    private void hideKeyboard() {
        InputMethodManager imm = getContext().getSystemService(InputMethodManager.class);
        if (imm != null) {
            imm.hideSoftInputFromWindow(getWindowToken(), 0);
        }
    }

    private void removeSelf() {
        if (mRemoved) {
            return;
        }
        mRemoved = true;
        mIsOpen = false;
        mProgress.stop();
        fadeHome(1f);
        if (getParent() instanceof ViewGroup parent) {
            parent.removeView(this);
        }
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        // An app was launched from the results: the sheet is gone once home is back.
        if (visibility != VISIBLE && mIsOpen) {
            post(() -> close(false));
        }
    }

    @Override
    protected boolean isOfType(int type) {
        return (type & TYPE_LOXY_SEARCH) != 0;
    }

    // ------------------------------------------------------------------------------ measures

    @Override
    public void setInsets(Rect insets) {
        mInsets.set(insets);
        requestLayout();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int w = MeasureSpec.getSize(widthMeasureSpec);
        int h = MeasureSpec.getSize(heightMeasureSpec);
        int margin = LoxyDesign.dpi(getContext(), MARGIN);
        WindowInsets now = getRootWindowInsets();
        int keyboard = now == null ? 0 : now.getInsets(WindowInsets.Type.ime()).bottom;
        int room = h - mInsets.top - Math.max(mInsets.bottom, keyboard) - 2 * margin;
        mCard.measure(MeasureSpec.makeMeasureSpec(w - mInsets.left - mInsets.right - 2 * margin, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(Math.max(0, room), MeasureSpec.EXACTLY));
        setMeasuredDimension(w, h);
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int margin = LoxyDesign.dpi(getContext(), MARGIN);
        int x = mInsets.left + margin;
        int y = mInsets.top + margin;
        mCard.layout(x, y, x + mCard.getMeasuredWidth(), y + mCard.getMeasuredHeight());
        placeCard();
    }

    // ------------------------------------------------------------------------------ drawing

    @Override
    protected void dispatchDraw(@NonNull Canvas canvas) {
        // Home gets darker around the card, never over it: glass shows what is behind it as it is.
        mCard.getOutlineProvider().getOutline(mCard, mCardOutline);
        canvas.save();
        if (mCardOutline.getRect(mCardRect)) {
            float dy = mCard.getTop() + mCard.getTranslationY();
            mCardPath.reset();
            mCardHole.set(mCardRect);
            mCardHole.offset(mCard.getLeft(), dy);
            LoxySquircle.addClipRect(mCardPath, mCardHole, mCardOutline.getRadius(), LoxySquircle.CORNER_ALL);
            canvas.clipOutPath(mCardPath);
        }
        mScrimPaint.setAlpha(Math.round(255 * SCRIM_MAX_ALPHA * Math.min(1f, Math.max(0f, mValue))));
        canvas.drawRect(0, 0, getWidth(), getHeight(), mScrimPaint);
        canvas.restore();
        super.dispatchDraw(canvas);
    }

    // ------------------------------------------------------------------------------ touch

    @Override
    public boolean onControllerInterceptTouchEvent(MotionEvent ev) {
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                if (ev.getY() > mCard.getY() + mCard.shownHeight()) {
                    // Tap beside the card closes it.
                    close(true);
                    return true;
                }
                mDownY = ev.getY();
                mDraggingClose = false;
                return false;
            }
            case MotionEvent.ACTION_MOVE: {
                float dy = ev.getY() - mDownY;
                if (-dy > mTouchSlop * 2 && !mCard.scrolls()) {
                    mDraggingClose = true;
                    hideKeyboard();
                    mDownY = ev.getY();
                    obtainVelocity().addMovement(ev);
                    return true;
                }
                return false;
            }
            default:
                return false;
        }
    }

    @Override
    public boolean onControllerTouchEvent(MotionEvent ev) {
        if (!mDraggingClose) {
            return false;
        }
        obtainVelocity().addMovement(ev);
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_MOVE:
                setPullDistance(mPullRange + (ev.getY() - mDownY));
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                VelocityTracker vt = obtainVelocity();
                vt.computeCurrentVelocity(1000);
                mDraggingClose = false;
                release(vt.getYVelocity());
                vt.recycle();
                mVelocity = null;
                return true;
            }
            default:
                return true;
        }
    }

    private VelocityTracker obtainVelocity() {
        if (mVelocity == null) {
            mVelocity = VelocityTracker.obtain();
        }
        return mVelocity;
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        return true;
    }

    // ------------------------------------------------------------------------------ search

    private void begin() {
        mQueryGeneration++;
        mCard.clear();
        mHits.clear();
        mEmptyView = null;
    }

    /** Nothing typed yet: the apps the launcher expects to be wanted now. */
    private void showSuggestions() {
        begin();
        List<AppInfo> apps = new ArrayList<>();
        LoxyLauncherSettings settings = LoxyLauncherSettings.get(getContext());
        for (AppInfo info : mLauncher.loxyExpectedApps()) {
            if (apps.size() == columns()) break;
            if (!settings.isHiddenPackage(info.componentName.getPackageName())) apps.add(info);
        }
        if (apps.isEmpty()) return;
        mCard.heading(getContext().getString(R.string.loxy_search_expected));
        addApps(apps);
        mHits.clear(); // Enter on an empty field opens nothing
    }

    private void runQuery(String raw) {
        final String query = raw == null ? "" : raw.trim();
        if (query.isEmpty()) {
            showSuggestions();
            return;
        }
        begin();
        final int generation = mQueryGeneration;
        final String plain = LoxyHarf.sade(query);
        LoxySearchAnswer answer = LoxySearchAnswer.of(query);
        if (answer != null) answer.show(mCard.row());
        addAppResults(plain);
        addSettingResults(plain);
        if (mHits.isEmpty() && answer == null) {
            mEmptyView = mCard.heading(getContext().getString(R.string.loxy_search_no_results));
        }
        if (getContext().checkSelfPermission(Manifest.permission.READ_CONTACTS)
                == PackageManager.PERMISSION_GRANTED) {
            final Context app = getContext().getApplicationContext();
            UI_HELPER_EXECUTOR.execute(() -> {
                List<String[]> contacts = queryContacts(app, query);
                MAIN_EXECUTOR.execute(() -> {
                    if (generation == mQueryGeneration && !mRemoved) {
                        addContactResults(contacts);
                        addOffers(query);
                    }
                });
            });
        } else {
            addOffers(query);
            mCard.row().sembol(ParcaSembol.KISI)
                    .baslik(getContext().getString(R.string.loxy_search_contacts_permission))
                    .setOnClickListener(v -> mLauncher.requestPermissions(
                            new String[] {Manifest.permission.READ_CONTACTS}, REQUEST_CONTACTS));
        }
    }

    private int columns() {
        return Math.max(4, mLauncher.getDeviceProfile().getAllAppsProfile().getNumShownAllAppsColumns());
    }

    private void addAppResults(String q) {
        AppInfo[] apps;
        try {
            apps = mLauncher.getAppsView().getAppsStore().getApps();
        } catch (RuntimeException e) {
            return;
        }
        List<AppInfo> starts = new ArrayList<>();
        List<AppInfo> words = new ArrayList<>();
        List<AppInfo> contains = new ArrayList<>();
        LoxyLauncherSettings settings = LoxyLauncherSettings.get(getContext());
        for (AppInfo info : apps) {
            if (info.title == null || info.componentName == null
                    || settings.isHiddenPackage(info.componentName.getPackageName())) {
                continue;
            }
            String title = LoxyHarf.sade(info.title);
            if (title.startsWith(q)) {
                starts.add(info);
            } else if (title.contains(" " + q)) {
                words.add(info);
            } else if (title.contains(q)) {
                contains.add(info);
            }
        }
        starts.addAll(words);
        starts.addAll(contains);
        if (starts.isEmpty()) {
            return;
        }
        mCard.heading(getContext().getString(R.string.loxy_search_apps));
        addApps(starts.subList(0, Math.min(MAX_APPS, starts.size())));
    }

    private void addApps(List<AppInfo> apps) {
        DeviceProfile dp = mLauncher.getDeviceProfile();
        List<View> cells = new ArrayList<>();
        for (AppInfo info : apps) {
            BubbleTextView icon = (BubbleTextView) LayoutInflater.from(getContext())
                    .inflate(R.layout.all_apps_icon, mCard, false);
            icon.applyFromApplicationInfo(info);
            icon.setOnClickListener(mLauncher.getItemOnClickListener());
            cells.add(icon);
            mHits.add(icon);
        }
        mCard.grid(cells, columns(), dp.getAllAppsProfile().getCellHeightPx());
    }

    private void addSettingResults(String q) {
        if (mSettingEntries == null) {
            mSettingEntries = loadSettingEntries();
        }
        int added = 0;
        for (SettingEntry e : mSettingEntries) {
            if (added >= MAX_SETTINGS) {
                break;
            }
            if (e.plain.contains(q)) {
                if (added == 0) {
                    mCard.heading(getContext().getString(R.string.loxy_search_settings));
                }
                ParcaSatir row = mCard.row().sembol(ParcaSembol.AYARLAR).baslik(e.label);
                row.setOnClickListener(v -> startSafely(e.intent));
                mHits.add(row);
                added++;
            }
        }
    }

    private List<SettingEntry> loadSettingEntries() {
        List<SettingEntry> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        PackageManager pm = getContext().getPackageManager();
        for (String action : SETTINGS_ACTIONS) {
            try {
                Intent intent = new Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ResolveInfo ri = pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY);
                if (ri == null || ri.activityInfo == null) {
                    continue;
                }
                CharSequence label = ri.loadLabel(pm);
                if (TextUtils.isEmpty(label) || !seen.add(label.toString())) {
                    continue;
                }
                out.add(new SettingEntry(intent, label.toString(), LoxyHarf.sade(label)));
            } catch (RuntimeException e) {
                Log.w(TAG, "Settings entry unavailable: " + action, e);
            }
        }
        return out;
    }

    /** Returns {lookupUri, name} pairs. Runs on a background thread. */
    private static List<String[]> queryContacts(Context context, String query) {
        List<String[]> out = new ArrayList<>();
        Uri uri = Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_FILTER_URI,
                Uri.encode(query));
        String[] projection = {
                ContactsContract.Contacts._ID,
                ContactsContract.Contacts.LOOKUP_KEY,
                ContactsContract.Contacts.DISPLAY_NAME_PRIMARY,
        };
        try (Cursor c = context.getContentResolver().query(uri, projection, null, null,
                ContactsContract.Contacts.DISPLAY_NAME_PRIMARY)) {
            while (c != null && c.moveToNext() && out.size() < MAX_CONTACTS) {
                Uri lookup = ContactsContract.Contacts.getLookupUri(c.getLong(0), c.getString(1));
                String name = c.getString(2);
                if (lookup != null && name != null) {
                    out.add(new String[] {lookup.toString(), name});
                }
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "Contact search failed", e);
        }
        return out;
    }

    private void addContactResults(List<String[]> contacts) {
        if (contacts.isEmpty()) {
            return;
        }
        // Results exist now: drop the "no results" line if it was shown.
        mCard.remove(mEmptyView);
        mEmptyView = null;
        mCard.heading(getContext().getString(R.string.loxy_search_contacts));
        for (String[] c : contacts) {
            Uri lookup = Uri.parse(c[0]);
            ParcaSatir row = mCard.row().avatar(null, c[1]).baslik(c[1]);
            row.setOnClickListener(v -> startSafely(new Intent(Intent.ACTION_VIEW, lookup)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)));
            mHits.add(row);
        }
    }

    /** The same words in the browser and in the app store, each only where the phone has an app for it. */
    private void addOffers(String query) {
        Intent web = new Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, query);
        Intent store = new Intent(Intent.ACTION_VIEW,
                new Uri.Builder().scheme("market").authority("search").appendQueryParameter("q", query).build());
        boolean first = true;
        for (Intent i : new Intent[] {web, store}) {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            PackageManager pm = getContext().getPackageManager();
            ResolveInfo ri = pm.resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY);
            if (ri == null || ri.activityInfo == null) continue;
            if (first) mCard.heading(getContext().getString(R.string.loxy_search_elsewhere));
            first = false;
            ParcaSatir row = mCard.row();
            if (i == web) {
                row.sembol(ParcaSembol.DUNYA).baslik(getContext().getString(R.string.loxy_search_web));
            } else {
                Drawable icon = ri.activityInfo.applicationInfo.loadIcon(pm);
                row.uygulamaSimgesi(icon).baslik(getContext().getString(R.string.loxy_search_store,
                        ri.activityInfo.applicationInfo.loadLabel(pm)));
            }
            row.setOnClickListener(v -> startSafely(i));
        }
    }

    private void startSafely(Intent intent) {
        try {
            getContext().startActivity(intent);
            close(true);
        } catch (ActivityNotFoundException | SecurityException e) {
            Log.w(TAG, "Unable to open " + intent, e);
        }
    }
}
