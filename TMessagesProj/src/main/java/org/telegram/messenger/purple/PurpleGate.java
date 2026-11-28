/*
 * This is the source code of Purple Telegram for Android.
 *
 * The seam between the Work Mode core and Telegram's data model. The core knows
 * about bare peer ids and chat kinds; this class is the only place that turns a
 * TLRPC.Dialog into those, and the only place that decides whether a row belongs
 * in the chat list.
 *
 * Hiding is a view, not an edit: nothing here ever touches the model. A hidden
 * chat is still in MessagesController's dialogs, still pinned, still reachable
 * from the forward picker and from search - it is simply left out of the list
 * DialogsActivity draws. See docs/purple/work_mode.md, "Hiding is a view, not an
 * edit".
 */

package org.telegram.messenger.purple;

import android.os.SystemClock;
import android.text.TextUtils;


import org.telegram.messenger.AccountInstance;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MediaDataController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.NotificationsController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLRPC;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;

public final class PurpleGate {

    /**
     * The two errors {@code PurpleCore.Loaded.failed} produces, meaning the
     * bridge answered nothing at all rather than answering "your settings.toml
     * does not parse". Only these mean the previous resolution has to be kept:
     * a parse failure still comes back with a usable resolution in it.
     */
    private static final String ERROR_NO_RESULT = "no result from the core";
    private static final String ERROR_BAD_RESULT = "bad result from the core";

    private static final Charset UTF_8 = Charset.forName("UTF-8");

    /**
     * Tested first by every hot path. While false the app must behave exactly
     * like stock, so it stays false until a non-normal preset has actually been
     * loaded - a missing settings.toml, a broken one, or a build without the
     * native library all leave it alone.
     */
    private static volatile boolean filtering;

    /** The last resolution we could compute, or null before the first load. */
    private static volatile PurpleCore.Loaded loaded;
    private static PurpleGlobalChoiceProgress acceptedSupportedSource;

    private static volatile boolean everLoaded;

    /**
     * Whether the running resolution came from settings.toml.good rather than
     * from settings.toml. Shown in the picker: a preset running off a copy the
     * user cannot see is the kind of thing that has to be said out loud.
     */
    private static volatile boolean usedLastGood;

    private static final Object cacheLock = new Object();

    /** Throttles the per-pass counting line, which a scrolling list would flood. */
    private static volatile long lastCountLog;

    /** The same, for the folder strip, which is rebuilt on every accessor call. */
    private static volatile long lastFolderLog;

    /** The same, for the counter line, which a burst of recounts would flood. */
    private static volatile long lastCounterLog;

    /**
     * How long a delta that could not be applied waits for the recount it asked
     * for. See {@link #recountSoon}.
     *
     * Long enough to swallow a burst, which is the only reason to wait at all: a
     * getDifference that delivers messages to a dozen chats runs the
     * incremental pass a dozen times within a few hundred milliseconds, and one
     * rebuild at the end of that is worth twelve. Short enough that nobody sees
     * the wait: the eye takes longer than this to travel from a notification to
     * the chat list, and the number it lands on is the one the last full recount
     * left, not a wrong one.
     *
     * And a second reason for this length rather than a shorter one. The
     * evidence a recount leaves is {@link #logCounters}, throttled to one line a
     * second; at half a second the log would show fewer recounts than actually
     * ran, which is the worst thing a diagnostic can do. At a second and a half
     * every recount this schedules can leave its line behind it.
     */
    private static final long RECOUNT_DELAY_MS = 1500L;

    /**
     * When the recount already on its way for each account is due, so that a
     * burst of held-back deltas asks for one rebuild and not one each.
     *
     * A deadline rather than a flag something has to come back and clear, which
     * is one fewer way to get stuck: nothing here can leave an account believing
     * forever that a rebuild is on its way, because the window ends by itself
     * whether or not the runnable it was taken for ever ran. Only the request is
     * suppressed, never the rebuild.
     *
     * Under a lock because array elements are not volatile and this is written
     * from whichever storage thread held a delta back.
     */
    private static final long[] recountDue = new long[UserConfig.MAX_ACCOUNT_COUNT];

    private static final Object recountLock = new Object();

    /**
     * Bumped by every reload. The chat list watches it to notice that the strip
     * it is holding was built for a different preset: the tab the user is on is
     * an index into a list whose membership just changed, so an index that is
     * still in range now means a different folder.
     */
    private static volatile int generation;

    /**
     * Fired when the earliest "until" decision runs out. A reload is the whole
     * of it: the bridge prunes what has expired and hands the file back.
     */
    private static final Runnable OVERRIDE_OVER = () -> reload("an until expired");

    /**
     * Where an extra view's filter id starts.
     *
     * The same reserved base the desktop fork uses, and far above any id the
     * server hands out. These filters live only in the display accessor, so an
     * id never reaches a request - but one that could collide with a real
     * folder's would be a trap for anything that ever looked one up.
     */
    private static final int VIEW_ID_BASE = 0x50555250;

    /** Telegram's Archive, which is a folder id rather than a chat. */
    private static final int ARCHIVE_FOLDER_ID = 1;

    private PurpleGate() {
    }

    /**
     * Whether a preset is hiding anything at all.
     *
     * @return false when the app should behave exactly like stock
     */
    public static boolean filtering() {
        PurplePeekForeground.beforeUse();
        return filtering;
    }

    public static boolean filtering(int currentAccount) {
        PurplePeekForeground.beforeUse();
        return filtering && !PurpleWorkMode.stock(currentAccount);
    }

    /** The resolution now in force, or null if nothing has been loaded yet. */
    public static PurpleCore.Loaded state() {
        PurplePeekForeground.beforeUse();
        return loaded;
    }

    public static PurpleCore.Loaded state(int account) {
        PurplePeekForeground.beforeUse();
        return PurpleWorkMode.project(account, loaded);
    }

    /** Whether the running resolution came from the last good copy. */
    public static boolean usedLastGood() {
        return usedLastGood;
    }

    /** Changes whenever the resolution is reloaded. See {@link #generation}. */
    public static int generation() {
        return generation;
    }

    /**
     * Whether the folder strip is anything other than the account's own
     * folders, in the account's own order.
     *
     * This, and not {@link #filtering()}, is what guards folder reordering:
     * a preset whose whole selection is {@code "*ALL"} leaves the strip
     * identical to the account's, so dragging a tab still means what it says.
     * Mirrors the desktop fork's {@code Purple::FoldersRestricted()}.
     */
    public static boolean foldersRestricted(int currentAccount) {
        if (!filtering(currentAccount)) {
            return false;
        }
        final PurpleCore.Loaded current = PurpleWorkMode.project(currentAccount, loaded);
        if (current == null) {
            return false;
        }
        // Extra views sit on the strip too, so a strip index is no longer the
        // real list's index shifted by one. Checked before the peek, because a
        // peek reveals folders and leaves the extra views exactly where they
        // were - the desktop's order, and the reason this is no longer one line.
        if (!current.views.isEmpty()) {
            return true;
        }
        // A peek puts the whole strip back in the account's own order, so a
        // strip index means a server-side position again and dragging is safe.
        return !current.clock.peeking && current.foldersRestricted;
    }

    /** Whether a peek is currently revealing what the preset hides. */
    public static boolean peeking() { return peeking(UserConfig.selectedAccount); }

    public static boolean peeking(int account) {
        PurplePeekForeground.beforeUse();
        final PurpleCore.Loaded current = PurpleWorkMode.project(account, loaded);
        return current != null && current.clock.peeking;
    }

    /**
     * Whether the Premium features this client alone withholds are unlocked -
     * `[premium] enabled_p` in settings.toml, on unless it says otherwise.
     *
     * Answers **true** before anything has been loaded, and after a load that
     * failed, because that is what the file's own default says and what a
     * missing file means. Every other gate here defaults to "stock behaviour"
     * on the way in; this one cannot, or a fresh install would withhold
     * something the settings it has not read yet would grant.
     *
     * ensureLoaded() rather than a bare read, for the same reason
     * getNotifyOverride does it: these call sites are reached on paths that a
     * chat list has never necessarily touched. After the first call it is one
     * volatile read.
     */
    public static boolean localPremium() {
        ensureLoaded();
        final PurpleCore.Loaded current = loaded;
        return current == null || current.premium;
    }

    /**
     * settings.toml as it is on disk right now, or null if it is not there.
     *
     * Read fresh rather than remembered: everything that edits the file splices
     * the bytes it was handed, so working from a copy taken earlier would write
     * back a file that had moved on.
     */
    public static byte[] settingsBytes() {
        return readSettings();
    }

    /**
     * The settings.toml the running resolution was built from - its length and
     * SHA-256 - or null when there was no file to read.
     *
     * Kept for one caller: {@link PurpleWatcher} has to tell an edit somebody
     * else made from the echo of the app's own write, which has already
     * reloaded synchronously by the time the watcher hears about it. The
     * desktop fork does the same comparison in {@code purple_config.cpp}.
     */
    private static volatile String settingsFingerprint;

    /** Length and SHA-256 of these bytes, or null for "there is no file". */
    private static String fingerprintOf(byte[] settings) {
        if (settings == null) {
            return null;
        }
        try {
            final byte[] sum = MessageDigest.getInstance("SHA-256").digest(settings);
            final StringBuilder out = new StringBuilder(sum.length * 2 + 12);
            out.append(settings.length).append(':');
            for (int a = 0; a < sum.length; ++a) {
                out.append(Character.forDigit((sum[a] >> 4) & 0xf, 16))
                        .append(Character.forDigit(sum[a] & 0xf, 16));
            }
            return out.toString();
        } catch (NoSuchAlgorithmException e) {
            // Then nothing can be compared, and every event is a real one.
            FileLog.e(e);
            return null;
        }
    }

    /**
     * Whether these bytes are the settings.toml the resolution already runs on.
     *
     * False whenever either side is unknown, which is the safe direction: a
     * file that has just been deleted, or one that could not be digested, is
     * reported as a change and gets its reload.
     */
    public static boolean runningSettings(byte[] settings) {
        final String known = settingsFingerprint;
        final String candidate = fingerprintOf(settings);
        return known != null && known.equals(candidate);
    }

    private static File peekLoadedFile;
    private static String peekLoadedGlobal;
    private static PurpleAccountFileSnapshot peekLoadedPrimary;
    private static PurpleAccountFileSnapshot peekLoadedGood;

    public static final class PeekSettings {
        public final int account;
        public final PurpleAccountPeek.Session session;
        public final PurpleAccountPeek.Clock clock;
        private final PurpleCore.Loaded globalState;
        public final PurplePeekSnapshot snapshot;
        public final PurpleCore.Loaded state;
        public final int generation;
        private final File file;
        private final String global;
        private final PurpleAccountFileSnapshot primary;
        private final PurpleAccountFileSnapshot good;

        private PeekSettings(int account, File file, String global, PurpleAccountFileSnapshot primary,
                PurpleAccountFileSnapshot good, PurpleCore.Loaded state, int generation) {
            this.account = account;
            globalState = state;
            session = PurpleAccountPeek.capture(account);
            clock = session == null ? null : session.clock();
            this.file = file;
            this.global = global;
            this.primary = primary;
            this.good = good;
            this.snapshot = PurplePeekSnapshot.captured(primary.bytes, (int) PurpleSettings.MAX_SIZE);
            this.state = PurpleWorkMode.project(account, state);
            this.generation = generation;
        }
    }

    public static PeekSettings peekSettings() { return peekSettings(UserConfig.selectedAccount); }

    public static PeekSettings peekSettings(int account) {
        ensureLoaded();
        File file = PurpleAccountSettings.globalFile();
        String global = PurpleAccountOwner.global();
        PurpleAccountFileSnapshot primary = PurpleAccountFileSnapshot.read(file);
        PurpleAccountFileSnapshot good = PurpleAccountFileSnapshot.read(new File(file.getPath() + ".good"));
        if (primary.status == PurpleAccountFileSnapshot.Status.ReadError
                || good.status == PurpleAccountFileSnapshot.Status.ReadError) return null;
        if (!file.equals(peekLoadedFile) || !java.util.Objects.equals(global, peekLoadedGlobal)
                || !primary.same(peekLoadedPrimary) || !good.same(peekLoadedGood)
                || loaded == null || !loaded.ok) {
            reload("peek settings", primary.bytes);
        }
        PeekSettings result = new PeekSettings(account, file, global, primary, good, loaded, generation);
        return currentPeekSettings(result) ? result : null;
    }

    public static boolean currentPeekSettings(PeekSettings settings) {
        return settings != null && settings.state != null && settings.state.ok
                && (settings.session == null || PurplePeekForeground.mayUse(settings.session.identity))
                && (settings.session == null ? loaded == settings.globalState
                    : settings.session.matches(settings.clock))
                && settings.file.equals(peekLoadedFile)
                && java.util.Objects.equals(settings.global, peekLoadedGlobal)
                && settings.primary.same(peekLoadedPrimary) && settings.good.same(peekLoadedGood)
                && java.util.Objects.equals(settings.global, PurpleAccountOwner.global())
                && settings.file.equals(PurpleAccountSettings.globalFile())
                && settings.primary.matches(settings.file)
                && settings.good.matches(new File(settings.file.getPath() + ".good"));
    }

    public static boolean currentPeekEditSettings(PeekSettings settings) {
        return currentPeekSettings(settings) && !usedLastGood
                && PurpleAccountOwner.ready()
                && settings.file.equals(PurpleAccountSettings.globalFile())
                && settings.primary.status == PurpleAccountFileSnapshot.Status.Present;
    }

    public static boolean samePeekSettings(PeekSettings first, PeekSettings second) {
        return first != null && second != null && first.file.equals(second.file)
                && java.util.Objects.equals(first.global, second.global)
                && first.primary.same(second.primary) && first.good.same(second.good);
    }

    /** Whether anything has loaded the gate yet, so a later owner plan knows to reload it. */
    static boolean everLoaded() {
        return everLoaded;
    }

    /** Loads settings.toml and state.toml once, the first time anyone asks. */
    public static void ensureLoaded() {
        if (everLoaded) {
            return;
        }
        ensureLoadedLocked();
    }

    private static synchronized void ensureLoadedLocked() {
        if (everLoaded) {
            return;
        }
        // Set before reloading, not after: reload() posts a chat list refresh,
        // and a refresh that came back round to ensureLoaded() would recurse.
        everLoaded = true;
        reload("first use");
        // Only now, so the watch is never the thing that triggers the first
        // load: it exists to notice the file changing afterwards.
        PurpleWatcher.start();
        PurpleMediaReply.invalidate();
    }

    /**
     * Rereads both files, resolves the active preset and refreshes every chat
     * list.
     *
     * A load that fails outright - no native library, or a bridge that answered
     * nothing - leaves the previous resolution running rather than falling back
     * to normal. Unhiding every chat the user hid, because a file was half
     * written or a library was missing, is the one failure that must not happen.
     *
     * @param reason what asked for the reload, for the log line
     */
    public static void reload(String reason) {
        reload(reason, readSettings());
    }

    public static void reloadAccountFiles(String reason) {
        reload(reason);
    }

    static void reloadGlobalChoice(String reason, PurpleGlobalChoiceModel.ActivationSource source) {
        reload(reason, source.settings, source);
    }

    private static void reload(String reason, byte[] settings) { reload(reason, settings, null); }

    private static void reload(String reason, byte[] settings, PurpleGlobalChoiceModel.ActivationSource choice) {
        try (PurpleGateLoad.Batch batch = new PurpleGateLoad.Batch(peekLoadedGlobal != null
                && !java.util.Objects.equals(peekLoadedGlobal, PurpleAccountOwner.global()))) {
            try { reloadResolved(reason, settings, choice, batch); }
            finally { if (batch.repairNeeded()) repairReload(); }
        } catch (RuntimeException | LinkageError e) { FileLog.e(e); }
    }

    private static void repairReload() { PurpleGateReloadRetry.request(); }

    private static void reloadResolved(String reason, byte[] settings, PurpleGlobalChoiceModel.ActivationSource choice,
            PurpleGateLoad.Batch batch) {
        final File peekFile = PurpleAccountSettings.globalFile();
        final String peekGlobal = PurpleAccountOwner.global();
        final PurpleAccountFileSnapshot peekPrimary = PurpleAccountFileSnapshot.read(peekFile);
        final PurpleAccountFileSnapshot peekGood = PurpleAccountFileSnapshot.read(new File(peekFile.getPath() + ".good"));
        final byte[] state = PurpleState.read();
        PurpleGlobalChoiceReload reloadPolicy = null;
        PurpleGlobalChoiceProgress.Use retainedUse = null;
        PurpleGlobalChoiceProgress.Current loadContext = () -> true;
        if (choice == null) {
            try {
                final File policyRoot = PurpleAccountFiles.root();
                final String policyOwner = PurpleAccountOwner.owner();
                final String policyGlobal = PurpleAccountOwner.global();
                final long policyRevision = PurpleAccountOwner.revision();
                final long policyRole = PurpleAccountOwner.roleEpoch();
                final long policyGeneration = PurpleAccountSettings.generation();
                final long policyEpoch = PurpleAccountSettings.epochNative();
                final int policyGate = generation;
                final boolean policyReady = PurpleAccountOwner.ready();
                loadContext = () -> java.util.Objects.equals(policyOwner, PurpleAccountOwner.owner())
                                && java.util.Objects.equals(policyGlobal, PurpleAccountOwner.global())
                                && policyRevision == PurpleAccountOwner.revision() && policyRole == PurpleAccountOwner.roleEpoch()
                                && policyGeneration == PurpleAccountSettings.generation() && policyEpoch == PurpleAccountSettings.epochNative()
                                && policyGate == generation && policyReady == PurpleAccountOwner.ready()
                                && policyRoot.equals(PurpleAccountFiles.root()) && peekFile.equals(PurpleAccountSettings.globalFile());
                reloadPolicy = PurpleGlobalChoiceReload.read(policyRoot, peekFile, PurpleGlobalAccountChoice.PHYSICAL, loadContext::current);
                if (reloadPolicy == null || !java.util.Arrays.equals(settings, reloadPolicy.source.primary) || !reloadPolicy.current()) {
                    retainedUse = acceptedSupportedSource == null ? null : acceptedSupportedSource.forStateUse(settings, loadContext);
                    if (retainedUse == null) { acceptedSupportedSource = null; return; }
                    choice = retainedUse.source;
                    reloadPolicy = null;
                } else {
                    choice = reloadPolicy.source;
                }
                settings = choice.settings;
            } catch (RuntimeException | UnsatisfiedLinkError e) {
                FileLog.e(e);
                return;
            }
        }
        final File acceptedRoot = PurpleAccountFiles.root();
        final String acceptedOwner = PurpleAccountOwner.owner(), acceptedGlobal = PurpleAccountOwner.global();
        final long acceptedRole = PurpleAccountOwner.roleEpoch();
        final boolean acceptedReady = PurpleAccountOwner.ready();
        PurpleGlobalChoiceProgress candidate = retainedUse != null ? retainedUse.authority() : PurpleGlobalChoiceProgress.accepted(acceptedRoot, peekFile, choice,
                PurpleGlobalAccountChoice.PHYSICAL, () -> java.util.Objects.equals(acceptedOwner,PurpleAccountOwner.owner())
                        && java.util.Objects.equals(acceptedGlobal,PurpleAccountOwner.global()) && acceptedRole == PurpleAccountOwner.roleEpoch()
                        && acceptedReady == PurpleAccountOwner.ready() && acceptedRoot.equals(PurpleAccountFiles.root())
                        && peekFile.equals(PurpleAccountSettings.globalFile()));
        if (candidate == null || !candidate.current() || !loadContext.current() || retainedUse != null && !retainedUse.current() || reloadPolicy != null && !reloadPolicy.current()) return;
        PurpleCore.Loaded next = retainedUse != null ? retainedUse.resolve(state, batch::load) : PurpleGlobalChoiceProgress.resolve(choice, state, batch::load);
        if (!candidate.current() || !loadContext.current() || retainedUse != null && !retainedUse.current() || reloadPolicy != null && !reloadPolicy.current()) return;
        if (next == null) {
            return;
        }
        // A settings.toml that does not parse still comes back resolved - the
        // core falls back to its cached resolution and reports the error
        // alongside it. Only the bridge saying nothing is unrecoverable.
        if (!next.ok && (ERROR_NO_RESULT.equals(next.error) || ERROR_BAD_RESULT.equals(next.error))) {
            FileLog.e("Purple: " + next.error + ", keeping the previous resolution.");
            return;
        }

        // Two mechanisms keep a running preset's lists from vanishing under it,
        // one for each way the file can lose them.
        //
        // A settings.toml that is missing or does not parse falls back to the
        // last copy that worked, here. The whole file comes back, presets as
        // well as lists, so the picker still offers what the user wrote, and a
        // file broken halfway through an edit is covered the same way as one
        // that vanished.
        //
        // A settings.toml that parses but no longer defines the running preset
        // or its lists (an import, a sync apply, a History restore, a hand
        // edit) is accepted and replaces that copy below, so the copy cannot
        // help. The core runs the cached resolution from state.toml instead,
        // and the cache keeps the definitions of the lists the preset names,
        // members included. A list the new file still defines answers from the
        // file; only a list it dropped answers from the cache, and the picker
        // names those lists. Without that copy the cached order would name
        // lists nothing can look up, and every chat would be hidden and
        // silenced.
        boolean shadowed = choice != null && choice.good;
        if (choice == null && (settings == null || !next.ok)) {
            if (peekGood.status == PurpleAccountFileSnapshot.Status.ReadError) {
                FileLog.e("Purple: global last-good settings input is unreadable");
            }
            final byte[] lastGood = peekGood.bytes;
            if (lastGood != null) {
                final PurpleCore.Loaded alt = batch.load(lastGood, state);
                if (alt != null && alt.ok) {
                    FileLog.d("Purple: settings.toml is "
                            + (settings == null ? "missing" : "unusable")
                            + ", running from the last good copy.");
                    next = alt;
                    shadowed = true;
                }
            }
        }
        if (!candidate.current() || !loadContext.current() || retainedUse != null && !retainedUse.current() || reloadPolicy != null && !reloadPolicy.current()) return;
        final PurpleCore.Loaded previous;
        final PurpleCore.Loaded[] beforeAccounts, afterAccounts;
        synchronized (PurpleAccountOwner.class) {
            synchronized (PurpleAccountFiles.class) {
                if (!candidate.current() || !loadContext.current() || retainedUse != null && !retainedUse.current()
                        || reloadPolicy != null && !reloadPolicy.current()) return;
                final PurpleGlobalChoiceProgress.Current committingContext = loadContext;
                final PurpleGlobalChoiceProgress.Use committingUse = retainedUse;
                final PurpleGlobalChoiceReload committingPolicy = reloadPolicy;
                PurpleGateLoad.Commit committed = batch.commit(next, () -> candidate.current() && committingContext.current()
                        && (committingUse == null || committingUse.current()) && (committingPolicy == null || committingPolicy.current()));
                if (committed != PurpleGateLoad.Commit.Published) {
                    if (committed == PurpleGateLoad.Commit.PersistedUnpublished) repairReload();
                    return;
                }
                beforeAccounts = accountStates();
                PurpleAccountSettings.invalidate();
                if (!PurpleWorkMode.reload(shadowed && choice == null ? peekGood.bytes : settings, peekFile, peekPrimary, peekGood)) {
                    PurpleWorkMode.withdrawPeek();
                    repairReload();
                    return;
                }
                usedLastGood = shadowed;
                previous = loaded;
                loaded = next;
                acceptedSupportedSource = candidate;
                peekLoadedFile = peekFile;
                peekLoadedGlobal = peekGlobal;
                peekLoadedPrimary = java.util.Arrays.equals(choice == null ? settings : choice.primary, peekPrimary.bytes) ? peekPrimary : null;
                peekLoadedGood = peekGood;
                settingsFingerprint = fingerprintOf(choice == null ? settings : choice.primary);
                filtering = !next.normal;
                ++generation;
                afterAccounts = accountStates();
                batch.published();
            }
        }
        // Purple: the recorder wants two things out of every reload - whether
        // it is switched on at all, and the name of the preset now running,
        // which cuts the session so that every second of the log has exactly
        // one. Called before the refresh below rather than after, so a Preset
        // event lands at the moment the resolution changed and not after a
        // chat list rebuild.
        PurpleScreenTime.onLoaded(next);
        PurpleTimePulseSettings.onSettingsReloaded();
        refreshOverrideTimer(next);
        rebuildViewFilters(next);
        PurpleFolderProjection.publish(next, generation);
        PurpleListDiagnostics.afterReload();
        PurplePeekForeground.published();
        final PurpleCore.Loaded updated = next;
        AndroidUtilities.runOnUIThread(() -> {
            org.telegram.ui.PurplePeekControls.onGateReload(previous, updated);
            publishAccountClocks(beforeAccounts, afterAccounts);
        });

        if (next.normal) {
            FileLog.d("Purple: normal. (" + reason + ")");
        } else {
            FileLog.d("Purple: preset '" + next.preset + "', " + next.lists + " lists"
                    + (next.clock.peeking ? " (peeking)" : "") + ". (" + reason + ")");
        }
        if (!next.ok && !TextUtils.isEmpty(next.error)) {
            FileLog.d("Purple: settings.toml: " + next.error);
        }
        if (next.usedCache) {
            FileLog.d("Purple: using the cached resolution (" + next.cacheReason + ").");
        }
        if (!next.snapshotLists.isEmpty()) {
            FileLog.d("Purple: lists from the cached copy, because settings.toml no longer"
                    + " defines them: " + TextUtils.join(", ", next.snapshotLists) + ".");
        }

        postRefresh();
        AndroidUtilities.runOnUIThread(() -> {
            for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; ++a) {
                if (UserConfig.getInstance(a).isClientActivated()) {
                    NotificationCenter.getInstance(a).postNotificationName(
                            NotificationCenter.updateInterfaces,
                            MessagesController.UPDATE_MASK_STATUS);
                }
            }
        });
        rebuildShortcuts();

        // Either file can change the answer sooner than the next thirty seconds
        // would: a rule added, a pause lifted, or a preset chosen by hand that
        // the schedule now has an opinion about.
        PurpleSchedule.refresh();

        // And focus sync, for the half of the same reason that is about the
        // file rather than the clock: [focus_sync] going off while it holds a
        // preset has to hand that preset back, and nothing but a reload says
        // it went off. The first of these is also what starts the listener.
        PurpleFocus.refresh();
    }

    /**
     * Starts a peek: every chat back in the list, no group waiting for a
     * mention, every folder on the strip.
     *
     * It reveals and suspends the preset's added silencing for its duration.
     * The two halves of a preset answer different questions - hiding is about
     * what you can find, silencing is about what may interrupt you - and a
     * peek should leave the latter to Telegram's own notification settings.
     * The engine enforces the view half, and {@link #silenced} handles the
     * notification half.
     *
     * Starting one while another is running restarts it at the new length.
     *
     * @param seconds how long it lasts, or zero for one that runs until it is
     *                turned off by hand. Never a constant at the call site: the
     *                tap length is {@code [peek] tap_mobile} resolved for this
     *                device and the chips are the core's own row, and both
     *                arrive through the load.
     * @return what happened, so the caller can say which way it went
     */
    public static PurpleCore.PeekChange startPeek(int seconds, PeekSettings settings) {
        if (!currentPeekSettings(settings) || settings.session == null) return null;
        PurpleAccountPeek.Result result = settings.session.start(settings.clock, seconds);
        if (result == null) return null;
        PurplePeekForeground.replaced(settings.session.identity);
        reload("account peek");
        return publishedPeek(settings, result);
    }

    private static PurpleCore.PeekChange publishedPeek(PeekSettings settings, PurpleAccountPeek.Result result) {
        PurpleWorkMode.View view = PurpleWorkMode.view(settings.account);
        PurpleAccountFiles.Identity identity = PurpleAccountFiles.capture(settings.account);
        if (result != null && identity != null && settings.session.current() && settings.session.matches(result.clock)
                && view != null && PurplePeekForeground.mayUse(identity) && view.clock.peeking == result.clock.peeking
                && view.clock.peekDeadline == result.clock.deadline) return peekResult(result);
        PurplePeekForeground.requestEnd(settings.session.identity);
        return null;
    }

    private static PurpleCore.PeekChange peekResult(PurpleAccountPeek.Result result) {
        return result == null ? null : new PurpleCore.PeekChange(false, result.clock.peeking,
                result.extended, result.seconds, result.left, null);
    }

    /**
     * Adds to a running peek, measured from the deadline it already has and
     * capped at an hour from now.
     *
     * Nothing is written when nothing moved - the cap already spent, or a peek
     * with no clock on it - so the caller can tell "it runs longer now" from
     * "there was nothing left to give it" and say so.
     *
     * @return what happened; {@code extended} says whether the deadline moved
     */
    public static PurpleCore.PeekChange extendPeek(int seconds, PeekSettings settings) {
        if (!currentPeekSettings(settings) || settings.session == null) return null;
        PurpleAccountPeek.Result result = settings.session.extend(settings.clock, seconds);
        if (result != null && result.changed) reload("account peek extended");
        return publishedPeek(settings, result);
    }

    private static PurpleCore.Loaded[] accountStates() {
        PurpleCore.Loaded[] result = new PurpleCore.Loaded[UserConfig.MAX_ACCOUNT_COUNT];
        for (int account = 0; account < result.length; ++account) result[account] = PurpleWorkMode.project(account, loaded);
        return result;
    }

    private static void publishAccountClocks(PurpleCore.Loaded[] before, PurpleCore.Loaded[] after) {
        for (int account = 0; account < after.length; ++account) {
            if (after[account] != null) org.telegram.ui.PurplePeekControls.onAccountGateReload(account, before[account], after[account]);
        }
    }

    static void withdrawPeek() {
        final PurpleCore.Loaded[] before, after;
        synchronized (cacheLock) {
            if (loaded == null) return;
            before = accountStates();
            PurpleWorkMode.withdrawPeek();
            loaded = loaded.withoutPeek();
            after = accountStates();
            ++generation;
        }
        PurpleFolderProjection.publish(loaded, generation);
        AndroidUtilities.runOnUIThread(() -> { publishAccountClocks(before, after); postRefresh(); rebuildShortcuts(); });
    }

    static void withdrawPeek(int account) { withdrawPeek(PurpleAccountFiles.capture(account)); }

    static void withdrawPeek(PurpleAccountFiles.Identity identity) {
        if (identity == null) return;
        final int account = identity.slot;
        final PurpleCore.Loaded before = PurpleWorkMode.project(account, loaded);
        if (!PurpleWorkMode.withdrawPeek(identity)) return;
        final PurpleCore.Loaded after = PurpleWorkMode.project(account, loaded);
        ++generation;
        PurpleFolderProjection.publish(loaded, generation);
        AndroidUtilities.runOnUIThread(() -> {
            if (!identity.current()) return;
            org.telegram.ui.PurplePeekControls.onAccountGateReload(account, before, after);
            postRefresh(); rebuildShortcuts();
        });
    }

    /** Ends a running peek, putting back whatever the preset was hiding. */
    public static PurpleCore.PeekChange stopPeek() { return stopPeek(UserConfig.selectedAccount); }

    public static PurpleCore.PeekChange stopPeek(int account) {
        PurpleAccountFiles.Identity identity = PurpleAccountFiles.capture(account);
        PeekSettings settings = null;
        try { settings = peekSettings(account); }
        catch (RuntimeException | LinkageError e) { FileLog.e(e); }
        PurplePeekForeground.requestEnd(identity);
        PurpleAccountPeek.Result result = identity != null && identity.current() && settings != null && settings.session != null
                && settings.session.identity.lifetime == identity.lifetime && settings.session.key.equals(identity.key)
                ? settings.session.stop(settings.clock) : null;
        reload("account peek over");
        return peekResult(result);
    }

    /**
     * Telegram's own passcode lock engaged.
     *
     * Reported rather than acted on: whether a lock ends a running peek is
     * {@code [peek] end_on_app_lock_mobile_p}, which is OFF by default, so on a
     * phone this ordinarily writes nothing and rebuilds nothing. A passcode
     * lock on a five-minute timer would otherwise end a peek every few minutes,
     * and a peek that cannot survive the screen going off is no use on the one
     * device where the screen is always going off.
     *
     * The device's own screen lock is deliberately NOT reported here and has no
     * key: a phone locks constantly, by itself, and there is nothing in that
     * worth a switch. The desktop, where a lock means somebody got up, reports
     * both.
     *
     * Called from the one place both the passcode item and the auto-lock timer
     * go through, because the core does not care which of them it was - the key
     * is the answer, not a guess at what the user meant.
     */
    public static void locked() {
        PurplePeekForeground.appLocked();
    }

    static void lockedAccounts() {
        boolean changed = false;
        for (int account = 0; account < UserConfig.MAX_ACCOUNT_COUNT; ++account) {
            PurpleAccountPeek.Session session = PurpleAccountPeek.capture(account);
            PurpleAccountPeek.Clock clock = session == null ? null : session.clock();
            if (clock == null || !clock.peeking) continue;
            PurpleAccountPeek.Result result = session.locked(clock, false);
            changed |= result != null && result.changed;
        }
        if (changed) reload("account app lock");
    }

    /**
     * Holds the schedule off, or lets it catch up.
     *
     * Unpausing catches up with wherever the schedule has got to, by the same
     * boundary rule as everything else: the target moved while it was not
     * looking, so the reload below re-ticks and it applies once.
     *
     * @param until when the pause runs out, in local wall-clock seconds, or
     *              zero for one that lasts until it is lifted by hand. A pause
     *              with a deadline lifts itself in the tick and catches up
     *              there, by exactly the same rule as an unpause here.
     * @return whether the choice reached state.toml
     */
    public static boolean setSchedulePaused(boolean paused, long until) {
        ensureLoaded();
        final byte[] before = PurpleState.read();
        final String text = PurpleCore.setSchedulePaused(
                before, paused, until);
        if (text == null || !PurpleState.replaceIfUnchanged(before, text.getBytes(UTF_8))) {
            return false;
        }
        reload(paused ? "schedule paused" : "schedule resumed");
        return true;
    }

    /**
     * Arms the expiry of the earliest "until" decision outstanding.
     *
     * Same shape and same reason as the peek timer: nothing else would look at
     * the deadline again, so without this a decision would sit there in force
     * until the next unrelated change to the files. One timer for all of them,
     * re-armed on every reload, because a reload is what follows every change
     * to the set.
     */
    private static void refreshOverrideTimer(PurpleCore.Loaded current) {
        AndroidUtilities.cancelRunOnUIThread(OVERRIDE_OVER);
        final long deadline = current.clock.nextOverrideDeadline;
        if (deadline <= 0) {
            return;
        }
        final long left = deadline - System.currentTimeMillis() / 1000L;
        AndroidUtilities.runOnUIThread(OVERRIDE_OVER, Math.max(left, 0L) * 1000L);
    }

    /**
     * Makes, replaces or cancels one "until" decision about a chat.
     *
     * A statement about a preset, so it does nothing under Normal - there would
     * be nothing for it to outrank. One per chat per preset: a second decision
     * replaces the first rather than queueing behind it, which the core does.
     *
     * @param kind one of the {@code PurpleCore.OVERRIDE_} values
     * @param seconds how long it lasts; zero cancels whatever is running
     * @return whether the decision reached state.toml
     */
    public static boolean setOverride(
            int currentAccount, long dialogId, int kind, int seconds) {
        ensureLoaded();
        if (!filtering(currentAccount)) return false;
        final long id = bareIdOf(currentAccount, dialogId);
        if (id == 0) {
            return false;
        }
        final byte[] before = PurpleState.read();
        final String text = PurpleCore.setOverride(before, id, kind, seconds);
        if (text == null || !PurpleState.replaceIfUnchanged(before, text.getBytes(UTF_8))) {
            return false;
        }
        reload(seconds > 0 ? "until set" : "until cancelled");
        return true;
    }

    /** The "until" decision in force for this chat, for the menu that offers one. */
    public static int overrideKind(int currentAccount, long dialogId) {
        return filtering(currentAccount) ? overrideFor(currentAccount, dialogId) : PurpleCore.OVERRIDE_NONE;
    }

    /**
     * Makes {@code preset} the active one and reloads.
     *
     * @param presetOrNull the preset name; null, empty or "normal" is the bypass
     * @return whether the choice reached state.toml
     */
    public static boolean setPreset(String presetOrNull) {
        org.telegram.ui.PurplePeekControls.cancel();
        final byte[] before = PurpleState.read();
        final String text;
        try {
            text = PurpleCore.setPreset(before, presetOrNull);
        } catch (UnsatisfiedLinkError | RuntimeException e) {
            FileLog.e(e);
            return false;
        }
        if (text == null) {
            return false;
        }
        if (!PurpleState.replaceIfUnchanged(before, text.getBytes(UTF_8))) {
            return false;
        }
        reload("preset switch");
        return true;
    }

    /** What the Work Mode entry in the main menu says. */
    public static String menuLabel(int currentAccount) {
        if (PurpleWorkMode.stock(currentAccount)) return LocaleController.getString(R.string.PurpleWorkModeOffAccount);
        final PurpleCore.Loaded current = loaded;
        if (current == null || current.normal) {
            return LocaleController.getString(R.string.PurpleWorkMode);
        }
        return LocaleController.formatString(R.string.PurpleWorkModeActive, current.title);
    }

    /**
     * What a dialog is, as the core's ChatKind numbers it.
     *
     * Mirrors the desktop fork's {@code Purple::KindOf}: basic groups and
     * supergroups are one kind, because being upgraded must not move a chat
     * between lists. A dialog we know nothing about yet gets the harmless
     * answer for its sign rather than being skipped, so an unloaded peer is
     * still decided by the preset rather than sliding through it.
     *
     * @param dialogId a TLRPC.Dialog id; must not be the Archive row
     * @return one of the {@code PurpleCore.KIND_} constants
     */
    public static int kindOf(int currentAccount, long dialogId) {
        final MessagesController controller = MessagesController.getInstance(currentAccount);
        if (DialogObject.isEncryptedDialog(dialogId)) {
            final TLRPC.EncryptedChat encryptedChat =
                    controller.getEncryptedChat(DialogObject.getEncryptedChatId(dialogId));
            if (encryptedChat == null) {
                return PurpleCore.KIND_PRIVATE;
            }
            final TLRPC.User user = controller.getUser(encryptedChat.user_id);
            return UserObject.isBot(user) ? PurpleCore.KIND_BOT : PurpleCore.KIND_PRIVATE;
        }
        if (dialogId > 0) {
            final TLRPC.User user = controller.getUser(dialogId);
            return UserObject.isBot(user) ? PurpleCore.KIND_BOT : PurpleCore.KIND_PRIVATE;
        }
        final TLRPC.Chat chat = controller.getChat(-dialogId);
        return ChatObject.isChannelAndNotMegaGroup(chat) ? PurpleCore.KIND_CHANNEL : PurpleCore.KIND_GROUP;
    }

    /**
     * The chat's id as settings.toml writes it.
     *
     * The bare id and nothing else: there is no {@code -100} channel prefix in
     * this codebase, that is the Bot API's convention. An encrypted chat is
     * addressed as the user behind it, the same unwrap
     * {@code MessagesController.DialogFilter.alwaysShow} does.
     */
    public static long bareIdOf(int currentAccount, long dialogId) {
        if (DialogObject.isEncryptedDialog(dialogId)) {
            final TLRPC.EncryptedChat encryptedChat = MessagesController.getInstance(currentAccount)
                    .getEncryptedChat(DialogObject.getEncryptedChatId(dialogId));
            return encryptedChat != null ? encryptedChat.user_id : 0;
        }
        return Math.abs(dialogId);
    }

    public static boolean previewAlways(int currentAccount, long dialogId) {
        if (dialogId == 0 || DialogObject.isEncryptedDialog(dialogId)
                || DialogObject.isFolderDialogId(dialogId)) {
            return false;
        }
        final MessagesController controller = MessagesController.getInstance(currentAccount);
        if (DialogObject.isUserDialog(dialogId)) {
            if (controller.getUser(dialogId) == null) {
                return false;
            }
        } else if (DialogObject.isChatDialog(dialogId)) {
            if (controller.getChat(-dialogId) == null) {
                return false;
            }
        } else {
            return false;
        }
        ensureLoaded();
        return PurpleAccountSettings.preview(currentAccount, bareIdOf(currentAccount, dialogId),
                kindOf(currentAccount, dialogId));
    }

    /**
     * Whether the running preset shows this dialog right now.
     *
     * Saved Messages gets no exemption - it is an ordinary chat, deliberately.
     * See docs/purple/work_mode.md, "Saved Messages has no exemption".
     */
    public static boolean shown(int currentAccount, TLRPC.Dialog dialog) {
        return shown(currentAccount, dialog, true);
    }

    public static boolean shownWithoutRecent(int currentAccount, TLRPC.Dialog dialog) {
        return shown(currentAccount, dialog, false);
    }

    private static boolean shown(int currentAccount, TLRPC.Dialog dialog, boolean includeRecent) {
        if (!filtering(currentAccount) || dialog == null) {
            return true;
        }
        // The Archive row is not a chat and has no kind, so it is answered
        // before the core is ever asked about it.
        if (DialogObject.isFolderDialogId(dialog.id)) {
            return true;
        }
        // A decision made about this one chat, which outranks the preset for as
        // long as it lasts.
        switch (includeRecent ? byHand(currentAccount, dialog.id, true)
                : overrideFor(currentAccount, dialog.id)) {
        case PurpleCore.OVERRIDE_SHOW: return true;
        case PurpleCore.OVERRIDE_HIDE: return false;
        default: break;
        }
        return shownForMode(currentAccount, dialog, packedFor(currentAccount, dialog.id));
    }

    /**
     * The same question asked with an id, for the callers that have no dialog.
     *
     * Two ways to be told "shown" without the preset ever being consulted, and
     * both of them are the answer we want where this is asked from - the unread
     * counters, on the storage thread, at any point in the app's life. Nothing
     * is filtering, so nothing is hidden; or the chat has no row in
     * {@code dialogs_dict} yet, which at cold start is every chat, and a chat
     * MessagesController has not loaded cannot be told apart from a bot or a
     * channel anyway. Failing open is the only safe direction for a count: a
     * number one too high is a nuisance, a number the user cannot find anywhere
     * in the list below it is a bug report.
     *
     * Never calls {@link #ensureLoaded()}, for the same reason
     * {@link #countedInTotals} must not - it is asked from the storage thread,
     * and the {@code isDialogMuted} calls beside it in those loops already
     * establish that reading MessagesController's memory from there is fine.
     *
     * @param dialogId a TLRPC.Dialog id, not a bare id
     */
    public static boolean shown(int currentAccount, long dialogId) {
        if (!filtering(currentAccount)) {
            return true;
        }
        return shown(
                currentAccount,
                MessagesController.getInstance(currentAccount).dialogs_dict.get(dialogId));
    }

    /**
     * Asks for every unread counter to be rebuilt, shortly and only once.
     *
     * What the incremental counter reaches for when it must not do its own
     * arithmetic. {@code MessagesStorage.updateFiltersReadCounter} moves the
     * running totals by a delta instead of recounting, and that delta is two
     * halves separated in time - a +1 when a chat goes unread, a -1 when it is
     * read - while the answer {@link #shown} gives about that chat can change in
     * between. Gating the delta on {@code shown} is therefore not a fix but a
     * second bug: a peek reveals a chat that was hidden when its message
     * arrived, so a -1 lands on a +1 that never happened and the badge falls
     * through zero; a show_mode watching unread hides a chat the moment it is
     * read, so the +1 is stranded and the badge climbs and stays there.
     *
     * So while a preset is filtering, a pass that touched a chat the preset does
     * not show does not adjust the "All chats" total at all - it leaves the
     * number the last rebuild gave it and calls this. Whenever the predicate is
     * involved, the number comes from the database rather than from arithmetic
     * whose two halves could disagree. Nothing half-counted is left behind to be
     * corrected later, which is what makes the rule self-healing rather than one
     * more thing to keep in step.
     *
     * The rebuild is the one a reload already takes: this ends in the same
     * {@code MessagesStorage.updateAllFiltersCountersForPurple} that
     * {@link #postRefresh} does, so the fork has one full recount in it and not
     * two to keep in agreement.
     *
     * Debounced from the front, not the back: the first held-back delta sets the
     * deadline and everything inside the window is absorbed by it. Cancelling
     * and reposting would push the deadline out on every message, and an account
     * busy enough to need this most would then never get its rebuild at all.
     *
     * Safe from any thread. The deadline is taken under a lock, and the work is
     * posted - to the UI thread, and from there onto the storage queue, where a
     * recount runs anyway. A caller already on the storage queue therefore
     * cannot have the rebuild run inside its own pass: it lands behind it, and
     * so sees everything that pass did.
     *
     * @param chats how many chats in the held-back pass the preset was hiding,
     *              for the log line and nothing else
     */
    public static void recountSoon(int currentAccount, int chats) {
        final long now = SystemClock.elapsedRealtime();
        synchronized (recountLock) {
            if (now < recountDue[currentAccount]) {
                return;
            }
            recountDue[currentAccount] = now + RECOUNT_DELAY_MS;
        }
        // Not throttled, because the window above already is: at most one of
        // these a window, and each stands for a rebuild that was really asked
        // for. Counting them in the log is counting the badge's repairs.
        FileLog.d("Purple: All chats delta held back, " + chats
                + " unread chats the preset hides were in it; recount in "
                + RECOUNT_DELAY_MS + "ms.");
        AndroidUtilities.runOnUIThread(
                () -> MessagesStorage.getInstance(currentAccount)
                        .updateAllFiltersCountersForPurple(),
                RECOUNT_DELAY_MS);
    }

    /**
     * Whether this dialog is out of the app rather than out of the preset's view.
     *
     * Mirrors the desktop fork's {@code History::purpleHiddenFromChatList()}.
     * Only a preset that asked for it - {@code hide_everywhere_p} - takes a chat
     * out of the app rather than out of its own view; everything else keeps the
     * chat where it is and leaves it out of the view alone, which is what lets a
     * hidden chat stay pinned, searchable and reachable from the forward picker.
     *
     * And the one-chat version of the same request: a "hide until" made while
     * {@code hide_scope = "hide_everywhere"}. A preset-wide switch and a
     * decision about a single chat, doing the same thing for the same reason -
     * the second one simply expires by itself. {@link #byHand} is what asks it,
     * so the peek veto and the close buffer already apply: a hide that is not
     * hiding anything at this moment takes nothing out of anything.
     *
     * Asked once per dialog per rebuild of every list derived from
     * {@code dialogs_dict}, so the two tests at the top - nothing is hiding, and
     * nothing anywhere asked to hide globally - are what a file that never
     * mentions either of these costs.
     */
    public static boolean hiddenEverywhere(int currentAccount, TLRPC.Dialog dialog) {
        return syncChat(currentAccount, dialog) || hiddenEverywhere(currentAccount, dialog, true);
    }

    /**
     * The account's Magic Purple Sync chat stays out of the chat lists (main,
     * archive, folders and Work Mode views) unless the user chose to see it on
     * the Sync chat screen. Search and links still reach it. Any dialog that
     * is not a channel answers before anything is read.
     */
    static boolean syncChat(int currentAccount, TLRPC.Dialog dialog) {
        if (dialog == null || dialog.id >= 0 || DialogObject.isFolderDialogId(dialog.id)) {
            return false;
        }
        final PurpleSyncChatCore.Peer chat = PurpleSyncChat.hiddenChat(currentAccount);
        return chat != null && chat.kind == PurpleSyncChatCore.PeerKind.Channel && dialog.id == -chat.id;
    }

    public static boolean hiddenEverywhereWithoutRecent(int currentAccount, TLRPC.Dialog dialog) {
        return hiddenEverywhere(currentAccount, dialog, false);
    }

    private static boolean hiddenEverywhere(
            int currentAccount, TLRPC.Dialog dialog, boolean includeRecent) {
        if (!filtering(currentAccount) || dialog == null) {
            return false;
        }
        final PurpleCore.Loaded current = loaded;
        if (current == null) {
            return false;
        }
        final boolean scope = (current.clock.hideScope == PurpleCore.SCOPE_EVERYWHERE);
        if (!current.hideEverywhere && !scope) {
            return false;
        }
        // The Archive row is not a chat and has no kind, the same answer
        // shown() gives it before the core is ever asked.
        if (DialogObject.isFolderDialogId(dialog.id)) {
            return false;
        }
        if (scope && (includeRecent ? byHand(currentAccount, dialog.id, true)
                : overrideFor(currentAccount, dialog.id)) == PurpleCore.OVERRIDE_HIDE) {
            return true;
        }
        return current.hideEverywhere && !shown(currentAccount, dialog, includeRecent);
    }

    /**
     * The same question asked with an id, for the callers that have no dialog.
     *
     * The lookup runs only once the cheap tests above have already said the
     * question is live, so a file that asks for neither switch never reaches
     * {@code dialogs_dict} at all. A chat with no dialog object is not in any
     * list this could take it out of, so it is not hidden either.
     */
    public static boolean hiddenEverywhere(int currentAccount, long dialogId) {
        if (!hidingEverywhere(currentAccount)) {
            return false;
        }
        return hiddenEverywhere(
                currentAccount,
                MessagesController.getInstance(currentAccount).dialogs_dict.get(dialogId));
    }

    /**
     * Whether anything at all can be missing from the lists sortDialogs builds.
     *
     * Asked without a chat, by the code that has to know whether the model it
     * is about to read is the whole account or a subset of it - the pinned
     * order is the one that matters, because it is uploaded with
     * {@code force = true} and a truncated one unpins the rest of the account.
     */
    public static boolean hidingEverywhere(int currentAccount) {
        if (!filtering(currentAccount)) {
            return false;
        }
        final PurpleCore.Loaded current = loaded;
        return current != null
                && (current.hideEverywhere
                        || (current.clock.hideScope == PurpleCore.SCOPE_EVERYWHERE
                                && !current.clock.overrides.isEmpty()));
    }

    /**
     * Whether the archive is out of the way while a preset runs.
     *
     * Mirrors {@code hide_archive_p}: no pull gesture, no row in the list, the
     * same state as an account that has never archived anything - which is a
     * state every path in the app already handles, and the reason this is one
     * flag rather than a hook at each pull site.
     *
     * On unless the preset says otherwise, which is the opposite default from
     * {@code hide_everywhere_p}: a preset that has already named what gets
     * through has no reason to leave a door to the rest of it open.
     *
     * A peek does not bring it back. Peek suspends the hiding of chats, and a
     * chat the archive holds is not hidden by the preset - it is filed. Making
     * the row appear and vanish on the peek timer would shift the whole list by
     * one on both edges, for no chat anybody was looking for.
     */
    public static boolean hidingArchive(int currentAccount) {
        if (!filtering(currentAccount)) {
            return false;
        }
        final PurpleCore.Loaded current = loaded;
        return current != null && current.hideArchive;
    }

    /**
     * The span a row is in the view only for the moment, on the monotonic clock.
     *
     * Covers both reasons a row can be here on a timer - the close buffer and a
     * "show until" - because the chat list draws one mark for both and should
     * not have to know which it is looking at.
     */
    public static final class Temporary {
        /** Both on {@link SystemClock#elapsedRealtime()}, in millis. */
        public final long fromMs;
        public final long untilMs;

        /**
         * Whether a "show until" is what is holding the row here, rather than
         * the close buffer. The chat list draws the same mark either way but in
         * a different colour, because the two mean different things: one is a
         * decision you made and will remember making, the other is a chat you
         * happened to look at a minute ago.
         */
        public final boolean held;

        Temporary(long fromMs, long untilMs, boolean held) {
            this.fromMs = fromMs;
            this.untilMs = untilMs;
            this.held = held;
        }
    }

    /**
     * The span this row is temporary for, or null when it is not.
     *
     * Mirrors the desktop fork's {@code History::purpleTemporary()}. Asked once
     * per row per update, so the two cheap tests at the top - nothing is
     * hiding, and nothing is on a clock anywhere - are what every ordinary row
     * under every ordinary preset actually costs.
     */
    public static Temporary temporary(int currentAccount, TLRPC.Dialog dialog) {
        if (!filtering(currentAccount) || dialog == null) {
            return null;
        }
        final PurpleCore.Loaded current = PurpleWorkMode.project(currentAccount, loaded);
        if (current == null || current.clock.peeking) {
            // A peek shows everything, so nothing on screen during one is on
            // screen because of a clock.
            return null;
        }
        // Zero while the chat is the one you have open: it is not counting down
        // yet, the clock starts when you stop looking at it.
        final long graceUntil = PurpleRecent.graceUntil(currentAccount, dialog.id);
        if (current.clock.overrides.isEmpty() && graceUntil == 0) {
            return null;
        }

        final long nowUnix = System.currentTimeMillis() / 1000L;
        final long nowMs = SystemClock.elapsedRealtime();

        // A "show until" and nothing else. The mark means "this row is here on
        // a clock", and that is only true of a row the override put there: a
        // chat a "hide until" has put away is still a permanent member of
        // whatever folder tab is still showing it, and marking it as leaving
        // would say the opposite of what is happening. A "notify until" does
        // not touch visibility at all. What is on a clock in those two cases is
        // the decision, not the row.
        //
        // And in both branches, wouldLeaveTheView() - the whole claim the mark
        // makes is that the row goes when the clock stops, so a chat the preset
        // lets through anyway must not carry one. Asked last because it is the
        // expensive test.
        final long id = bareIdOf(currentAccount, dialog.id);
        if (id != 0) {
            final java.util.List<PurpleCore.Override> overrides = current.clock.overrides;
            for (int i = 0, n = overrides.size(); i < n; ++i) {
                final PurpleCore.Override entry = overrides.get(i);
                if (entry.peer != id || entry.until <= nowUnix) {
                    continue;
                }
                if (entry.kind == PurpleCore.OVERRIDE_SHOW
                        && wouldLeaveTheView(currentAccount, dialog)) {
                    // Unix seconds, so it is converted here rather than stored
                    // twice. Only ever against a deadline still in the future,
                    // which keeps the arithmetic away from a wall clock that
                    // has been dragged backwards.
                    return new Temporary(
                            nowMs - Math.max(nowUnix - entry.from, 0L) * 1000L,
                            nowMs + (entry.until - nowUnix) * 1000L,
                            true); // Held open by the override, not lingering.
                }
                break;
            }
        }

        // The close buffer. Re-reads the setting, so turning [recent] off drops
        // the mark at once rather than at the end of whatever was running.
        final int stay = PurpleRecent.staySeconds();
        if (stay > 0
                && graceUntil > nowMs
                && wouldLeaveTheView(currentAccount, dialog)) {
            return new Temporary(graceUntil - stay * 1000L, graceUntil, false);
        }
        return null;
    }

    /**
     * How the chat list should mark a row that is only there on a clock.
     *
     * One of the {@code PurpleCore.STYLE_} values, and {@code STYLE_NONE} - the
     * default, meaning nothing is drawn - before anything has been loaded.
     */
    public static int recentStyle() {
        final PurpleCore.Loaded current = loaded;
        return current == null ? PurpleCore.STYLE_NONE : current.clock.recentStyle;
    }

    /**
     * Whether this row would be gone if the clock holding it here ran out.
     *
     * Mirrors the desktop fork's {@code History::purpleWouldLeaveTheView()},
     * and is the test that keeps the mark honest: a chat the preset lets
     * through anyway is not leaving, whatever else is also true of it.
     */
    private static boolean wouldLeaveTheView(int currentAccount, TLRPC.Dialog dialog) {
        if (!filtering(currentAccount) || peeking(currentAccount)) {
            return false;
        }
        // A hide stays in the reckoning - it is a reason the row would be gone,
        // not a reason it is here. A show is taken out, because it is exactly
        // the temporary thing being asked about.
        if (overrideFor(currentAccount, dialog.id) == PurpleCore.OVERRIDE_HIDE) {
            return true;
        }
        return !shownForMode(currentAccount, dialog, packedFor(currentAccount, dialog.id));
    }

    /**
     * What an "until" decision says about this chat, with a peek's veto applied.
     *
     * A peek reveals, so it outranks a hide - and that is what makes a
     * hide-until cancellable rather than a trap: the row has to come back for
     * you to be able to reach the menu that cancels it. It does not outrank the
     * notify half, because a peek is a look at the chat list and not a request
     * to be interrupted.
     *
     * The peek's effect on the preset's own answer is not here at all: the
     * engine already forces Always while one is running, so every path that
     * asks {@code packedFor} gets it for free. This is only about the order
     * between a peek and an "until".
     *
     * @param forView true for the hiding question, false for the silencing one
     */
    private static int byHand(int currentAccount, long dialogId, boolean forView) {
        // The close buffer comes first, ahead of everything including a hide -
        // it is not a statement about what the preset lets through but about
        // what you were doing ten seconds ago. View only: having just read
        // something is no reason to be interrupted by it.
        if (forView && PurpleRecent.shown(currentAccount, dialogId)) {
            return PurpleCore.OVERRIDE_SHOW;
        }
        final int kind = overrideFor(currentAccount, dialogId);
        if (!forView || kind == PurpleCore.OVERRIDE_NONE) {
            return kind;
        }
        final PurpleCore.Loaded current = PurpleWorkMode.project(currentAccount, loaded);
        return (current != null && current.clock.peeking) ? PurpleCore.OVERRIDE_NONE : kind;
    }

    /**
     * The "until" decision in force for this chat, or {@code OVERRIDE_NONE}.
     *
     * Answered from the list the load result handed over rather than from the
     * file: this runs once per row per rebuild and once per incoming message,
     * and a JNI call with a state parse behind it is the one thing those paths
     * cannot carry. The bridge has already dropped what expired and what
     * belongs to another preset, so the only test left is the clock, which can
     * move under Java between two reloads.
     *
     * The empty case is the common one and costs a size check, the same shape
     * the folder walks use.
     */
    private static int overrideFor(int currentAccount, long dialogId) {
        final PurpleCore.Loaded current = loaded;
        if (current == null || current.clock.overrides.isEmpty()) {
            return PurpleCore.OVERRIDE_NONE;
        }
        final long id = bareIdOf(currentAccount, dialogId);
        if (id == 0) {
            return PurpleCore.OVERRIDE_NONE;
        }
        final long now = System.currentTimeMillis() / 1000L;
        final java.util.List<PurpleCore.Override> overrides = current.clock.overrides;
        for (int i = 0, n = overrides.size(); i < n; ++i) {
            final PurpleCore.Override entry = overrides.get(i);
            if (entry.peer == id && entry.until > now) {
                return entry.kind;
            }
        }
        return PurpleCore.OVERRIDE_NONE;
    }

    /**
     * Whether the running preset silences this chat.
     *
     * A preset can only ever <i>add</i> a mute. A chat the user muted by hand
     * stays muted while a peek suspends the preset's own mute, so this answer
     * is combined with the user's own mute by the callers, never substituted
     * for it. See
     * docs/purple/work_mode.md and the desktop fork's
     * {@code NotifySettings::purpleSilenced}.
     *
     * Two things this deliberately does not do. It never asks about unread
     * state: a chat the preset gates on unread is still allowed to notify,
     * because being out of the list until it has something to say is a
     * different claim from being silenced - and {@code shownForMode} already
     * reads the unread count, so asking from here would recurse through the
     * counters that call this. And it ignores topics: a preset silencing a
     * chat silences its topics, because the core has never heard of one.
     *
     * A folder can silence too, with {@code notify_p = false}, and that half is
     * asked last - a chat its own list already silenced never reaches the
     * folder walk. See {@link #silencedByFolder}.
     *
     * Called per row draw, per unread-counter pass and per incoming message,
     * so the not-filtering answer costs one volatile read and no file I/O -
     * this must never call {@link #ensureLoaded()}.
     *
     * @param dialogId a TLRPC.Dialog id, or any peer id in dialog form
     */
    public static boolean silenced(int currentAccount, long dialogId) {
        if (!filtering(currentAccount)) {
            return false;
        }
        final PurpleCore.Loaded current = PurpleWorkMode.project(currentAccount, loaded);
        if (current != null && current.clock.peeking) {
            return false;
        }
        // The Archive row is not a chat and has no kind, so it is answered
        // before the core is ever asked about it.
        if (DialogObject.isFolderDialogId(dialogId)) {
            return false;
        }
        // An "until" decision outranks the preset here too. Notify lifts the
        // preset's mute and only the preset's - the caller still combines this
        // with the user's own mute, so a chat muted by hand stays muted, which
        // is the rule this whole path is built on.
        switch (byHand(currentAccount, dialogId, false)) {
        case PurpleCore.OVERRIDE_NOTIFY: return false;
        case PurpleCore.OVERRIDE_HIDE: return true;
        default: break;
        }
        if ((packedFor(currentAccount, dialogId) & PurpleCore.NOTIFY_BIT) == 0) {
            return true;
        }
        return silencedByFolder(currentAccount, dialogId);
    }

    /**
     * Whether a folder the preset silenced holds this chat.
     *
     * A list can already silence a hand-picked set of chats, and for those the
     * list is the simpler tool. What a list cannot do is track a folder defined
     * by a <i>rule</i> - "all groups", "non-contacts", "everything except these
     * three" - whose membership moves on its own as chats arrive. Only the
     * folder form follows that.
     *
     * Answered live rather than from a snapshot, exactly as the desktop fork's
     * {@code NotifySettings::purpleSilencedByFolder()} answers it: the walk is
     * over the folders the preset named, and the emptiness check in front of it
     * is what keeps every other preset paying nothing. There is no cached
     * answer to go stale, which is the whole reason not to keep one - folder
     * membership moves with every message that arrives.
     *
     * Membership is decided as though this preset silenced nothing.
     * {@code includesDialog} reads {@code mutedWithoutPreset} for the "Exclude
     * muted" flag, which is what stops the obvious version eating itself: a
     * folder carrying that flag would otherwise stop containing a chat the
     * moment the preset silenced it, which would un-silence it, which would put
     * it back. See docs/purple/work_mode.md, "Breaking the loop".
     *
     * Called from the storage and notifications threads as well as the UI one,
     * and {@code includesDialog} walks lists the UI thread owns. A walk that
     * throws answers "not a member", which is the safe direction: the preset
     * silences nothing it was not already silencing, and the next query gets it
     * right.
     */
    private static boolean silencedByFolder(int currentAccount, long dialogId) {
        final PurpleCore.Loaded current = loaded;
        // The common case, and free: a preset that silenced no folder never
        // reaches the walk.
        return current != null
                && !current.silencedFolders.isEmpty()
                && heldByAny(currentAccount, dialogId, current.silencedFolders);
    }

    /**
     * Whether this chat's unread belongs in any running total.
     *
     * The "every running total" half of the default {@code hide_scope}: a chat
     * you put away half an hour ago is out of All chats, out of the archive's
     * number and out of every folder tab's, while its own row and its own badge
     * stay exactly where they were. {@code keep_in_folder} is a promise about
     * the row, not about the sum, so the tab keeps showing the chat and stops
     * adding it up. See docs/purple/work_mode.md, "How far a 'hide until'
     * reaches".
     *
     * This keys on the "hide until" and on nothing else. A chat the preset
     * itself hides still reaches the totals, as a muted one, through the hooked
     * {@code isDialogMuted} the counter passes already ask - and that is
     * deliberate: a preset is a standing arrangement about what you look at,
     * while an "until" is a decision you just made about one chat, and only the
     * second is worth rewriting a number over.
     *
     * Asked once per unread chat per recount, on the storage thread, so it must
     * never call {@link #ensureLoaded()} - the same rule the badge half follows,
     * and the {@code isDialogMuted} calls beside it in those loops already
     * establish that reaching into the gate from there is fine.
     */
    public static boolean countedInTotals(int currentAccount, long dialogId) {
        if (!filtering(currentAccount)) {
            return true;
        }
        final PurpleCore.Loaded current = loaded;
        if (current == null) {
            return true;
        }
        // A chat the preset has taken out of the app is out of every number it
        // would otherwise be part of - there is no row left for a total to be
        // counting. Asked first because it is the wider claim, and it costs one
        // field read unless a preset actually asked for it.
        if (hiddenEverywhere(currentAccount, dialogId)) {
            return false;
        }
        return current.clock.hideScope == PurpleCore.SCOPE_COUNTED
                || byHand(currentAccount, dialogId, true) != PurpleCore.OVERRIDE_HIDE;
    }

    /**
     * Whether this chat may put a number on the app icon.
     *
     * A third axis, independent of hiding and silencing: a folder can be
     * silenced without being uncounted and uncounted without being silenced.
     * For a folder that is background on purpose, a count is a number you have
     * already decided not to act on, and the launcher badge claiming attention
     * on its behalf is exactly the interruption a work mode exists to stop.
     *
     * Only the app badge and the folder's own tab. The preset's own view still
     * counts a chat an uncounted folder holds, because that tab is counting
     * what is on screen in front of you, which is a different question from
     * whether the icon should light up.
     *
     * The hide-until half is not repeated here but taken from
     * {@link #countedInTotals}: a chat out of every running total is out of the
     * badge too, and the badge adds the quiet folders on top of it.
     */
    public static boolean countedForBadge(int currentAccount, long dialogId) {
        if (!filtering(currentAccount)) {
            return true;
        }
        if (!countedInTotals(currentAccount, dialogId)) {
            return false;
        }
        final PurpleCore.Loaded current = loaded;
        if (current == null) {
            return true;
        }
        return current.quietFolders.isEmpty()
                || !heldByAny(currentAccount, dialogId, current.quietFolders);
    }

    /**
     * Whether the launcher badge has to be rebuilt rather than read off the
     * running totals.
     *
     * Two reasons, and either is enough: a folder asked to be left out of the
     * counts, or a "hide until" is running under a scope that takes its chat out
     * of them. Both are rare, and the rebuild only ever runs when one is true.
     */
    public static boolean badgeRebuilt(int currentAccount) {
        if (!filtering(currentAccount)) {
            return false;
        }
        final PurpleCore.Loaded current = loaded;
        if (current == null) {
            return false;
        }
        return !current.quietFolders.isEmpty()
                || (current.clock.hideScope != PurpleCore.SCOPE_COUNTED
                        && !current.clock.overrides.isEmpty());
    }

    /**
     * Whether this folder's own tab may show a number.
     *
     * The tab half of {@code badge_p}, asked of the folder rather than of a
     * chat: a folder left out of the counts shows no count of its own either.
     */
    public static boolean folderCounted(int currentAccount, MessagesController.DialogFilter filter) {
        if (!filtering(currentAccount) || filter == null) {
            return true;
        }
        final PurpleCore.Loaded current = loaded;
        return current == null
                || current.quietFolders.isEmpty()
                || !namedIn(current.quietFolders, filter.name);
    }

    /**
     * The mode a folder that pulls this chat into the view gives it, or
     * {@link PurpleCore#MODE_UNSET} when no folder does.
     *
     * The escape hatch, and the positive form of "this folder is not subject to
     * filtering": the chats in a folder named with {@code include_in_main_view}
     * join the preset's view whatever the lists decided. A folder that asked
     * for its pinned chats only lets through exactly those - the rest are not
     * dropped so much as left where they already were, with whatever their own
     * list decided.
     *
     * A chat can sit in two exempt folders and the most permissive wins: a
     * narrow one saying no must not speak for a wide one that would say yes.
     * Mirrors {@code History::purpleExemptFolderMode()}.
     */
    private static int exemptFolderMode(int currentAccount, long dialogId) {
        final PurpleCore.Loaded current = loaded;
        if (current == null || current.exemptFolders.isEmpty()) {
            // Free for every preset that does not use the escape hatch.
            return PurpleCore.MODE_UNSET;
        }
        final MessagesController controller = MessagesController.getInstance(currentAccount);
        int result = PurpleCore.MODE_UNSET;
        try {
            final ArrayList<MessagesController.DialogFilter> filters =
                    controller.getDialogFiltersUnrestricted();
            final TLRPC.Dialog dialog = controller.dialogs_dict.get(dialogId);
            if (filters == null || filters.isEmpty() || dialog == null) {
                return PurpleCore.MODE_UNSET;
            }
            final long asked = unwrapped(controller, dialogId);
            final AccountInstance account = AccountInstance.getInstance(currentAccount);
            for (int a = 0, n = filters.size(); a < n; ++a) {
                final MessagesController.DialogFilter filter = filters.get(a);
                if (filter == null || filter.isDefault()) {
                    continue;
                }
                for (int i = 0, count = current.exemptFolders.size(); i < count; ++i) {
                    final PurpleCore.ExemptFolder folder = current.exemptFolders.get(i);
                    if (!folder.name.equalsIgnoreCase(filter.name)
                            || !filter.includesDialog(account, asked, dialog)) {
                        continue;
                    }
                    // "pinned" is the folder's own pinned order, which is what
                    // Telegram itself puts at the top of that tab - not the main
                    // chat list's pins.
                    if (folder.pinnedOnly
                            && filter.pinnedDialogs.indexOfKey(dialogId) < 0) {
                        continue;
                    }
                    final int mode = folder.showMode == PurpleCore.MODE_UNSET
                            ? defaultModeFor(current, currentAccount, dialogId)
                            : folder.showMode;
                    if (result == PurpleCore.MODE_UNSET || rank(mode) > rank(result)) {
                        result = mode;
                    }
                }
            }
        } catch (Exception e) {
            // Same tolerance as heldByAny(): "no folder pulled it in" is the
            // answer that changes nothing.
            return PurpleCore.MODE_UNSET;
        }
        return result;
    }

    /** {@code DefaultShowMode()} for whatever this chat turns out to be. */
    private static int defaultModeFor(
            PurpleCore.Loaded current, int currentAccount, long dialogId) {
        final int kind = kindOf(currentAccount, dialogId);
        return (kind >= 0 && kind < current.defaultModes.length)
                ? current.defaultModes[kind]
                : PurpleCore.SHOW_MESSAGE;
    }

    /**
     * How permissive a show mode is, for picking between two folders.
     *
     * The enum's own order will not do - it runs Always, Message,
     * MessageOrReaction, Mention, Never - so this is the desktop's
     * {@code ShowModeRank()}, spelled out.
     */
    private static int rank(int mode) {
        switch (mode) {
        case PurpleCore.SHOW_NEVER: return 0;
        case PurpleCore.SHOW_MENTION: return 1;
        case PurpleCore.SHOW_MESSAGE: return 2;
        case PurpleCore.SHOW_MESSAGE_OR_REACTION: return 3;
        case PurpleCore.SHOW_ALWAYS: return 4;
        default: return 0;
        }
    }

    /**
     * The same unwrap sortDialogs() does before asking a filter: a folder holds
     * an encrypted chat under the user behind it.
     */
    private static long unwrapped(MessagesController controller, long dialogId) {
        if (!DialogObject.isEncryptedDialog(dialogId)) {
            return dialogId;
        }
        final TLRPC.EncryptedChat encrypted = controller.getEncryptedChat(
                DialogObject.getEncryptedChatId(dialogId));
        return encrypted != null ? encrypted.user_id : dialogId;
    }

    /**
     * Whether any of these folders, by name, holds this chat.
     *
     * The one question all three folder flags need, and the reason they were
     * one piece of work rather than three. See {@link #silencedByFolder} for
     * why it is answered live and what a thrown answer means.
     */
    private static boolean heldByAny(
            int currentAccount, long dialogId, java.util.List<String> names) {
        final MessagesController controller = MessagesController.getInstance(currentAccount);
        try {
            final ArrayList<MessagesController.DialogFilter> filters =
                    controller.getDialogFiltersUnrestricted();
            if (filters == null || filters.isEmpty()) {
                return false;
            }
            final TLRPC.Dialog dialog = controller.dialogs_dict.get(dialogId);
            if (dialog == null) {
                // Nothing to ask a folder about. Reached on the notification
                // path before the dialog list has loaded, among other places;
                // guessing here would be worse than saying no.
                return false;
            }
            final long asked = unwrapped(controller, dialogId);
            final AccountInstance account = AccountInstance.getInstance(currentAccount);
            for (int a = 0, n = filters.size(); a < n; ++a) {
                final MessagesController.DialogFilter filter = filters.get(a);
                // The default folder's name is empty and its label is supplied
                // at render time, so it is never matched by name - the same
                // reason findByName() skips it.
                if (filter == null || filter.isDefault()) {
                    continue;
                }
                if (!namedIn(names, filter.name)) {
                    continue;
                }
                if (filter.includesDialog(account, asked, dialog)) {
                    return true;
                }
            }
        } catch (Exception e) {
            // A list the UI thread was rewriting underneath us. Not an error
            // worth a stack trace on a path this hot; see the note above about
            // which direction is safe.
            return false;
        }
        return false;
    }

    /**
     * Whether this folder holds this chat right now.
     *
     * The membership question on its own, for the one caller that has a folder
     * in hand already. Answered as though the preset silenced nothing, the same
     * loop breaker every other membership test here uses.
     */
    public static boolean folderHolds(
            int currentAccount, MessagesController.DialogFilter filter, long dialogId) {
        final MessagesController controller = MessagesController.getInstance(currentAccount);
        final TLRPC.Dialog dialog = controller.dialogs_dict.get(dialogId);
        if (dialog == null) {
            return false;
        }
        return filter.includesDialog(
                AccountInstance.getInstance(currentAccount),
                unwrapped(controller, dialogId),
                dialog);
    }

    /**
     * Rebuilds every chat list, without rereading anything.
     *
     * For the things that change what is on screen without changing what the
     * files say - a grace period starting or running out.
     */
    public static void refreshLists() {
        postRefresh();
    }

    /** Case-insensitive membership, as folder titles are matched everywhere. */
    private static boolean namedIn(java.util.List<String> names, String title) {
        for (int i = 0, count = names.size(); i < count; ++i) {
            if (names.get(i).equalsIgnoreCase(title)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Drops the dialogs the running preset hides.
     *
     * @return {@code source} itself when nothing is hidden, so the common path
     *         allocates nothing and the caller keeps the live array
     */
    public static ArrayList<TLRPC.Dialog> filter(int currentAccount, ArrayList<TLRPC.Dialog> source) {
        ensureLoaded();
        if (!filtering(currentAccount) || source == null || source.isEmpty()) {
            return source;
        }

        final int count = source.size();
        ArrayList<TLRPC.Dialog> result = null;
        int hidden = 0;
        int gated = 0;
        int gatedShowing = 0;
        int silenced = 0;
        for (int a = 0; a < count; ++a) {
            final TLRPC.Dialog dialog = source.get(a);
            final boolean show;
            if (dialog == null) {
                show = true;
            } else if (DialogObject.isFolderDialogId(dialog.id)) {
                // The Archive row is not a chat and no list has a say in it -
                // except the one preset-wide switch that takes it out
                // altogether. Dropping it here as well as answering
                // hasHiddenArchive() is what covers the pinned case: an account
                // whose archive row is pinned rather than pulled has it in
                // dialogs_dict like any other row, and hasHiddenArchive() is
                // never asked about that one.
                show = !hidingArchive(currentAccount);
            } else {
                final int packed = packedFor(currentAccount, dialog.id);

                // This loop decides for itself rather than calling shown() and
                // silenced(), because it also counts what it saw - so the two
                // "until" tests have to be repeated here, through the same
                // helper those two use. Missing them here was a real bug: the
                // hooks were in place and the chat list, which is the only
                // caller that matters, went straight past them.
                final int hand = byHand(currentAccount, dialog.id, false);
                if (hand == PurpleCore.OVERRIDE_NOTIFY) {
                    // Notified on purpose, for a while.
                } else if (hand == PurpleCore.OVERRIDE_HIDE
                        || (packed & PurpleCore.NOTIFY_BIT) == 0
                        || silencedByFolder(currentAccount, dialog.id)) {
                    ++silenced;
                }

                final int view = byHand(currentAccount, dialog.id, true);
                if (view == PurpleCore.OVERRIDE_SHOW) {
                    show = true;
                } else if (view == PurpleCore.OVERRIDE_HIDE) {
                    show = false;
                } else {
                    final int mode = effectiveMode(currentAccount, dialog.id, packed);
                    show = shownForShowMode(currentAccount, dialog, mode);
                    // Counted only when the mode is what decided, because a
                    // chat held by an "until" is not waiting on unread.
                    if (watchesUnread(mode)) {
                        ++gated;
                        if (show) {
                            ++gatedShowing;
                        }
                    }
                }
            }
            if (show) {
                if (result != null) {
                    result.add(dialog);
                }
            } else {
                if (result == null) {
                    // First hidden row: copy what we have kept so far and carry
                    // on into the new list.
                    result = new ArrayList<>(count);
                    for (int b = 0; b < a; ++b) {
                        result.add(source.get(b));
                    }
                }
                ++hidden;
            }
        }
        // Whatever a folder let in comes in even when the chat is archived.
        // Archiving is how visibility gets controlled in stock Telegram; under
        // a preset the preset controls it, by name, so a folder that asked for
        // its chats should get them wherever they happen to be filed -
        // otherwise you would have to unarchive things to make a preset work,
        // which is editing the account to change a view. The chats stay
        // archived; they are simply also here.
        int pulled = 0;
        final ArrayList<TLRPC.Dialog> fromArchive = archivePulledIn(currentAccount);
        if (fromArchive != null) {
            if (result == null) {
                result = new ArrayList<>(source);
            }
            result.addAll(fromArchive);
            pulled = fromArchive.size();
            // The main list arrives sorted, and a pulled-in chat is not pinned
            // *here* - its pin belongs to the archive - so the merge is a
            // re-sort with that one difference. Nearly-sorted input, which is
            // the case TimSort is fastest on.
            Collections.sort(result, mergedOrder(currentAccount));
        }

        // A preset that hides nothing looks exactly like one that is working,
        // and the usual cause is a list name spelled slightly wrong - so say
        // what the pass did. Gated chats are counted apart from hidden ones
        // because they are not the same claim: a gated chat is only out of the
        // list while it has nothing to say.
        final long now = SystemClock.elapsedRealtime();
        if (now - lastCountLog >= 1000L) {
            lastCountLog = now;
            FileLog.d("Purple: " + hidden + " of " + count + " dialogs hidden, "
                    + gated + " unread-gated (" + gatedShowing + " showing), "
                    + silenced + " silenced"
                    + (pulled > 0 ? ", " + pulled + " pulled in from the archive." : "."));
        }
        return result == null ? source : result;
    }

    /**
     * The archived chats an exempt folder pulls into the main view.
     *
     * Only the main list ever reaches this - every call site of {@link #filter}
     * guards on {@code folderId == 0} - and only a preset that named a folder
     * with {@code include_in_main_view} reaches the walk at all.
     *
     * The rows are the account's own {@code TLRPC.Dialog} objects, borrowed
     * from the archive's bucket rather than made up, so this is still a view
     * and not an edit: the chats stay archived, stay in the Archive row's own
     * list, and stay wherever else they were.
     *
     * @return the chats to add, or null when there are none
     */
    private static ArrayList<TLRPC.Dialog> archivePulledIn(int currentAccount) {
        final PurpleCore.Loaded current = loaded;
        if (current == null || current.exemptFolders.isEmpty()) {
            return null;
        }
        final MessagesController controller = MessagesController.getInstance(currentAccount);
        final ArrayList<TLRPC.Dialog> archived = controller.getDialogs(ARCHIVE_FOLDER_ID);
        if (archived == null || archived.isEmpty()) {
            return null;
        }
        ArrayList<TLRPC.Dialog> result = null;
        for (int a = 0, n = archived.size(); a < n; ++a) {
            final TLRPC.Dialog dialog = archived.get(a);
            if (dialog == null || DialogObject.isFolderDialogId(dialog.id)) {
                continue;
            }
            final int mode = exemptFolderMode(currentAccount, dialog.id);
            if (mode == PurpleCore.MODE_UNSET
                    || !shownForShowMode(currentAccount, dialog, mode)) {
                continue;
            }
            if (result == null) {
                result = new ArrayList<>();
            }
            result.add(dialog);
        }
        return result;
    }

    /**
     * The main list's own order, with one difference: a chat pulled in from the
     * archive is never pinned here.
     *
     * Its {@code pinned} flag is real, but it is a pin inside the Archive, and
     * letting it sort into the main list's pinned run would put it above chats
     * the user actually pinned and lengthen the pinned divider. Otherwise this
     * is {@code MessagesController.dialogComparator}, which is what the list
     * being merged into is already sorted by.
     */
    private static Comparator<TLRPC.Dialog> mergedOrder(int currentAccount) {
        final MediaDataController media = MediaDataController.getInstance(currentAccount);
        return (one, two) -> {
            final boolean folderOne = one instanceof TLRPC.TL_dialogFolder;
            final boolean folderTwo = two instanceof TLRPC.TL_dialogFolder;
            if (folderOne != folderTwo) {
                return folderOne ? -1 : 1;
            }
            final boolean pinnedOne = one.pinned && one.folder_id == 0;
            final boolean pinnedTwo = two.pinned && two.folder_id == 0;
            if (pinnedOne != pinnedTwo) {
                return pinnedOne ? -1 : 1;
            }
            if (pinnedOne) {
                if (one.pinnedNum != two.pinnedNum) {
                    return one.pinnedNum > two.pinnedNum ? -1 : 1;
                }
                return 0;
            }
            final long dateOne = DialogObject.getLastMessageOrDraftDate(
                    one, media.getDraft(one.id, 0));
            final long dateTwo = DialogObject.getLastMessageOrDraftDate(
                    two, media.getDraft(two.id, 0));
            return dateOne == dateTwo ? 0 : (dateOne > dateTwo ? -1 : 1);
        };
    }

    /**
     * The folders the running preset puts on the strip, in the order it named
     * them.
     *
     * A display-only view, which is the whole rule: everything that edits,
     * counts, resolves membership or uploads an order reads
     * {@code MessagesController.getDialogFiltersUnrestricted()} instead, or the
     * folder settings page, the add-to-folder menu and the premium limit all
     * start describing an account the user does not have. Mirrors the desktop
     * fork's {@code ChatFilters::purpleShownList()}.
     *
     * "All chats" always leads. On the desktop it is dropped, because the
     * preset's own main view stands in its place; here the default tab already
     * <i>is</i> that view - {@link #filter} runs on the list it draws - so
     * taking it away would leave nowhere to see the preset at all.
     *
     * A fresh list per call rather than a cached one. The accessor is called
     * from about two dozen event-driven places and none of them draws, so the
     * cost is a small allocation at UI-event rates, and the alternative is an
     * invalidation contract with every folder rename, add, remove and reorder
     * in the app.
     *
     * @param raw the account's real folders; returned as-is when nothing is
     *            restricted, so stock behaviour keeps the live list
     */
    /**
     * Rebuilds the synthetic filters for the preset's extra tabs.
     *
     * A view is a selection you asked for by name, so almost none of a real
     * folder's machinery applies: no flags, no {@code alwaysShow}, no server
     * order. Membership is answered by {@link #viewHolds} out of the packed
     * per-chat value, which is the one hook
     * {@code DialogFilter.includesDialog()} needs.
     */
    private static void rebuildViewFilters(PurpleCore.Loaded next) {
        for (int account = 0; account < UserConfig.MAX_ACCOUNT_COUNT; ++account) rebuildViewFilters(next, account);
    }

    private static void rebuildViewFilters(PurpleCore.Loaded next, int currentAccount) {
        PurpleWorkMode.View view = PurpleWorkMode.view(currentAccount);
        if (view == null) return;
        if (view.mode == 2 || next.views.isEmpty()) {
            if (!view.filters.isEmpty()) {
                view.filters = new ArrayList<>();
            }
            return;
        }
        // The list being replaced, read once. Its objects are published - other
        // threads are holding them through the volatile - so nothing here
        // touches one; only the localId is copied out of it.
        final ArrayList<MessagesController.DialogFilter> previous = view.filters;
        final ArrayList<MessagesController.DialogFilter> result =
                new ArrayList<>(next.views.size());
        boolean incomplete = false;
        for (int i = 0, n = Math.min(next.views.size(), PurpleCore.VIEW_LIMIT); i < n; ++i) {
            final MessagesController.DialogFilter filter = new MessagesController.DialogFilter();
            filter.id = VIEW_ID_BASE + i;
            filter.name = next.views.get(i).name;
            filter.order = i;
            // The tab strip tracks a tab by localId, and a fresh object per
            // reload hands it a number it has never seen - so the strip reads
            // every invented tab as new, its stable-id rescue can never match,
            // and the user is thrown back to the first tab. Reloads happen for
            // a peek, a schedule tick and a list edit as well as a preset
            // switch, so this is most of them. The same view keeps the same
            // number by position, which is what identity means here: view i is
            // the i-th tab the preset asked for.
            if (i < previous.size()) {
                filter.localId = previous.get(i).localId;
            }
            incomplete |= !fillViewPins(currentAccount, filter, next.views.get(i).pinned);
            result.add(filter);
        }
        view.filters = result;
        view.pinsIncomplete = incomplete;
        FileLog.d("Purple: " + result.size() + " extra view"
                + (result.size() == 1 ? "" : "s") + " on the strip.");
    }

    /**
     * Puts the view's own pinned order into the filter.
     *
     * An extra view <b>owns</b> its order: it is not standing in for All chats,
     * so there is no main-list order to copy, and nothing on the server has
     * heard of the tab. A lower number sorts earlier, which is the order the
     * file lists them in.
     *
     * The file writes bare ids, which have had their type stripped, so the sign
     * has to be recovered before the comparator can match a dialog id. A pin
     * naming a peer this client has not loaded yet cannot be resolved here;
     * saying so is what {@link #refillViewPinsIfNeeded()} needs to know it has
     * work left, because on a cold start that is every pin in the file.
     *
     * @return whether every pin resolved, so the order is the one asked for
     */
    private static boolean fillViewPins(int currentAccount, MessagesController.DialogFilter filter, long[] pinned) {
        if (pinned == null || pinned.length == 0) {
            return true;
        }
        boolean complete = true;
        try {
            final MessagesController controller =
                    MessagesController.getInstance(currentAccount);
            for (int a = 0; a < pinned.length; ++a) {
                final long bare = pinned[a];
                if (bare == 0) {
                    continue;
                }
                final long dialogId;
                if (controller.dialogs_dict.get(bare) != null) {
                    dialogId = bare;
                } else if (controller.dialogs_dict.get(-bare) != null) {
                    dialogId = -bare;
                } else if (controller.getUser(bare) != null) {
                    dialogId = bare;
                } else if (controller.getChat(bare) != null) {
                    dialogId = -bare;
                } else {
                    complete = false;
                    continue;
                }
                filter.pinnedDialogs.put(dialogId, a);
            }
        } catch (Exception e) {
            // The dialog list, being rewritten by the UI thread. An unordered
            // tab is the safe direction, and the next sort fixes it.
            FileLog.e(e, false);
            complete = false;
        }
        return complete;
    }

    /**
     * Fills any extra-view pins that could not be resolved when the settings
     * were read.
     *
     * The gate loads the first time anything asks it a question, which on a
     * cold start is well before the dialog list is in memory, so every pin
     * naming a peer the client had not loaded yet was dropped - and nothing
     * put it back, so the tab stood in date order until the next settings
     * reload. Called from {@code MessagesController.sortDialogs}, which runs
     * whenever the list changes and therefore exactly when those peers arrive,
     * and runs it <i>before</i> the sort reads {@code pinnedDialogs}, so the
     * first list the tab ever draws is already in the right order.
     *
     * Re-putting a pin that already resolved writes the same index back, so
     * there is nothing to clear first and a pin the user added by hand in the
     * meantime survives.
     *
     * Costs one volatile read in the settled case, which is the normal one.
     * A pin naming a peer that never loads - a chat left long ago, an id typed
     * wrong - keeps the flag up and so keeps this walking a handful of ids per
     * sort. That is the right direction: the peer may still arrive, and the
     * walk is a map lookup per pin on a path that already sorts the list.
     */
    public static void refillViewPinsIfNeeded(int currentAccount) {
        PurpleWorkMode.View view = PurpleWorkMode.view(currentAccount);
        if (view == null || view.mode == 2) return;
        if (!view.pinsIncomplete) {
            return;
        }
        final PurpleCore.Loaded current = loaded;
        final ArrayList<MessagesController.DialogFilter> filters = view.filters;
        if (current == null || filters.isEmpty()) {
            view.pinsIncomplete = false;
            return;
        }
        boolean incomplete = false;
        final int n = Math.min(filters.size(), current.views.size());
        for (int i = 0; i < n; ++i) {
            incomplete |= !fillViewPins(currentAccount, filters.get(i), current.views.get(i).pinned);
        }
        view.pinsIncomplete = incomplete;
        if (!incomplete) {
            FileLog.d("Purple: extra view pins resolved.");
        }
    }

    /** Whether this filter is one of the preset's invented tabs. */
    public static boolean isExtraView(MessagesController.DialogFilter filter) {
        return filter != null && filter.id >= VIEW_ID_BASE;
    }

    /**
     * Whether one of the preset's extra tabs holds this chat.
     *
     * The whole answer is a bit in the value {@link #packedFor} already caches,
     * so this costs a map lookup and a mask - which it has to, because it is
     * asked once per chat per sort for every tab that is showing.
     *
     * A view selects membership and nothing else: the unread-watching modes are
     * deliberately not honoured here, and neither are the per-kind defaults. A
     * "P0" tab that emptied itself whenever its chats went quiet would be the
     * opposite of the point. The core enforces that in {@code ViewHolds}; this
     * side only reads the bit it set.
     */
    public static boolean viewHolds(
            int currentAccount, MessagesController.DialogFilter filter, long dialogId) {
        if (!filtering(currentAccount) || !isExtraView(filter)) {
            return false;
        }
        if (DialogObject.isFolderDialogId(dialogId)) {
            // A view holds no folders. The Archive row belongs to the main view,
            // as it does to All chats, and there is nothing a list of peers
            // could say that would put it on a tab you invented.
            return false;
        }
        final int index = filter.id - VIEW_ID_BASE;
        if (index < 0 || index >= PurpleCore.VIEW_LIMIT) {
            return false;
        }
        final int packed = packedFor(currentAccount, dialogId);
        return ((packed >>> PurpleCore.VIEW_SHIFT) & (1 << index)) != 0;
    }

    /**
     * How many unread chats an extra tab is showing, for its own badge.
     *
     * Walked rather than accumulated, for the reason every count in this fork is
     * walked: the totals Telegram maintains are summed from buckets a synthetic
     * filter was never counted into, so there is nothing to take from - and the
     * last subtraction in this fork's history drove a badge to -334. Only ever
     * runs when a preset actually declared a view.
     *
     * A view's tab is a running total like any other, so a chat under a "hide
     * until" is left out of it too: the row stays on the tab and keeps its own
     * badge, and the tab stops adding it up. Which is why this asks
     * {@link #countedInTotals} and not {@link #countedForBadge} - an uncounted
     * folder speaks for the launcher icon, not for the tab in front of you.
     */
    public static int viewUnread(int currentAccount, MessagesController.DialogFilter filter) {
        if (!isExtraView(filter)) {
            return filter == null ? 0 : filter.unreadCount;
        }
        final MessagesController controller = MessagesController.getInstance(currentAccount);
        int count = 0;
        try {
            final ArrayList<TLRPC.Dialog> all = controller.getAllDialogs();
            for (int a = 0, n = all.size(); a < n; ++a) {
                final TLRPC.Dialog dialog = all.get(a);
                if (dialog == null || DialogObject.isFolderDialogId(dialog.id)) {
                    continue;
                }
                if (viewHolds(currentAccount, filter, dialog.id)
                        && countedInTotals(currentAccount, dialog.id)
                        && controller.getDialogUnreadCount(dialog) != 0) {
                    ++count;
                }
            }
        } catch (Exception e) {
            // A list the UI thread was rewriting underneath us; the next refresh
            // gets it right, and a wrong number for one frame is not worth a
            // stack trace on a path that draws.
            return count;
        }
        return count;
    }

    /**
     * The number a folder's pill should show, once the preset has had its say.
     *
     * One rule kept in one place, because it is asked in two: the folder strip
     * along the top of the chat list, and the folders popup in the tabs
     * activity. Two copies of it had already drifted apart - the popup was
     * putting a number on a folder the preset had taken out of the counts, and
     * a zero on an invented tab full of unread chats.
     *
     * The default folder passes straight through. All chats is the preset's own
     * view, and the total behind it is summed in {@code calcUnreadCounters}
     * from the shown half of its buckets, so it already agrees with the rows.
     *
     * That claim used to be made about the hide-until hooks alone, and it was
     * false: those ask {@link #countedInTotals}, which never asks the preset, so
     * an ordinary chat the running lists hid was counted in full while the list
     * under the badge did not show it. The badge said 1 with nothing unread on
     * screen. The shown-only buckets are what makes the sentence true.
     *
     * @param stockCount what Telegram would have drawn: the main unread count
     *                   for the default folder, {@code filter.unreadCount} for
     *                   any other
     * @return the number to draw, or zero for no pill at all
     */
    public static int tabCount(
            int currentAccount, MessagesController.DialogFilter filter, int stockCount) {
        if (filter == null || filter.isDefault()) {
            return stockCount;
        }
        // A folder the preset left out of the counts shows no number on its own
        // tab either. For a folder that is background on purpose a count is a
        // number you have already decided not to act on.
        if (!folderCounted(currentAccount, filter)) {
            return 0;
        }
        // An invented tab keeps its own count, because the totals Telegram
        // maintains are summed from buckets it was never counted into - so
        // unreadCount on one is zero rather than wrong, and a badge of zero on
        // a tab full of unread chats reads as broken.
        if (isExtraView(filter)) {
            return viewUnread(currentAccount, filter);
        }
        return stockCount;
    }

    public static ArrayList<MessagesController.DialogFilter> shownFilters(
            int currentAccount, ArrayList<MessagesController.DialogFilter> raw) {
        return shownFilters(currentAccount, raw, true);
    }

    public static ArrayList<MessagesController.DialogFilter> shownFiltersQuiet(
            int currentAccount, ArrayList<MessagesController.DialogFilter> raw) {
        return shownFilters(currentAccount, raw, false);
    }

    private static ArrayList<MessagesController.DialogFilter> shownFilters(
            int currentAccount, ArrayList<MessagesController.DialogFilter> raw, boolean log) {
        final PurpleCore.Loaded current = PurpleWorkMode.project(currentAccount, loaded);
        if (!filtering(currentAccount) || current == null || raw == null || raw.isEmpty()) {
            return raw;
        }
        final ArrayList<MessagesController.DialogFilter> result = new ArrayList<>(raw.size());
        for (int a = 0, n = raw.size(); a < n; ++a) {
            final MessagesController.DialogFilter filter = raw.get(a);
            if (filter != null && filter.isDefault()) {
                result.add(filter);
                break;
            }
        }
        // The preset's own tabs belong next to each other, after its main view
        // and before any folder, rather than scattered through the account's.
        // Not lifted by a peek: a peek suspends hiding, and a view hides
        // nothing - it is a selection asked for by name, and filling it with
        // every chat for two minutes would only take it away.
        final PurpleWorkMode.View view = PurpleWorkMode.view(currentAccount);
        final ArrayList<MessagesController.DialogFilter> views = view == null ? new ArrayList<>() : view.filters;
        result.addAll(views);

        if (current.clock.peeking) {
            // A hidden folder is hidden, so a peek brings it back with
            // everything else - which the desktop spells "*ALL", and which is
            // the account's own order, so the folders go on in the order they
            // arrived.
            for (int a = 0, n = raw.size(); a < n; ++a) {
                final MessagesController.DialogFilter filter = raw.get(a);
                if (filter != null && !filter.isDefault()) {
                    result.add(filter);
                }
            }
            // Logged on the same line as every other answer, and not skipped
            // along with the work: the count is the only readable evidence that
            // the strip followed the peek rather than staying where it was.
            if (log) logStrip(result.size(), raw.size() + views.size(), null, true);
            return result;
        }
        StringBuilder missing = null;
        for (int i = 0, count = current.folders.size(); i < count; ++i) {
            final PurpleCore.FolderEntry wanted = current.folders.get(i);
            if (wanted.all) {
                // Every folder the selection does not name elsewhere, in the
                // account's own order, at this position. The parser cannot
                // expand it - it has never heard of a Telegram folder - so it
                // arrives as a marker and is expanded here, which is what keeps
                // its place in the strip meaningful.
                for (int a = 0, n = raw.size(); a < n; ++a) {
                    final MessagesController.DialogFilter filter = raw.get(a);
                    if (filter == null || filter.isDefault() || result.contains(filter)) {
                        continue;
                    }
                    if (!namedElsewhere(current, filter.name)) {
                        result.add(filter);
                    }
                }
                continue;
            }
            if (!wanted.enabled) {
                // Switched off. Still in the selection, so the "*ALL" above
                // skipped it rather than handing it back - which is the whole
                // reason a disabled entry stays in the resolution.
                continue;
            }
            if (!wanted.show) {
                // Named, but deliberately off the strip. Worth being able to
                // say separately from leaving it out.
                continue;
            }
            final MessagesController.DialogFilter found = findByName(raw, wanted.name);
            if (found == null) {
                if (missing == null) {
                    missing = new StringBuilder();
                } else {
                    missing.append(", ");
                }
                missing.append(wanted.name);
            } else if (!result.contains(found)) {
                result.add(found);
            }
        }
        if (log) logStrip(result.size(), raw.size() + views.size(), missing, false);
        return result;
    }

    /**
     * Says what the strip came out as, at most once a second.
     *
     * Same reasoning as the hidden-chat count: a folder named slightly wrong
     * looks exactly like one the preset meant to leave out, and the count is
     * often the only readable evidence there is - the tabs themselves are custom
     * views that no UI dump can see.
     */
    private static void logStrip(int shown, int total, StringBuilder missing, boolean peeking) {
        final long now = SystemClock.elapsedRealtime();
        if (now - lastFolderLog < 1000L) {
            return;
        }
        lastFolderLog = now;
        FileLog.d("Purple: folder strip showing " + shown + " of " + total
                + (peeking ? " (peeking)" : "")
                + (missing == null ? "." : ", naming folders that do not exist: " + missing + "."));
    }

    /**
     * Says how far the default tab's badge is from the number it would have
     * shown with no preset running.
     *
     * The counter half of the line {@link #filter} logs for the list, and meant
     * to be read next to it: that one says how many rows the preset took out of
     * "All chats", this one says how many unread chats went with them. A phone
     * with no debugger attached is the only place this feature is ever really
     * exercised, and a badge is a number with no way to ask it what it is
     * counting, so the two lines together are the whole of the evidence.
     *
     * Silent when the preset costs the badge nothing, which is the usual case
     * and the case an unfiltered account is always in. Throttled like its
     * neighbours because a recount is posted on every dialog update, and a
     * burst of them arriving together would push everything else out of the log.
     *
     * @param drawn the number the default tab is about to draw
     * @param stock the number it would have drawn before the preset had its say
     */
    public static void logCounters(int drawn, int stock) {
        if (drawn == stock) {
            return;
        }
        final long now = SystemClock.elapsedRealtime();
        if (now - lastCounterLog < 1000L) {
            return;
        }
        lastCounterLog = now;
        FileLog.d("Purple: All chats counter " + drawn + " of " + stock + ", "
                + (stock - drawn) + " unread chats hidden by the preset left out.");
    }

    /** Whether some entry other than "*ALL" already claims this folder. */
    private static boolean namedElsewhere(PurpleCore.Loaded current, String name) {
        for (int i = 0, count = current.folders.size(); i < count; ++i) {
            final PurpleCore.FolderEntry entry = current.folders.get(i);
            if (!entry.all && entry.name.equalsIgnoreCase(name)) {
                return true;
            }
        }
        return false;
    }

    private static MessagesController.DialogFilter findByName(
            ArrayList<MessagesController.DialogFilter> raw, String name) {
        for (int a = 0, n = raw.size(); a < n; ++a) {
            final MessagesController.DialogFilter filter = raw.get(a);
            // The default folder's name is empty and its label is supplied at
            // render time, so it is never matched by name - it is always there
            // already.
            if (filter != null && !filter.isDefault() && name.equalsIgnoreCase(filter.name)) {
                return filter;
            }
        }
        return null;
    }

    /** The cached half of the answer: what the preset says about this chat. */
    private static int packedFor(int currentAccount, long id) {
        for (;;) {
            final int ticket = generation;
            final PurpleWorkMode.View view = PurpleWorkMode.view(currentAccount);
            if (view == null || view.mode == 2) return PurpleCore.SHOW_ALWAYS | PurpleCore.NOTIFY_BIT;
            synchronized (cacheLock) {
                if (ticket != generation) continue;
                final Integer cached = view.modes.get(id);
                if (cached != null) return cached;
            }
            final int packed;
            try {
                packed = PurpleWorkMode.visible(currentAccount, bareIdOf(currentAccount, id), kindOf(currentAccount, id));
            } catch (UnsatisfiedLinkError | RuntimeException e) {
                FileLog.e(e);
                return PurpleCore.SHOW_ALWAYS | PurpleCore.NOTIFY_BIT;
            }
            synchronized (cacheLock) {
                if (ticket != generation) continue;
                view.modes.put(id, packed);
                return packed;
            }
        }
    }

    /**
     * Finishes a cached show mode against the dialog's unread state. This half
     * is never cached: it moves every time a message arrives or is read.
     */
    private static boolean shownForMode(int currentAccount, TLRPC.Dialog dialog, int packed) {
        return shownForShowMode(
                currentAccount,
                dialog,
                effectiveMode(currentAccount, dialog.id, packed));
    }

    /**
     * The show mode actually in force for this chat.
     *
     * A folder the preset pulls in decides first, because it is the more
     * specific statement: it named this folder, where a list entry named a kind
     * or a set of ids. What it does not decide is <i>when</i> - a folder saying
     * nothing about a mode leaves its chats to the default for what they are.
     * Same order as the desktop fork's {@code History::purpleHiddenByPreset()}.
     */
    private static int effectiveMode(int currentAccount, long dialogId, int packed) {
        final int exempt = exemptFolderMode(currentAccount, dialogId);
        return exempt == PurpleCore.MODE_UNSET
                ? (packed & PurpleCore.SHOW_MASK)
                : exempt;
    }

    private static boolean shownForShowMode(
            int currentAccount, TLRPC.Dialog dialog, int mode) {
        if (mode == PurpleCore.SHOW_ALWAYS) {
            return true;
        }
        if (mode == PurpleCore.SHOW_NEVER) {
            return false;
        }
        if (mode == PurpleCore.SHOW_MENTION) {
            return dialog.unread_mentions_count > 0;
        }
        final boolean unread =
                MessagesController.getInstance(currentAccount).getDialogUnreadCount(dialog) > 0
                        || dialog.unread_mark;
        if (mode == PurpleCore.SHOW_MESSAGE_OR_REACTION) {
            return unread || dialog.unread_reactions_count > 0;
        }
        return unread;
    }

    private static boolean watchesUnread(int mode) {
        return mode == PurpleCore.SHOW_MESSAGE
                || mode == PurpleCore.SHOW_MESSAGE_OR_REACTION
                || mode == PurpleCore.SHOW_MENTION;
    }

    /**
     * Whether the preset alone would show this dialog - no "until", no peek, no
     * close buffer.
     *
     * Not the same question as {@link #shown}, which routes through
     * {@link #byHand} and applies the grace period on top. The suggestions
     * strips want this one: a chat you have just closed is meant to linger in
     * the chat list for a moment, but making it appear in the share sheet and
     * then vanish from it a minute later is a flicker nobody asked for.
     */
    public static boolean shownByPreset(int currentAccount, TLRPC.Dialog dialog) {
        if (!filtering(currentAccount) || dialog == null) {
            return true;
        }
        if (DialogObject.isFolderDialogId(dialog.id)) {
            return true;
        }
        return shownForMode(currentAccount, dialog, packedFor(currentAccount, dialog.id));
    }

    /**
     * Whether this chat is one the running preset hides, reached by peeking.
     *
     * The screen-time log's `hidden' flag, and the one question a peek makes
     * unanswerable through {@link #shown}: a peek is part of the resolution, so
     * the core answers {@code SHOW_ALWAYS} for everything while one runs and
     * every row on the chat list is shown - which is the point of a peek and
     * exactly why it cannot also say what you are peeking AT.
     *
     * So this asks the core the other question, against the same resolution
     * with the peek set aside, and finishes it against the unread state here
     * the way {@link #shownForMode} does - a chat gated on unread that HAS
     * unread is not hidden, and counting it as peeked would be wrong.
     *
     * False whenever nothing is peeking, which is the ordinary case and costs
     * two volatile reads.
     *
     * @param dialogId a TLRPC.Dialog id, not a bare id
     */
    public static boolean hiddenWhilePeeking(int currentAccount, long dialogId) {
        if (!filtering(currentAccount) || !peeking(currentAccount) || DialogObject.isFolderDialogId(dialogId)) {
            return false;
        }
        final TLRPC.Dialog dialog =
                MessagesController.getInstance(currentAccount).dialogs_dict.get(dialogId);
        if (dialog == null) {
            return false;
        }
        // A hide made by hand is a reason the chat would be gone too, and the
        // peek is what is revealing it - the same order byHand() applies.
        if (overrideFor(currentAccount, dialogId) == PurpleCore.OVERRIDE_HIDE) {
            return true;
        }
        final int packed;
        try {
            packed = PurpleWorkMode.unpeeked(currentAccount,
                    bareIdOf(currentAccount, dialogId),
                    kindOf(currentAccount, dialogId));
        } catch (UnsatisfiedLinkError | RuntimeException e) {
            FileLog.e(e);
            return false;
        }
        return !shownForShowMode(
                currentAccount,
                dialog,
                effectiveMode(currentAccount, dialogId, packed));
    }

    /**
     * Whether a folder tab the preset is showing already holds this chat.
     *
     * Asked of the strip rather than of the account's folders, because a folder
     * with no tab is not somewhere you can reach the chat from. The preset's
     * own invented tabs are covered by the same walk without a second test:
     * {@link #shownFilters} puts them on the strip as real filters, so a chat
     * one of them holds is one tap away exactly as a folder's is.
     *
     * `folders' is a {@link #shownFilters} snapshot the caller took once for a
     * whole batch. Null means take one here, which is right for a lone question
     * and wrong inside a loop: building the strip's view per row would walk
     * every folder for every hint.
     */
    public static boolean reachableElsewhere(
            int currentAccount,
            long dialogId,
            ArrayList<MessagesController.DialogFilter> folders) {
        try {
            final MessagesController controller = MessagesController.getInstance(currentAccount);
            final TLRPC.Dialog dialog = controller.dialogs_dict.get(dialogId);
            if (dialog == null) {
                return false;
            }
            final ArrayList<MessagesController.DialogFilter> shown = (folders != null)
                    ? folders
                    : shownFilters(currentAccount, controller.getDialogFiltersUnrestricted());
            if (shown == null) {
                return false;
            }
            for (int a = 0, n = shown.size(); a < n; ++a) {
                final MessagesController.DialogFilter filter = shown.get(a);
                if (filter == null || filter.isDefault()) {
                    // The default tab is the view being decided, so it is not
                    // "elsewhere".
                    continue;
                }
                if (folderHolds(currentAccount, filter, dialogId)) {
                    return true;
                }
            }
        } catch (Exception e) {
            // A list the UI thread was rewriting underneath us. "Not reachable
            // elsewhere" is the generous answer, and generous is the safe
            // direction here: the worst it costs is one grace period given
            // where a stricter reading would have withheld it.
            return false;
        }
        return false;
    }

    /**
     * Whether anything at all can be missing from a suggestions strip.
     *
     * The cheap gate every hook asks first, so a file that never mentions
     * {@code [suggestions]} - or a peek that has suspended the preset - costs
     * one field read per strip rather than one folder walk per row.
     */
    public static boolean hidingFromSuggestions(int currentAccount) {
        if (!filtering(currentAccount)) {
            return false;
        }
        final PurpleCore.Loaded current = PurpleWorkMode.project(currentAccount, loaded);
        return current != null
                && current.hideInvisibleSuggestions
                && !current.clock.peeking;
    }

    /**
     * The strip snapshot a batch of {@link #hiddenFromSuggestions} calls shares,
     * or null when there is nothing to hide.
     */
    public static ArrayList<MessagesController.DialogFilter> suggestionFolders(int currentAccount) {
        if (!hidingFromSuggestions(currentAccount)) {
            return null;
        }
        try {
            return shownFilters(currentAccount, MessagesController.getInstance(currentAccount)
                    .getDialogFiltersUnrestricted());
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Whether this chat is kept out of the recent and frequent strips -
     * {@code [suggestions] hide_invisible_p}.
     *
     * A work mode that took a chat out of the chat list and then offered it
     * back in the share sheet would be answering the same question two ways.
     * But a chat one tap away on a folder tab the preset is showing is not
     * hidden at all, and leaving it out of the strips would only make it harder
     * to reach something the preset already lets through.
     *
     * Decided on the preset alone - see {@link #shownByPreset} - so a chat you
     * have just closed does not flicker into a strip and back out of it while
     * its grace period runs.
     *
     * @param folders a {@link #suggestionFolders} snapshot, or null to take one
     */
    public static boolean hiddenFromSuggestions(
            int currentAccount,
            long dialogId,
            ArrayList<MessagesController.DialogFilter> folders) {
        if (!hidingFromSuggestions(currentAccount)) {
            return false;
        }
        final TLRPC.Dialog dialog =
                MessagesController.getInstance(currentAccount).dialogs_dict.get(dialogId);
        // A chat with no dialog object is in no list this could take it out of.
        if (dialog == null || shownByPreset(currentAccount, dialog)) {
            return false;
        }
        return !reachableElsewhere(currentAccount, dialogId, folders);
    }

    /** The same question for a lone caller, which takes its own snapshot. */
    public static boolean hiddenFromSuggestions(int currentAccount, long dialogId) {
        return hiddenFromSuggestions(
                currentAccount,
                dialogId,
                suggestionFolders(currentAccount));
    }

    /**
     * A copy of a top-peer list with the chats the preset hides taken out.
     *
     * {@code DialogsSearchAdapter.CategoryAdapterRecycler.visibleHints()} is
     * the same walk for the one caller that draws the list in place; this is
     * for the callers that take a copy of it anyway and then sort or seed rows
     * out of it, where handing back the live list would be wrong whatever the
     * preset said. Always a fresh mutable list, since that is what they do with
     * it.
     *
     * @param hints {@code MediaDataController.hints}, or any list like it
     */
    public static ArrayList<TLRPC.TL_topPeer> visibleTopPeers(
            int currentAccount, ArrayList<TLRPC.TL_topPeer> hints) {
        final ArrayList<TLRPC.TL_topPeer> out = new ArrayList<>(
                hints == null ? 0 : hints.size());
        if (hints == null) {
            return out;
        }
        final boolean everywhere = hidingEverywhere(currentAccount);
        final boolean suggestions = hidingFromSuggestions(currentAccount);
        if (!everywhere && !suggestions) {
            out.addAll(hints);
            return out;
        }
        final ArrayList<MessagesController.DialogFilter> folders =
                suggestions ? suggestionFolders(currentAccount) : null;
        for (int a = 0, n = hints.size(); a < n; ++a) {
            final TLRPC.TL_topPeer peer = hints.get(a);
            if (peer == null || peer.peer == null) {
                continue;
            }
            final long dialogId = DialogObject.getPeerDialogId(peer.peer);
            if (everywhere && hiddenEverywhere(currentAccount, dialogId)) {
                continue;
            }
            if (hiddenFromSuggestions(currentAccount, dialogId, folders)) {
                continue;
            }
            out.add(peer);
        }
        return out;
    }

    /**
     * Whether the stories strip has to be asked about at all.
     *
     * The cheap gate the strip asks first. Deliberately not "the policy is
     * something other than {@code all}": a list entry or a folder can say
     * {@code never} under any policy, so a preset that said nothing about
     * stories still has to be asked. It is one volatile read either way, and
     * under Normal it is the only cost.
     */
    public static boolean filteringStories(int currentAccount) {
        return filtering(currentAccount) && loaded != null;
    }

    /**
     * Whether this peer's story belongs on the strip.
     *
     * The desktop fork's {@code Purple::StoryShown()}, whose precedence lives
     * in the bridge: a peek reveals everything, then a folder beats a list
     * entry and both beat the preset's own policy, and {@code follow} means
     * "whoever the preset does not exclude outright".
     *
     * The two folder answers are worked out here rather than there for the
     * reason every folder question on this side is: the core has never heard of
     * a Telegram folder, so membership is Java's to answer.
     *
     * {@code hasUnseen} is passed in rather than looked up, exactly as the
     * desktop passes it - the caller has the unread state right where the
     * filter runs, so the seen half of the ladder costs nothing.
     *
     * Your own row is the one exception, and it is taken before anything else
     * below runs: see {@link #addStoryShown}. It never reaches the ladder and
     * never reaches the cache, so every caller that asks about the self id -
     * the strip, the collapsed strip, the title count, the onward chain -
     * gets the one answer without having to know to ask differently.
     *
     * @param dialogId a TLRPC.Dialog id, not a bare id
     */
    public static boolean storyShown(int currentAccount, long dialogId, boolean hasUnseen) {
        for (;;) {
            if (!filteringStories(currentAccount) || DialogObject.isFolderDialogId(dialogId)) {
                return true;
            }
            if (dialogId == UserConfig.getInstance(currentAccount).getClientUserId()) {
                return addStoryShown(currentAccount);
            }
            final int ticket = generation;
            final PurpleWorkMode.View accountView = PurpleWorkMode.view(currentAccount);
            final Integer cached = cachedStoryAnswer(accountView, dialogId);
            if (cached != null && ticket == generation) {
                return (cached & (hasUnseen ? STORY_SHOWN_UNSEEN : STORY_SHOWN_SEEN)) != 0;
            }
            final PurpleCore.Loaded current = loaded;
            final int folderMode = storyFolderMode(currentAccount, dialogId);
            final boolean exempt = current != null
                    && !current.exemptFolders.isEmpty()
                    && exemptFolderMode(currentAccount, dialogId) != PurpleCore.MODE_UNSET;
            final boolean answer;
            try {
                answer = PurpleWorkMode.story(currentAccount,
                        bareIdOf(currentAccount, dialogId),
                        kindOf(currentAccount, dialogId),
                        hasUnseen,
                        folderMode,
                        exempt);
            } catch (UnsatisfiedLinkError | RuntimeException e) {
                FileLog.e(e);
                // Nothing to decide with, so decide nothing: the stock strip.
                return true;
            }
            if (cacheableStoryAnswer(current)) {
                cacheStoryAnswer(accountView, currentAccount, dialogId, hasUnseen, answer, ticket);
            }
            if (ticket != generation) continue;
            return answer;

        }
    }

    /**
     * Whether the "add a story" button - your own row at the head of the
     * stories strip - belongs there.
     *
     * Its own question, answered from {@code hide_add_story_p} alone. It used
     * to go through the same ladder as anybody else's row, which meant that
     * under {@code follow} the button disappeared unless some list happened to
     * name Saved Messages: a door to posting tied to the membership of a chat
     * it has nothing to do with. The row is yours, so neither the preset's
     * {@code stories} policy nor a list nor a folder gets a say in it.
     *
     * True under Normal, since the flag is only ever asked while a preset is
     * filtering. True while peeking, which is this client's rule rather than
     * the flag's: a peek is one deliberate look past the preset, and a strip
     * that showed everybody's story back but not the way to answer with one
     * would be half a look.
     *
     * Hidden unless the preset says otherwise, the same default and the same
     * reasoning as {@link #hidingArchive}: a preset that has already named what
     * gets through has no reason to leave a way in standing on the strip.
     *
     */
    public static boolean addStoryShown(int currentAccount) {
        if (!filteringStories(currentAccount)) {
            return true;
        }
        final PurpleCore.Loaded current = PurpleWorkMode.project(currentAccount, loaded);
        if (current == null || current.clock.peeking) {
            return true;
        }
        return !current.hideAddStory;
    }

    /** Bit set in {@link PurpleWorkMode.View#stories} when the story shows while unseen. */
    private static final int STORY_SHOWN_UNSEEN = 0x1;

    /** Bit set in {@link PurpleWorkMode.View#stories} when it shows with everything watched. */
    private static final int STORY_SHOWN_SEEN = 0x2;

    /**
     * The strip's answer per account and chat, both halves of the seen ladder in one int.
     *
     * The same bargain {@link PurpleWorkMode.View#modes} strikes, with the seen half kept
     * rather than recomputed: the whole answer moves only when the resolution
     * does, so one native call per chat per reload is all it can be worth - and
     * the second half costs a second call at fill time instead of a call on
     * every pass, because a story's seen state flips exactly once.
     *
     * Filled only for a preset that mentions no folder, which is the usual one.
     * A folder's membership moves without a reload - a chat is added to one, a
     * folder's rule starts matching it - and this cache has no way to hear
     * about that, so a preset with folder opinions pays the walk every time
     * rather than answering out of a cache that could be stale.
     */

    private static boolean cacheableStoryAnswer(PurpleCore.Loaded current) {
        return current != null
                && current.storyFolders.isEmpty()
                && current.exemptFolders.isEmpty();
    }

    private static Integer cachedStoryAnswer(PurpleWorkMode.View view, long dialogId) {
        synchronized (cacheLock) {
            return view == null ? null : view.stories.get(dialogId);
        }
    }

    private static void cacheStoryAnswer(
            PurpleWorkMode.View view, int currentAccount, long dialogId, boolean hasUnseen, boolean answer, int ticket) {
        final boolean other;
        try {
            other = PurpleWorkMode.story(currentAccount,
                    bareIdOf(currentAccount, dialogId),
                    kindOf(currentAccount, dialogId),
                    !hasUnseen,
                    PurpleCore.STORY_MODE_UNSET,
                    false);
        } catch (UnsatisfiedLinkError | RuntimeException e) {
            FileLog.e(e);
            return;
        }
        int packed = 0;
        if (hasUnseen ? answer : other) {
            packed |= STORY_SHOWN_UNSEEN;
        }
        if (hasUnseen ? other : answer) {
            packed |= STORY_SHOWN_SEEN;
        }
        synchronized (cacheLock) {
            if (view != null && ticket == generation) view.stories.put(dialogId, packed);
        }
    }

    /**
     * What the folders holding this chat said about its stories, if any did.
     *
     * Most permissive wins, as with the exempt walk: a narrow folder saying no
     * must not speak for a wide one that would say yes. The core's enum is
     * declared in permissiveness order here - always, unseen, never - so the
     * lower number is the more permissive one and no ranking table is needed.
     *
     * Mirrors the desktop fork's {@code StoryFolderMode()}.
     */
    private static int storyFolderMode(int currentAccount, long dialogId) {
        final PurpleCore.Loaded current = loaded;
        if (current == null || current.storyFolders.isEmpty()) {
            // The common case, and free: a preset that said nothing about any
            // folder's stories never reaches the walk below.
            return PurpleCore.STORY_MODE_UNSET;
        }
        int result = PurpleCore.STORY_MODE_UNSET;
        try {
            final MessagesController controller = MessagesController.getInstance(currentAccount);
            final ArrayList<MessagesController.DialogFilter> filters =
                    controller.getDialogFiltersUnrestricted();
            final TLRPC.Dialog dialog = controller.dialogs_dict.get(dialogId);
            if (filters == null || filters.isEmpty() || dialog == null) {
                return PurpleCore.STORY_MODE_UNSET;
            }
            final long asked = unwrapped(controller, dialogId);
            final AccountInstance account = AccountInstance.getInstance(currentAccount);
            for (int a = 0, n = filters.size(); a < n; ++a) {
                final MessagesController.DialogFilter filter = filters.get(a);
                if (filter == null || filter.isDefault()) {
                    continue;
                }
                for (int i = 0, count = current.storyFolders.size(); i < count; ++i) {
                    final PurpleCore.StoryFolder folder = current.storyFolders.get(i);
                    if (!folder.name.equalsIgnoreCase(filter.name)
                            || !filter.includesDialog(account, asked, dialog)) {
                        continue;
                    }
                    if (result == PurpleCore.STORY_MODE_UNSET || folder.mode < result) {
                        result = folder.mode;
                    }
                }
            }
        } catch (Exception e) {
            // Same tolerance as the exempt walk: "no folder said anything"
            // leaves the decision where it already was.
            return PurpleCore.STORY_MODE_UNSET;
        }
        return result;
    }

    private static byte[] readSettings() {
        return PurpleAccountSettings.globalBytes();
    }

    private static byte[] readFile(File file) {
        if (!file.exists() || file.length() > PurpleSettings.MAX_SIZE) {
            return null;
        }
        try {
            return PurpleSettings.readAll(file);
        } catch (IOException e) {
            FileLog.e(e);
            return null;
        }
    }

    /**
     * Tells every chat list to rebuild, the way
     * {@code MessagesController.onFilterUpdate} does.
     *
     * sortDialogs, because {@code hide_everywhere_p} is answered there and
     * nowhere else: the lists it builds - the forward picker, the folder tabs,
     * the kind-limited pickers - are the ones a globally hidden chat has to be
     * missing from, and dialogsNeedReload does not rebuild them, it only redraws
     * what they already hold. Everything else this class does is a view over the
     * model and needs no re-sort; this one is a rebuild of derived lists.
     */
    private static void postRefresh() {
        final int requested = generation;
        AndroidUtilities.runOnUIThread(() -> {
            if (requested != generation) return;
            dropStaleViewSelections();
            for (PurpleAccountFiles.Identity identity : PurpleAccountOwner.signedIn()) {
                PurpleCounters.recountThen(identity.slot, () -> {
                    if (requested != generation || !identity.current()) return;
                    int account = identity.slot;
                    MessagesController.getInstance(account).sortDialogs(null);
                    NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.dialogsNeedReload, true);
                    NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.dialogFiltersUpdated);
                    NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.storiesUpdated);
                    NotificationsController.getInstance(account).updateBadge();
                });
            }
        });
    }

    private static void rebuildShortcuts() {
        PurpleDirectShare.request();
    }

    /**
     * Forgets a selected filter that was one of the preset's invented tabs and
     * is not on the strip any more.
     *
     * A selection is a live object, and the sort below refills whichever one it
     * finds there. A view that the reload took away still answers membership -
     * by id, out of bits nothing sets any more - so it answers "no" for every
     * chat, and the page under it would draw an empty list until the user
     * touched another tab. Cleared before the sort rather than after, so the
     * sort is not spent filling a list nobody can reach.
     *
     * Only the invented tabs. A real folder that goes away is Telegram's own
     * business and it already handles it; a view is ours alone.
     *
     * On the UI thread, because {@code reload()} is not: the first load runs
     * from wherever asked for it, and this reaches into MessagesController.
     */
    private static void dropStaleViewSelections() {
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; ++a) {
            if (!UserConfig.getInstance(a).isClientActivated()) {
                continue;
            }
            PurpleWorkMode.View view = PurpleWorkMode.view(a);
            final ArrayList<MessagesController.DialogFilter> current = view == null ? new ArrayList<>() : view.filters;
            final MessagesController controller = MessagesController.getInstance(a);
            for (int k = 0; k < controller.selectedDialogFilter.length; ++k) {
                final MessagesController.DialogFilter selected = controller.selectedDialogFilter[k];
                if (selected == null || !isExtraView(selected) || stillOnStrip(current, selected)) {
                    continue;
                }
                controller.selectDialogFilter(null, k);
            }
        }
    }

    /**
     * Whether a view is still one of the strip's, matched by id.
     *
     * By id and not by object, because every reload builds new filters: an
     * object comparison would call every surviving view stale and drop a
     * perfectly good selection on each peek.
     */
    private static boolean stillOnStrip(
            ArrayList<MessagesController.DialogFilter> current,
            MessagesController.DialogFilter selected) {
        for (int a = 0, n = current.size(); a < n; ++a) {
            if (current.get(a).id == selected.id) {
                return true;
            }
        }
        return false;
    }
}
