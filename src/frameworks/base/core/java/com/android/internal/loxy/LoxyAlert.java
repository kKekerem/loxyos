/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.internal.loxy;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Insets;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Looper;
import android.os.SystemProperties;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;

import com.android.internal.dynamicanimation.animation.DynamicAnimation;
import com.android.internal.dynamicanimation.animation.SpringAnimation;

/**
 * The system alert (item 273: the approved Stüdyo parts are the system's DEFAULT controls): Stüdyo round "uyarı" v2
 * (user, 4 Dec: "Mükemmel"), for every app's alert — {@link android.app.AlertDialog} and the AppCompat / Material
 * alerts, which use the same {@code android:id/button1..3}.
 *
 * <ul>
 *   <li>The dialog's own three buttons become the system button's look ({@link LoxyButton}): 48 dp glass capsules,
 *       positive the prominent one (accent inside the glass), negative and neutral the neutral glass, 17 sp semibold,
 *       a spring press. They stay the dialog's own Button objects (listeners, {@code getButton()} unchanged); only
 *       their look and their row change.</li>
 *   <li>Two buttons side by side with equal widths when both labels fit; one button full width; three or more (or
 *       labels that do not fit) stacked full width — the primary on top, cancel (negative) last.</li>
 *   <li>Title 17 sp semibold, message 15 sp, both from the start edge; a 34 dp corner, 300 dp wide, everything 20 dp
 *       from the edge (Stüdyo's alert card, {@link #dress}). The same for the windows the system itself puts up
 *       (mobile data, "isn't responding", power, SIM ...).</li>
 *   <li>Appearing ({@link #prepareShow}): a centred dialog whose window animation and dim are its theme's own grows in
 *       from 112 % with a fade on a spring (k 600, ζ 0.80 — Stüdyo's UYARI) and the screen behind dims 20 %. Its
 *       exit stays the window manager's short fade (a window's removal cannot wait for a view spring).</li>
 * </ul>
 * {@code persist.loxy.uyari=aosp} keeps AOSP's buttons and window animation.
 *
 * @hide
 */
public final class LoxyAlert {

    private static final int RED = 0xFFFF4245;

    /** An alert's button, dp (Stüdyo's uyarı v2; a page's own button is {@link LoxySizes#BUTTON}). */
    private static final float BUTTON = 48f;

    private LoxyAlert() {}

    private static boolean off() {
        return "aosp".equals(SystemProperties.get("persist.loxy.uyari", ""));
    }

    /**
     * AlertController (framework): after its buttons are set up. Returns {positive, negative, neutral} (the same
     * Button objects, restyled and moved into the Loxy row) or null when the alert keeps AOSP's buttons.
     */
    public static Button[] buttons(Button positive, Button negative, Button neutral, View.OnClickListener handler) {
        if (off() || !arrange(positive, negative, neutral)) return null;
        return new Button[] {positive, negative, neutral};
    }

    /**
     * DecorView, after a floating window's first layout: an app's AlertDialog that is not the framework's (AppCompat,
     * Material Components) gets the same buttons.
     */
    public static void adoptDialog(View decor, Window window) {
        try {
            if (decor == null || window == null || !window.isFloating() || off()) return;
            // 396: somebody else's app keeps its own buttons, text and corners
            if (!LoxyMaterial.ours(decor.getContext())) return;
            if (dress(decor)) corner(decor);
        } catch (RuntimeException e) {
            // the dialog keeps its own buttons
        }
    }

    /** Whether {@code decor} holds an alert (the framework's AlertDialog or AppCompat's / Material's copy of it). */
    static boolean isAlert(View decor) {
        return part(decor, "parentPanel") instanceof ViewGroup;
    }

    /**
     * 384 (24 Dec, "the alerts are a big trouble, mobile data and so on"): every alert of the system stands on the
     * approved part's measures (Stüdyo's uyarı v2) before it is shown. Everything starts on ONE line, {@link #SIDE} from
     * the card's edge (the buttons stood 20 dp further in than the title in SystemUI, 4 dp less in the other apps);
     * title 17 sp semibold, message 15 sp in the second ink, 6 dp under it, the buttons 18 dp further down. The crash
     * and "isn't responding" windows' list of rows with grey symbols becomes the same buttons.
     *
     * @return whether the dialog's buttons are the system's (false: a design of its own, left alone)
     */
    static boolean dress(View decor) {
        final View root = part(decor, "parentPanel");
        final View p = decor.findViewById(android.R.id.button1);
        final View n = decor.findViewById(android.R.id.button2);
        final View u = decor.findViewById(android.R.id.button3);
        if (!(p instanceof Button) || !(n instanceof Button) || !(u instanceof Button)) return false;
        if (!arrange((Button) p, (Button) n, (Button) u)) return false;
        if (!(root instanceof ViewGroup)) return true;
        final Row row = (Row) p.getParent();
        final Row errors = errorRow(decor);
        final float d = decor.getResources().getDisplayMetrics().density;
        final int side = Math.round(SIDE * d);

        final View head = part(decor, "title_template");
        final View title = part(decor, "alertTitle");
        final View message = decor.findViewById(android.R.id.message);
        final boolean titled = shown(title, root) && title instanceof TextView
                && !TextUtils.isEmpty(((TextView) title).getText());
        final boolean said = shown(message, root) && message instanceof TextView
                && !TextUtils.isEmpty(((TextView) message).getText());
        if (title instanceof TextView) {
            final TextView t = (TextView) title;
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, LoxySizes.ROW);
            t.setTypeface(Typeface.create(Typeface.DEFAULT, 600, false));
            t.setTextColor(themeColor(t.getContext(), android.R.attr.textColorPrimary, t.getCurrentTextColor()));
            t.setLineHeight(TypedValue.COMPLEX_UNIT_SP, LoxySizes.ROW * 1.28f);
            t.setSingleLine(false);
            t.setMaxLines(4);
            start(t);
        }
        if (message instanceof TextView) {
            final TextView m = (TextView) message;
            say(m);
        }
        final View icon = decor.findViewById(android.R.id.icon);
        if (icon != null && icon.getLayoutParams() instanceof LinearLayout.LayoutParams) {
            ((LinearLayout.LayoutParams) icon.getLayoutParams()).gravity =
                    head instanceof LinearLayout && ((LinearLayout) head).getOrientation() == LinearLayout.VERTICAL
                            ? Gravity.START : Gravity.CENTER_VERTICAL;
        }

        final boolean plain = plain(decor);
        final ListView list = plain ? null : list(decor, root);
        final boolean close = plain || list != null;
        // the title's block, the message and the buttons all begin SIDE from the card's edge
        if (titled && head != null) lead(head, root, side, side, close ? 0 : Math.round(10 * d));
        if (said) {
            lead(message, root, side, plain ? (titled ? Math.round(6 * d) : side) : -1, plain ? 0 : -1);
        }
        // "always allow", or the message in a view of the window's own: the same text on the same line
        final java.util.ArrayList<TextView> extras = plain ? extras(decor) : null;
        if (extras != null) {
            boolean first = !titled && !said;
            for (TextView t : extras) {
                if (t instanceof CheckBox) {
                    t.setTextSize(TypedValue.COMPLEX_UNIT_SP, LoxySizes.BODY);
                } else {
                    say(t);
                }
                lead(t, root, side, first ? side : Math.round((t instanceof CheckBox ? 8 : 6) * d), 0);
                first = false;
            }
            for (String box : new String[] {"customPanel", "custom"}) {
                final View v = part(decor, box);
                if (v != null) v.setMinimumHeight(0);
            }
        }
        final boolean bare = row.visibleCount() == 0;
        if (list != null) {
            final int in = Math.round(ROW_SIDE * d);
            lead(list, root, in, Math.round((titled ? 6 : ROW_SIDE) * d), bare ? in : Math.round(4 * d));
            rows(list);
        }
        lead(row, root, side, Math.round((plain ? 18 : 12) * d), side);
        if (errors != null) lead(errors, root, side, Math.round(18 * d), side);
        if (close || titled) {
            root.setPadding(root.getPaddingLeft(), 0, root.getPaddingRight(), 0);
            for (String gap : new String[] {"titleDividerNoCustom", "textSpacerNoTitle", "textSpacerNoButtons"}) {
                final View v = part(decor, gap);
                if (v != null) v.setVisibility(View.GONE);
            }
        }
        if (close) {
            final View content = part(decor, "contentPanel");
            if (content != null) content.setMinimumHeight(0);
            // no lines between the words and the buttons when there is more to scroll to: it fades out instead
            final View scroll = list != null ? list : part(decor, "scrollView");
            if (scroll != null) {
                scroll.setScrollIndicators(0);
                scroll.setVerticalFadingEdgeEnabled(true);
                scroll.setFadingEdgeLength(Math.round(24 * d));
            }
        }
        if (plain) {
            if (bare && errors == null) {
                final View last = said ? message : head;
                if (last != null) last.setPaddingRelative(side, last.getPaddingTop(), side, side);
            }
        }
        return true;
    }

    /** From the card's edge to its text and buttons (Stüdyo's uyarı v2), dp. */
    private static final float SIDE = 20f;

    /** The card's width, dp: an alert is a question, not a page. One with things to choose from is a little wider. */
    private static final float WIDTH = 300f;
    private static final float WIDTH_LIST = 320f;

    /** A row of choices begins as far in as the title: this much is the list's, the rest the row's own. */
    private static final float ROW_SIDE = 8f;
    /** As tall as a row of Stüdyo's on glass. */
    private static final float ROW = 60f;

    /**
     * The width in pixels, without its background's insets, of an alert that only asks something (a title, a message or
     * a list, buttons); 0 for one with a view of its own, which keeps the width it was made for.
     */
    public static int width(View decor) {
        try {
            if (decor == null || off() || !LoxyMaterial.ours(decor.getContext()) || !isAlert(decor)) return 0;
            final float dp = plain(decor) ? WIDTH
                    : list(decor, part(decor, "parentPanel")) != null ? WIDTH_LIST : 0f;
            return Math.round(dp * decor.getResources().getDisplayMetrics().density);
        } catch (RuntimeException e) {
            return 0;
        }
    }

    /** The alert's own list of things to choose from, under its own title (or none). */
    private static ListView list(View decor, View root) {
        final View v = part(decor, "select_dialog_listview");
        if (!(v instanceof ListView) || !shown(v, root)) return null;
        final View head = part(decor, "title_template");
        final View top = part(decor, "topPanel");
        final View custom = part(decor, "customPanel");
        final boolean own = top != null && top.getVisibility() != View.GONE
                && (head == null || head.getVisibility() == View.GONE);
        return own || custom != null && custom.getVisibility() != View.GONE ? null : (ListView) v;
    }

    /**
     * 417.4: the list of an alert as Stüdyo's rows: 17 sp, airy, no lines between them, and under the finger a round
     * ground that stays inside the card. The marks are the system's own already ({@link LoxyMark}).
     */
    private static void rows(ListView list) {
        list.setDivider(null);
        list.setDividerHeight(0);
        list.setClipToPadding(false);
        final float d = list.getResources().getDisplayMetrics().density;
        final int ink = themeColor(list.getContext(), android.R.attr.textColorPrimary, 0xFF808080);
        final GradientDrawable down = new GradientDrawable();
        down.setColor((ink & 0x00FFFFFF) | 0x1A000000);
        down.setCornerRadius(22f * d);
        final StateListDrawable under = new StateListDrawable();
        under.addState(new int[] {android.R.attr.state_pressed}, down);
        under.addState(new int[0], new ColorDrawable(0));
        list.setSelector(under);
        for (int i = 0; i < list.getChildCount(); i++) row(list.getChildAt(i));
        // also the rows that are only measured to know how tall the list is
        list.setRowDresser(LoxyAlert::row);
    }

    private static void row(View v) {
        final float d = v.getResources().getDisplayMetrics().density;
        final int in = Math.round((SIDE - ROW_SIDE) * d);
        final int room = Math.round(8 * d);
        final int tall = Math.round(ROW * d);
        final View one = v instanceof TextView ? v : v.findViewById(android.R.id.text1);
        if (one instanceof TextView) {
            final TextView t = (TextView) one;
            final float size = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, LoxySizes.ROW,
                    t.getResources().getDisplayMetrics());
            // dressed already: a row comes back with other words, not with other clothes
            if (v.getMinimumHeight() == tall && Math.abs(t.getTextSize() - size) < 0.5f) return;
            t.setTextSize(TypedValue.COMPLEX_UNIT_PX, size);
            t.setTypeface(Typeface.DEFAULT);
            t.setTextColor(themeColor(t.getContext(), android.R.attr.textColorPrimary, t.getCurrentTextColor()));
            t.setSingleLine(false);
            t.setMaxLines(3);
            t.setEllipsize(TextUtils.TruncateAt.END);
            t.setCompoundDrawablePadding(Math.round(LoxySizes.GAP * d));
            if (v == t) {
                t.setMinHeight(tall);
                t.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
            }
        }
        final View two = v instanceof TextView ? null : v.findViewById(android.R.id.text2);
        if (two instanceof TextView) ((TextView) two).setTextSize(TypedValue.COMPLEX_UNIT_SP, LoxySizes.SECOND);
        v.setMinimumHeight(tall);
        v.setPaddingRelative(in, room, in, room);
    }

    /** Only a title, a message and buttons (or the crash windows' buttons): nothing the app built itself. */
    private static boolean plain(View decor) {
        final View root = part(decor, "parentPanel");
        if (root == null) return false;
        final View custom = part(decor, "customPanel");
        if (custom != null && custom.getVisibility() != View.GONE
                && decor.findViewById(com.android.internal.R.id.aerr_close) == null && extras(decor) == null) {
            return false;
        }
        final View head = part(decor, "title_template");
        final View top = part(decor, "topPanel");
        if (top != null && top.getVisibility() != View.GONE && (head == null || head.getVisibility() == View.GONE)) {
            return false; // a title view of its own
        }
        final View content = part(decor, "contentPanel");
        // a list stands in the message's place
        return content == null || content.getVisibility() == View.GONE
                || shown(decor.findViewById(android.R.id.message), root);
    }

    /**
     * The lines of the window's own view when they still only ask: up to three plain texts or check boxes under each
     * other ("always allow from this computer"; the VPN question, whose message carries a picture). Null when there is
     * no such view, or when it is anything more than that.
     */
    private static java.util.ArrayList<TextView> extras(View decor) {
        final View panel = part(decor, "customPanel");
        if (panel == null || panel.getVisibility() == View.GONE) return null;
        final java.util.ArrayList<TextView> lines = new java.util.ArrayList<>();
        return lines(panel, lines) && !lines.isEmpty() && lines.size() <= 3 ? lines : null;
    }

    private static boolean lines(View v, java.util.ArrayList<TextView> out) {
        if (v.getVisibility() == View.GONE) return true; // a part this window has no use for
        if (v instanceof CheckBox) {
            out.add((CheckBox) v);
            return true;
        }
        if (v instanceof TextView) {
            final TextView t = (TextView) v;
            // what can be typed or pressed, and large figures (a pairing code), are a design of their own
            if (t instanceof EditText || t instanceof Button || t.getBackground() != null
                    || t.getTextSize() > 18.5f * t.getResources().getDisplayMetrics().scaledDensity) {
                return false;
            }
            out.add(t);
            return true;
        }
        final boolean stack = v instanceof LinearLayout
                ? ((LinearLayout) v).getOrientation() == LinearLayout.VERTICAL
                : v instanceof ScrollView || v instanceof FrameLayout && ((FrameLayout) v).getChildCount() <= 1;
        if (!stack || v.getBackground() != null || v.isClickable()) return false;
        final ViewGroup g = (ViewGroup) v;
        for (int i = 0; i < g.getChildCount(); i++) {
            if (!lines(g.getChildAt(i), out)) return false;
        }
        return true;
    }

    /**
     * What an alert says under its title: 15 sp in the second ink, a step stronger than on a page because what lies
     * behind the glass takes some of the contrast away (the same two values as LoxyColors.labelOnGlass).
     */
    private static void say(TextView t) {
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, LoxySizes.BODY);
        t.setTypeface(Typeface.DEFAULT);
        final int first = themeColor(t.getContext(), android.R.attr.textColorPrimary, t.getCurrentTextColor());
        t.setTextColor(android.graphics.Color.luminance(first) > 0.5f ? 0xB8EBEBF5 : 0xCC3C3C43);
        t.setLineHeight(TypedValue.COMPLEX_UNIT_SP, LoxySizes.BODY * 1.34f);
        start(t);
    }

    /** A view of the alert by the name of its id: the framework's own, or the copy in the app's libraries. */
    private static View part(View decor, String name) {
        final Context c = decor.getContext();
        int id = c.getResources().getIdentifier(name, "id", "android");
        View v = id == 0 ? null : decor.findViewById(id);
        if (v != null) return v;
        id = c.getResources().getIdentifier(name, "id", c.getPackageName());
        return id == 0 ? null : decor.findViewById(id);
    }

    /** Whether {@code v} and everything around it up to {@code root} is there to be seen. */
    private static boolean shown(View v, View root) {
        while (v != null) {
            if (v.getVisibility() == View.GONE) return false;
            if (v == root) return true;
            v = v.getParent() instanceof View ? (View) v.getParent() : null;
        }
        return false;
    }

    /**
     * {@code v} begins {@code side} from {@code root}'s edges: what stands around it gives up its own side space, and
     * {@code v} carries it. {@code top} / {@code bottom}: the same for the space above and below; -1 leaves it.
     */
    private static void lead(View v, View root, int side, int top, int bottom) {
        View x = v;
        while (x != null && x != root) {
            if (x != v) {
                x.setPadding(0, top < 0 ? x.getPaddingTop() : 0, 0, bottom < 0 ? x.getPaddingBottom() : 0);
            }
            if (x.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
                final ViewGroup.MarginLayoutParams m = (ViewGroup.MarginLayoutParams) x.getLayoutParams();
                final int above = top < 0 ? m.topMargin : 0;
                final int below = bottom < 0 ? m.bottomMargin : 0;
                if (m.topMargin != above || m.bottomMargin != below || m.leftMargin != 0 || m.rightMargin != 0
                        || m.getMarginStart() != 0 || m.getMarginEnd() != 0) {
                    m.setMargins(0, above, 0, below);
                    m.setMarginStart(0);
                    m.setMarginEnd(0);
                    x.setLayoutParams(m);
                }
            }
            x = x.getParent() instanceof View ? (View) x.getParent() : null;
        }
        v.setPaddingRelative(side, top < 0 ? v.getPaddingTop() : top, side, bottom < 0 ? v.getPaddingBottom() : bottom);
    }

    /**
     * The crash and "isn't responding" windows (AppErrorDialog, AppNotRespondingDialog): their rows as the alert's
     * buttons, the one that lets the user go on first. The buttons stay the same objects, so their clicks do too.
     */
    private static Row errorRow(View decor) {
        final View close = decor.findViewById(com.android.internal.R.id.aerr_close);
        if (!(close instanceof Button) || !(close.getParent() instanceof ViewGroup)) return null;
        if (close.getParent() instanceof Row) return (Row) close.getParent();
        final ViewGroup list = (ViewGroup) close.getParent();
        final View wait = decor.findViewById(com.android.internal.R.id.aerr_wait);
        final Row row = new Row(list.getContext());
        row.mInOrder = true;
        final java.util.ArrayList<Button> all = new java.util.ArrayList<>();
        for (int i = 0; i < list.getChildCount(); i++) {
            if (list.getChildAt(i) instanceof Button) all.add((Button) list.getChildAt(i));
        }
        final View first = wait instanceof Button ? wait : close;
        all.remove(first);
        all.add(0, (Button) first);
        list.removeAllViews();
        for (Button b : all) {
            adopt(b, b == first ? LoxyButton.KIND_PRIMARY : LoxyButton.KIND_GLASS);
            row.addView(b);
        }
        list.addView(row, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        return row;
    }

    /**
     * Stüdyo's alert corner, 34 dp: the window's round outline is widened, never narrowed, and clips the content and the
     * glass to it. A window without a background (SystemUI grows some alerts out of the button that asked) has its card
     * inside and keeps it.
     */
    private static void corner(View decor) {
        final ViewOutlineProvider own = decor.getOutlineProvider();
        if (own == null || decor.getBackground() == null) return;
        final float radius = 34f * decor.getResources().getDisplayMetrics().density;
        decor.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, Outline out) {
                own.getOutline(v, out);
                if (out.mMode == Outline.MODE_ROUND_RECT && out.mRect != null && !out.mRect.isEmpty()) {
                    float max = Math.min(out.mRect.width(), out.mRect.height()) / 2f;
                    out.setRoundRect(out.mRect, Math.min(Math.max(out.mRadius, radius), max));
                }
            }
        });
        decor.setClipToOutline(true);
        decor.invalidateOutline();
    }

    private static void start(TextView t) {
        t.setGravity((t.getGravity() & Gravity.VERTICAL_GRAVITY_MASK) | Gravity.START);
        t.setTextAlignment(View.TEXT_ALIGNMENT_GRAVITY);
    }

    /** Restyles the dialog's three buttons and moves them out of their bar into the Loxy row (in the bar's place). */
    private static boolean arrange(Button pos, Button neg, Button neu) {
        if (pos == null || neg == null || neu == null) return false;
        if (!(pos.getParent() instanceof ViewGroup)) return false;
        ViewGroup bar = (ViewGroup) pos.getParent();
        if (bar instanceof Row) return true;
        if (neg.getParent() != bar || neu.getParent() != bar) return false;
        // only a plain button bar: a dialog of its own design that keeps anything else visible next to the buttons
        // (a "don't ask again" box, a text) keeps its bar
        for (int i = 0; i < bar.getChildCount(); i++) {
            View v = bar.getChildAt(i);
            if (v == pos || v == neg || v == neu) continue;
            if (!(v instanceof android.widget.Space) && v.getVisibility() == View.VISIBLE) return false;
        }
        if (!(bar.getParent() instanceof ViewGroup)) return false;
        ViewGroup holder = (ViewGroup) bar.getParent();
        Context c = bar.getContext();

        Row row = new Row(c);
        row.setLayoutDirection(bar.getLayoutDirection());
        row.mPositive = pos;
        row.mNegative = neg;
        row.mNeutral = neu;
        bar.removeView(neu);
        bar.removeView(neg);
        bar.removeView(pos);
        adopt(neu, LoxyButton.KIND_GLASS);
        adopt(neg, LoxyButton.KIND_GLASS);
        neg.setTypeface(Typeface.DEFAULT); // the way out is said quietly, as on the approved card
        adopt(pos, LoxyButton.KIND_PRIMARY);
        // what a button destroys it says in red, as on the approved card; also when its words are only set later
        red(pos);
        pos.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {}

            @Override
            public void afterTextChanged(Editable s) {
                red(pos);
            }
        });
        // child order = the side-by-side order (cancel at the start, the action at the end, like AOSP and Apple)
        row.addView(neu);
        row.addView(neg);
        row.addView(pos);

        int index = holder.indexOfChild(bar);
        ViewGroup.LayoutParams lp = bar.getLayoutParams();
        holder.removeViewAt(index);
        holder.addView(row, index, lp);
        return true;
    }

    /**
     * 417.4: the button that deletes, forgets, resets or formats is red, in every window of the system. Known by its
     * words (the array {@code loxy_red_buttons}, in the phone's language), because Android itself never says so.
     */
    private static void red(Button b) {
        final String words = b.getText().toString().trim();
        final int id = b.getResources().getIdentifier("loxy_red_buttons", "array", "android");
        boolean red = false;
        if (id != 0) {
            for (String s : b.getResources().getStringArray(id)) {
                if (s.equalsIgnoreCase(words)) red = true;
            }
        }
        final int body = red ? RED : themeColor(b.getContext(), android.R.attr.colorAccent, 0xFF0091FF) | 0xFF000000;
        LoxyButton.body(b, body);
        b.setTextColor(red ? 0xFFFFFFFF : LoxyTint.on(body));
    }

    /** The system button's look ({@link LoxyButton}) on a dialog's own Button. */
    private static void adopt(Button b, int kind) {
        float d = b.getResources().getDisplayMetrics().density;
        b.setBackground(null);
        b.setStateListAnimator(null);
        b.setElevation(0f);
        b.setTranslationZ(0f);
        b.setAllCaps(false);
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(true);
        b.setEllipsize(TextUtils.TruncateAt.END);
        b.setMinHeight(Math.round(BUTTON * d));
        b.setMinimumHeight(Math.round(BUTTON * d));
        b.setMinWidth(Math.round(BUTTON * d));
        b.setMinimumWidth(Math.round(BUTTON * d));
        b.setPadding(Math.round(20 * d), 0, Math.round(20 * d), 0);
        b.setCompoundDrawables(null, null, null, null);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, LoxySizes.ROW);
        b.setTypeface(Typeface.create(Typeface.DEFAULT, 600, false));
        b.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, Outline o) {
                int w = v.getWidth();
                int h = v.getHeight();
                if (w > 0 && h > 0) o.setRoundRect(0, 0, w, h, h / 2f);
            }
        });
        int accent = themeColor(b.getContext(), android.R.attr.colorAccent, 0xFF0091FF);
        switch (kind) {
            case LoxyButton.KIND_PRIMARY:
                LoxyButton.body(b, accent | 0xFF000000);
                b.setTextColor(LoxyTint.on(accent));
                break;
            case LoxyButton.KIND_DESTRUCTIVE:
                LoxyButton.body(b, RED);
                b.setTextColor(0xFFFFFFFF);
                break;
            default:
                LoxyButton.body(b, 0);
                b.setTextColor(themeColor(b.getContext(), android.R.attr.textColorPrimary, 0xFFFFFFFF));
                break;
        }
        b.setAlpha(b.isEnabled() ? 1f : 0.4f);
    }

    private static int themeColor(Context c, int attr, int fallback) {
        TypedArray a = c.obtainStyledAttributes(new int[] {attr});
        try {
            return a.getColor(0, fallback);
        } finally {
            a.recycle();
        }
    }

    // ------------------------------------------------------------------ appearing

    /**
     * Called by Dialog.show() before the window is added: swaps the theme's window animation for the spring entrance
     * (the exit becomes a short fade) and the 20 % dim, for centred dialogs that keep the theme's own values.
     */
    public static void prepareShow(Window window, View decor, WindowManager.LayoutParams l) {
        if (prepare(window, decor, l)) {
            hide(decor);
            rise(decor);
        }
    }

    /** Alerts that are activities, dressed and still out of sight, and what brings them in if nobody says they are up. */
    private static final java.util.WeakHashMap<View, Runnable> sWaiting = new java.util.WeakHashMap<>();

    /** The longest an alert waits for word that its window is up, ms. */
    private static final long WAIT = 250L;

    /**
     * AlertActivity, once its content stands (USB debugging, VPN, a blocked app ...): the same card, width and motion as a
     * dialog. Its window comes up later than it is laid out, so it rises when the window manager says so
     * ({@link #arrive}). {@code again}: only recreated, so it is simply there.
     */
    public static void prepareActivity(Window window, boolean again) {
        if (window == null) return;
        final View decor = window.getDecorView();
        final WindowManager.LayoutParams l = window.getAttributes();
        final boolean moves = prepare(window, decor, l);
        window.setAttributes(l);
        if (!moves || again || decor.isAttachedToWindow() || sWaiting.containsKey(decor)) return;
        hide(decor);
        final Runnable late = () -> arrive(decor);
        sWaiting.put(decor, late);
        decor.postDelayed(late, WAIT);
    }

    /** The window of an alert that is an activity is up. */
    public static void arrive(View decor) {
        final Runnable late = sWaiting.remove(decor);
        if (late == null) return;
        decor.removeCallbacks(late);
        rise(decor);
    }

    private static void hide(View decor) {
        decor.setAlpha(0f);
        decor.setScaleX(1.12f);
        decor.setScaleY(1.12f);
    }

    private static void rise(View decor) {
        spring(decor, DynamicAnimation.SCALE_X, 1f, 600f, 0.80f);
        spring(decor, DynamicAnimation.SCALE_Y, 1f, 600f, 0.80f);
        spring(decor, DynamicAnimation.ALPHA, 1f, 600f, 1f);
    }

    /** Dresses an alert and sets its window up; whether the entrance is ours. */
    private static boolean prepare(Window window, View decor, WindowManager.LayoutParams l) {
        try {
            if (window == null || decor == null || l == null || !window.isFloating() || off()) return false;
            final boolean alert = LoxyMaterial.ours(decor.getContext()) && isAlert(decor);
            if (alert) {
                dress(decor);
                final int w = l.width == WindowManager.LayoutParams.WRAP_CONTENT ? width(decor) : 0;
                if (w > 0) {
                    final Insets around = decor.getBackground() == null ? Insets.NONE
                            : decor.getBackground().getOpticalInsets();
                    l.width = w + around.left + around.right;
                }
            }
            // 384: the system's own windows (mobile data, "isn't responding", power, SIM ...) only when they are alerts
            if (!alert && (l.type < WindowManager.LayoutParams.FIRST_APPLICATION_WINDOW
                    || l.type > WindowManager.LayoutParams.LAST_APPLICATION_WINDOW)) {
                return false;
            }
            if (l.width == WindowManager.LayoutParams.MATCH_PARENT
                    || l.height == WindowManager.LayoutParams.MATCH_PARENT) {
                return false; // sheets and full-screen dialogs keep their own motion
            }
            int g = l.gravity & Gravity.VERTICAL_GRAVITY_MASK;
            if (g != 0 && g != Gravity.CENTER_VERTICAL) return false;
            TypedArray a = window.getContext().obtainStyledAttributes(new int[] {
                    android.R.attr.windowAnimationStyle, android.R.attr.backgroundDimAmount});
            int themeAnim = a.getResourceId(0, 0);
            float themeDim = a.getFloat(1, -1f);
            a.recycle();
            if (l.windowAnimations != themeAnim) return false; // the app chose its own animation
            if (Looper.myLooper() == null || !ValueAnimator.areAnimatorsEnabled()) return false;
            l.windowAnimations = com.android.internal.R.style.Animation_ImmersiveModeConfirmation;
            if ((l.flags & WindowManager.LayoutParams.FLAG_DIM_BEHIND) != 0 && themeDim >= 0f
                    && Math.abs(l.dimAmount - themeDim) < 0.001f) {
                l.dimAmount = 0.2f;
            }
            return true;
        } catch (RuntimeException e) {
            return false; // it comes as the theme says
        }
    }

    private static SpringAnimation spring(View v, DynamicAnimation.ViewProperty p, float to, float k, float z) {
        SpringAnimation s = new SpringAnimation(v, p, to);
        s.getSpring().setStiffness(k).setDampingRatio(z);
        s.setMinimumVisibleChange(p == DynamicAnimation.ALPHA ? DynamicAnimation.MIN_VISIBLE_CHANGE_ALPHA
                : DynamicAnimation.MIN_VISIBLE_CHANGE_SCALE);
        s.start();
        return s;
    }

    // ------------------------------------------------------------------ the row

    /**
     * The button row: equal widths side by side when they fit, else a full-width stack (primary on top). It also
     * gives its buttons the system button's spring press (it hears their pressed state).
     */
    static final class Row extends ViewGroup {
        Button mPositive;
        Button mNegative;
        Button mNeutral;
        /** Every button under the other in the order they were added (the crash windows). */
        boolean mInOrder;
        private boolean mStacked;
        private final int mGap;
        private final int mButtonH;
        private final java.util.HashMap<View, Boolean> mPressedShown = new java.util.HashMap<>();
        private final java.util.HashMap<View, SpringAnimation[]> mPress = new java.util.HashMap<>();

        Row(Context c) {
            super(c);
            float d = c.getResources().getDisplayMetrics().density;
            mGap = Math.round(8 * d);
            mButtonH = Math.round(BUTTON * d);
            setPadding(Math.round(20 * d), Math.round(8 * d), Math.round(20 * d), Math.round(20 * d));
            setAddStatesFromChildren(true);
            setClipChildren(false);
            setClipToPadding(false);
        }

        /** The system button's press (LoxyButton.swell: Stüdyo düğme v7, grows 8.5 % and springs back). */
        @Override
        public void childDrawableStateChanged(View child) {
            super.childDrawableStateChanged(child);
            boolean pressed = child.isPressed() && child.isEnabled();
            child.setAlpha(child.isEnabled() ? 1f : 0.4f);
            Boolean shown = mPressedShown.get(child);
            if (shown != null && shown == pressed) return;
            mPressedShown.put(child, pressed);
            if (shown == null && !pressed) return;
            SpringAnimation[] s = mPress.get(child);
            if (s == null) {
                s = new SpringAnimation[] {LoxyButton.pressSpring(child, DynamicAnimation.SCALE_X),
                        LoxyButton.pressSpring(child, DynamicAnimation.SCALE_Y)};
                mPress.put(child, s);
            }
            LoxyButton.swell(child, s[0], s[1], pressed);
        }

        /** The visible buttons in the stacked order: primary, neutral, cancel last. */
        private Button[] stackOrder() {
            return new Button[] {mPositive, mNeutral, mNegative};
        }

        int visibleCount() {
            int n = 0;
            for (int i = 0; i < getChildCount(); i++) {
                if (getChildAt(i).getVisibility() != GONE) n++;
            }
            return n;
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            int w = MeasureSpec.getSize(widthSpec);
            if (MeasureSpec.getMode(widthSpec) == MeasureSpec.UNSPECIFIED) {
                int sum = 0;
                for (int i = 0; i < getChildCount(); i++) {
                    View v = getChildAt(i);
                    if (v.getVisibility() == GONE) continue;
                    v.measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED);
                    sum += v.getMeasuredWidth() + mGap;
                }
                w = sum + getPaddingLeft() + getPaddingRight();
            }
            int inner = Math.max(0, w - getPaddingLeft() - getPaddingRight());
            int n = visibleCount();
            if (n == 0) {
                setMeasuredDimension(w, 0);
                return;
            }
            boolean side = n <= 2 && !mInOrder;
            int cw = (inner - mGap * (n - 1)) / n;
            if (side && n == 2) {
                for (int i = 0; i < getChildCount(); i++) {
                    View v = getChildAt(i);
                    if (v.getVisibility() == GONE) continue;
                    v.measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED);
                    if (v.getMeasuredWidth() > cw) side = false;
                }
            }
            mStacked = !side;
            for (int i = 0; i < getChildCount(); i++) {
                View v = getChildAt(i);
                if (v.getVisibility() == GONE) continue;
                v.measure(MeasureSpec.makeMeasureSpec(mStacked ? inner : cw, MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(mButtonH, MeasureSpec.EXACTLY));
            }
            int h = mStacked ? n * mButtonH + (n - 1) * mGap : mButtonH;
            setMeasuredDimension(w, h + getPaddingTop() + getPaddingBottom());
        }

        @Override
        protected void onLayout(boolean changed, int l, int t, int r, int b) {
            int left = getPaddingLeft();
            int top = getPaddingTop();
            int width = r - l;
            if (mStacked) {
                final Button[] three = mInOrder ? null : stackOrder();
                for (int i = 0; i < (three == null ? getChildCount() : three.length); i++) {
                    final View v = three == null ? getChildAt(i) : three[i];
                    if (v == null || v.getVisibility() == GONE) continue;
                    v.layout(left, top, left + v.getMeasuredWidth(), top + v.getMeasuredHeight());
                    top += v.getMeasuredHeight() + mGap;
                }
                return;
            }
            boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
            int x = rtl ? width - getPaddingRight() : left;
            for (int i = 0; i < getChildCount(); i++) {
                View v = getChildAt(i);
                if (v.getVisibility() == GONE) continue;
                int cw = v.getMeasuredWidth();
                if (rtl) {
                    v.layout(x - cw, top, x, top + v.getMeasuredHeight());
                    x -= cw + mGap;
                } else {
                    v.layout(x, top, x + cw, top + v.getMeasuredHeight());
                    x += cw + mGap;
                }
            }
        }
    }
}
