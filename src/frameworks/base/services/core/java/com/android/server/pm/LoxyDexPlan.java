/*
 * Copyright (C) 2027 Loxy OS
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

package com.android.server.pm;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.database.ContentObserver;
import android.os.CancellationSignal;
import android.os.Environment;
import android.os.FileUtils;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.os.SystemProperties;
import android.os.SystemService;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.Slog;

import com.android.server.LocalManagerRegistry;
import com.android.server.art.ArtManagerLocal;
import com.android.server.art.ReasonMapping;
import com.android.server.art.model.ArtFlags;
import com.android.server.art.model.BatchDexoptParams;
import com.android.server.art.model.DexoptParams;
import com.android.server.art.model.DexoptResult;
import com.android.server.art.model.DexoptStatus;
import com.android.server.pm.pkg.AndroidPackage;
import com.android.server.pm.pkg.AndroidPackageSplit;
import com.android.server.pm.pkg.PackageState;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Loxy 406.9: what happens to the apps in the first start after an update.
 *
 * <p>The profile is chosen under Software update, For the curious: {@code hizli} only checks the code, {@code dengeli} compiles
 * what one uses, {@code tam} all of it, and {@code ozel} compiles the apps that are chosen, and no others. Before anything is
 * compiled the boot animation (cmds/bootanimation/LoxyUpdateScene.cpp) shows which apps it will be, how much dex code they
 * hold and about how much it will be afterwards. It begins after a yes; without one the phone starts as it is, and ART does its
 * usual work at night.
 *
 * <p>The estimate is no guess: what an app was compiled to before the update still lies on this phone, with its compiler filter
 * in its header. For an app that never was compiled this way the average of those that were is taken.
 *
 * <p>system_server and the boot animation speak through a file in {@link #DIR} (the question) and through properties (the
 * answer): the boot animation can write no file.
 */
final class LoxyDexPlan implements ArtManagerLocal.BatchDexoptStartCallback {
    private static final String TAG = "LoxyDexPlan";

    private static final String PROFILE = "persist.loxy.derleme";
    private static final String ASK = "persist.loxy.derleme.sor";
    private static final String FAST = "hizli", BALANCED = "dengeli", FULL = "tam", OWN = "ozel";

    private static final File DIR = new File("/data/misc/loxy_derleme");
    private static final File QUESTION = new File(DIR, "soru");
    /** The apps of the profile "own", one in a line. Settings writes it too. */
    private static final File CHOICE = new File(DIR, "secim");
    /** What came of it, for Settings. */
    private static final File OUTCOME = new File(DIR, "sonuc");

    private static final String ASKED = "service.bootanim.loxy.soru";
    private static final String ANSWER = "service.bootanim.loxy.cevap";
    private static final String KEEP = "service.bootanim.loxy.kaydet";
    private static final String PICKED = "service.bootanim.loxy.secim.";
    /** So many apps fit into one property, four into each hexadecimal digit. */
    private static final int PICKED_EACH = 320;
    private static final long ANSWER_FIRST_MS = 10_000;

    // How good compiled code is: not at all, checked, the parts one uses, everything.
    private static final int NONE = 0, CHECKED = 1, USED = 2, ALL = 3;
    // Bytes of compiled code for each byte of dex code, measured on the apps in our own system image (1 January 2027: 18 apps
    // with "speed", 62 with "verify"). Only for a phone on which nothing was ever compiled.
    private static final double[] FIRST_RATIO = {0., 0.04, -1., 2.78};

    /** The letters the boot animation has besides ASCII (tools/bootanim/yazi_uret.py). */
    private static final String LETTERS = "ÇÖÜçöüĞğİıŞşÂâÎîÛû·…–—×≥≤•’“”°";

    private static final class App {
        final String name;
        String label;
        long dex;
        int quality = ALL;              // the worst of its parts, as it can be used right now
        final long[] code = new long[4]; // bytes of what was compiled before, by quality
        boolean profiled;
        long after = -1;

        App(String name) {
            this.name = name;
        }
    }

    private final Context mContext;
    private static String sProfile = "";
    private static long sDex, sAfter;

    LoxyDexPlan(@NonNull Context context) {
        mContext = context;
    }

    @Override
    public void onBatchDexoptStart(@NonNull PackageManagerLocal.FilteredSnapshot snapshot,
            @NonNull String reason, @NonNull List<String> defaultPackages,
            @NonNull BatchDexoptParams.Builder builder,
            @NonNull CancellationSignal cancellationSignal) {
        if (!ReasonMapping.REASON_BOOT_AFTER_OTA.equals(reason)) return;
        try {
            final String profile = SystemProperties.get(PROFILE, BALANCED);
            final List<App> apps = look(snapshot, defaultPackages, profile);
            final Set<String> go = apps.isEmpty() ? Set.of() : decide(apps, profile);
            builder.setPackages(apps.stream().map(a -> a.name).filter(go::contains).toList());
            builder.setDexoptParams(
                    new DexoptParams.Builder(reason).setCompilerFilter(filterOf(profile)).build());
            sProfile = profile;
            sDex = apps.stream().filter(a -> go.contains(a.name)).mapToLong(a -> a.dex).sum();
            sAfter = apps.stream().filter(a -> go.contains(a.name)).mapToLong(a -> Math.max(a.after, a.dex)).sum();
            Slog.i(TAG, "Profile " + profile + ": " + go.size() + " of " + apps.size() + " apps, "
                    + sDex + " bytes of dex code, about " + sAfter + " once compiled");
        } catch (RuntimeException e) {
            // the phone has to start, whatever is wrong here; ART goes on with what it would have done by itself
            Slog.e(TAG, "No plan for the apps", e);
        }
    }

    // ---- now, because the user says so (Software update, For the curious, "Şimdi derle")

    /** Settings.Global: "dengeli:1798830000000" begins, "dur:..." ends it. */
    private static final String NOW = "loxy_derleme_simdi";
    /** "3/96 WhatsApp" while it goes on. */
    private static final String NOW_STATE = "sys.loxy.derleme";
    private CancellationSignal mNow;

    /** From here on the user's wish to compile the apps at once is heard. */
    void listen() {
        mContext.getContentResolver().registerContentObserver(Settings.Global.getUriFor(NOW), false,
                new ContentObserver(new Handler(Looper.getMainLooper())) {
                    @Override
                    public void onChange(boolean self) {
                        final String wish = Settings.Global.getString(mContext.getContentResolver(), NOW);
                        if (wish == null) return;
                        final String what = wish.split(":", 2)[0];
                        if (mNow != null) mNow.cancel();
                        mNow = null;
                        if (!List.of(FAST, BALANCED, FULL, OWN).contains(what)) return;
                        final CancellationSignal signal = mNow = new CancellationSignal();
                        new Thread(() -> compileNow(what, signal), "LoxyDexNow").start();
                    }
                });
    }

    private void compileNow(String profile, CancellationSignal signal) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
        final PackageManagerLocal pm = LocalManagerRegistry.getManager(PackageManagerLocal.class);
        int done = 0, failed = 0;
        long dex = 0, after = 0, added = 0, took = 0;
        try {
            final List<App> apps;
            try (PackageManagerLocal.FilteredSnapshot snapshot = pm.withFilteredSnapshot()) {
                final List<String> names = new ArrayList<>();
                for (PackageState state : snapshot.getPackageStates().values()) {
                    if (!state.isApex() && state.getAndroidPackage() != null) names.add(state.getPackageName());
                }
                apps = look(snapshot, names, profile);
            }
            if (OWN.equals(profile)) {
                final Set<String> chosen = readChoice();
                apps.removeIf(a -> !chosen.contains(a.name));
            }
            for (int i = 0; i < apps.size() && !signal.isCanceled(); i++) {
                final App app = apps.get(i);
                state((i + 1) + "/" + apps.size() + " " + app.label);
                final DexoptParams params = new DexoptParams.Builder(ReasonMapping.REASON_CMDLINE)
                        .setCompilerFilter(filterOf(profile)).setPriorityClass(ArtFlags.PRIORITY_BACKGROUND).build();
                try (PackageManagerLocal.FilteredSnapshot snapshot = pm.withFilteredSnapshot()) {
                    final DexoptResult result =
                            DexOptHelper.getArtManagerLocal().dexoptPackage(snapshot, app.name, params, signal);
                    if (result.getFinalStatus() == DexoptResult.DEXOPT_PERFORMED) done++;
                    if (result.getFinalStatus() == DexoptResult.DEXOPT_FAILED) failed++;
                    for (DexoptResult.PackageDexoptResult p : result.getPackageDexoptResults()) {
                        for (DexoptResult.DexContainerFileDexoptResult f : p.getDexContainerFileDexoptResults()) {
                            added += f.getSizeBytes();
                            took += f.getDex2oatWallTimeMillis();
                        }
                    }
                    dex += app.dex;
                    after += Math.max(app.after, app.dex);
                } catch (IllegalArgumentException e) {
                    Slog.w(TAG, app.name + " has gone in the meantime", e);
                }
            }
            writeOutcome(profile, done, failed, dex, after, dex + added, took);
        } catch (RuntimeException e) {
            Slog.e(TAG, "Compiling now ended early", e);
        } finally {
            // one that was stopped does not silence the one that came after it
            if (!signal.isCanceled()) state("");
            else if (mNow == null) state("");
        }
    }

    /** A property holds 91 bytes; a long name is cut, not a letter of it. */
    private static void state(String words) {
        String s = words;
        while (s.getBytes(StandardCharsets.UTF_8).length > 88) s = s.substring(0, s.length() - 1);
        SystemProperties.set(NOW_STATE, s);
    }

    private static String filterOf(String profile) {
        return switch (profile) {
            case FAST -> "verify";
            case FULL, OWN -> "speed";
            default -> "speed-profile";
        };
    }

    private static int qualityOf(@NonNull String filter) {
        if (filter.endsWith("-profile")) return USED;
        if (filter.equals("speed") || filter.equals("space") || filter.equals("everything")) return ALL;
        return filter.equals("verify") ? CHECKED : NONE;
    }

    /** The apps that would be compiled, the most recently used first, with what they hold and what they would hold. */
    private List<App> look(PackageManagerLocal.FilteredSnapshot snapshot, List<String> packages, String profile) {
        final int wanted = qualityOf(filterOf(profile));
        final ExecutorService workers = Executors.newFixedThreadPool(4);
        final List<App> all = new ArrayList<>();
        try {
            final List<Future<App>> looking = new ArrayList<>();
            for (String name : packages) looking.add(workers.submit(() -> measure(snapshot, name)));
            for (Future<App> f : looking) {
                try {
                    final App app = f.get();
                    if (app != null) all.add(app);
                } catch (ExecutionException e) {
                    Slog.w(TAG, "An app could not be looked at", e.getCause());
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            workers.shutdownNow();
        }

        // what this phone knows about the code it has compiled so far
        double dex = 0, code = 0;
        int known = 0;
        for (App app : all) {
            if (app.code[wanted] <= 0) continue;
            dex += app.dex;
            code += app.code[wanted];
            known++;
        }
        final double ratio = known >= 3 ? code / dex : FIRST_RATIO[wanted];
        final List<App> apps = new ArrayList<>();
        for (App app : all) {
            if (app.quality >= wanted) continue; // it is that good already
            if (wanted == USED && !app.profiled) continue; // nobody knows yet what of it one uses
            app.after = app.code[wanted] > 0 ? app.dex + app.code[wanted]
                    : ratio >= 0 ? (long) (app.dex * (1 + ratio)) : -1;
            apps.add(app);
        }
        return apps;
    }

    @Nullable
    private App measure(PackageManagerLocal.FilteredSnapshot snapshot, String name) {
        final PackageState state = snapshot.getPackageState(name);
        final AndroidPackage pkg = state == null ? null : state.getAndroidPackage();
        if (pkg == null) return null;
        final App app = new App(name);
        for (AndroidPackageSplit split : pkg.getSplits()) {
            if (!split.isHasCode()) continue;
            final File apk = new File(split.getPath());
            app.dex += dexBytes(apk);
            addCompiled(app, apk);
        }
        if (app.dex == 0) return null;
        for (DexoptStatus.DexContainerFileDexoptStatus s :
                DexOptHelper.getArtManagerLocal().getDexoptStatus(snapshot, name, ArtFlags.FLAG_FOR_PRIMARY_DEX)
                        .getDexContainerFileDexoptStatuses()) {
            if (s.isPrimaryDex() && s.isPrimaryAbi()) {
                app.quality = Math.min(app.quality, qualityOf(s.getCompilerFilter()));
            }
        }
        app.profiled = hasProfile(name);
        app.label = label(name);
        return app;
    }

    private static long dexBytes(File apk) {
        long bytes = 0;
        try (ZipFile zip = new ZipFile(apk)) {
            for (int i = 1; ; i++) {
                final ZipEntry entry = zip.getEntry(i == 1 ? "classes.dex" : "classes" + i + ".dex");
                if (entry == null) break;
                bytes += Math.max(0, entry.getSize());
            }
        } catch (IOException e) {
            Slog.w(TAG, "No look into " + apk.getName(), e);
        }
        return bytes;
    }

    /** Adds what [apk] was compiled to: beside it in /data/app and /system, or in the dalvik cache. */
    private static void addCompiled(App app, File apk) {
        final String name = apk.getName();
        final String base = name.endsWith(".apk") ? name.substring(0, name.length() - 4) : name;
        final String cached = apk.getPath().substring(1).replace('/', '@') + "@classes";
        for (String isa : new String[] {"arm64", "arm"}) {
            final File beside = new File(apk.getParentFile(), "oat/" + isa);
            final File cache = new File(Environment.getDataDirectory(), "dalvik-cache/" + isa);
            if (addCompiled(app, new File(cache, cached + ".dex"), new File(cache, cached + ".vdex"),
                        new File(cache, cached + ".art"))) {
                continue;
            }
            addCompiled(app, new File(beside, base + ".odex"), new File(beside, base + ".vdex"),
                    new File(beside, base + ".art"));
        }
    }

    private static boolean addCompiled(App app, File code, File checks, File image) {
        if (code.length() == 0) return false;
        final int quality = qualityOf(filterIn(code));
        if (quality == NONE) return false;
        app.code[quality] += code.length() + checks.length() + image.length();
        return true;
    }

    /** The compiler filter an oat file was made with: it stands among the first words of its header. */
    private static String filterIn(File oat) {
        final byte[] key = "compiler-filter\0".getBytes(StandardCharsets.US_ASCII);
        final byte[] head = new byte[65536];
        int length = 0;
        try (FileInputStream in = new FileInputStream(oat)) {
            for (int n; length < head.length && (n = in.read(head, length, head.length - length)) > 0;) length += n;
        } catch (IOException e) {
            return "";
        }
        for (int i = 0; i + key.length < length; i++) {
            int k = 0;
            while (k < key.length && head[i + k] == key[k]) k++;
            if (k < key.length) continue;
            final int from = i + k;
            int to = from;
            while (to < length && head[to] != 0) to++;
            return new String(head, from, to - from, StandardCharsets.US_ASCII);
        }
        return "";
    }

    private static boolean hasProfile(String name) {
        if (new File("/data/misc/profiles/ref/" + name + "/primary.prof").length() > 0) return true;
        // Only the first user's: nobody else is there so early.
        return new File("/data/misc/profiles/cur/0/" + name + "/primary.prof").length() > 0;
    }

    private String label(String name) {
        final PackageManager pm = mContext.getPackageManager();
        try {
            final ApplicationInfo info = pm.getApplicationInfo(name, PackageManager.MATCH_DISABLED_COMPONENTS);
            return readable(info.loadSafeLabel(pm, 60f,
                    TextUtils.SAFE_STRING_FLAG_TRIM | TextUtils.SAFE_STRING_FLAG_FIRST_LINE).toString(), name);
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            return name;
        }
    }

    /** A name in the letters the boot animation can write; the package's name when too little of it is left. */
    private static String readable(String label, String name) {
        final StringBuilder out = new StringBuilder();
        int lost = 0;
        for (int i = 0; i < label.length(); i++) {
            char c = label.charAt(i);
            if (LETTERS.indexOf(c) < 0 && (c < 32 || c > 126)) {
                c = Normalizer.normalize(String.valueOf(c), Normalizer.Form.NFD).charAt(0);
            }
            if (LETTERS.indexOf(c) >= 0 || (c >= 32 && c <= 126)) {
                out.append(c);
            } else {
                lost++;
            }
        }
        final String s = out.toString().trim();
        return s.isEmpty() || lost * 2 > label.length() ? name : s;
    }

    /** Asks, and says which apps it shall be. */
    private static Set<String> decide(List<App> apps, String profile) {
        final boolean own = OWN.equals(profile);
        final Set<String> kept = own ? readChoice() : Set.of();
        final Set<String> all = new HashSet<>();
        for (App app : apps) {
            if (!own || kept.contains(app.name)) all.add(app.name);
        }
        if (!SystemProperties.getBoolean(ASK, true)) return all;

        for (String p : new String[] {ANSWER, KEEP}) SystemProperties.set(p, "");
        for (int i = 0; i * PICKED_EACH < apps.size(); i++) SystemProperties.set(PICKED + i, "");
        try {
            writeQuestion(apps, profile, own, kept, all);
            SystemProperties.set(ASKED, "1");
            final String answer = waitForAnswer();
            if (!"basla".equals(answer)) return Set.of();
            if (!own) return all;
            final Set<String> picked = new HashSet<>();
            for (int i = 0; i < apps.size(); i++) {
                final String digits = SystemProperties.get(PICKED + i / PICKED_EACH);
                final int at = i % PICKED_EACH / 4;
                if (at < digits.length() && (Character.digit(digits.charAt(at), 16) >> (i % 4) & 1) == 1) {
                    picked.add(apps.get(i).name);
                }
            }
            if (SystemProperties.getBoolean(KEEP, false)) {
                // an app that needs nothing this time stays chosen for the next
                final Set<String> shown = new HashSet<>();
                for (App app : apps) shown.add(app.name);
                final Set<String> next = new HashSet<>(kept);
                next.removeAll(shown);
                next.addAll(picked);
                write(CHOICE, String.join("\n", next) + "\n");
            } else if (!kept.isEmpty()) {
                CHOICE.delete();
            }
            return picked;
        } catch (IOException e) {
            Slog.e(TAG, "The question could not be written down", e);
            return Set.of();
        } finally {
            SystemProperties.set(ASKED, "");
            QUESTION.delete();
        }
    }

    private static void writeQuestion(List<App> apps, String profile, boolean own, Set<String> kept, Set<String> chosen)
            throws IOException {
        final StringBuilder s = new StringBuilder();
        s.append("profil\t").append(profile).append('\n');
        s.append("secimli\t").append(own ? 1 : 0).append('\n');
        s.append("kayitli\t").append(kept.isEmpty() ? 0 : 1).append('\n');
        s.append("bos\t").append(Environment.getDataDirectory().getUsableSpace()).append('\n');
        for (App app : apps) {
            s.append("uygulama\t").append(app.name).append('\t').append(app.dex).append('\t').append(app.after).append('\t')
                    .append(chosen.contains(app.name) ? 1 : 0).append('\t').append(app.label).append('\n');
        }
        write(QUESTION, s.toString());
    }

    /** The boot animation counts down by itself; here it is only made sure that somebody is there who asks. */
    private static String waitForAnswer() {
        final long first = SystemClock.elapsedRealtime() + ANSWER_FIRST_MS;
        while (true) {
            final String answer = SystemProperties.get(ANSWER);
            if (answer.equals("basla") || answer.equals("gec")) return answer;
            if (answer.isEmpty() && SystemClock.elapsedRealtime() > first) return "";
            if (!SystemService.isRunning("bootanim")) return "";
            SystemClock.sleep(50);
        }
    }

    private static Set<String> readChoice() {
        try {
            final Set<String> names = new HashSet<>(Files.readAllLines(CHOICE.toPath()));
            names.remove("");
            return names;
        } catch (IOException e) {
            return Set.of();
        }
    }

    /** The folder hands its group on, so the boot animation can read what lies in it. */
    private static void write(File file, String words) throws IOException {
        final File fresh = new File(DIR, file.getName() + ".yeni");
        try (FileOutputStream out = new FileOutputStream(fresh)) {
            out.write(words.getBytes(StandardCharsets.UTF_8));
        }
        FileUtils.setPermissions(fresh, 0640, -1, -1);
        if (!fresh.renameTo(file)) throw new IOException("No " + file);
    }

    /** Writes down what really came of it: Settings shows it next to the estimate. */
    static void onDone(@NonNull DexoptResult result) {
        if (!ReasonMapping.REASON_BOOT_AFTER_OTA.equals(result.getReason()) || sProfile.isEmpty()) return;
        int done = 0, failed = 0;
        long added = 0, longest = 0;
        for (DexoptResult.PackageDexoptResult p : result.getPackageDexoptResults()) {
            if (p.getStatus() == DexoptResult.DEXOPT_PERFORMED) done++;
            if (p.getStatus() == DexoptResult.DEXOPT_FAILED) failed++;
            for (DexoptResult.DexContainerFileDexoptResult f : p.getDexContainerFileDexoptResults()) {
                added += f.getSizeBytes();
                longest += f.getDex2oatWallTimeMillis();
            }
        }
        writeOutcome(sProfile, done, failed, sDex, sAfter, sDex + added, longest);
    }

    private static void writeOutcome(String profile, int done, int failed, long dex, long estimate, long after, long tookMs) {
        try {
            write(OUTCOME, "zaman\t" + System.currentTimeMillis() + "\nprofil\t" + profile + "\nuygulama\t" + done
                    + "\nolmadi\t" + failed + "\ndex\t" + dex + "\ntahmin\t" + estimate + "\nsonra\t" + after
                    + "\nsure\t" + tookMs + "\n");
        } catch (IOException e) {
            Slog.w(TAG, "The outcome could not be written down", e);
        }
    }
}
