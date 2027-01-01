/*
 * Copyright (C) 2027 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy.home;

import android.content.Context;
import android.content.res.Resources;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemProperties;
import android.text.TextUtils;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.annotation.XmlRes;
import androidx.preference.ListPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceGroup;
import androidx.preference.PreferenceScreen;

import com.android.settingslib.widget.FooterPreference;
import com.android.settingslib.widget.IllustrationPreference;
import com.android.settingslib.widget.TopIntroPreference;
import com.android.settingslib.widget.UntitledPreferenceCategory;
import com.loxy.common.LoxyColors;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Lays the rows of a page out the way it was drawn (item 417.3): what the page shows on top, the sections in their
 * order, short names, one short explanation where one is needed. The plans are files in assets/loxy_pages, one per
 * page (named after its XML), made from the drawn pages by tools/liste/esle.py.
 *
 * <p>The rows stay Android's own, with their keys, controllers and switches: a row only gets another place and name.
 * A row no plan names stays on the page, behind the rows it stood behind. Rows that stood straight on the page stay
 * there (Android's code removes some of them from the page itself); a section of them starts with a {@link Heading}.
 * A section whose rows come from one of Android's own groups keeps that group, for the code that fills or hides it.
 *
 * <p>The plans are written in Turkish; in another language the page keeps Android's own order and words.
 */
public final class LoxyPagePlan {
    private static final String TAG = "LoxyPagePlan";
    private static final String FOLDER = "loxy_pages/";
    /** In front of whatever a page adds while it runs; the room between two places is for tiles of other apps. */
    private static final int FIRST = -1_000_000;
    private static final int STEP = 1000;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private LoxyPagePlan() {}

    /** A section of ours: before rows straight on the page (then it is empty itself) or with rows in it. */
    private static final class Heading extends PreferenceCategory {
        Heading(Context c, @Nullable CharSequence title) {
            super(c);
            setPersistent(false);
            look(this, title);
        }
    }

    /** Without a name a group is only the space between two cards. */
    private static void look(PreferenceCategory g, @Nullable CharSequence title) {
        boolean named = !TextUtils.isEmpty(title);
        g.setTitle(named ? title : null);
        if (!named && plain(g)) g.setLayoutResource(new UntitledPreferenceCategory(g.getContext()).getLayoutResource());
    }

    /** A group that shows nothing of its own but its name. */
    private static boolean plain(PreferenceCategory g) {
        return g.getClass() == PreferenceCategory.class || g instanceof UntitledPreferenceCategory || g instanceof Heading;
    }

    /** One of Android's groups on the page: what Android wants with it, and what we made of that. */
    private static final class Group {
        final PreferenceCategory it;
        boolean wanted;
        boolean shown;
        /** Where rows from elsewhere stand while Android hides this group. */
        @Nullable Heading shelter;

        Group(PreferenceCategory it) {
            this.it = it;
            wanted = shown = it.isVisible();
        }
    }

    /** A row that the plan took out of the group Android had it in, or put into another one. */
    private static final class Moved {
        final Preference it;
        /** Null: it stood straight on the page. */
        @Nullable final Group home;
        /** Null: it stands straight on the page now. */
        @Nullable final Group host;
        int order;

        Moved(Preference it, @Nullable Group home, @Nullable Group host) {
            this.it = it;
            this.home = home;
            this.host = host;
        }
    }

    /**
     * What was made of the page. It is kept on the page as a group nobody sees, which also holds Android's pictures
     * and sentences that the head of the page replaces and the rows the head stands for: their code still finds them.
     */
    private static final class Plan extends PreferenceCategory {
        int next = FIRST;
        @Nullable int[] color;
        final List<Group> groups = new ArrayList<>();
        final List<Moved> moved = new ArrayList<>();
        /** Our pieces among Android's rows. */
        final List<Preference> own = new ArrayList<>();
        /** The place beside the big title while the page is on show, and the main switch that stands there. */
        @Nullable LoxyTitleSwitch title;
        @Nullable Preference main;
        boolean waiting;

        Plan(Context c) {
            super(c);
            setPersistent(false);
            setVisible(false);
            setOrder(Integer.MAX_VALUE - 2);
        }

        /** Some pages empty themselves to fill in their list again; what is ours comes back then. */
        @Override
        protected void onPrepareForRemoval() {
            PreferenceGroup page = getParent();
            super.onPrepareForRemoval();
            if (!(page instanceof PreferenceScreen)) return;
            // the page may put the same rows back at once, and a row can only be added when it is free
            removeAll();
            for (Moved m : moved) {
                if (m.home == null && m.host != null && m.it.getParent() == m.host.it) m.host.it.removePreference(m.it);
            }
            MAIN.post(() -> {
                if (getParent() != null || of((PreferenceScreen) page) != null) return;
                for (Moved m : moved) {
                    if (m.home != null && m.it.getParent() == null) m.home.it.addPreference(m.it);
                }
                page.addPreference(this);
                for (Preference p : own) if (p.getParent() == null) page.addPreference(p);
                settle((PreferenceScreen) page);
            });
        }
    }

    @Nullable
    private static Plan of(@Nullable PreferenceScreen screen) {
        for (int i = screen == null ? -1 : screen.getPreferenceCount() - 1; i >= 0; i--) {
            if (screen.getPreference(i) instanceof Plan) return (Plan) screen.getPreference(i);
        }
        return null;
    }

    // ------------------------------------------------------------------ asked by the page

    /** What is on the page before a file adds its rows. */
    public static Set<Preference> before(@Nullable PreferenceScreen screen) {
        Set<Preference> out = Collections.newSetFromMap(new IdentityHashMap<>());
        for (int i = 0; screen != null && i < screen.getPreferenceCount(); i++) out.add(screen.getPreference(i));
        return out;
    }

    /** The colour of the page (a pair of {@link LoxyColors}), null when its plan names none. */
    @Nullable
    public static int[] color(@Nullable PreferenceScreen screen) {
        Plan plan = of(screen);
        return plan == null ? null : plan.color;
    }

    /** Whether [p] is a piece of ours among Android's rows: no list of apps, languages or agents contains it. */
    public static boolean ours(@Nullable Preference p) {
        return p instanceof Heading || p instanceof LoxyPageHead || p instanceof Plan || p instanceof Foot;
    }

    /** How many rows of Android's are straight on the page; what it asks to find out whether a list is empty. */
    public static int rows(@Nullable PreferenceGroup screen) {
        int n = 0;
        for (int i = 0; screen != null && i < screen.getPreferenceCount(); i++) n += ours(screen.getPreference(i)) ? 0 : 1;
        return n;
    }

    static boolean planned(@Nullable PreferenceScreen screen) {
        return of(screen) != null;
    }

    /** The place beside the title of the page on show, null when it goes away. Returns the one it had until now. */
    @Nullable
    static LoxyTitleSwitch title(@Nullable PreferenceScreen screen, @Nullable LoxyTitleSwitch place) {
        Plan plan = of(screen);
        if (plan == null) {
            if (screen == null || place == null) return null;
            plan = new Plan(screen.getContext());
            screen.addPreference(plan);
        }
        LoxyTitleSwitch was = plan.title;
        plan.title = place;
        if (place != null) settle(screen);
        return was;
    }

    /** [p] on [screen] has another state or name; the list only follows the rows it shows. */
    public static void touched(@Nullable PreferenceGroup screen, @Nullable Preference p) {
        if (!LoxyTitleSwitch.isMain(p) || !(screen instanceof PreferenceScreen)) return;
        Plan plan = of((PreferenceScreen) screen);
        if (plan != null && plan.title != null) plan.title.changed(p);
    }

    /** Lays out the rows that the file [xml] added to [screen]; [before]: what was there already. */
    public static void arrange(@Nullable PreferenceScreen screen, @XmlRes int xml, Set<Preference> before) {
        if (screen == null || xml == 0) return;
        Context c = screen.getContext();
        if (!"tr".equals(c.getResources().getConfiguration().getLocales().get(0).getLanguage())
                || "aosp".equals(SystemProperties.get("persist.loxy.pages"))) {
            return;
        }
        List<String> lines = read(c, xml);
        if (lines == null) return;
        Plan plan = of(screen);
        if (plan == null) {
            plan = new Plan(c);
            screen.addPreference(plan);
            before.add(plan);
        }
        try {
            new Builder(plan, screen, before).run(lines);
        } catch (RuntimeException e) {
            // a page in Android's order is still a page
            Log.e(TAG, "page " + c.getResources().getResourceEntryName(xml), e);
        }
        settle(screen);
    }

    @Nullable
    private static List<String> read(Context c, @XmlRes int xml) {
        List<String> out = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(
                c.getAssets().open(FOLDER + c.getResources().getResourceEntryName(xml) + ".txt"), StandardCharsets.UTF_8))) {
            for (String s = r.readLine(); s != null; s = r.readLine()) {
                if (!s.isEmpty() && s.charAt(0) != '#') out.add(s);
            }
            return out;
        } catch (IOException | Resources.NotFoundException e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ laying out

    /** The small print of a page that had none. */
    private static final class Foot extends FooterPreference {
        Foot(Context c) {
            super(c);
            setPersistent(false);
        }
    }

    private static final class Builder {
        private final Plan plan;
        private final PreferenceScreen screen;
        private final Context c;
        /** What the file added straight to the page, in Android's order. */
        private final List<Preference> top = new ArrayList<>();
        /** The group a row stood in; none for what stood straight on the page. */
        private final Map<Preference, Group> home = new IdentityHashMap<>();
        /** The section that the rows of one of the above went to. */
        private final Map<Preference, Integer> behind = new IdentityHashMap<>();
        private final Set<Preference> placed = Collections.newSetFromMap(new IdentityHashMap<>());
        private final Map<Preference, Moved> moved = new IdentityHashMap<>();

        private final List<Preference> begin = new ArrayList<>();
        private final List<List<Preference>> sections = new ArrayList<>();
        private final List<Preference> end = new ArrayList<>();
        private final List<String> foot = new ArrayList<>();
        private final List<LoxyPageHead> heads = new ArrayList<>();

        Builder(Plan plan, PreferenceScreen screen, Set<Preference> before) {
            this.plan = plan;
            this.screen = screen;
            c = screen.getContext();
            for (int i = 0; i < screen.getPreferenceCount(); i++) {
                Preference p = screen.getPreference(i);
                if (before.contains(p)) continue;
                top.add(p);
                if (!(p instanceof PreferenceCategory)) continue;
                Group g = new Group((PreferenceCategory) p);
                plan.groups.add(g);
                for (int j = 0; j < g.it.getPreferenceCount(); j++) home.put(g.it.getPreference(j), g);
            }
        }

        void run(List<String> lines) {
            boolean keep = false;
            boolean head = false;
            for (String s : lines) {
                if (s.startsWith("c ")) plan.color = pair(s.substring(2).trim());
                keep |= s.equals("y");
                head |= s.startsWith("h ");
            }
            if (keep) {
                namesOnly(lines);
                return;
            }
            LoxyPageHead open = null;
            List<Preference> in = null;
            Group into = null;
            int place = 0;
            for (String s : lines) {
                String rest = s.length() > 2 ? s.substring(2) : "";
                // what follows the sections belongs to the end of the page
                List<Preference> where = sections.isEmpty() ? begin : end;
                if (s.charAt(0) != 'h') open = null;
                switch (s.charAt(0)) {
                    case 'h': {
                        boolean last = rest.startsWith(LoxyPageHead.DANGER);
                        if (open == null || last) {
                            open = new LoxyPageHead(c, plan.color);
                            (last ? end : where).add(open);
                            heads.add(open);
                            plan.own.add(open);
                        }
                        open.add(rest);
                        break;
                    }
                    case 'k':
                        for (String key : rest.split(",")) {
                            Preference p = find(key);
                            if (p == null || !placed.add(p)) continue;
                            put(p, null, p.getOrder());
                            where.add(p);
                        }
                        break;
                    case 'x':
                        for (String key : rest.split(",")) {
                            Preference p = find(key);
                            if (p != null && placed.add(p)) move(p, plan, plan.getPreferenceCount());
                        }
                        break;
                    case 's': {
                        int bar = rest.indexOf('|');
                        String title = rest.substring(bar + 1);
                        Preference g = bar > 0 ? find(rest.substring(0, bar)) : null;
                        in = new ArrayList<>();
                        sections.add(in);
                        place = -STEP;
                        into = g instanceof PreferenceCategory && g.getParent() == screen && placed.add(g) ? groupOf(g) : null;
                        if (into != null) {
                            look(into.it, title);
                            in.add(into.it);
                            behind.put(into.it, sections.size() - 1);
                        } else {
                            Heading h = new Heading(c, title);
                            plan.own.add(h);
                            in.add(h);
                            // a row that only marks the place for other apps' tiles
                            if (g != null && g.getParent() == screen && !(g instanceof PreferenceGroup) && placed.add(g)) in.add(g);
                        }
                        break;
                    }
                    case 'r': {
                        if (in == null) break;
                        String[] q = rest.split("\\|", -1);
                        for (String key : q[0].split(",")) {
                            Preference p = find(key);
                            if (p == null || p instanceof PreferenceGroup || !placed.add(p)) continue;
                            name(p, q[1], q.length > 2 ? q[2] : "");
                            behind.put(home.containsKey(p) ? home.get(p).it : p, sections.size() - 1);
                            put(p, into, place++);
                            if (into == null) in.add(p);
                        }
                        break;
                    }
                    case 'f':
                        foot.add(rest);
                        break;
                    default:
                }
            }
            rest(head);
        }

        /** Gives [p] to the group [into] (null = straight on the page). */
        private void put(Preference p, @Nullable Group into, int order) {
            Group from = home.get(p);
            move(p, into == null ? screen : into.it, order);
            if (from == into) return;
            Moved m = new Moved(p, from, into);
            m.order = order;
            moved.put(p, m);
            plan.moved.add(m);
        }

        /** Everything the plan does not name finds its place, and all of it gets its order. */
        private void rest(boolean head) {
            List<Preference> switches = new ArrayList<>();
            List<Preference> early = new ArrayList<>();
            int last = -1;
            for (Preference p : top) {
                if (behind.containsKey(p)) last = behind.get(p);
                if (placed.contains(p) || p instanceof FooterPreference) continue;
                if (LoxyTitleSwitch.isMain(p)) {
                    switches.add(p);
                } else if (head && (p instanceof IllustrationPreference || p instanceof TopIntroPreference)) {
                    move(p, plan, plan.getPreferenceCount());
                } else if (last < 0) {
                    early.add(p);
                } else {
                    sections.get(last).add(p);
                }
            }
            order(switches);
            order(begin);
            order(early);
            for (List<Preference> s : sections) order(s);
            order(end);
            for (Preference p : plan.own) if (p.getParent() == null) screen.addPreference(p);
            for (LoxyPageHead h : heads) {
                for (String key : h.keys()) {
                    Preference p = find(key);
                    if (p != null && !(p instanceof PreferenceGroup) && placed.add(p)) move(p, plan, plan.getPreferenceCount());
                }
            }
            footer();
            screen.setInitialExpandedChildrenCount(Integer.MAX_VALUE);
        }

        private void order(List<Preference> line) {
            for (Preference p : line) {
                plan.next += STEP;
                p.setOrder(plan.next);
                if (moved.containsKey(p)) moved.get(p).order = plan.next;
            }
        }

        private void footer() {
            if (foot.isEmpty()) return;
            String words = String.join("\n\n", foot);
            for (Preference p : top) {
                if (!(p instanceof FooterPreference)) continue;
                p.setTitle(words);
                return;
            }
            Foot f = new Foot(c);
            f.setTitle(words);
            plan.own.add(f);
            screen.addPreference(f);
        }

        /** The telephone puts the rows of this page in order itself: they only get their names. */
        private void namesOnly(List<String> lines) {
            for (String s : lines) {
                if (s.startsWith("f ")) foot.add(s.substring(2));
                if (!s.startsWith("r ") && !s.startsWith("s ")) continue;
                String[] q = s.substring(2).split("\\|", -1);
                for (String key : q[0].split(",")) {
                    Preference p = find(key);
                    if (p == null) continue;
                    if (s.charAt(0) == 'r') {
                        name(p, q[1], q.length > 2 ? q[2] : "");
                    } else if (p instanceof PreferenceCategory && !q[1].isEmpty()) {
                        p.setTitle(q[1]);
                    }
                }
            }
            footer();
        }

        @Nullable
        private Preference find(String key) {
            return key.isEmpty() ? null : screen.findPreference(key);
        }

        @Nullable
        private Group groupOf(Preference p) {
            for (Group g : plan.groups) if (g.it == p) return g;
            return null;
        }
    }

    /** The name of the drawn page, and its explanation; what the row tells of itself later still wins. */
    private static void name(Preference p, String title, String words) {
        // a name the telephone gives itself: an app, an account, a schedule
        if (title.isEmpty()) return;
        p.setTitle(title);
        // a list's summary is the pattern its chosen entry is shown with
        if (p.getSummaryProvider() != null || p instanceof ListPreference) return;
        p.setSummary(words.isEmpty() ? null : words);
    }

    static void move(Preference p, PreferenceGroup to, int order) {
        PreferenceGroup from = p.getParent();
        if (from != to && from != null) from.removePreference(p);
        p.setOrder(order);
        if (from != to) to.addPreference(p);
    }

    /** A colour of the plan by its name. */
    @Nullable
    static int[] pair(String name) {
        switch (name) {
            case "RED": return LoxyColors.RED;
            case "ORANGE": return LoxyColors.ORANGE;
            case "YELLOW": return LoxyColors.YELLOW;
            case "GREEN": return LoxyColors.GREEN;
            case "MINT": return LoxyColors.MINT;
            case "TEAL": return LoxyColors.TEAL;
            case "CYAN": return LoxyColors.CYAN;
            case "BLUE": return LoxyColors.BLUE;
            case "INDIGO": return LoxyColors.INDIGO;
            case "PURPLE": return LoxyColors.PURPLE;
            case "PINK": return LoxyColors.PINK;
            case "BROWN": return LoxyColors.BROWN;
            case "GRAY": return LoxyColors.GRAY;
            default: return null;
        }
    }

    // ------------------------------------------------------------------ while the page is open

    /** Rows came, went or were hidden on [screen]: the sections follow, before the list is shown anew. */
    public static void changed(@Nullable PreferenceGroup screen) {
        Plan plan = screen instanceof PreferenceScreen ? of((PreferenceScreen) screen) : null;
        if (plan == null || plan.waiting) return;
        plan.waiting = true;
        MAIN.post(() -> {
            plan.waiting = false;
            settle((PreferenceScreen) screen);
        });
    }

    /** No name without rows under it, and no row that Android hides with its group. */
    public static void settle(@Nullable PreferenceScreen screen) {
        Plan plan = of(screen);
        if (plan == null) return;
        for (Group g : plan.groups) {
            if (g.it.isVisible() != g.shown) g.wanted = g.it.isVisible();
        }
        for (Moved m : plan.moved) {
            // what Android's code took off the page stays off it
            if (m.it.getParent() == null) continue;
            PreferenceGroup to = screen;
            if (m.home != null && !m.home.wanted) {
                to = m.home.it;
            } else if (m.host != null) {
                to = m.host.wanted ? m.host.it : shelter(screen, m.host);
            }
            if (m.it.getParent() != to && (to == screen || to.getParent() != null)) move(m.it, to, m.order);
        }
        for (Group g : plan.groups) {
            boolean show = g.wanted && (any(g.it) || !plain(g.it));
            if (show != g.it.isVisible()) g.it.setVisible(show);
            g.shown = show;
            if (g.shelter != null && any(g.shelter) != g.shelter.isVisible()) g.shelter.setVisible(any(g.shelter));
        }
        for (Preference p : plan.own) if (p instanceof LoxyPageHead) ((LoxyPageHead) p).refresh();
        if (plan.title != null) plan.main = plan.title.look(screen, plan, plan.main);
        headings(screen);
    }

    private static Heading shelter(PreferenceScreen screen, Group g) {
        if (g.shelter == null) {
            g.shelter = new Heading(screen.getContext(), g.it.getTitle());
            g.shelter.setOrder(g.it.getOrder());
            screen.addPreference(g.shelter);
        }
        return g.shelter;
    }

    private static boolean any(PreferenceGroup g) {
        for (int i = 0; i < g.getPreferenceCount(); i++) if (g.getPreference(i).isVisible()) return true;
        return false;
    }

    /** A heading is there while a row stands between it and the next piece of the page. */
    private static void headings(PreferenceScreen screen) {
        List<Preference> all = new ArrayList<>();
        for (int i = 0; i < screen.getPreferenceCount(); i++) all.add(screen.getPreference(i));
        Collections.sort(all);
        Heading open = null;
        boolean row = false;
        for (Preference p : all) {
            boolean heading = p instanceof Heading && ((Heading) p).getPreferenceCount() == 0;
            if (heading || p instanceof PreferenceGroup || p instanceof FooterPreference) {
                if (open != null && open.isVisible() != row) open.setVisible(row);
                open = heading ? (Heading) p : null;
                row = false;
            } else {
                row |= p.isVisible();
            }
        }
        if (open != null && open.isVisible() != row) open.setVisible(row);
    }
}
