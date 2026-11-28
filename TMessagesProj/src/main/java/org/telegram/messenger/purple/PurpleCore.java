/*
 * This is the source code of Purple Telegram for Android.
 *
 * The Work Mode core (settings parser, splicer, state, engine) is shared with
 * the desktop fork and lives in TMessagesProj/jni/purple, built into
 * libpurplecore.so. This class is the whole Java surface of it.
 */

package org.telegram.messenger.purple;

import org.telegram.messenger.FileLog;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class PurpleCore {

    /**
     * What {@link #visible} answers with. The show mode is the low nibble and
     * {@link #NOTIFY_BIT} carries the notify flag, so a per-chat query costs no
     * JNI object allocation - it is asked once per row per chat list rebuild.
     */
    public static final int SHOW_ALWAYS = 0;
    public static final int SHOW_MESSAGE = 1;
    public static final int SHOW_MESSAGE_OR_REACTION = 2;
    public static final int SHOW_MENTION = 3;
    public static final int SHOW_NEVER = 4;
    public static final int SHOW_MASK = 0x0f;
    public static final int NOTIFY_BIT = 0x10;

    /**
     * Where the extra views' membership sits in the same packed int: one bit
     * per view, in strip order.
     *
     * It rides along rather than taking a native of its own because the caller
     * is {@code DialogFilter.includesDialog()}, asked once per chat per sort per
     * showing tab. The gate caches the whole int per chat and clears it on every
     * reload, so a tab's membership costs a shift and a mask.
     */
    public static final int VIEW_SHIFT = 8;

    /** The core's own limit on views, main view included. */
    public static final int VIEW_LIMIT = 16;

    /**
     * What the stories strip does while a preset runs, as the core's
     * {@code Purple::StoryPolicy} numbers it. Each value hides strictly more
     * than the one before it, and {@link #STORY_FOLLOW} is the default: it
     * hides whoever the preset excludes outright and keeps whoever it is merely
     * holding back for being quiet, because a story <i>is</i> new activity.
     */
    public static final int STORY_ALL = 0;
    public static final int STORY_ALL_UNSEEN = 1;
    public static final int STORY_FOLLOW = 2;
    public static final int STORY_FOLLOW_UNSEEN = 3;
    public static final int STORY_NONE = 4;

    /**
     * What one list entry or one folder says about its own people's stories, as
     * {@code Purple::StoryMode} numbers it. A narrower vocabulary than the
     * policy above on purpose: an entry is already a set of people, so "all"
     * would mean nothing there.
     */
    public static final int STORY_MODE_ALWAYS = 0;
    public static final int STORY_MODE_UNSEEN = 1;
    public static final int STORY_MODE_NEVER = 2;

    /** No folder said anything, so the entry or the policy decides. */
    public static final int STORY_MODE_UNSET = -1;

    /** What a chat is, as the core's Purple::ChatKind numbers it. */
    public static final int KIND_PRIVATE = 0;
    public static final int KIND_GROUP = 1;
    public static final int KIND_CHANNEL = 2;
    public static final int KIND_BOT = 3;

    /**
     * The chat a voice queue plays in, as the core's Purple::PlaybackChat
     * numbers it: a one-to-one chat (a user, a bot or a secret chat, but not
     * Saved Messages or a service chat), Saved Messages, or anything else.
     */
    public static final int PLAYBACK_ONE_TO_ONE = 0;
    public static final int PLAYBACK_SELF = 1;
    public static final int PLAYBACK_OTHER = 2;

    private static volatile boolean loaded;

    /**
     * Only the bridge is loaded by name. Qt Core and the shared libc++ are
     * listed as dependencies inside libpurplecore.so, so the dynamic linker
     * pulls them in on its own.
     *
     * Loading Qt Core through System.loadLibrary instead would break the app:
     * that path calls the library's JNI_OnLoad, and Qt's expects to be started
     * by a Qt activity with the org.qtproject.qt.android classes present. In
     * an app that only borrows QString it answers JNI_ERR, and the load fails
     * with "JNI_ERR returned from JNI_OnLoad". The linker never calls
     * JNI_OnLoad, so resolving Qt as a dependency sidesteps all of it.
     */
    public static void ensureLoaded() {
        if (loaded) {
            return;
        }
        loadLocked();
    }

    private static synchronized void loadLocked() {
        if (loaded) {
            return;
        }
        System.loadLibrary("purplecore");
        loaded = true;
    }

    private static native String persianKeyboardToEnglishNative(String candidate);

    public static String persianKeyboardToEnglish(String candidate) {
        ensureLoaded();
        return persianKeyboardToEnglishNative(candidate);
    }

    /**
     * Parses settings.toml. Returns the raw JSON the bridge produces:
     * {"ok":true|false,"version":N,"error":"...","warnings":["...",...]}.
     * Prefer {@link #parse(byte[])}, which unpacks it.
     */
    public static native String parseSettings(byte[] utf8);

    /**
     * Reloads both files into the native gate and resolves the active preset.
     * Returns the raw JSON; prefer {@link #load(byte[], byte[])}.
     */
    private static native String loadNative(byte[] settingsUtf8, byte[] stateUtf8,
            String deviceId, String devicePlatform, String deviceClass);

    /**
     * What the running resolution says about one chat: the show mode in the low
     * nibble, {@link #NOTIFY_BIT} set when it may still make a sound. Prefer
     * {@link #visible(long, int)}, which makes sure the library is loaded.
     */
    private static native int visibleNative(long bareId, int kind);

    private static native boolean previewAlwaysNative(long bareId, int kind);

    /**
     * Returns the state.toml text that turns {@code preset} on, without
     * touching the gate. Prefer {@link #setPreset(byte[], String)}.
     */
    private static native String setPresetNative(byte[] stateUtf8, String preset);

    /**
     * The three peek gestures. Each returns the state.toml text to write along
     * with what it did, or refuses when there is nothing running to peek past.
     * Prefer {@link #startPeek}, {@link #extendPeek} and {@link #stopPeek}.
     */
    private static native String startPeekNative(byte[] stateUtf8, int seconds);

    private static native String extendPeekNative(byte[] stateUtf8, int addSeconds);

    private static native String stopPeekNative(byte[] stateUtf8);

    private static native int peekDetentIndexNative(int seconds);

    private static native boolean voiceQueueKeepsNative(int chat, boolean startOutgoing, boolean candidateOutgoing);

    private static native int seekStepSecondsNative();
    private static native int floatingRoundSizeMobilePercentNative();
    private static native String timePulseSettingsNative();
    private static native String setFloatingRoundSizeMobileNative(byte[] settingsUtf8, int percent);
    private static native int voiceContinuationSettingsNative();
    private static native int voiceContinuationDecisionNative(int mode, boolean outgoing, boolean unheard, boolean kept);

    public static int voiceContinuationSettings() {
        try {
            ensureLoaded();
            return voiceContinuationSettingsNative();
        } catch (UnsatisfiedLinkError | RuntimeException e) {
            FileLog.e(e);
            return 5;
        }
    }

    public static int voiceContinuationDecision(int mode, boolean outgoing, boolean unheard, boolean kept) {
        try {
            ensureLoaded();
            return voiceContinuationDecisionNative(mode, outgoing, unheard, kept);
        } catch (UnsatisfiedLinkError | RuntimeException e) {
            FileLog.e(e);
            return 2;
        }
    }


    private static native int[] recordingSettingsNative();

    /**
     * The screen locked, or the app's own passcode lock engaged. Prefer
     * {@link PurpleGate#locked}.
     */
    private static native String peekLockedNative(byte[] stateUtf8, int screenLock);

    private static native String setSchedulePausedNative(
            byte[] stateUtf8, boolean paused, long until);

    private static native String scheduleTickNative(byte[] stateUtf8,
            String deviceId, String devicePlatform, String deviceClass);

    private static native String focusTickNative(
            byte[] stateUtf8, boolean active, String enterTarget);

    private static native String setOverrideNative(
            byte[] stateUtf8, long bareId, int kind, int seconds);

    private static native String deciderNative(long bareId, int kind);

    private static native String listsForNative(byte[] settingsUtf8, long bareId);

    private static native String spliceMemberNative(
            byte[] settingsUtf8, String list, long bareId, boolean add, String titlesJson);

    private static native String addListNative(
            byte[] settingsUtf8, String name, String title);

    private static native String setPeekStartDelayNative(byte[] settings, int seconds);
    private static native String setPeekReadyTimeoutNative(byte[] settings, int seconds);

    private static native String setTableBoolNative(
            byte[] settingsUtf8, String table, String key, boolean value);

    private static native String setTableStringNative(
            byte[] settingsUtf8, String table, String key, String value);

    private static native String addRulesetNative(
            byte[] settingsUtf8, String name, String device, String mode);

    private static native String removeRulesetNative(byte[] settingsUtf8, String name);

    private static native String setRulesetStringNative(
            byte[] settingsUtf8, String name, String key, String value);

    private static native String setScheduleRuleNative(
            byte[] settingsUtf8, String ruleset, int index, int expectedFrom,
            int expectedTill, String expectedPreset, boolean enabled, int[] days,
            int from, int till, String preset);

    private static native String appendScheduleRuleNative(
            byte[] settingsUtf8, String ruleset, boolean enabled, int[] days,
            int from, int till, String preset);

    private static native String removeScheduleRuleNative(
            byte[] settingsUtf8, String ruleset, int index, int expectedFrom,
            int expectedTill, String expectedPreset);

    private static native String appendBudgetNative(
            byte[] settingsUtf8, String target, int perDaySeconds, String mode,
            int snoozeSeconds, int snoozesPerDay);

    private static native String setBudgetNative(
            byte[] settingsUtf8, int index, String expectedTarget, String target,
            int perDaySeconds, String mode, int snoozeSeconds, int snoozesPerDay);

    private static native String removeBudgetNative(
            byte[] settingsUtf8, int index, String expectedTarget);

    private static native boolean shouldAutoSendNative(byte[] settingsUtf8,
            byte[] stateUtf8, byte[] fileBytes, boolean wroteFromImport);

    private static native String noteSentNative(byte[] stateUtf8, byte[] fileBytes);

    private static native String noteImportedNative(byte[] stateUtf8, byte[] fileBytes);

    private static native int lastSeenReasonNative(int shape, boolean byMe);

    private static native String rememberTradeNative(
            byte[] stateUtf8, long peer, long readAt, long wasOnline);

    private static native long[] rememberedTradeNative(
            byte[] stateUtf8, long peer, long now);

    private static native boolean tradeAllowedNative(
            byte[] stateUtf8, long peer, long now);

    private static native String tradesNative(byte[] stateUtf8, long now);

    private static native long[] lastSeenNoteNative(
            long bareId, int reason, int shape);

    /**
     * What the running preset would say about one chat with the peek set aside.
     * Prefer {@link PurpleGate#hiddenWhilePeeking}, which is the only caller
     * and the only question this answers.
     */
    private static native int visibleUnpeekedNative(long bareId, int kind);

    /**
     * Whether this peer belongs on the stories strip. Prefer
     * {@link PurpleGate#storyShown}, which supplies the two folder answers.
     */
    private static native boolean storyShownNative(long bareId, int kind,
            boolean hasUnseen, int folderMode, boolean exemptFolder);

    private static native String screenTimeReportNative(byte[] settingsUtf8,
            byte[] logUtf8, long fromMs, long toMs, int bucketUnit, String timeZone);

    private static native String screenTimeLedgerNative(byte[] settingsUtf8,
            byte[] logUtf8, long dayStartMs, String timeZone);

    private static native String screenTimePruneNative(byte[] settingsUtf8,
            byte[] logUtf8, long nowMs);

    private static native String formatSpanNative(long ms);

    /**
     * The three "until" decisions, numbered as the core's {@code OverrideKind}.
     *
     * A decision about one chat under one preset, with a deadline: show it
     * anyway, hide it anyway, or let it interrupt anyway. {@link #OVERRIDE_NONE}
     * is this side's "there isn't one" and has no counterpart in the core.
     */
    public static final int OVERRIDE_SHOW = 0;
    public static final int OVERRIDE_HIDE = 1;
    public static final int OVERRIDE_NOTIFY = 2;
    public static final int OVERRIDE_NONE = -1;

    /**
     * How far a "hide until" reaches, numbered as the core's {@code HideScope}.
     *
     * {@link #SCOPE_EVERYWHERE} reuses the preset-wide switch below, so one
     * chat gets for a while what {@link Loaded#hideEverywhere} gives a whole
     * preset: it leaves the chat list, and with it the forward picker, the
     * share sheet, search suggestions and recent chats.
     */
    public static final int SCOPE_EVERYWHERE = 0;
    public static final int SCOPE_UNCOUNTED = 1;
    public static final int SCOPE_COUNTED = 2;

    /**
     * Which chats the {@code [recent]} grace period covers, numbered as the
     * core's {@code RecentScope}.
     */
    public static final int RECENT_ALREADY_IN_VIEW = 0;
    public static final int RECENT_ANY_OPEN_CHAT = 1;
    public static final int RECENT_EXCEPT_IN_FOLDER = 2;

    /**
     * How the chat list marks a row that is only there on a clock, numbered as
     * the core's {@code RecentStyle}.
     *
     * Covers both reasons a row can be here on a timer - the close buffer and a
     * "show until" - because one mark is drawn for both.
     */
    public static final int STYLE_NONE = 0;
    public static final int STYLE_STRIPE = 1;
    public static final int STYLE_TIMER = 2;

    /**
     * One extra tab a preset invented.
     *
     * Membership is not here - it travels in the packed per-chat answer. What
     * the file owns, and the server has never heard of, is the name and the
     * pinned order.
     */
    public static final class View {
        public final String name;
        public final long[] pinned;

        View(String name, long[] pinned) {
            this.name = name;
            this.pinned = pinned;
        }
    }

    /** One live "until" decision, as the load result hands it over. */
    public static final class Override {
        public final long peer;
        public final int kind;

        /**
         * When it was made, in local wall-clock seconds.
         *
         * Only the chat-list mark reads this: it draws how much of the span is
         * left, and that needs both ends. Everything else asks whether the
         * decision is still in force, which is {@link #until} alone.
         */
        public final long from;

        /** When it runs out, in local wall-clock seconds. */
        public final long until;

        Override(long peer, int kind, long from, long until) {
            this.peer = peer;
            this.kind = kind;
            this.from = from;
            this.until = until;
        }
    }

    /**
     * The half of the load result that moves on a clock rather than on an edit.
     *
     * Grouped rather than spread across {@link Loaded} because they are read
     * together, by the one control that shows them, and because a load result
     * with five more loose booleans on it stops being readable.
     */
    public static final class Clock {
        /** True while a peek is revealing what the preset hides. */
        public final boolean peeking;

        /**
         * When the running peek ends, in local wall-clock seconds. Zero means
         * {@code auto_off} is turned off, so it runs until it is turned off by
         * hand - which is a different thing from a countdown that never moves,
         * and the reason this is not simply a number of seconds left.
         */
        public final long peekDeadline;

        /**
         * True while the running peek is one with no clock on it. The other
         * half of {@link #peekDeadline}, which is zero both for that and for
         * "nothing is running" - the chips have to tell those apart to light
         * the last position rather than none of them.
         */
        public final boolean peekUntilStopped;

        /**
         * How long a tap on the peek control lasts, in seconds. On a phone that
         * is {@code [peek] tap_mobile}, and five minutes when the file does not
         * write it - not {@code tap} and not {@code auto_off}, because this
         * device cannot edit the file it is reading and a fallback would hand
         * it a length chosen at somebody's keyboard.
         *
         * Zero is a real answer - a tap that starts a peek with no clock on it
         * - rather than a missing one, which is why the resolving is the core's
         * PeekTapSeconds(settings, device) rather than a check here.
         */
        public final int peekTap;
        public final int peekStartDelay;
        public final int peekReadyTimeout;
        public final boolean peekExitHiddenChats;

        /**
         * The lengths the chips offer, in seconds, shortest first. From the
         * core rather than written out here: two hand-written lists is how a
         * phone's chips and a desktop's row come to offer different minutes for
         * the same feature.
         */
        public final List<Integer> peekDetents;

        public final boolean schedulePaused;

        /**
         * When the pause runs out, in local wall-clock seconds. Zero means it
         * lasts until it is lifted by hand, which is what a pause has always
         * been and what an older state.toml still says - a different thing
         * from a deadline that has already passed, and the reason this is not
         * simply a number of hours left.
         */
        public final long schedulePausedUntil;

        /**
         * True when there is a schedule to pause: this device runs at least one
         * rule, or the file describes a ruleset at all. The second half matters
         * on a phone whose only rules are the laptop's - the schedule is still
         * there to be switched off, even though nothing on this device fires.
         */
        public final boolean scheduleConfigured;

        /**
         * The "until" decisions in force under the running preset.
         *
         * Already narrowed by the bridge to the live ones under this preset, so
         * a lookup here needs no filtering - only the deadline check, which the
         * clock can move under Java between two reloads.
         */
        public final List<Override> overrides;

        /** The earliest deadline outstanding, or zero. What the timer is armed for. */
        public final long nextOverrideDeadline;

        /** One of the {@code SCOPE_} values: how far a "hide until" reaches. */
        public final int hideScope;

        /**
         * How long a chat stays in the view after you stop looking at it. Zero
         * disables the grace period entirely.
         */
        public final int recentSeconds;

        /** One of the {@code RECENT_} values: which chats the grace covers. */
        public final int recentScope;

        /**
         * One of the {@code STYLE_} values: how the chat list marks a row that
         * is only there on a clock. {@link #STYLE_NONE} is the default, and
         * means nothing is drawn.
         */
        public final int recentStyle;

        Clock(boolean peeking, long peekDeadline, boolean peekUntilStopped,
                int peekTap, int peekStartDelay, int peekReadyTimeout, boolean peekExitHiddenChats, List<Integer> peekDetents,
                boolean schedulePaused, long schedulePausedUntil,
                boolean scheduleConfigured,
                List<Override> overrides, long nextOverrideDeadline, int hideScope,
                int recentSeconds, int recentScope, int recentStyle) {
            this.peeking = peeking;
            this.peekDeadline = peekDeadline;
            this.peekUntilStopped = peekUntilStopped;
            this.peekTap = peekTap;
            this.peekStartDelay = peekStartDelay;
            this.peekReadyTimeout = peekReadyTimeout;
            this.peekExitHiddenChats = peekExitHiddenChats;
            this.peekDetents = peekDetents;
            this.schedulePaused = schedulePaused;
            this.schedulePausedUntil = schedulePausedUntil;
            this.scheduleConfigured = scheduleConfigured;
            this.overrides = overrides;
            this.nextOverrideDeadline = nextOverrideDeadline;
            this.hideScope = hideScope;
            this.recentSeconds = recentSeconds;
            this.recentScope = recentScope;
            this.recentStyle = recentStyle;
        }

        Clock withAccountPeek(Clock account) {
            return new Clock(account.peeking, account.peekDeadline, account.peekUntilStopped,
                    account.peekTap, account.peekStartDelay, account.peekReadyTimeout,
                    account.peekExitHiddenChats, account.peekDetents, schedulePaused,
                    schedulePausedUntil, scheduleConfigured, overrides, nextOverrideDeadline,
                    hideScope, recentSeconds, recentScope, recentStyle);
        }

        Clock withoutPeek() {
            return new Clock(false, 0, false, peekTap,
                    peekStartDelay, peekReadyTimeout, peekExitHiddenChats, peekDetents, schedulePaused,
                    schedulePausedUntil, scheduleConfigured, overrides, nextOverrideDeadline,
                    hideScope, recentSeconds, recentScope, recentStyle);
        }

        static final Clock NONE = new Clock(false, 0, false, 0, 10, 600, true,
                Collections.<Integer>emptyList(), false, 0, false,
                Collections.<Override>emptyList(), 0, SCOPE_UNCOUNTED,
                0, RECENT_ALREADY_IN_VIEW, STYLE_NONE);

        static Clock fromJson(JSONObject object) {
            final List<Override> overrides = new ArrayList<>();
            final JSONArray array = object.optJSONArray("overrides");
            if (array != null) {
                for (int i = 0; i < array.length(); ++i) {
                    final JSONObject entry = array.optJSONObject(i);
                    if (entry == null) {
                        continue;
                    }
                    overrides.add(new Override(
                            entry.optLong("peer", 0),
                            entry.optInt("kind", OVERRIDE_SHOW),
                            entry.optLong("from", 0),
                            entry.optLong("until", 0)));
                }
            }
            final List<Integer> detents = new ArrayList<>();
            final JSONArray lengths = object.optJSONArray("peekDetents");
            if (lengths != null) {
                for (int i = 0; i < lengths.length(); ++i) {
                    detents.add(lengths.optInt(i, 0));
                }
            }
            return new Clock(
                    object.optBoolean("peeking", false),
                    object.optLong("peekDeadline", 0),
                    object.optBoolean("peekUntilStopped", false),
                    object.optInt("peekTap", 0),
                    object.optInt("peekStartDelay", 10),
                    object.optInt("peekReadyTimeout", 600),
                    object.optBoolean("peekExitHiddenChats", true),
                    Collections.unmodifiableList(detents),
                    object.optBoolean("schedulePaused", false),
                    object.optLong("schedulePausedUntil", 0),
                    object.optBoolean("scheduleConfigured", false),
                    overrides,
                    object.optLong("nextOverrideDeadline", 0),
                    object.optInt("hideScope", SCOPE_UNCOUNTED),
                    object.optInt("recentSeconds", 0),
                    object.optInt("recentScope", RECENT_ALREADY_IN_VIEW),
                    object.optInt("recentStyle", STYLE_NONE));
        }
    }

    /**
     * What one of {@link #startPeek}, {@link #extendPeek} or {@link #stopPeek}
     * did, so the caller can say so.
     */
    public static final class PeekChange {
        /**
         * True when there was nothing to peek at, because nothing is running.
         * Distinct from "it ended": starting a peek over Normal would leave one
         * running that no chat list could show the end of.
         */
        public final boolean refused;

        public final boolean peeking;

        /**
         * True when an extension actually moved the deadline. False, with
         * nothing written, when there was nothing to move: the hour cap already
         * spent, or a peek with no clock on it, which is already longer than
         * any extension could make it. Always false for a start or a stop.
         */
        public final boolean extended;

        /** How long this peek will run, or zero for "until you turn it off". */
        public final int seconds;

        /**
         * What is left on the clock now. Zero when nothing is running AND when
         * the running peek has no clock on it, exactly as the core's
         * PeekLeftSeconds() answers it - {@link Clock#peekUntilStopped} on the
         * next load is what tells those two apart.
         */
        public final int left;

        /** The state.toml text to write, or null when nothing should be. */
        public final String text;

        PeekChange(boolean refused, boolean peeking, boolean extended,
                int seconds, int left, String text) {
            this.refused = refused;
            this.peeking = peeking;
            this.extended = extended;
            this.seconds = seconds;
            this.left = left;
            this.text = text;
        }
    }

    /** What one schedule tick decided, or null when it decided nothing. */
    public static final class Tick {
        /** True when the preset itself moved, not only the recorded target. */
        public final boolean applied;

        /**
         * True when this tick is the one that lifted a pause that had run out.
         *
         * Worth its own flag rather than being folded into {@code applied}: the
         * pause is what the ticking itself is conditioned on, so a cleared
         * pause that nothing reread would stop the clock that had just cleared
         * it - even on a tick that moved no preset.
         */
        public final boolean unpaused;

        /** The preset the schedule now wants. */
        public final String target;

        /** The preset left in place instead, when {@code applied} is false. */
        public final String kept;

        /** What put {@code kept} there, for the log line. */
        public final String keptSource;

        public final String text;

        Tick(boolean applied, boolean unpaused, String target, String kept,
                String keptSource, String text) {
            this.applied = applied;
            this.unpaused = unpaused;
            this.target = target;
            this.kept = kept;
            this.keptSource = keptSource;
            this.text = text;
        }
    }

    /** What one focus pass decided, or null when it decided nothing. */
    public static final class FocusChange {
        /**
         * What happened, for the log line: {@code none} when only the flag
         * moved, {@code entered}, {@code restored} when leaving put the
         * pre-focus preset back, {@code schedule} when a window that opened
         * during the session took it instead, {@code exited} when
         * {@code exit_preset} named one outright, {@code kept} when the preset
         * in force was chosen during the session and outlives it.
         */
        public final String change;

        /** The preset in force afterwards. */
        public final String preset;

        /** What put it there, as the core names the source. */
        public final String source;

        /** True while focus is holding the preset. */
        public final boolean session;

        /**
         * What the schedule wanted at the moment this session began, handed
         * back only when one just began. The caller keeps it until
         * {@link #session} goes false: it is what tells leaving whether a
         * window opened or closed while focus held the preset, and state.toml
         * has no key for it.
         */
        public final String enterTarget;

        public final String text;

        FocusChange(String change, String preset, String source, boolean session,
                String enterTarget, String text) {
            this.change = change;
            this.preset = preset;
            this.source = source;
            this.session = session;
            this.enterTarget = enterTarget;
            this.text = text;
        }
    }

    /**
     * Starts a peek of {@code seconds}, or one with no clock on it when
     * {@code seconds} is zero.
     *
     * Starting one while another is running restarts it at the new length
     * rather than adding to it - a chip that names a length and then leaves
     * twice that on the clock is a chip lying about what it did.
     *
     * @param state the current state.toml, or null
     * @return what happened; never null, and {@code text} is null when there is
     *         nothing to write
     */
    public static PeekChange startPeek(byte[] state, int seconds) {
        try {
            return peekChange(startPeekNative(state, seconds));
        } catch (UnsatisfiedLinkError | RuntimeException e) {
            FileLog.e(e);
            return PEEK_REFUSED;
        }
    }

    /**
     * Adds {@code seconds} to a running peek, measured from the deadline it
     * already has and capped at an hour from now.
     *
     * @return what happened; {@code extended} is false and nothing was written
     *         when there was nothing to move
     */
    public static PeekChange extendPeek(byte[] state, int seconds) {
        try {
            return peekChange(extendPeekNative(state, seconds));
        } catch (UnsatisfiedLinkError | RuntimeException e) {
            FileLog.e(e);
            return PEEK_REFUSED;
        }
    }

    /** Ends a running peek, clearing its deadline with the flag. */
    public static PeekChange stopPeek(byte[] state) {
        try {
            return peekChange(stopPeekNative(state));
        } catch (UnsatisfiedLinkError | RuntimeException e) {
            FileLog.e(e);
            return PEEK_REFUSED;
        }
    }

    /**
     * Reports a lock, and ends the running peek if the file says this lock ends
     * one here.
     *
     * The decision is the core's, out of the three {@code [peek]} keys, and the
     * caller only says what happened - which is what keeps the phone and the
     * desktop from drifting apart on a rule written in one file. On a phone the
     * screen lock is never one of them: a phone locks all day by itself.
     *
     * @param screenLock true for the device's own screen lock, false for
     *                   Telegram's passcode lock
     * @return what happened; {@code text} is null when nothing moved, which is
     *         the ordinary answer on a phone
     */
    public static PeekChange locked(byte[] state, boolean screenLock) {
        try {
            return peekChange(peekLockedNative(state, screenLock ? 1 : 0));
        } catch (UnsatisfiedLinkError | RuntimeException e) {
            FileLog.e(e);
            return PEEK_REFUSED;
        }
    }

    /**
     * Which chip a length is: a position in {@link Clock#peekDetents}, or its
     * size for zero, which is "until I stop" one place past the last of them.
     *
     * The core's, not this side's, for the same reason the row of lengths is:
     * the rounding - nearest, and a tie reads as the shorter, because rounding
     * a peek up would reveal more than was asked for - is part of the row.
     *
     * @return the index, or -1 when the core could not be asked, which lights
     *         no chip rather than the wrong one
     */
    public static int peekDetentIndex(int seconds) {
        try {
            if (!loaded) {
                ensureLoaded();
            }
            return peekDetentIndexNative(seconds);
        } catch (UnsatisfiedLinkError | RuntimeException e) {
            FileLog.e(e);
            return -1;
        }
    }

    /**
     * Whether a voice queue started manually on a message in {@code chat}
     * keeps a candidate message: the private-chat voice queue rule
     * ({@code [playback] private_chat_queue_p}), which the core states once
     * for both apps.
     *
     * @param chat              a {@code PLAYBACK_} value
     * @param startOutgoing     whether the manually started message is yours
     * @param candidateOutgoing whether the candidate is yours
     * @return whether the queue may play the candidate; true when the core
     *         could not be asked, which is upstream's queue
     */
    public static boolean voiceQueueKeeps(int chat, boolean startOutgoing, boolean candidateOutgoing) {
        try {
            if (!loaded) {
                ensureLoaded();
            }
            return voiceQueueKeepsNative(chat, startOutgoing, candidateOutgoing);
        } catch (UnsatisfiedLinkError | RuntimeException e) {
            FileLog.e(e);
            return true;
        }
    }

    /** The seek step when the core could not be asked: the core's own default. */
    public static final int SEEK_STEP_DEFAULT = 10;

    /**
     * The seek step of the strip's seek buttons and the headset rewind and
     * fast-forward keys ({@code [playback] seek_step}), in seconds: 5, 10, 15
     * or 30. Read from the loaded settings each time, so a changed step applies
     * to the next press.
     *
     * @return the step, or {@link #SEEK_STEP_DEFAULT} when the core could not
     *         be asked
     */
    public static int seekStepSeconds() {
        try {
            if (!loaded) {
                ensureLoaded();
            }
            return seekStepSecondsNative();
        } catch (UnsatisfiedLinkError | RuntimeException e) {
            FileLog.e(e);
            return SEEK_STEP_DEFAULT;
        }
    }

    /**
     * The {@code [recording]} table, packed in the order
     * {@link PurpleRecordingSettings} reads it. Read from the loaded settings
     * each time, so a changed value applies to the next recording.
     *
     * @return the packed values, or null when the core could not be asked
     *         (the caller then uses the core's defaults)
     */
    public static int[] recordingSettings() {
        try {
            if (!loaded) {
                ensureLoaded();
            }
            return recordingSettingsNative();
        } catch (UnsatisfiedLinkError | RuntimeException e) {
            FileLog.e(e);
            return null;
        }
    }

    /** What the three above answer with when the core could not be asked. */
    private static final PeekChange PEEK_REFUSED =
            new PeekChange(true, false, false, 0, 0, null);

    /** The one shape all three natives return. */
    private static PeekChange peekChange(String json) {
        if (json == null) {
            return PEEK_REFUSED;
        }
        try {
            final JSONObject object = new JSONObject(json);
            return new PeekChange(
                    object.optBoolean("refused", false),
                    object.optBoolean("peeking", false),
                    object.optBoolean("extended", false),
                    object.optInt("seconds", 0),
                    object.optInt("left", 0),
                    object.isNull("text") ? null : object.optString("text", null));
        } catch (JSONException e) {
            FileLog.e(e);
            return PEEK_REFUSED;
        }
    }

    /**
     * Returns the state.toml text carrying one "until" decision.
     *
     * @param seconds how long it lasts; zero cancels whatever is running
     * @return the text to write, or null when nothing is running to decide
     *         about - under Normal there is no preset for one to belong to
     */
    public static String setOverride(byte[] state, long bareId, int kind, int seconds) {
        try {
            return setOverrideNative(state, bareId, kind, seconds);
        } catch (UnsatisfiedLinkError | RuntimeException e) {
            FileLog.e(e);
            return null;
        }
    }

    /**
     * The title of the list deciding this chat, or null when none does.
     *
     * Null is the fall-through rather than an error: a preset names what gets
     * through, so a chat no entry claims is hidden and silenced by saying
     * nothing about it.
     */
    public static String decider(long bareId, int kind) {
        try {
            return deciderNative(bareId, kind);
        } catch (UnsatisfiedLinkError | RuntimeException e) {
            FileLog.e(e);
            return null;
        }
    }

    /**
     * Returns the state.toml text that holds the schedule off, or lets it go.
     *
     * @return the text to write, or null when the core could not be reached
     */
    public static String setSchedulePaused(byte[] state, boolean paused, long until) {
        try {
            return setSchedulePausedNative(state, paused, until);
        } catch (UnsatisfiedLinkError | RuntimeException e) {
            FileLog.e(e);
            return null;
        }
    }

    /**
     * One tick of the schedule.
     *
     * @return what to do, or null when there is nothing to do - which is every
     *         tick except the ones that land on a boundary
     */
    public static Tick scheduleTick(byte[] state,
            String deviceId, String devicePlatform, String deviceClass) {
        final String json;
        try {
            json = scheduleTickNative(state, deviceId, devicePlatform, deviceClass);
        } catch (UnsatisfiedLinkError | RuntimeException e) {
            FileLog.e(e);
            return null;
        }
        if (json == null) {
            return null;
        }
        try {
            final JSONObject object = new JSONObject(json);
            final String text = object.isNull("text") ? null : object.optString("text", null);
            if (text == null) {
                return null;
            }
            return new Tick(
                    object.optBoolean("applied", false),
                    object.optBoolean("unpaused", false),
                    object.optString("target", ""),
                    object.optString("kept", ""),
                    object.optString("keptSource", ""),
                    text);
        } catch (JSONException e) {
            FileLog.e(e);
            return null;
        }
    }

    /**
     * One pass of OS focus sync: record what the interruption filter says, and
     * act on it if that is an edge.
     *
     * The detector and the policy in one call, unlike the desktop where they
     * are two - see the bridge. {@code ensureLoaded} is not called here: like
     * the schedule tick this answers from the settings already in the gate, and
     * nothing has loaded them yet before the first reload.
     *
     * @param active     whether the OS says a focus mode is on
     * @param enterTarget what the caller remembers of {@link
     *                    FocusChange#enterTarget}, or null
     * @return what to do, or null when there is nothing to write
     */
    public static FocusChange focusTick(byte[] state, boolean active, String enterTarget) {
        final String json;
        try {
            json = focusTickNative(state, active, enterTarget);
        } catch (UnsatisfiedLinkError | RuntimeException e) {
            FileLog.e(e);
            return null;
        }
        if (json == null) {
            return null;
        }
        try {
            final JSONObject object = new JSONObject(json);
            final String text = object.isNull("text") ? null : object.optString("text", null);
            if (text == null) {
                return null;
            }
            return new FocusChange(
                    object.optString("change", "none"),
                    object.optString("preset", ""),
                    object.optString("source", ""),
                    object.optBoolean("session", false),
                    object.isNull("enterTarget")
                            ? null
                            : object.optString("enterTarget", null),
                    text);
        } catch (JSONException e) {
            FileLog.e(e);
            return null;
        }
    }

    /**
     * One of settings.toml's lists, as the membership menu needs it.
     *
     * {@code members} is every id the list holds, which the caller needs in
     * order to name each line the splice might rewrite - converting an inline
     * array to one line per member rewrites all of them.
     */
    public static final class ListEntry {
        public final String name;
        public final String title;
        public final boolean member;
        public final long[] members;
        public final boolean ownMembers, deleteOwn;

        private ListEntry(String name, String title, boolean member, long[] members, boolean ownMembers, boolean deleteOwn) {
            this.name = name;
            this.title = title;
            this.member = member;
            this.members = members;
            this.ownMembers = ownMembers;
            this.deleteOwn = deleteOwn;
        }

        /** The same list with no members: for showing a list whose membership could not be read. */
        ListEntry withoutMembers() {
            return new ListEntry(name, title, false, new long[0], false, false);
        }
    }

    /**
     * One rule block, as the schedule screens draw and edit it.
     *
     * Only the rules the parser kept are here. A broken one has no window and
     * no preset to draw, so the screen names it from {@link Loaded#warnings}
     * instead - that is the only place the reason it was dropped survives.
     *
     * {@code index} is the position in the RAW array of its own ruleset,
     * counting the dropped ones, because that is the address the splice edits
     * by: a rule numbered by its position in this list would move the moment a
     * broken one above it was fixed. {@code ruleset} is the other half of that
     * address. {@code from} and {@code till} are minutes since midnight, so
     * {@code "9:00"} and {@code "09:00"} are one rule.
     */
    public static final class ScheduleRule {
        /**
         * Where this rule lives, as every splice op wants it: empty for the
         * flat {@code [[schedule.rules]]} array, a ruleset's name otherwise.
         *
         * Not a display name. The implicit ruleset wrapping the flat rules is
         * called "rules" on screen but is addressed with an empty name, and a
         * file is free to spell out a real ruleset called "rules" as well.
         */
        public final String ruleset;

        public final int index;

        /** The line its header is on, 1-based, for a screen that points at it. */
        public final int line;

        public final boolean enabled;

        /** Monday .. Sunday as 1 .. 7, in the order the file wrote them. */
        public final int[] days;

        public final int from;
        public final int till;
        public final String preset;

        private ScheduleRule(String ruleset, int index, int line, boolean enabled,
                int[] days, int from, int till, String preset) {
            this.ruleset = ruleset;
            this.index = index;
            this.line = line;
            this.enabled = enabled;
            this.days = days;
            this.from = from;
            this.till = till;
            this.preset = preset;
        }
    }

    /**
     * One {@code [[schedule.rulesets]]} block: a named group of rules and the
     * answer to "which devices is this for".
     *
     * Every ruleset the file describes is handed over, not only the ones this
     * device runs - editing the laptop's half of the schedule from the phone is
     * the whole reason for there being one file.
     *
     * The flat {@code [[schedule.rules]]} array arrives as one of these too,
     * first, with {@link #implicit} set: it resolves through exactly the same
     * path as everything else, so a file that never heard of rulesets needs no
     * special case anywhere above this line.
     */
    public static final class ScheduleRuleset {
        /** What it is called, and what to print. "rules" for the implicit one. */
        public final String name;

        /**
         * What to hand a splice op. Empty for the implicit ruleset, whose rules
         * live in the flat array; {@link #name} for every other.
         */
        public final String address;

        /**
         * Which devices it is for: {@code any}, a class ({@code mobile},
         * {@code desktop}), a platform ({@code android}, {@code ios},
         * {@code macos}, {@code windows}, {@code linux}) or a device id.
         * Anything the core does not recognise is taken as a device id, since
         * the list of platforms is closed and the list of devices is not.
         */
        public final String device;

        /** {@code disabled}, {@code enabled} or {@code always}. */
        public final String mode;

        /**
         * What it wants between its windows, or null when it leaves that to
         * {@code [schedule] outside}. Null is not the same answer as "normal".
         */
        public final String outside;

        /** True for the flat {@code [[schedule.rules]]} array in ruleset form. */
        public final boolean implicit;

        /** Its position in the raw array, or -1 for the implicit one. */
        public final int index;

        /** The line its header is on, 1-based, or 0 when there is no file. */
        public final int line;

        /** Its rules in file order, the disabled ones included. */
        public final List<ScheduleRule> rules;

        private ScheduleRuleset(String name, String address, String device, String mode,
                String outside, boolean implicit, int index, int line,
                List<ScheduleRule> rules) {
            this.name = name;
            this.address = address;
            this.device = device;
            this.mode = mode;
            this.outside = outside;
            this.implicit = implicit;
            this.index = index;
            this.line = line;
            this.rules = rules;
        }
    }

    /** The two halves of one rule's address: which ruleset, and where in it. */
    public static final class ScheduleNow {
        public final String ruleset;
        public final int index;

        private ScheduleNow(String ruleset, int index) {
            this.ruleset = ruleset;
            this.index = index;
        }
    }

    /**
     * What the schedule is doing right now, decided by the core.
     *
     * Which of the eight sentences the status line is, and every part of it, so
     * the screen picks a string and fills it in rather than working any of it
     * out. Both apps used to decide this for themselves and their answers had
     * parted company - one could tell "no rules" from "none of them are this
     * device's" and the other could not, and each hunted for the next window
     * its own way. The wording stays here, in purple_strings.xml; only the deciding
     * moved. See ScheduleStatusNow() in the core.
     */
    public static final class ScheduleStatus {
        /** The file says nothing about a schedule, so there is no line. */
        public static final String NOT_CONFIGURED = "not_configured";
        /** Held off by hand, until it is lifted the same way. */
        public static final String PAUSED = "paused";
        /** Held off until {@link #pausedUntil}. */
        public static final String PAUSED_UNTIL = "paused_until";
        /** Written down and switched off in the file. */
        public static final String OFF = "off";
        /** A schedule with no rules in it at all. */
        public static final String NO_RULES = "no_rules";
        /** Rules, but none in a ruleset this device runs. */
        public static final String NONE_HERE = "none_here";
        /** A rule covers this moment: {@link #preset} until {@link #till}. */
        public static final String INSIDE = "inside";
        /** None does, so {@link #outside} is what runs. */
        public static final String OUTSIDE = "outside";

        public final String kind;

        /** INSIDE only: the running rule's preset, and the minute it ends. */
        public final String preset;
        public final int till;

        /**
         * What runs between the windows - the ACTIVE one, which a ruleset may
         * have overridden the {@code [schedule] outside} key with. Filled in
         * whatever the kind, because the line inside a window says it too: it
         * is what takes over when the window ends.
         */
        public final String outside;

        /**
         * When the next window opens, in wall-clock seconds, and the preset it
         * brings. Zero and empty when no rule this device runs opens one again.
         */
        public final long nextStart;
        public final String nextPreset;

        /** When a pause runs out; zero for one with no deadline. */
        public final long pausedUntil;

        private ScheduleStatus(String kind, String preset, int till, String outside,
                long nextStart, String nextPreset, long pausedUntil) {
            this.kind = kind;
            this.preset = preset;
            this.till = till;
            this.outside = outside;
            this.nextStart = nextStart;
            this.nextPreset = nextPreset;
            this.pausedUntil = pausedUntil;
        }

        static ScheduleStatus fromJson(JSONObject object) {
            // A result short of the key at all reads as "nothing to say", which
            // is what a screen drawing this before the first load wants.
            if (object == null) {
                return new ScheduleStatus(NOT_CONFIGURED, "", -1, "normal", 0, "", 0);
            }
            return new ScheduleStatus(
                    object.optString("kind", NOT_CONFIGURED),
                    object.optString("preset", ""),
                    object.optInt("till", -1),
                    object.optString("outside", "normal"),
                    object.optLong("nextStart", 0),
                    object.optString("nextPreset", ""),
                    object.optLong("pausedUntil", 0));
        }
    }

    /**
     * What {@code [devices]} calls one device id.
     *
     * The label lives in settings.toml rather than in a preference so that it
     * travels with the file: a laptop showing "the phone" beside a ruleset is
     * the entire reason for writing one down. Nothing depends on a device being
     * listed - an unlisted id shows as itself.
     */
    public static final class DeviceLabel {
        public final String id;
        public final String label;

        private DeviceLabel(String id, String label) {
            this.id = id;
            this.label = label;
        }
    }

    /** What a splice did, or why it did nothing. */
    public static final class SpliceResult {
        /** The whole file as it should now be written, or null on failure. */
        public final String text;
        public final boolean changed;
        /** Non-empty means nothing was written. */
        public final String error;

        private SpliceResult(String text, boolean changed, String error) {
            this.text = text;
            this.changed = changed;
            this.error = error;
        }

        public boolean ok() {
            return error == null || error.length() == 0;
        }
    }

    /**
     * Every list in {@code settings}, and whether this chat is in each.
     *
     * Answered from the file rather than from the loaded resolution, so the
     * menu never offers a list that has since been renamed.
     *
     * @param bareId the id as settings.toml writes it
     */
    public static List<ListEntry> listsFor(byte[] settings, long bareId) {
        if (settings == null) {
            return Collections.<ListEntry>emptyList();
        }
        final String json;
        try {
            json = listsForNative(settings, bareId);
        } catch (UnsatisfiedLinkError | RuntimeException e) {
            FileLog.e(e);
            return Collections.<ListEntry>emptyList();
        }
        if (json == null) {
            return Collections.<ListEntry>emptyList();
        }
        final List<ListEntry> result = new ArrayList<>();
        try {
            return listEntries(new JSONArray(json));
        } catch (JSONException e) { FileLog.e(e); }
        return result;
    }

    static List<ListEntry> listEntries(JSONArray array) {
        final List<ListEntry> result = new ArrayList<>();
        for (int i = 0; i < array.length(); ++i) {
            final JSONObject entry = array.optJSONObject(i);
            if (entry == null) continue;
            final JSONArray ids = entry.optJSONArray("members");
            final long[] members = new long[ids == null ? 0 : ids.length()];
            for (int a = 0; a < members.length; ++a) members[a] = ids.optLong(a, 0);
            result.add(new ListEntry(entry.optString("name", ""), entry.optString("title", ""),
                    entry.optBoolean("member", false), members, entry.optBoolean("ownMembers"), entry.optBoolean("deleteOwn")));
        }
        return result;
    }

    /**
     * Adds or removes one member, returning the file as it should be written.
     *
     * Nothing is written here: the caller decides, so a failed splice leaves
     * both the file and the running resolution exactly as they were.
     *
     * @param titles id to display name, for the comments the splice regenerates
     */
    public static SpliceResult spliceMember(
            byte[] settings, String list, long bareId, boolean add, String titles) {
        ensureLoaded();
        try {
            return splice(spliceMemberNative(settings, list, bareId, add, titles));
        } catch (UnsatisfiedLinkError | RuntimeException e) {
            FileLog.e(e);
            return new SpliceResult(null, false, "the core could not be reached");
        }
    }

    /**
     * Writes a new empty {@code [lists.x]}, just after the last one already
     * there so the lists stay together.
     *
     * The list is created and nothing else: no preset names it yet, so it
     * changes what the app shows only once one does.
     *
     * @param title said only when it says something the name does not
     * @return a refusal in {@code error} for an empty name, one starting with
     *         {@code *}, or a name already taken - all of them worth showing
     */
    public static SpliceResult addList(byte[] settings, String name, String title) {
        ensureLoaded();
        try {
            return splice(addListNative(settings, name, title));
        } catch (UnsatisfiedLinkError | RuntimeException e) {
            FileLog.e(e);
            return new SpliceResult(null, false, "the core could not be reached");
        }
    }

    public static SpliceResult setPeekStartDelay(byte[] settings, int seconds) {
        ensureLoaded();
        try {
            return splice(setPeekStartDelayNative(settings, seconds));
        } catch (UnsatisfiedLinkError | RuntimeException e) {
            FileLog.e(e);
            return new SpliceResult(null, false, "the core could not be reached");
        }
    }

    public static SpliceResult setPeekReadyTimeout(byte[] settings, int seconds) {
        ensureLoaded();
        try {
            return splice(setPeekReadyTimeoutNative(settings, seconds));
        } catch (UnsatisfiedLinkError | RuntimeException e) {
            FileLog.e(e);
            return new SpliceResult(null, false, "the core could not be reached");
        }
    }

    /**
     * Sets one boolean under one table - {@code [premium] enabled_p} and the two
     * Work Mode flags the settings screen owns.
     *
     * Written through the splice like everything else: the key, the spacing and
     * any trailing comment stay exactly as the user wrote them, and a file that
     * never mentioned the table gains it rather than being re-serialised.
     */
    public static SpliceResult setTableBool(
            byte[] settings, String table, String key, boolean value) {
        ensureLoaded();
        try {
            return splice(setTableBoolNative(settings, table, key, value));
        } catch (UnsatisfiedLinkError | RuntimeException e) {
            FileLog.e(e);
            return new SpliceResult(null, false, "the core could not be reached");
        }
    }

    /**
     * Sets one string under one table - {@code [schedule] outside}, and the
     * label {@code [devices]} gives an id.
     *
     * The string half of {@link #setTableBool} and written the same way: the
     * value is replaced where it stands, the key and any trailing comment stay
     * as the user wrote them, and a file that never mentioned the table gains
     * it rather than being re-serialised.
     */
    private static native String mediaReplySpliceNative(byte[] settings, String row, String key, String value);
    public static SpliceResult mediaReplySplice(byte[] settings, String row, String key, String value) {
        ensureLoaded();
        try { return splice(mediaReplySpliceNative(settings, row, key, value)); }
        catch (UnsatisfiedLinkError | RuntimeException e) {
            return new SpliceResult(null, false, "media auto-reply settings are unavailable");
        }
    }

    public static String timePulseSettings() {
        try {
            if (!loaded) ensureLoaded();
            return timePulseSettingsNative();
        } catch (UnsatisfiedLinkError | RuntimeException e) {
            FileLog.e(e);
            return null;
        }
    }

    public static int floatingRoundSizeMobilePercent() {
        try {
            if (!loaded) ensureLoaded();
            return floatingRoundSizeMobilePercentNative();
        } catch (UnsatisfiedLinkError | RuntimeException e) {
            FileLog.e(e);
            return 0;
        }
    }

    public static SpliceResult setFloatingRoundSizeMobile(byte[] settings, int percent) {
        ensureLoaded();
        try {
            return splice(setFloatingRoundSizeMobileNative(settings, percent));
        } catch (UnsatisfiedLinkError | RuntimeException e) {
            FileLog.e(e);
            return new SpliceResult(null, false, "the core could not be reached");
        }
    }

    public static SpliceResult setTableString(
            byte[] settings, String table, String key, String value) {
        ensureLoaded();
        try {
            return splice(setTableStringNative(settings, table, key, value));
        } catch (UnsatisfiedLinkError | RuntimeException e) {
            FileLog.e(e);
            return new SpliceResult(null, false, "the core could not be reached");
        }
    }

    /**
     * Writes a new empty {@code [[schedule.rulesets]]} block.
     *
     * {@code device} and {@code mode} are written only when they are not the
     * defaults, so a file where every ruleset spells out what it would have
     * meant anyway does not happen.
     *
     * @return a refusal in {@code error} for an empty name or one already
     *         taken - the name is the address every later edit goes through
     */
    public static SpliceResult addRuleset(
            byte[] settings, String name, String device, String mode) {
        ensureLoaded();
        try {
            return splice(addRulesetNative(settings, name, device, mode));
        } catch (UnsatisfiedLinkError | RuntimeException e) {
            FileLog.e(e);
            return new SpliceResult(null, false, "the core could not be reached");
        }
    }

    /** Takes a whole ruleset out, its rules with it. */
    public static SpliceResult removeRuleset(byte[] settings, String name) {
        ensureLoaded();
        try {
            return splice(removeRulesetNative(settings, name));
        } catch (UnsatisfiedLinkError | RuntimeException e) {
            FileLog.e(e);
            return new SpliceResult(null, false, "the core could not be reached");
        }
    }

    /**
     * Sets one of a ruleset's own string keys - {@code device}, {@code mode},
     * {@code outside}, or {@code name} for a rename.
     *
     * An empty {@code value} takes the key out of the file, which is how a
     * screen says "back to the default" without writing the default down.
     */
    public static SpliceResult setRulesetString(
            byte[] settings, String name, String key, String value) {
        ensureLoaded();
        try {
            return splice(setRulesetStringNative(settings, name, key, value));
        } catch (UnsatisfiedLinkError | RuntimeException e) {
            FileLog.e(e);
            return new SpliceResult(null, false, "the core could not be reached");
        }
    }

    /**
     * Rewrites one schedule rule in place, key by key.
     *
     * {@code ruleset} and {@code index} are the rule's address - {@link
     * ScheduleRule#ruleset} and {@link ScheduleRule#index}: which block it
     * lives in, empty for the flat array, and its position in that block's raw
     * array counting the ones the parser threw away. The three {@code expected}
     * values are what the screen read off the rule, and the core refuses when
     * the rule there no longer says them - so a dialog left open while the file
     * moved underneath cannot rewrite a different rule.
     */
    public static SpliceResult setScheduleRule(
            byte[] settings, String ruleset, int index, int expectedFrom,
            int expectedTill, String expectedPreset, boolean enabled, int[] days,
            int from, int till, String preset) {
        ensureLoaded();
        try {
            return splice(setScheduleRuleNative(settings, ruleset, index, expectedFrom,
                    expectedTill, expectedPreset, enabled, days, from, till, preset));
        } catch (UnsatisfiedLinkError | RuntimeException e) {
            FileLog.e(e);
            return new SpliceResult(null, false, "the core could not be reached");
        }
    }

    /** Writes a new rule after the ruleset's last one, or starts the section. */
    public static SpliceResult appendScheduleRule(
            byte[] settings, String ruleset, boolean enabled, int[] days, int from,
            int till, String preset) {
        ensureLoaded();
        try {
            return splice(appendScheduleRuleNative(
                    settings, ruleset, enabled, days, from, till, preset));
        } catch (UnsatisfiedLinkError | RuntimeException e) {
            FileLog.e(e);
            return new SpliceResult(null, false, "the core could not be reached");
        }
    }

    /** Takes one rule out, on the same expectation as {@link #setScheduleRule}. */
    public static SpliceResult removeScheduleRule(
            byte[] settings, String ruleset, int index, int expectedFrom,
            int expectedTill, String expectedPreset) {
        ensureLoaded();
        try {
            return splice(removeScheduleRuleNative(
                    settings, ruleset, index, expectedFrom, expectedTill, expectedPreset));
        } catch (UnsatisfiedLinkError | RuntimeException e) {
            FileLog.e(e);
            return new SpliceResult(null, false, "the core could not be reached");
        }
    }

    /**
     * Writes a new {@code [[screen_time.budgets]]} block after the last one.
     *
     * The five arguments are the five keys the core writes: the target as it is
     * spelled in the file ({@code "all"}, {@code "chat:<id>"},
     * {@code "kind:<kind>"}, {@code "preset:<name>"}), the day's allowance in
     * seconds, {@code "soft"} or {@code "hard"}, and the two snooze numbers.
     * What the target <em>means</em> is not among them: that is the parser's
     * grammar, and a second copy of it here would be a second thing to keep in
     * step. The core refuses a target it cannot read back, so a screen that got
     * one wrong is told so rather than leaving a budget that is not there.
     *
     * {@code mode}, {@code snooze} and {@code snoozes_per_day} are written only
     * when they are not the defaults, so a file does not fill up with lines
     * spelling out what it would have meant anyway.
     */
    public static SpliceResult appendBudget(
            byte[] settings, String target, int perDaySeconds, String mode,
            int snoozeSeconds, int snoozesPerDay) {
        ensureLoaded();
        try {
            return splice(appendBudgetNative(settings, target, perDaySeconds, mode,
                    snoozeSeconds, snoozesPerDay));
        } catch (UnsatisfiedLinkError | RuntimeException e) {
            FileLog.e(e);
            return new SpliceResult(null, false, "the core could not be reached");
        }
    }

    /**
     * Rewrites one budget in place, key by key.
     *
     * {@code index} is {@link Budget#sourceIndex}: the block's place in the raw
     * array, counting the budgets the parser threw away, so a broken one in the
     * middle of the file does not move the ones after it.
     * {@code expectedTarget} is the target the screen read off it, and the core
     * refuses when the budget there says something else - a budget has no other
     * identity, and everything else in the block is what a dialog is open to
     * change.
     */
    public static SpliceResult setBudget(
            byte[] settings, int index, String expectedTarget, String target,
            int perDaySeconds, String mode, int snoozeSeconds, int snoozesPerDay) {
        ensureLoaded();
        try {
            return splice(setBudgetNative(settings, index, expectedTarget, target,
                    perDaySeconds, mode, snoozeSeconds, snoozesPerDay));
        } catch (UnsatisfiedLinkError | RuntimeException e) {
            FileLog.e(e);
            return new SpliceResult(null, false, "the core could not be reached");
        }
    }

    /** Takes one budget out, on the same expectation as {@link #setBudget}. */
    public static SpliceResult removeBudget(
            byte[] settings, int index, String expectedTarget) {
        ensureLoaded();
        try {
            return splice(removeBudgetNative(settings, index, expectedTarget));
        } catch (UnsatisfiedLinkError | RuntimeException e) {
            FileLog.e(e);
            return new SpliceResult(null, false, "the core could not be reached");
        }
    }

    /**
     * Whether saving these bytes should also post them to Saved Messages.
     *
     * The whole of the ping-pong rule, and it lives in the core on purpose:
     * the app around it has a network, a Saved Messages history and a file
     * watcher, which makes it the worst possible place to prove anything about
     * when a save deserves a document.
     *
     * @param settings the settings.toml that was just written - where the
     *                 switch is read from
     * @param state the current state.toml, or null
     * @param file the same bytes, as the fingerprint is taken over them
     * @param wroteFromImport whether this save IS an import writing the file it
     *                        just received, which never sends
     * @return false whenever the core could not be reached, which is the
     *         direction that costs a document rather than sends a stray one
     */
    public static boolean shouldAutoSend(
            byte[] settings, byte[] state, byte[] file, boolean wroteFromImport) {
        ensureLoaded();
        try {
            return shouldAutoSendNative(settings, state, file, wroteFromImport);
        } catch (UnsatisfiedLinkError | RuntimeException e) {
            FileLog.e(e);
            return false;
        }
    }

    /**
     * Returns the state.toml text remembering the file this device just sent.
     *
     * @return the text to write, or null when the core could not be reached
     */
    public static String noteSent(byte[] state, byte[] file) {
        ensureLoaded();
        try {
            return noteSentNative(state, file);
        } catch (UnsatisfiedLinkError | RuntimeException e) {
            FileLog.e(e);
            return null;
        }
    }

    /**
     * The same for the file this device just wrote because the other one sent
     * it, which is what stops it from being sent straight back.
     */
    public static String noteImported(byte[] state, byte[] file) {
        ensureLoaded();
        try {
            return noteImportedNative(state, file);
        } catch (UnsatisfiedLinkError | RuntimeException e) {
            FileLog.e(e);
            return null;
        }
    }

    /** The one shape every splice answers in, unpacked. */
    private static SpliceResult splice(String json) {
        if (json == null) {
            return new SpliceResult(null, false, "no result from the core");
        }
        try {
            final JSONObject object = new JSONObject(json);
            final String error = object.optString("error", "");
            return new SpliceResult(
                    error.length() > 0 ? null : object.optString("text", null),
                    object.optBoolean("changed", false),
                    error);
        } catch (JSONException e) {
            FileLog.e(e);
            return new SpliceResult(null, false, "bad result from the core");
        }
    }

    public static ParseResult parse(byte[] utf8) {
        ensureLoaded();
        return ParseResult.fromJson(parseSettings(utf8));
    }

    /**
     * Hands settings.toml and state.toml to the native gate and returns what it
     * resolved. Either array may be null, which is what a missing file looks
     * like on a fresh install.
     *
     * @param settings       the bytes of settings.toml, or null
     * @param state          the bytes of state.toml, or null
     * @param deviceId       what this install calls itself, for the rulesets
     * @param devicePlatform "android"
     * @param deviceClass    "mobile"
     * @return the resolution now in force, never null
     */
    public static Loaded load(byte[] settings, byte[] state,
            String deviceId, String devicePlatform, String deviceClass) {
        ensureLoaded();
        return Loaded.fromJson(
                loadNative(settings, state, deviceId, devicePlatform, deviceClass));
    }

    /**
     * Whether the running preset shows this chat, and whether it may notify.
     *
     * @param bareId the chat's id as settings.toml writes it
     * @param kind   one of the {@code KIND_} constants
     * @return a {@code SHOW_} value, or'ed with {@link #NOTIFY_BIT}
     */
    public static int visible(long bareId, int kind) {
        if (!loaded) {
            ensureLoaded();
        }
        return visibleNative(bareId, kind);
    }

    public static boolean previewAlways(long bareId, int kind) {
        if (!loaded) {
            ensureLoaded();
        }
        return previewAlwaysNative(bareId, kind);
    }

    /**
     * The same answer with a running peek set aside, for the one question a
     * peek makes unanswerable: whether the chat you are looking at is one the
     * preset hides.
     *
     * {@link #visible} cannot say. A peek is part of the resolution, so the
     * core already answers {@link #SHOW_ALWAYS} for everything while one runs -
     * which is right for drawing a chat list and wrong for asking why the chat
     * is on it. Asked once per chat opened, never per row.
     */
    public static int visibleUnpeeked(long bareId, int kind) {
        if (!loaded) {
            ensureLoaded();
        }
        return visibleUnpeekedNative(bareId, kind);
    }

    /**
     * Whether this peer's story belongs on the strip.
     *
     * The core's whole precedence in one call: a peek reveals everything, then
     * a folder beats a list entry and both beat the preset's own policy.
     *
     * @param hasUnseen    whether anything of theirs is still unwatched
     * @param folderMode   a {@code STORY_MODE_} value from the folders holding
     *                     this chat, or {@link #STORY_MODE_UNSET}
     * @param exemptFolder whether a folder pulls this chat into the preset's
     *                     view, which speaks for its story too
     */
    public static boolean storyShown(long bareId, int kind, boolean hasUnseen,
            int folderMode, boolean exemptFolder) {
        if (!loaded) {
            ensureLoaded();
        }
        return storyShownNative(bareId, kind, hasUnseen, folderMode, exemptFolder);
    }

    /**
     * The state.toml text that makes {@code preset} the active one, chosen by
     * hand. Pure: the caller writes the result and calls
     * {@link #load(byte[], byte[])} again, which is what keeps the file and the
     * resolution moving together.
     *
     * @param state  the current bytes of state.toml, or null
     * @param preset the preset name; empty or "normal" means stock behaviour
     * @return the text to write, or null if the bridge could not produce one
     */
    public static String setPreset(byte[] state, String preset) {
        ensureLoaded();
        return setPresetNative(state, preset == null ? "" : preset);
    }

    /** What the parser made of the file: usable settings, or a syntax error. */
    public static final class ParseResult {
        public final boolean ok;
        public final int version;
        public final String error;
        public final List<String> warnings;

        private ParseResult(boolean ok, int version, String error, List<String> warnings) {
            this.ok = ok;
            this.version = version;
            this.error = error;
            this.warnings = warnings;
        }

        static ParseResult fromJson(String json) {
            final List<String> warnings = new ArrayList<>();
            if (json == null) {
                return new ParseResult(false, 0, "no result from the parser", warnings);
            }
            try {
                final JSONObject object = new JSONObject(json);
                final JSONArray array = object.optJSONArray("warnings");
                if (array != null) {
                    for (int i = 0; i < array.length(); ++i) {
                        warnings.add(array.optString(i, ""));
                    }
                }
                return new ParseResult(
                        object.optBoolean("ok", false),
                        object.optInt("version", 0),
                        object.optString("error", ""),
                        warnings);
            } catch (JSONException e) {
                return new ParseResult(false, 0, "bad result from the parser", warnings);
            }
        }
    }

    /** One preset as the picker shows it, resolved but not made active. */
    public static final class PresetInfo {
        public final String name;
        public final String title;

        /** False for a preset whose definition the engine could not resolve. */
        public final boolean resolves;

        public final int lists;
        public final int letsThrough;
        public final int silences;

        /** Lists that only show while the chat is unread. */
        public final int gated;

        private PresetInfo(String name, String title, boolean resolves, int lists,
                int letsThrough, int silences, int gated) {
            this.name = name;
            this.title = title;
            this.resolves = resolves;
            this.lists = lists;
            this.letsThrough = letsThrough;
            this.silences = silences;
            this.gated = gated;
        }
    }

    /**
     * One entry of a preset's {@code folders} selection, in strip order.
     *
     * The core never resolves these against the account's real folders - it has
     * never heard of a Telegram folder - so a name arrives as written and the
     * {@code "*ALL"} spread arrives as a marker to expand in place. That
     * expansion happens in {@link PurpleGate}, which is the only side that
     * knows what folders exist.
     */
    /** A {@code showMode} the file did not give, so the kind decides instead. */
    public static final int MODE_UNSET = -1;

    /**
     * {@code DefaultShowMode()} by kind, as a fallback for the load that never
     * happened. Only reached when the bridge answered nothing at all, where
     * behaving like stock matters more than being right about a mode.
     */
    private static final int[] STOCK_DEFAULT_MODES = {
        SHOW_MESSAGE,   // KIND_PRIVATE
        SHOW_MENTION,   // KIND_GROUP
        SHOW_ALWAYS,    // KIND_CHANNEL
        SHOW_ALWAYS,    // KIND_BOT
    };

    /**
     * One folder a preset pulls into its main view.
     *
     * The escape hatch: whatever the lists decided, these chats join the view.
     * What it does not decide is <i>when</i> they show - a folder naming no
     * mode leaves its chats to the default for what each one is, because the
     * folder chose which chats come in and the kind still decides when.
     */
    public static final class ExemptFolder {
        public final String name;

        /**
         * True for {@code include_in_main_view = "pinned"}: only the chats
         * pinned inside that folder, in the folder's own pinned order. A folder
         * with nothing pinned in it therefore contributes nothing.
         */
        public final boolean pinnedOnly;

        /** A {@code SHOW_} value, or {@link #MODE_UNSET}. */
        public final int showMode;

        private ExemptFolder(String name, boolean pinnedOnly, int showMode) {
            this.name = name;
            this.pinnedOnly = pinnedOnly;
            this.showMode = showMode;
        }
    }

    /**
     * One folder that said something about its people's stories.
     *
     * The same shape as {@link ExemptFolder} and for the same reason - the core
     * has never heard of a Telegram folder, so it hands over the names it read
     * and {@link PurpleGate} is the side that knows which folder holds what.
     * There is no "pinned only" half here: a folder that speaks for its people
     * speaks for all of them.
     */
    public static final class StoryFolder {
        public final String name;

        /** A {@code STORY_MODE_} value; never {@link #STORY_MODE_UNSET}. */
        public final int mode;

        private StoryFolder(String name, int mode) {
            this.name = name;
            this.mode = mode;
        }
    }

    public static final class FolderEntry {
        /** The name as settings.toml wrote it; meaningless when {@link #all}. */
        public final String name;

        /** True for the {@code "*ALL"} marker rather than a named folder. */
        public final boolean all;

        /**
         * False for an entry switched off by hand. It stays in the selection
         * rather than being dropped from it, so that {@code "*ALL"} skips it
         * instead of handing it straight back.
         */
        public final boolean enabled;

        /** Whether this folder's tab belongs on the strip. */
        public final boolean show;

        private FolderEntry(String name, boolean all, boolean enabled, boolean show) {
            this.name = name;
            this.all = all;
            this.enabled = enabled;
            this.show = show;
        }
    }

    /**
     * The resolution now in force, and everything the UI needs to say why.
     *
     * A failed settings parse is reported through {@code ok} and {@code error}
     * but leaves the previous resolution running: falling back to stock
     * behaviour would unhide every chat the user hid, over a half-typed edit.
     */
    public static final class Loaded {
        public final boolean ok;
        public final String error;
        public final List<String> warnings;
        public final int version;

        /** True when nothing is running and the app behaves like stock. */
        public final boolean normal;

        public final String preset;
        public final String title;
        public final int lists;

        /** True when the active preset was restored from the cached resolution. */
        public final boolean usedCache;

        /** Why the cache was needed, or empty. */
        public final String cacheReason;

        /** True when the active preset is not in settings.toml at all. */
        public final boolean activeMissing;

        /**
         * The lists the running preset takes from the cached resolution's copy,
         * because settings.toml no longer defines them, in order of first
         * mention. Empty whenever the file defines every list the preset names,
         * so always empty for a preset the file itself resolves.
         */
        public final List<String> snapshotLists;

        /**
         * The preset's folder selection, in strip order. Empty is meaningful:
         * a preset that says nothing about folders shows no folder tabs at all,
         * and {@code "*ALL"} is how you ask for them back.
         */
        public final List<FolderEntry> folders;

        /**
         * True when the strip is anything other than the account's own folders
         * in the account's own order, so a strip index no longer means a
         * server-side position and reordering has to be refused.
         */
        public final boolean foldersRestricted;

        /**
         * The folders the preset silenced, by name, already narrowed to the
         * enabled ones by the core. Names rather than entries because that is
         * the whole of what the answer needs: they are matched against the
         * account's real folder titles and each match is asked whether it holds
         * the chat. Empty in almost every preset, and checked for emptiness
         * before anything walks anything.
         */
        public final List<String> silencedFolders;

        /**
         * The folders the preset left out of the counts - {@code badge_p =
         * false} - by name, on the same terms as {@link #silencedFolders}. A
         * third axis, independent of the other two: a folder can be silenced
         * without being uncounted and uncounted without being silenced.
         */
        public final List<String> quietFolders;

        /**
         * How many lists settings.toml defines, whatever the running preset
         * names. The membership menu offers all of them, and under
         * {@code normal} the preset's own count is zero.
         */
        public final int listCount;

        /**
         * The folders that pull their chats into the preset's view, whatever
         * the lists decided. Empty in almost every preset, and checked for
         * emptiness before anything walks anything.
         */
        public final List<ExemptFolder> exemptFolders;

        /** What the stories strip does while this preset runs, a {@code STORY_}. */
        public final int stories;

        /**
         * The folders that overrode that for their own people. Empty in almost
         * every preset, and checked for emptiness before anything walks
         * anything, the same way {@link #exemptFolders} is.
         */
        public final List<StoryFolder> storyFolders;

        /**
         * {@code DefaultShowMode()} for each {@code KIND_} value, by index.
         * Handed over by the bridge rather than asked per chat: it is four
         * numbers that only change when the core does.
         */
        public final int[] defaultModes;

        public final List<PresetInfo> presets;

        /**
         * The preset's extra tabs, in strip order. Empty in almost every preset,
         * and checked for emptiness before anything builds anything.
         */
        public final List<View> views;

        /**
         * Whether hiding means "gone from the app" rather than "absent from
         * this preset's view of the chat list" - {@code hide_everywhere_p}.
         *
         * Off by default, because a work mode is about what you are looking at
         * and not about what you are allowed to reach: a hidden chat normally
         * stays in the forward picker, in search and in recent chats, and only
         * the view leaves it out. A preset that sets this may not also declare
         * extra views, and the core's parser is what refuses that pairing.
         */
        public final boolean hideEverywhere;

        /**
         * Whether a chat the running preset hides is also kept out of the
         * recent and frequent strips - {@code [suggestions] hide_invisible_p}.
         *
         * On unless the file says otherwise: a work mode that took a chat out
         * of the list and then offered it back in the share sheet would be
         * answering the same question two ways. One switch for the whole app
         * rather than a property of the preset, which is why it is read from
         * the file and not from the resolution.
         */
        public final boolean hideInvisibleSuggestions;

        /**
         * Whether the Channels tab's "similar channels" section is drawn -
         * {@code [suggestions] recommended_channels_p}.
         *
         * Off unless the file says otherwise, which is the opposite default
         * from everything else in the table and deliberately so: it is the one
         * suggestion in the app that is not assembled out of your own chats -
         * the server picks it - and a fork about deciding who reaches you is
         * not the place to switch that on for somebody.
         */
        public final boolean recommendedChannels;

        /**
         * Whether the archive is out of the way while this preset runs -
         * {@code hide_archive_p}: no pull gesture, no row, the same state as an
         * account that has never archived anything.
         *
         * On unless the preset says otherwise, which is the opposite default
         * from {@link #hideEverywhere} and deliberately so: a preset that has
         * already named what gets through has no reason to leave a door to the
         * rest of it open. Only ever asked while a preset is filtering.
         */
        public final boolean hideArchive;

        /**
         * Whether the "add a story" button - your own row at the head of the
         * stories strip - is off the strip while this preset runs:
         * {@code hide_add_story_p}.
         *
         * Its own key rather than a consequence of {@code stories} and the
         * lists, which is how the row used to be decided: the row is yours, so
         * whether some list happens to name Saved Messages has nothing to say
         * about a door to posting. On unless the preset says otherwise, the
         * same default and the same reasoning as {@link #hideArchive}, and only
         * ever asked while a preset is filtering.
         *
         * Putting the button back for a peek is this client's rule rather than
         * the flag's - see {@link PurpleGate#addStoryShown} - so nothing here
         * goes soft while one runs.
         */
        public final boolean hideAddStory;

        /** Whether {@code [schedule]} is switched on at all. */
        public final boolean scheduleEnabled;

        /**
         * The preset this device wants between its windows: the most specific
         * chosen ruleset that names one, or {@code [schedule] outside}.
         *
         * Not always "normal" any more, which is what makes it worth handing
         * over: a window ending is a move to THIS, and a status line that
         * assumed Normal would be describing somebody else's file.
         */
        public final String scheduleOutside;

        /**
         * What {@code [schedule] outside} itself says - the key, not what this
         * device ends up running because of it.
         *
         * The same string as {@link #scheduleOutside} until a chosen ruleset
         * names an {@code outside} of its own, and different from it exactly
         * when one does. The schedule screen's row edits this key, so this is
         * the value that row has to show and open its picker on: a row reading
         * the resolved one shows a preset and then saves over a different one.
         */
        public final String scheduleOutsideKey;

        /**
         * The preset the schedule wants right now, or null when no window
         * covers the moment - which includes a schedule switched off or with no
         * rules. Null is a different answer from wanting Normal, and has to be:
         * otherwise an empty section would quietly force Normal over every
         * other way of choosing a preset.
         */
        public final String scheduleTarget;

        /**
         * The address of the rule the moment is inside, or null when none is -
         * which includes a schedule switched off and one with no rule for this
         * device. Worked out by the core rather than here, so the
         * midnight-crossing case has one implementation rather than two.
         */
        public final ScheduleNow scheduleNow;

        /** What the schedule is doing right now, in parts. */
        public final ScheduleStatus scheduleStatus;

        /**
         * Every ruleset the file describes, the implicit one first. All of
         * them, not only the ones this device runs: editing the laptop's half
         * of the schedule from the phone is the point of there being one file.
         */
        public final List<ScheduleRuleset> scheduleRulesets;

        /**
         * The names of the rulesets this device chose, in the order their rules
         * were merged. For a screen that has to explain why a rule is or is not
         * running here.
         */
        public final List<String> scheduleChosen;

        /**
         * The rules this device actually runs, merged out of the rulesets it
         * chose: most specific first, then file order, enabled rules only -
         * which is the order the first-match engine walks them in.
         *
         * Not every rule in the file. A screen listing what a ruleset holds
         * reads {@link ScheduleRuleset#rules} instead; this list is what is
         * happening, not what is written down.
         */
        public final List<ScheduleRule> scheduleRules;

        /**
         * Whether {@code [focus_sync]} is on - the parser's answer, not the
         * file's. It turns the flag off itself when {@code enter_preset} names
         * nothing that exists, so a switch reading the raw key would sit on
         * while nothing happened.
         */
        public final boolean focusSyncEnabled;

        /** The preset a focus mode turns on, or empty when the file names none. */
        public final String focusSyncEnter;

        /**
         * What leaving one goes back to: a preset name, or {@code previous} -
         * the default - for whatever was running when focus took over.
         */
        public final String focusSyncExit;

        /** Peek and schedule, which move on a clock rather than on an edit. */
        public final Clock clock;

        /**
         * Whether the Premium features this client alone withholds are
         * unlocked. On unless the file says otherwise, which is also what a
         * file with no {@code [premium]} section means.
         */
        public final boolean premium;

        /**
         * Whether saving settings.toml also posts it to Saved Messages -
         * {@code [sync] send_after_save_p}.
         *
         * Off unless the file says otherwise: sending is a message in a real
         * chat, so it should be something asked for once, in words, and not
         * something an upgrade started doing on somebody's behalf.
         */
        public final boolean sendAfterSave;

        /**
         * Whether a coarse last seen says why it is coarse, in the chat header
         * and the profile - {@code [last_seen] reasons_p}.
         *
         * On unless the file says otherwise, matching the core: "last seen
         * recently" with no reason is the fork withholding something it knows.
         */
        public final boolean lastSeenReasons;

        /**
         * Whether the "show mine to see theirs" sheet is offered at all -
         * {@code [last_seen] trade_p}. The reason line is tappable only while
         * this is on, so turning it off leaves the explanation and takes away
         * the offer.
         */
        public final boolean lastSeenTrade;

        /**
         * How long to wait for their exact {@code was_online} after asking,
         * before putting the privacy rules back - {@code trade_hold}. Short by
         * design: the whole exposure is this window.
         */
        public final int lastSeenTradeHold;

        /** How long a read stays worth showing - {@code trade_remember}. */
        public final int lastSeenTradeRemember;

        /**
         * The least time between two trades with the same person -
         * {@code trade_cooldown}. One trade is a moment of exposure chosen on
         * purpose; one offered every time their chat opens is a subscription.
         */
        public final int lastSeenTradeCooldown;

        /**
         * Whether anything is written to screentime.log at all -
         * {@code [screen_time] enabled_p}.
         *
         * Off unless the file says so, and the one default in here that is not
         * a convenience: this is a record of what you looked at and for how
         * long, and nothing should start keeping one because a version number
         * moved.
         */
        public final boolean screenTimeEnabled;

        /**
         * How long one send action counts as active for, in seconds -
         * {@code action_span}. Also the throttle on composer edits: one event
         * per burst of typing, because a per-keystroke log would be a
         * keylogger's shape for no extra truth.
         */
        public final int screenTimeActionSpan;

        /**
         * How close two actions have to be for the whole gap between them to
         * count as active - {@code active_gap}. Read by the screen rather than
         * the recorder: the core applies it at read time.
         */
        public final int screenTimeActiveGap;

        /**
         * How long without any input pauses the session - {@code idle_after}.
         * The recorder's watchdog runs on this, but the pause itself is the
         * core's: the Idle event is stamped back to where the input stopped.
         */
        public final int screenTimeIdleAfter;

        /** How many days of log to keep. Zero keeps everything. */
        public final int screenTimeRetentionDays;

        /**
         * How many {@code [[screen_time.budgets]]} the file declares. A count
         * and not the budgets: a budget is only ever needed beside what has
         * been spent against it, and that is the ledger's answer, not the
         * resolution's.
         */
        public final int screenTimeBudgets;

        /** What this install told the core it calls itself. */
        public final String deviceId;

        /** The friendly names {@code [devices]} gives ids, in file order. */
        public final List<DeviceLabel> devices;

        /** The state.toml text to write back, or null when it did not change. */
        public final String stateText;

        public Loaded withoutPeek() {
            return withAccountPeek(clock.withoutPeek(), false);
        }

        Loaded withAccountPeek(Clock account, boolean stock) {
            return new Loaded(ok, error, warnings, version,
                    stock || normal, preset, title, lists,
                    usedCache, cacheReason, activeMissing, snapshotLists,
                    folders, foldersRestricted, silencedFolders, quietFolders,
                    exemptFolders, stories, storyFolders, defaultModes,
                    listCount, presets, views, hideEverywhere,
                    hideInvisibleSuggestions, recommendedChannels, hideArchive, hideAddStory,
                    scheduleEnabled, scheduleTarget, scheduleOutside, scheduleOutsideKey,
                    scheduleNow, scheduleStatus, scheduleRulesets, scheduleChosen,
                    scheduleRules, focusSyncEnabled, focusSyncEnter, focusSyncExit,
                    clock.withAccountPeek(account), premium, sendAfterSave, lastSeenReasons,
                    lastSeenTrade, lastSeenTradeHold, lastSeenTradeRemember, lastSeenTradeCooldown,
                    screenTimeEnabled, screenTimeActionSpan, screenTimeActiveGap, screenTimeIdleAfter,
                    screenTimeRetentionDays, screenTimeBudgets, deviceId, devices,
                    stateText);
        }

        private Loaded(boolean ok, String error, List<String> warnings, int version,
                boolean normal, String preset, String title, int lists, boolean usedCache,
                String cacheReason, boolean activeMissing, List<String> snapshotLists,
                List<FolderEntry> folders,
                boolean foldersRestricted, List<String> silencedFolders,
                List<String> quietFolders, List<ExemptFolder> exemptFolders,
                int stories, List<StoryFolder> storyFolders,
                int[] defaultModes, int listCount, List<PresetInfo> presets,
                List<View> views, boolean hideEverywhere,
                boolean hideInvisibleSuggestions, boolean recommendedChannels,
                boolean hideArchive, boolean hideAddStory,
                boolean scheduleEnabled, String scheduleTarget, String scheduleOutside,
                String scheduleOutsideKey,
                ScheduleNow scheduleNow, ScheduleStatus scheduleStatus,
                List<ScheduleRuleset> scheduleRulesets,
                List<String> scheduleChosen, List<ScheduleRule> scheduleRules,
                boolean focusSyncEnabled, String focusSyncEnter, String focusSyncExit,
                Clock clock, boolean premium, boolean sendAfterSave,
                boolean lastSeenReasons, boolean lastSeenTrade, int lastSeenTradeHold,
                int lastSeenTradeRemember, int lastSeenTradeCooldown,
                boolean screenTimeEnabled, int screenTimeActionSpan,
                int screenTimeActiveGap, int screenTimeIdleAfter,
                int screenTimeRetentionDays, int screenTimeBudgets,
                String deviceId, List<DeviceLabel> devices, String stateText) {
            this.ok = ok;
            this.error = error;
            this.warnings = warnings;
            this.version = version;
            this.normal = normal;
            this.preset = preset;
            this.title = title;
            this.lists = lists;
            this.usedCache = usedCache;
            this.cacheReason = cacheReason;
            this.activeMissing = activeMissing;
            this.snapshotLists = snapshotLists;
            this.folders = folders;
            this.foldersRestricted = foldersRestricted;
            this.silencedFolders = silencedFolders;
            this.quietFolders = quietFolders;
            this.listCount = listCount;
            this.exemptFolders = exemptFolders;
            this.stories = stories;
            this.storyFolders = storyFolders;
            this.defaultModes = defaultModes;
            this.presets = presets;
            this.views = views;
            this.hideEverywhere = hideEverywhere;
            this.hideInvisibleSuggestions = hideInvisibleSuggestions;
            this.recommendedChannels = recommendedChannels;
            this.hideArchive = hideArchive;
            this.hideAddStory = hideAddStory;
            this.scheduleEnabled = scheduleEnabled;
            this.scheduleTarget = scheduleTarget;
            this.scheduleOutside = scheduleOutside;
            this.scheduleOutsideKey = scheduleOutsideKey;
            this.scheduleNow = scheduleNow;
            this.scheduleStatus = scheduleStatus;
            this.scheduleRulesets = scheduleRulesets;
            this.scheduleChosen = scheduleChosen;
            this.scheduleRules = scheduleRules;
            this.focusSyncEnabled = focusSyncEnabled;
            this.focusSyncEnter = focusSyncEnter;
            this.focusSyncExit = focusSyncExit;
            this.clock = clock;
            this.premium = premium;
            this.sendAfterSave = sendAfterSave;
            this.lastSeenReasons = lastSeenReasons;
            this.lastSeenTrade = lastSeenTrade;
            this.lastSeenTradeHold = lastSeenTradeHold;
            this.lastSeenTradeRemember = lastSeenTradeRemember;
            this.lastSeenTradeCooldown = lastSeenTradeCooldown;
            this.screenTimeEnabled = screenTimeEnabled;
            this.screenTimeActionSpan = screenTimeActionSpan;
            this.screenTimeActiveGap = screenTimeActiveGap;
            this.screenTimeIdleAfter = screenTimeIdleAfter;
            this.screenTimeRetentionDays = screenTimeRetentionDays;
            this.screenTimeBudgets = screenTimeBudgets;
            this.deviceId = deviceId;
            this.devices = devices;
            this.stateText = stateText;
        }

        /** One array of rule blocks out of the load result, empty if absent. */
        private static List<ScheduleRule> rules(JSONArray array) {
            final List<ScheduleRule> result = new ArrayList<>();
            if (array == null) {
                return result;
            }
            for (int i = 0; i < array.length(); ++i) {
                final JSONObject entry = array.optJSONObject(i);
                if (entry == null) {
                    continue;
                }
                final JSONArray weekdays = entry.optJSONArray("days");
                final int[] days = new int[weekdays == null ? 0 : weekdays.length()];
                for (int a = 0; a < days.length; ++a) {
                    days[a] = weekdays.optInt(a, 0);
                }
                result.add(new ScheduleRule(
                        entry.optString("ruleset", ""),
                        entry.optInt("index", -1),
                        entry.optInt("line", 0),
                        entry.optBoolean("enabled", true),
                        days,
                        entry.optInt("from", -1),
                        entry.optInt("to", -1),
                        entry.optString("preset", "")));
            }
            return result;
        }

        /** One array of folder names out of the load result, empty if absent. */
        private static List<String> names(JSONObject object, String key) {
            final List<String> result = new ArrayList<>();
            final JSONArray array = object.optJSONArray(key);
            if (array != null) {
                for (int i = 0; i < array.length(); ++i) {
                    final String name = array.optString(i, "");
                    if (name.length() > 0) {
                        result.add(name);
                    }
                }
            }
            return result;
        }

        private static Loaded failed(String error) {
            return new Loaded(false, error, Collections.<String>emptyList(), 0, true,
                    "normal", "Normal", 0, false, "", false,
                    Collections.<String>emptyList(),
                    Collections.<FolderEntry>emptyList(), false,
                    Collections.<String>emptyList(),
                    Collections.<String>emptyList(),
                    Collections.<ExemptFolder>emptyList(),
                    // Nothing loaded, so nothing is filtering and the policy is
                    // never consulted; STORY_ALL says so out loud rather than
                    // leaving a value that would hide something if it ever were.
                    STORY_ALL, Collections.<StoryFolder>emptyList(),
                    STOCK_DEFAULT_MODES, 0,
                    Collections.<PresetInfo>emptyList(), Collections.<View>emptyList(),
                    // hideEverywhere, hideInvisibleSuggestions,
                    // recommendedChannels, hideArchive, hideAddStory, then the
                    // schedule. The two hiding flags carry the core's defaults
                    // even here, where nothing is filtering and neither is
                    // asked, rather than a value that would reveal if one were.
                    false, true, false, true, true,
                    false, null, "normal", "normal", null,
                    ScheduleStatus.fromJson(null),
                    Collections.<ScheduleRuleset>emptyList(),
                    Collections.<String>emptyList(),
                    Collections.<ScheduleRule>emptyList(), false, "", "previous",
                    Clock.NONE, true, false, true, true, 10, 24 * 3600, 5 * 60,
                    false, 3, 30, 60, 90, 0, "",
                    Collections.<DeviceLabel>emptyList(), null);
        }

        static Loaded fromJson(String json) {
            if (json == null) {
                return failed("no result from the core");
            }
            try {
                final JSONObject object = new JSONObject(json);
                final List<String> warnings = new ArrayList<>();
                final JSONArray warned = object.optJSONArray("warnings");
                if (warned != null) {
                    for (int i = 0; i < warned.length(); ++i) {
                        warnings.add(warned.optString(i, ""));
                    }
                }
                final List<FolderEntry> folders = new ArrayList<>();
                final JSONArray named = object.optJSONArray("folders");
                if (named != null) {
                    for (int i = 0; i < named.length(); ++i) {
                        final JSONObject entry = named.optJSONObject(i);
                        if (entry == null) {
                            continue;
                        }
                        folders.add(new FolderEntry(
                                entry.optString("name", ""),
                                entry.optBoolean("all", false),
                                entry.optBoolean("enabled", true),
                                entry.optBoolean("show", true)));
                    }
                }
                final List<String> silencedFolders = names(object, "silencedFolders");
                final List<String> quietFolders = names(object, "quietFolders");
                final List<ExemptFolder> exemptFolders = new ArrayList<>();
                final JSONArray exempt = object.optJSONArray("exemptFolders");
                if (exempt != null) {
                    for (int i = 0; i < exempt.length(); ++i) {
                        final JSONObject entry = exempt.optJSONObject(i);
                        if (entry == null) {
                            continue;
                        }
                        exemptFolders.add(new ExemptFolder(
                                entry.optString("name", ""),
                                entry.optBoolean("pinned", false),
                                entry.optInt("showMode", MODE_UNSET)));
                    }
                }
                final List<StoryFolder> storyFolders = new ArrayList<>();
                final JSONArray storyNamed = object.optJSONArray("storyFolders");
                if (storyNamed != null) {
                    for (int i = 0; i < storyNamed.length(); ++i) {
                        final JSONObject entry = storyNamed.optJSONObject(i);
                        if (entry == null) {
                            continue;
                        }
                        storyFolders.add(new StoryFolder(
                                entry.optString("name", ""),
                                entry.optInt("mode", STORY_MODE_ALWAYS)));
                    }
                }
                int[] defaultModes = STOCK_DEFAULT_MODES;
                final JSONArray modes = object.optJSONArray("defaultModes");
                if (modes != null && modes.length() == STOCK_DEFAULT_MODES.length) {
                    defaultModes = new int[modes.length()];
                    for (int i = 0; i < modes.length(); ++i) {
                        defaultModes[i] = modes.optInt(i, SHOW_MESSAGE);
                    }
                }
                final List<PresetInfo> presets = new ArrayList<>();
                final List<View> views = new ArrayList<>();
                final JSONArray tabs = object.optJSONArray("views");
                if (tabs != null) {
                    for (int i = 0; i < tabs.length(); ++i) {
                        final JSONObject entry = tabs.optJSONObject(i);
                        if (entry == null) {
                            continue;
                        }
                        final JSONArray ids = entry.optJSONArray("pinned");
                        final long[] pinned = new long[ids == null ? 0 : ids.length()];
                        for (int a = 0; a < pinned.length; ++a) {
                            pinned[a] = ids.optLong(a, 0);
                        }
                        views.add(new View(entry.optString("name", ""), pinned));
                    }
                }
                final List<ScheduleRule> scheduleRules =
                        rules(object.optJSONArray("scheduleRules"));
                final List<ScheduleRuleset> scheduleRulesets = new ArrayList<>();
                final JSONArray rulesets = object.optJSONArray("scheduleRulesets");
                if (rulesets != null) {
                    for (int i = 0; i < rulesets.length(); ++i) {
                        final JSONObject entry = rulesets.optJSONObject(i);
                        if (entry == null) {
                            continue;
                        }
                        scheduleRulesets.add(new ScheduleRuleset(
                                entry.optString("name", ""),
                                entry.optString("address", ""),
                                entry.optString("device", "any"),
                                entry.optString("mode", "enabled"),
                                // Null and "normal" are different answers: one
                                // leaves the question to [schedule] outside and
                                // the other overrides it with the same word.
                                entry.isNull("outside")
                                        ? null
                                        : entry.optString("outside", null),
                                entry.optBoolean("implicit", false),
                                entry.optInt("index", -1),
                                entry.optInt("line", 0),
                                rules(entry.optJSONArray("rules"))));
                    }
                }
                final JSONObject nowAt = object.optJSONObject("scheduleNow");
                final ScheduleNow scheduleNow = (nowAt == null)
                        ? null
                        : new ScheduleNow(
                                nowAt.optString("ruleset", ""),
                                nowAt.optInt("index", -1));
                final List<DeviceLabel> devices = new ArrayList<>();
                final JSONArray labelled = object.optJSONArray("devices");
                if (labelled != null) {
                    for (int i = 0; i < labelled.length(); ++i) {
                        final JSONObject entry = labelled.optJSONObject(i);
                        if (entry == null) {
                            continue;
                        }
                        devices.add(new DeviceLabel(
                                entry.optString("id", ""),
                                entry.optString("label", "")));
                    }
                }

                final JSONArray array = object.optJSONArray("presets");
                if (array != null) {
                    for (int i = 0; i < array.length(); ++i) {
                        final JSONObject entry = array.optJSONObject(i);
                        if (entry == null) {
                            continue;
                        }
                        presets.add(new PresetInfo(
                                entry.optString("name", ""),
                                entry.optString("title", ""),
                                entry.optBoolean("resolves", false),
                                entry.optInt("lists", 0),
                                entry.optInt("letsThrough", 0),
                                entry.optInt("silences", 0),
                                entry.optInt("gated", 0)));
                    }
                }
                return new Loaded(
                        object.optBoolean("ok", false),
                        object.optString("error", ""),
                        warnings,
                        object.optInt("version", 0),
                        object.optBoolean("normal", true),
                        object.optString("preset", "normal"),
                        object.optString("title", "Normal"),
                        object.optInt("lists", 0),
                        object.optBoolean("usedCache", false),
                        object.optString("cacheReason", ""),
                        object.optBoolean("activeMissing", false),
                        names(object, "snapshotLists"),
                        folders,
                        object.optBoolean("foldersRestricted", false),
                        silencedFolders,
                        quietFolders,
                        exemptFolders,
                        // Follow when the key is missing, which is the core's
                        // own default and the conservative one: a result that
                        // somehow lacks it keeps following the preset rather
                        // than quietly showing everybody.
                        object.optInt("stories", STORY_FOLLOW),
                        storyFolders,
                        defaultModes,
                        object.optInt("listCount", 0),
                        presets,
                        views,
                        object.optBoolean("hideEverywhere", false),
                        // These three default true, matching the core's own
                        // defaults, so a result that somehow lacks them keeps
                        // hiding rather than quietly revealing.
                        object.optBoolean("hideInvisibleSuggestions", true),
                        // The exception, and false for the same reason the
                        // core has it false: the server's channel picks are
                        // the one suggestion not made out of your own chats,
                        // so a result missing the key leaves them out.
                        object.optBoolean("recommendedChannels", false),
                        object.optBoolean("hideArchive", true),
                        // Same default and the same reason: a result that
                        // somehow lacks the key keeps the button hidden rather
                        // than quietly putting a door back on the strip.
                        object.optBoolean("hideAddStory", true),
                        object.optBoolean("scheduleEnabled", true),
                        object.isNull("scheduleTarget")
                                ? null
                                : object.optString("scheduleTarget", null),
                        // "normal" unless the result says otherwise, matching
                        // the core's own default for the key.
                        object.optString("scheduleOutside", "normal"),
                        // The key's own default, which is the same word for the
                        // same reason. A result short of both keys therefore
                        // says they agree, which is the quiet answer: the row
                        // explains an override only when it can see one.
                        object.optString("scheduleOutsideKey", "normal"),
                        scheduleNow,
                        ScheduleStatus.fromJson(
                                object.optJSONObject("scheduleStatus")),
                        scheduleRulesets,
                        names(object, "scheduleChosen"),
                        scheduleRules,
                        // Off unless the result says otherwise, which is also
                        // the core's default: a load that somehow lacks the
                        // table must not start driving the preset.
                        object.optBoolean("focusSyncEnabled", false),
                        object.optString("focusSyncEnter", ""),
                        object.optString("focusSyncExit", "previous"),
                        Clock.fromJson(object),
                        object.optBoolean("premium", true),
                        // Off unless the result says otherwise, matching the
                        // core: nothing should start posting documents because
                        // a load result came back short of a key.
                        object.optBoolean("sendAfterSave", false),
                        // Both on unless the result says otherwise, matching
                        // the core: a load short of the keys should explain a
                        // coarse status rather than quietly go back to
                        // withholding the reason it knows.
                        object.optBoolean("lastSeenReasons", true),
                        object.optBoolean("lastSeenTrade", true),
                        object.optInt("lastSeenTradeHold", 10),
                        object.optInt("lastSeenTradeRemember", 24 * 3600),
                        object.optInt("lastSeenTradeCooldown", 5 * 60),
                        // Off unless the result says otherwise, which is the
                        // core's default and the only one here that matters:
                        // a load short of the key must not start recording.
                        object.optBoolean("screenTimeEnabled", false),
                        object.optInt("screenTimeActionSpan", 3),
                        object.optInt("screenTimeActiveGap", 30),
                        object.optInt("screenTimeIdleAfter", 60),
                        object.optInt("screenTimeRetentionDays", 90),
                        object.optInt("screenTimeBudgets", 0),
                        object.optString("deviceId", ""),
                        devices,
                        object.isNull("stateText") ? null : object.optString("stateText", null));
            } catch (JSONException e) {
                return failed("bad result from the core");
            }
        }
    }

    /**
     * Why a last seen reads as coarse, as the core's {@code LastSeenReason}
     * numbers it.
     *
     * {@link #REASON_NONE} is both "there is a real moment in this status" and
     * "a long time ago": the server has no field saying whether the second is
     * inactivity or a block, and the fork does not guess. Only
     * {@link #REASON_BY_ME} has anything the user can act on, and it is the
     * only one the trade is offered for.
     */
    public static final int REASON_NONE = 0;
    public static final int REASON_BY_ME = 1;
    public static final int REASON_HIDDEN_BY_THEM = 2;

    /**
     * What SHAPE a last seen has, as the core's {@code LastSeenShape} numbers
     * it - the one fact about a status the core cannot work out for itself,
     * since a status is a TL type and the core has never heard of one.
     *
     * {@link #SHAPE_EXACT} is a real {@code was_online} or online now,
     * {@link #SHAPE_COARSE} the three vague spellings, and
     * {@link #SHAPE_LONG_AGO} is {@code userStatusEmpty} - "a long time ago",
     * which is not a coarsening of anything: the server is not withholding a
     * moment there, it is saying there is no recent one.
     *
     * The numbering is load-bearing, because it crosses JNI as a plain int.
     * The bridge and the core both pin it with asserts; {@link PurpleLastSeen}
     * is what flattens a {@code TLRPC.UserStatus} into it.
     */
    public static final int SHAPE_EXACT = 0;
    public static final int SHAPE_COARSE = 1;
    public static final int SHAPE_LONG_AGO = 2;

    /**
     * Why one status reads the way it does. The shape is what the TL layer
     * flattens to - the core knows nothing about TL_userStatusRecently and must
     * not learn - so both forks answer this the same way from one rule.
     *
     * Only a coarse status has a reason at all: an exact one has nothing to
     * explain, and "a long time ago" is the one the fork refuses to explain,
     * because inactivity and a block look the same from here.
     *
     * @param shape one of the {@code SHAPE_} values
     * @param byMe  the {@code by_me} flag on a coarse status
     */
    public static int lastSeenReason(int shape, boolean byMe) {
        ensureLoaded();
        return lastSeenReasonNative(shape, byMe);
    }

    /**
     * Writes down one finished trade and returns the state.toml text to save,
     * or null if the state could not be read.
     *
     * A {@code wasOnlineUnix} of zero records a trade whose hold ran out with
     * no exact status ever arriving. That is still a moment of exposure that
     * happened, and it is what the cooldown counts.
     */
    public static String rememberTrade(byte[] stateUtf8, long peer, long readAtUnix,
            long wasOnlineUnix) {
        ensureLoaded();
        return rememberTradeNative(stateUtf8, peer, readAtUnix, wasOnlineUnix);
    }

    /**
     * What was read for one person, if the read is still inside
     * {@code trade_remember}, or null.
     */
    public static Trade rememberedTrade(byte[] stateUtf8, long peer, long nowUnix) {
        ensureLoaded();
        final long[] pair = rememberedTradeNative(stateUtf8, peer, nowUnix);
        return (pair == null || pair.length < 2)
                ? null
                : new Trade(peer, pair[0], pair[1]);
    }

    /**
     * Whether a trade with this person may be offered now, or whether the last
     * one is still inside {@code trade_cooldown}.
     */
    public static boolean tradeAllowed(byte[] stateUtf8, long peer, long nowUnix) {
        ensureLoaded();
        return tradeAllowedNative(stateUtf8, peer, nowUnix);
    }

    /** Every trade still worth showing, newest read first. */
    public static List<Trade> trades(byte[] stateUtf8, long nowUnix) {
        ensureLoaded();
        final List<Trade> result = new ArrayList<>();
        final String json = tradesNative(stateUtf8, nowUnix);
        if (json == null) {
            return result;
        }
        try {
            final JSONArray array = new JSONArray(json);
            for (int i = 0; i < array.length(); ++i) {
                final JSONObject entry = array.optJSONObject(i);
                if (entry == null) {
                    continue;
                }
                result.add(new Trade(
                        entry.optLong("peer", 0),
                        entry.optLong("readAt", 0),
                        entry.optLong("wasOnline", 0)));
            }
        } catch (JSONException e) {
            FileLog.e("Purple: bad trade list from the core", e);
        }
        return Collections.unmodifiableList(result);
    }

    /**
     * What the fork does to one person's status line, as the core's
     * {@code LastSeenLine} numbers it.
     *
     * {@link #LINE_PLAIN} is the app's own text left exactly as it wrote it,
     * and it is the answer for most people most of the time.
     */
    public static final int LINE_PLAIN = 0;
    public static final int LINE_BY_ME_TAIL = 1;
    public static final int LINE_REMEMBERED = 2;

    /**
     * The whole three-way decision for one status line, from the loaded gate.
     *
     * Both the settings ({@code reasons_p}, {@code trade_p}, the two windows)
     * and the trades live in the gate, so this asks nothing of the file system
     * - which is what makes it safe on the drawing path, where a member list
     * asks it once per row per bind.
     *
     * @param bareId the person's user id
     * @param reason one of the {@code REASON_} values
     * @param shape  one of the {@code SHAPE_} values
     * @return never null; a plain line is what a core that cannot be reached
     *         answers, and a plain line is the app exactly as it shipped
     */
    public static LastSeenNote lastSeenNote(long bareId, int reason, int shape) {
        try {
            if (!loaded) {
                ensureLoaded();
            }
            final long[] packed = lastSeenNoteNative(bareId, reason, shape);
            if (packed != null && packed.length >= 5) {
                return new LastSeenNote(
                        (int) packed[0],
                        packed[1] != 0,
                        packed[2],
                        packed[3],
                        (int) packed[4]);
            }
        } catch (UnsatisfiedLinkError | RuntimeException e) {
            // Asked once per status line drawn, so a build without the core in
            // it must answer rather than log.
        }
        return LastSeenNote.PLAIN;
    }

    /**
     * What to draw for one person's last seen, and whether it can be tapped.
     *
     * The words are not here and are not in the core either: each app has its
     * own string catalogue, and this carries the decision and the numbers the
     * sentence needs.
     */
    public static final class LastSeenNote {

        /** Nothing to add, nothing to tap - the app's own line. */
        static final LastSeenNote PLAIN = new LastSeenNote(LINE_PLAIN, false, 0, 0, 0);

        /** One of the {@code LINE_} values. */
        public final int line;

        /** Whether tapping this line should open the trade sheet. */
        public final boolean tappable;

        /** Remembered only: their real {@code was_online}, in unix seconds. */
        public final long wasOnlineUnix;

        /** Remembered only: when we read it - the "as of". */
        public final long readAtUnix;

        /**
         * Seconds until a fresh trade with this person would be allowed, or 0.
         *
         * Filled in whatever the line is, because it is the sheet's countdown
         * rather than the line's, and the sheet is reachable from a line that
         * says nothing about it.
         */
        public final int cooldownLeftSeconds;

        LastSeenNote(int line, boolean tappable, long wasOnlineUnix, long readAtUnix,
                int cooldownLeftSeconds) {
            this.line = line;
            this.tappable = tappable;
            this.wasOnlineUnix = wasOnlineUnix;
            this.readAtUnix = readAtUnix;
            this.cooldownLeftSeconds = cooldownLeftSeconds;
        }
    }

    /**
     * One remembered trade: we showed this person our last seen for a few
     * seconds, read theirs, and put our privacy rules back.
     */
    public static final class Trade {

        /** The bare user id we traded with. */
        public final long peer;

        /** When we read it, in unix seconds - the "as of". */
        public final long readAtUnix;

        /**
         * Their real {@code was_online}, in unix seconds. Zero for a trade
         * whose hold ran out with nothing exact ever arriving.
         */
        public final long wasOnlineUnix;

        Trade(long peer, long readAtUnix, long wasOnlineUnix) {
            this.peer = peer;
            this.readAtUnix = readAtUnix;
            this.wasOnlineUnix = wasOnlineUnix;
        }
    }


    // ---- [screen_time] -------------------------------------------------------

    /**
     * What a stretch of screen time was spent in, as the core's
     * {@code Purple::ScreenTimeKind} numbers it.
     *
     * The first four are {@link #KIND_PRIVATE} and friends by value, on
     * purpose: {@code kind:groups} in a budget and {@code kinds = ["groups"]}
     * in a list mean the same word. {@link #SCREEN_KIND_ELSEWHERE} is the one
     * that has no counterpart - the chat list, search, settings - and it exists
     * so the splits add up to foreground time rather than to something smaller
     * with no name.
     */
    public static final int SCREEN_KIND_PRIVATE = 0;
    public static final int SCREEN_KIND_GROUP = 1;
    public static final int SCREEN_KIND_CHANNEL = 2;
    public static final int SCREEN_KIND_BOT = 3;
    public static final int SCREEN_KIND_ELSEWHERE = 4;
    public static final int SCREEN_KIND_COUNT = 5;

    /** What a row of bars is a row of - the core's {@code Purple::BucketUnit}. */
    public static final int BUCKET_HOUR_OF_DAY = 0;
    public static final int BUCKET_DAY = 1;
    public static final int BUCKET_WEEK = 2;
    public static final int BUCKET_MONTH = 3;

    /** What a budget is counting - the core's {@code Purple::BudgetTarget}. */
    public static final int BUDGET_ALL = 0;
    public static final int BUDGET_CHAT = 1;
    public static final int BUDGET_KIND = 2;
    public static final int BUDGET_PRESET = 3;

    /** What it does when the day's allowance is gone. */
    public static final int BUDGET_SOFT = 0;
    public static final int BUDGET_HARD = 1;

    /**
     * The whole screen-time report for one window.
     *
     * One call rather than one per view: parsing the log and deriving its
     * sessions is the expensive half, and every number on the screen comes out
     * of the same derivation.
     *
     * @param settings settings.toml, for the thresholds the sessions are
     *                 derived through - the same ones the screen names
     * @param log      screentime.log, whole
     * @param zoneId   the zone a day boundary is decided in, as an IANA id
     */
    public static Report screenTimeReport(byte[] settings, byte[] log,
            long fromMs, long toMs, int bucketUnit, String zoneId) {
        ensureLoaded();
        return Report.fromJson(
                screenTimeReportNative(settings, log, fromMs, toMs, bucketUnit, zoneId));
    }

    /**
     * What every budget has spent on the day {@code dayStartMs} falls in.
     *
     * A moment inside the day rather than a date, because which day a moment
     * belongs to is a local-time question and the answer has to be the same one
     * the buckets used.
     */
    public static List<Budget> screenTimeLedger(byte[] settings, byte[] log,
            long dayStartMs, String zoneId) {
        ensureLoaded();
        final List<Budget> result = new ArrayList<>();
        final String json = screenTimeLedgerNative(settings, log, dayStartMs, zoneId);
        if (json == null) {
            return result;
        }
        try {
            final JSONArray array = new JSONArray(json);
            for (int i = 0; i < array.length(); ++i) {
                final JSONObject entry = array.optJSONObject(i);
                if (entry != null) {
                    result.add(new Budget(entry));
                }
            }
        } catch (JSONException e) {
            FileLog.e("Purple: bad screen time ledger from the core", e);
        }
        return Collections.unmodifiableList(result);
    }

    /**
     * The log with everything past {@code retention_days} dropped, as the text
     * to write back, or null when it could not be read - on which the caller
     * leaves the file alone rather than truncating it.
     */
    public static String screenTimePrune(byte[] settings, byte[] log, long nowMs) {
        ensureLoaded();
        return screenTimePruneNative(settings, log, nowMs);
    }

    /**
     * A span of milliseconds as a person reads it: "1 d 3 h 2 m", "1 h",
     * "59 m", "48 s", "0 s".
     *
     * The core's formatter, not a copy of it. Which units appear, where the
     * seconds stop below a minute, and what an empty span says are decisions
     * with tests behind them in the core, and both clients print the same
     * string because they ask the same function. This side used to have its
     * own copy and the copy had drifted: no day unit, so twenty-seven hours
     * read as "27 h", and a bare "0" where the core says "0 s".
     *
     * Cheap enough to call per row per bind: one JNI call and a string, with
     * no file read and no gate behind it.
     *
     * @return the formatted span, or the raw seconds with their unit when the
     *         core could not be asked - which on this screen cannot happen,
     *         because every number on it came out of the same library
     */
    public static String formatSpan(long ms) {
        try {
            if (!loaded) {
                ensureLoaded();
            }
            final String formatted = formatSpanNative(ms);
            if (formatted != null) {
                return formatted;
            }
        } catch (UnsatisfiedLinkError | RuntimeException e) {
            FileLog.e(e);
        }
        // Deliberately not the core's rules written out a second time: a
        // fallback that looked right would be a second formatter to keep in
        // step. This one is unmistakably the fallback.
        return Math.max(0, ms) / 1000 + " s";
    }

    /** One chat's share of a window. */
    public static final class ChatSpan {

        /** The bare id, as settings.toml writes it. */
        public final long dialogId;

        public final int kind;
        public final long totalMs;
        public final long activeMs;

        ChatSpan(JSONObject json) {
            this.dialogId = json.optLong("dialogId", 0);
            this.kind = json.optInt("kind", SCREEN_KIND_ELSEWHERE);
            this.totalMs = json.optLong("totalMs", 0);
            this.activeMs = json.optLong("activeMs", 0);
        }
    }

    /**
     * One bar, split by chat kind so a chart can stack it.
     *
     * The split arrives rather than being worked out here because bucketing is
     * the part that knows about calendars, and a week is the core's idea of a
     * week wherever the range happens to start.
     */
    public static final class Bucket {

        /** The hour for an hour-of-day row, otherwise the count from the first. */
        public final int index;

        /** The bucket's own window. Zero for hour-of-day, which is not one. */
        public final long startMs;
        public final long endMs;

        /** {@code "13"}, {@code "2026-09-08"}, {@code "2026-W37"}, {@code "2026-09"}. */
        public final String label;

        public final long totalMs;
        public final long activeMs;

        /** Indexed by {@code SCREEN_KIND_*}; always {@link #SCREEN_KIND_COUNT} long. */
        public final long[] kindTotalMs;
        public final long[] kindActiveMs;

        Bucket(JSONObject json) {
            this.index = json.optInt("index", 0);
            this.startMs = json.optLong("startMs", 0);
            this.endMs = json.optLong("endMs", 0);
            this.label = json.optString("label", "");
            this.totalMs = json.optLong("totalMs", 0);
            this.activeMs = json.optLong("activeMs", 0);
            this.kindTotalMs = new long[SCREEN_KIND_COUNT];
            this.kindActiveMs = new long[SCREEN_KIND_COUNT];
            final JSONArray kinds = json.optJSONArray("kinds");
            for (int i = 0; kinds != null && i < kinds.length() && i < SCREEN_KIND_COUNT; ++i) {
                final JSONObject kind = kinds.optJSONObject(i);
                if (kind == null) {
                    continue;
                }
                this.kindTotalMs[i] = kind.optLong("totalMs", 0);
                this.kindActiveMs[i] = kind.optLong("activeMs", 0);
            }
        }
    }

    /**
     * Everything a chart, a ranked list and a headline need about one window.
     *
     * The report is one of these for the whole range and one more for each
     * preset that appears in it, which is what makes the preset chip a lookup
     * in what already came back rather than a second query.
     */
    public static class Scope {

        /** Empty for the whole range; a preset name for one of the chips. */
        public final String preset;

        public final long totalMs;
        public final long activeMs;

        /** Time in chats the running preset was hiding - part of totalMs. */
        public final long hiddenMs;

        /** Ranked, longest first. */
        public final List<ChatSpan> chats;

        /** Indexed by {@code SCREEN_KIND_*}. */
        public final long[] kindTotalMs;
        public final long[] kindActiveMs;

        public final List<Bucket> buckets;

        Scope(JSONObject json) {
            this.preset = json.optString("preset", "");
            this.totalMs = json.optLong("totalMs", 0);
            this.activeMs = json.optLong("activeMs", 0);
            this.hiddenMs = json.optLong("hiddenMs", 0);
            this.chats = spans(json.optJSONArray("chats"));
            this.kindTotalMs = new long[SCREEN_KIND_COUNT];
            this.kindActiveMs = new long[SCREEN_KIND_COUNT];
            final JSONArray kinds = json.optJSONArray("kinds");
            for (int i = 0; kinds != null && i < kinds.length(); ++i) {
                final JSONObject kind = kinds.optJSONObject(i);
                if (kind == null) {
                    continue;
                }
                final int at = kind.optInt("kind", -1);
                if (at >= 0 && at < SCREEN_KIND_COUNT) {
                    this.kindTotalMs[at] = kind.optLong("totalMs", 0);
                    this.kindActiveMs[at] = kind.optLong("activeMs", 0);
                }
            }
            this.buckets = buckets(json.optJSONArray("buckets"));
        }

        static List<ChatSpan> spans(JSONArray array) {
            final List<ChatSpan> result = new ArrayList<>();
            for (int i = 0; array != null && i < array.length(); ++i) {
                final JSONObject entry = array.optJSONObject(i);
                if (entry != null) {
                    result.add(new ChatSpan(entry));
                }
            }
            return Collections.unmodifiableList(result);
        }

        static List<Bucket> buckets(JSONArray array) {
            final List<Bucket> result = new ArrayList<>();
            for (int i = 0; array != null && i < array.length(); ++i) {
                final JSONObject entry = array.optJSONObject(i);
                if (entry != null) {
                    result.add(new Bucket(entry));
                }
            }
            return Collections.unmodifiableList(result);
        }
    }

    /** The whole range, plus the things only the whole range has. */
    public static final class Report extends Scope {

        /**
         * Every day in the range folded onto one clock - the "reading load".
         * Always there, whatever unit the bars are in, because it answers a
         * different question: not how much, but when in a day.
         */
        public final List<Bucket> reading;

        /** Hour by weekday, rows Monday..Sunday. {@code [7][24]}. */
        public final long[][] heatTotalMs;
        public final long[][] heatActiveMs;

        /** This range against the one of the same length before it. */
        public final long deltaMs;
        public final long previousTotalMs;
        public final long previousActiveMs;

        /**
         * Null for a previous range with nothing in it. There is no percentage
         * change from zero, and a number shown there would be made up.
         */
        public final Integer changePercent;

        /** One scope per preset that appears in the range, longest first. */
        public final List<Scope> presets;

        /**
         * How much peek there was in the range: how many, and how long they
         * ran for.
         *
         * Not the same question as {@code hiddenMs}, which is time spent IN
         * the chats the preset hides. Most peeks are started to look at the
         * list itself, and those show up here and nowhere else - which is why
         * the line is worth drawing: peek is the way out of the preset, so how
         * much it is used is how much the preset was not being kept to.
         */
        public final int peekCount;
        public final long peekMs;

        private Report(JSONObject json) {
            super(json);
            this.reading = buckets(json.optJSONArray("reading"));
            this.heatTotalMs = new long[7][24];
            this.heatActiveMs = new long[7][24];
            final JSONObject heat = json.optJSONObject("heat");
            if (heat != null) {
                fillHeat(heat.optJSONArray("totalMs"), this.heatTotalMs);
                fillHeat(heat.optJSONArray("activeMs"), this.heatActiveMs);
            }
            final JSONObject compare = json.optJSONObject("compare");
            this.deltaMs = compare == null ? 0 : compare.optLong("deltaMs", 0);
            this.previousTotalMs = compare == null ? 0 : compare.optLong("previousTotalMs", 0);
            this.previousActiveMs = compare == null ? 0 : compare.optLong("previousActiveMs", 0);
            this.changePercent = (compare == null || compare.isNull("changePercent"))
                    ? null
                    : Integer.valueOf(compare.optInt("changePercent", 0));
            final List<Scope> scopes = new ArrayList<>();
            final JSONArray array = json.optJSONArray("presets");
            for (int i = 0; array != null && i < array.length(); ++i) {
                final JSONObject entry = array.optJSONObject(i);
                if (entry != null) {
                    scopes.add(new Scope(entry));
                }
            }
            this.presets = Collections.unmodifiableList(scopes);
            this.peekCount = json.optInt("peekCount", 0);
            this.peekMs = json.optLong("peekMs", 0);
        }

        private static void fillHeat(JSONArray rows, long[][] into) {
            for (int day = 0; rows != null && day < rows.length() && day < 7; ++day) {
                final JSONArray hours = rows.optJSONArray(day);
                for (int hour = 0; hours != null && hour < hours.length() && hour < 24; ++hour) {
                    into[day][hour] = hours.optLong(hour, 0);
                }
            }
        }

        /**
         * Null for a report the core could not produce. The screen draws
         * nothing rather than zeroes: "no screen time" and "the log could not
         * be read" are two different things to say.
         */
        static Report fromJson(String json) {
            if (json == null) {
                return null;
            }
            try {
                return new Report(new JSONObject(json));
            } catch (JSONException e) {
                FileLog.e("Purple: bad screen time report from the core", e);
                return null;
            }
        }
    }

    /** One {@code [[screen_time.budgets]]} entry, and what it has spent today. */
    public static final class Budget {

        /** Its position among the budgets the parser kept. */
        public final int index;

        /**
         * Its position in the raw {@code [[screen_time.budgets]]} array,
         * counting the ones the parser threw away - the core's
         * {@code ScreenTimeBudget::sourceIndex}, and the address {@link
         * PurpleCore#setBudget} and {@link PurpleCore#removeBudget} take. It
         * differs from {@link #index} exactly when the file holds a budget the
         * parser could not read.
         */
        public final int sourceIndex;

        /** The target as written - {@code "all"}, {@code "kind:groups"}, … */
        public final String target;

        public final int targetKind;

        /** Filled according to {@link #targetKind}; only one ever means anything. */
        public final long chat;
        public final int chatKind;
        public final String preset;

        public final long spentMs;
        public final long perDayMs;

        /** Whether the allowance is gone. */
        public final boolean reached;

        public final int mode;
        public final int snoozeSeconds;
        public final int snoozesPerDay;

        /**
         * Whether this budget offers a snooze at all, with none yet taken - the
         * core's {@code CoverAllowed(0, budget)}. False for a soft budget,
         * which never puts a cover up, and for a hard one written
         * {@code snoozes_per_day = 0}, which is how a cap is made absolute.
         */
        public final boolean snoozable;

        Budget(JSONObject json) {
            this.index = json.optInt("index", 0);
            this.sourceIndex = json.optInt("sourceIndex", this.index);
            this.target = json.optString("target", "all");
            this.targetKind = json.optInt("targetKind", BUDGET_ALL);
            this.chat = json.optLong("chat", 0);
            this.chatKind = json.optInt("chatKind", SCREEN_KIND_ELSEWHERE);
            this.preset = json.optString("preset", "");
            this.spentMs = json.optLong("spentMs", 0);
            this.perDayMs = json.optLong("perDayMs", 0);
            this.reached = json.optBoolean("reached", false);
            this.mode = json.optInt("mode", BUDGET_SOFT);
            this.snoozeSeconds = json.optInt("snoozeSeconds", 5 * 60);
            this.snoozesPerDay = json.optInt("snoozesPerDay", 2);
            this.snoozable = json.optBoolean("snoozable", false);
        }

        /**
         * Whether this budget is counting the chat in front of you.
         *
         * The same four cases as the core's {@code BudgetCovers}, over the
         * session's three labels rather than over a session - which is what a
         * cover has in hand: the chat, what it is, and what was running.
         */
        public boolean covers(long dialogId, int kind, String runningPreset) {
            switch (targetKind) {
            case BUDGET_CHAT:
                return chat == dialogId;
            case BUDGET_KIND:
                return chatKind == kind;
            case BUDGET_PRESET:
                return effective(preset).equalsIgnoreCase(effective(runningPreset));
            default:
                return true;
            }
        }

        /** An empty preset name is Normal, the same fall-through the core takes. */
        private static String effective(String preset) {
            return (preset == null || preset.isEmpty()) ? "normal" : preset;
        }
    }

    private PurpleCore() {
    }
}
