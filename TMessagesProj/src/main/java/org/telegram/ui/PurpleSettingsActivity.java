/*
 * This is the source code of Purple Telegram for Android.
 *
 * The Work Mode settings screen. Everything the fork adds that is a setting
 * rather than a gesture lives here, and everything it writes goes through the
 * splice, so a hand-written settings.toml keeps its comments and its shape.
 *
 * Two things deliberately are not on this screen. PurpleDefaults values are
 * defaults, not settings - changing one would only disagree with the build.
 * And hide_archive_p is per preset, so it belongs in the file next to the
 * preset it qualifies rather than as one switch for all of them.
 */

package org.telegram.ui;

import static org.telegram.messenger.LocaleController.formatPluralString;
import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.View;

import androidx.core.content.FileProvider;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.messenger.purple.PurpleCore;
import org.telegram.messenger.purple.PurpleAccountRowWrite;
import org.telegram.messenger.purple.PurpleDevice;
import org.telegram.messenger.purple.PurpleGate;
import org.telegram.messenger.purple.PurpleLastSeen;
import org.telegram.messenger.purple.PurpleSettings;
import org.telegram.messenger.purple.PurpleSync;
import org.telegram.messenger.purple.PurpleVersion;
import org.telegram.messenger.purple.PurpleWriter;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

public class PurpleSettingsActivity extends UniversalFragment
        implements NotificationCenter.NotificationCenterDelegate {

    private static final int ROW_PRESET = 1;
    private static final int ROW_SCHEDULE = 2;
    private static final int ROW_PREMIUM = 3;
    private static final int ROW_SUGGESTIONS = 4;
    private static final int ROW_EDIT = 5;
    private static final int ROW_SEND = 6;
    private static final int ROW_IMPORT = 8;
    private static final int ROW_SHARE = 9;
    private static final int ROW_PATH = 10;
    private static final int ROW_NOTIFICATIONS = 11;
    private static final int ROW_FOCUS = 12;
    private static final int ROW_DEVICE = 13;
    private static final int ROW_AUTOSEND = 14;
    private static final int ROW_LAST_SEEN_REASONS = 15;
    private static final int ROW_LAST_SEEN_TRADE = 16;
    private static final int ROW_SCREEN_TIME = 17;
    private static final int ROW_LAST_SEEN_SKIP_CONFIRMATION = 18;
    private static final int ROW_SYNC = 19;
    private static final int ROW_PEEK_DURATION = 20;
    private static final int ROW_PEEK_DELAY = 21;
    private static final int ROW_PEEK_EXIT = 22;
    private static final int ROW_PEEK_FOCUS = 0x70750021;
    private static final int ROW_PEEK_READY_TIMEOUT = 0x70750026;
    private static final int ROW_VOICE_QUEUE = 0x70750027;
    /** F9's step chooser, first of the media recording block 0x70750500-0x7075050f. */
    private static final int ROW_SEEK_STEP = 0x70750500;
    private static final int ROW_AFTER_VOICE = 0x7075050a;
    private static final int ROW_RESUME_MUSIC = 0x7075050b;
    /** F10: the Media recording screen and the Recording bin. */
    private static final int ROW_MEDIA_RECORDING = 0x70750501;
    private static final int ROW_RECORDING_BIN = 0x70750502;

    /**
     * Where the trade log's rows start numbering.
     *
     * Far above the fixed rows so a log of any length can never collide with
     * one, and read-only: onClick has no case for them on purpose. A row here
     * is a record of something that already happened, and there is nothing to
     * do to it.
     */
    private static final int ROW_TRADE_FIRST = 1000;

    /** The Recording bin's item count for its row; -1 until asked. */
    private int recordingBinCount = -1;

    /**
     * The file picker's request code. Its result arrives at
     * onActivityResultFragment, which LaunchActivity delivers only to the
     * fragment on top - which is why the picker is started from here and never
     * from a sheet floating over this screen.
     */
    private static final int REQUEST_IMPORT = 4711;

    private org.telegram.messenger.purple.PurpleAccountFiles.Identity importOrigin;
    private View versionFooter;
    private PurpleWriter.Session rowWriter;
    private long rowLifetime;
    private PurpleAccountRowWrite.Intent reasonsIntent;
    private PurpleAccountRowWrite.Intent tradeIntent;
    private PurpleAccountRowWrite.Intent sendIntent;

    @Override
    public void setCurrentAccount(int account) {
        if (currentAccount != account) ++rowLifetime;
        super.setCurrentAccount(account);
    }

    @Override
    public void onResume() {
        super.onResume();
        ++rowLifetime;
        if (listView != null) listView.adapter.update(true);
    }

    @Override
    public void onPause() {
        PurpleWriterUI.retire(this);
        ++rowLifetime;
        super.onPause();
    }

    private PurpleAccountRowWrite.Current rowCurrent() {
        java.lang.ref.WeakReference<PurpleSettingsActivity> fragment = new java.lang.ref.WeakReference<>(this);
        java.lang.ref.WeakReference<Activity> activity = new java.lang.ref.WeakReference<>(getParentActivity());
        int account = currentAccount;
        long lifetime = rowLifetime;
        return () -> {
            PurpleSettingsActivity view = fragment.get();
            Activity owner = activity.get();
            return view != null && owner != null && view.getParentActivity() == owner
                    && !view.isFinished && !view.isPaused && view.currentAccount == account && view.rowLifetime == lifetime;
        };
    }

    private void scope(ArrayList<UItem> items, PurpleAccountRowWrite.Intent intent) {
        String caption = PurpleAccountSettingsRows.scope(intent);
        if (caption != null) items.add(UItem.asShadow(caption));
    }



    // Every reload the gate does ends in this signal, whichever account-wide
    // thing caused it - the preset picker, a schedule boundary, a peek ending,
    // the watcher noticing that settings.toml changed on disk. Rebuilding on it
    // is what keeps this screen agreeing with the file when the change did not
    // come from a row on it.
    @Override
    public boolean onFragmentCreate() {
        getNotificationCenter().addObserver(this, NotificationCenter.dialogFiltersUpdated);
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        PurpleWriterUI.retire(this);
        ++rowLifetime;
        getNotificationCenter().removeObserver(this, NotificationCenter.dialogFiltersUpdated);
        super.onFragmentDestroy();
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (id == NotificationCenter.dialogFiltersUpdated && listView != null) {
            listView.adapter.update(true);
        }
    }

    @Override
    protected CharSequence getTitle() {
        return getString(R.string.PurpleSettingsTitle);
    }

    @Override
    public View createView(Context context) {
        versionFooter = PurpleVersion.footer(this, context);
        return super.createView(context);
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        rowWriter = PurpleWriterUI.capture(this);
        // Read once per rebuild rather than remembered in a field. Every write
        // below ends in a reload, and re-running this is what makes a refused
        // write leave the switch exactly where the file is with no extra code.
        final PurpleCore.Loaded state = PurpleGate.state(currentAccount);
        PurpleAccountSettingsRows.add(items, currentAccount);
        PurpleArchiveUI.add(items, this);
        PurpleAccountRowWrite.Current current = rowCurrent();
        reasonsIntent = PurpleAccountRowWrite.reasons(currentAccount, current);
        tradeIntent = PurpleAccountRowWrite.trade(currentAccount, current);
        sendIntent = PurpleAccountRowWrite.sendAfterSave(currentAccount, current);
        String appWideScope = PurpleAccountSettingsRows.appWideScope(currentAccount);
        if (appWideScope != null) items.add(UItem.asShadow(appWideScope));

        items.add(UItem.asHeader(getString(R.string.PurpleWorkMode)));
        items.add(UItem.asButton(ROW_PRESET, getString(R.string.PurpleWorkMode),
                state == null || state.normal
                        ? getString(R.string.PurplePresetNormal)
                        : state.title));
        items.add(UItem.asButton(ROW_SCHEDULE, getString(R.string.PurpleScheduleRow),
                PurpleScheduleActivity.summary(state)));
        // The digest rides on the row rather than taking a section of its own:
        // it is one sentence about last week, and a screen-time feature whose
        // first act is to take up more of the screen would be a poor joke. The
        // line is computed in the background and the row redraws when it lands,
        // because this screen is not going to wait on a log parse to appear.
        items.add(UItem.asButton(PurpleTimePulseActivity.ENTRY, getString(R.string.PurpleTimePulse)));
        items.add(UItem.asButton(ROW_SCREEN_TIME, getString(R.string.PurpleScreenTimeRow),
                PurpleScreenTimeActivity.digest(() -> {
                    if (listView != null) {
                        listView.adapter.update(true);
                    }
                })));

        items.add(UItem.asHeader(getString(R.string.PurplePeekHeader)));
        items.add(UItem.asButton(ROW_PEEK_DURATION, getString(R.string.PurplePeekDuration),
                state == null || state.clock.peekTap == 0 ? getString(R.string.PurplePeekChipUntilStop)
                        : formatString(R.string.PurplePeekSeconds, state.clock.peekTap)));
        items.add(UItem.asButton(ROW_PEEK_DELAY, getString(R.string.PurplePeekStartDelay),
                formatString(R.string.PurplePeekSeconds, state == null ? 10 : state.clock.peekStartDelay)));
        items.add(UItem.asButton(ROW_PEEK_READY_TIMEOUT, getString(R.string.PurplePeekReadyTimeout),
                formatString(R.string.PurplePeekSeconds, state == null ? 600 : state.clock.peekReadyTimeout)));
        UItem exitHidden = UItem.asCheck(ROW_PEEK_EXIT, getString(R.string.PurplePeekExitHiddenChats));
        exitHidden.checked = state == null || state.clock.peekExitHiddenChats;
        items.add(exitHidden);
        UItem peekFocus = UItem.asCheck(ROW_PEEK_FOCUS, getString(R.string.PurplePeekEndOnFocusLoss));
        peekFocus.checked = org.telegram.messenger.purple.PurplePeekLocalSettings.snapshot().enabled;
        items.add(peekFocus);
        items.add(UItem.asShadow(getString(R.string.PurplePeekEndOnFocusLossInfo)));
        PurplePeekWaitOptions.fill(items);
        items.add(UItem.asShadow(getString(R.string.PurplePeekSettingsInfo)));

        final UItem premium = UItem.asCheck(ROW_PREMIUM, getString(R.string.PurplePremiumLocal));
        // From the file, never from a preference: this client is the only thing
        // enforcing those gates, and a second store for the same answer is a
        // second thing that can disagree with settings.toml.
        premium.checked = (state == null || state.premium);
        items.add(premium);
        items.add(UItem.asShadow(getString(R.string.PurplePremiumLocalInfo)));

        final UItem suggestions =
                UItem.asCheck(ROW_SUGGESTIONS, getString(R.string.PurpleHideSuggestions));
        suggestions.checked = (state == null || state.hideInvisibleSuggestions);
        items.add(suggestions);
        items.add(UItem.asShadow(getString(R.string.PurpleHideSuggestionsInfo)));

        // [playback] private_chat_queue_p: app-wide like [suggestions], and
        // read through the core's own rule rather than a second copy of the key.
        items.add(UItem.asHeader(getString(R.string.PurpleMediaPlayback)));
        final UItem voiceQueue = UItem.asCheck(ROW_VOICE_QUEUE, getString(R.string.PurpleVoiceQueuePrivate));
        voiceQueue.checked = org.telegram.messenger.purple.PurpleVoiceQueue.enabled();
        items.add(voiceQueue);
        // [playback] seek_step (F9): read through the core like the switch above.
        items.add(PurpleMediaSettingsRow.button(ROW_SEEK_STEP, getString(R.string.PurpleSeekStep),
                formatString(R.string.PurpleSeekStepValue, org.telegram.messenger.purple.PurpleSeek.stepSeconds())));
        items.add(PurpleMediaSettingsRow.button(ROW_AFTER_VOICE, getString(R.string.PurpleAfterVoice),
                afterVoiceSummary(org.telegram.messenger.purple.PurpleVoicePlayback.mode())));
        items.add(PurpleRoundPipSettings.row());
        final UItem resumeMusic = UItem.asCheck(ROW_RESUME_MUSIC, getString(R.string.PurpleResumeMusicAfterVoice));
        resumeMusic.checked = org.telegram.messenger.purple.PurpleVoicePlayback.resumeMusic();
        items.add(resumeMusic);
        items.add(UItem.asShadow(getString(R.string.PurpleVoiceQueuePrivateInfo)));

        // [recording] (F10): its own screen, and the bin with its count.
        items.add(UItem.asHeader(getString(R.string.PurpleMediaRecording)));
        items.add(UItem.asButton(ROW_MEDIA_RECORDING, getString(R.string.PurpleMediaRecording)));
        items.add(UItem.asButton(PurpleMediaReplySettingsActivity.ENTRY, getString(R.string.PurpleMediaReply)));
        items.add(PurpleMediaSettingsRow.button(ROW_RECORDING_BIN, getString(R.string.PurpleRecordingBin),
                recordingBinCount > 0 ? Integer.toString(recordingBinCount) : ""));
        if (recordingBinCount < 0) {
            recordingBinCount = 0;
            org.telegram.messenger.purple.PurpleRecordingRegistry.count(list -> {
                recordingBinCount = list.size();
                if (recordingBinCount > 0) rebuild();
            });
        }

        final UItem focus = UItem.asCheck(ROW_FOCUS, getString(R.string.PurpleFollowDnd));
        // The parser's answer rather than the raw key: it turns focus sync off
        // itself when enter_preset names no preset that exists, so a switch
        // that showed the key would sit on over a file that does nothing.
        focus.checked = (state != null && state.focusSyncEnabled);
        items.add(focus);
        items.add(UItem.asShadow(focusShadow(state)));

        // Not part of a preset, for the same reason [peek] and [recent] are not:
        // this is a decision about how a status line reads, not about what gets
        // through. Two switches rather than one because they are two questions -
        // the explanation is drawn either way, and only the offer under it needs
        // the privacy call.
        items.add(UItem.asHeader(getString(R.string.PurpleLastSeenHeader)));
        final UItem reasons =
                UItem.asCheck(ROW_LAST_SEEN_REASONS, getString(R.string.PurpleLastSeenReasonsRow));
        reasons.checked = reasonsIntent == null ? PurpleLastSeen.reasons(currentAccount) : reasonsIntent.value;
        items.add(reasons);
        scope(items, reasonsIntent);
        final UItem trade =
                UItem.asCheck(ROW_LAST_SEEN_TRADE, getString(R.string.PurpleLastSeenTradeRow));
        trade.checked = tradeIntent == null ? PurpleLastSeen.peekEnabled(currentAccount) : tradeIntent.value;
        items.add(trade);
        scope(items, tradeIntent);
        final UItem skipConfirmation = UItem.asCheck(
                ROW_LAST_SEEN_SKIP_CONFIRMATION,
                getString(R.string.PurpleTradeSkipConfirmationRow));
        skipConfirmation.checked = PurpleLastSeenTrade.noAsk();
        items.add(skipConfirmation);
        items.add(UItem.asShadow(getString(R.string.PurpleLastSeenInfo)));

        // The log. Read out of state.toml on every rebuild rather than kept in a
        // field, exactly like the switches above: a trade made from a chat
        // header while this screen was in the back stack has to show up when it
        // comes forward again.
        items.add(UItem.asHeader(getString(R.string.PurpleTradesHeader)));
        final List<PurpleCore.Trade> trades = PurpleLastSeen.trades();
        if (trades.isEmpty()) {
            items.add(UItem.asShadow(getString(R.string.PurpleTradesEmpty)));
        } else {
            for (int i = 0; i < trades.size(); ++i) {
                final PurpleCore.Trade entry = trades.get(i);
                items.add(UItem.asButton(ROW_TRADE_FIRST + i, tradeName(entry.peer),
                        tradeValue(entry)));
            }
            items.add(UItem.asShadow(getString(R.string.PurpleTradesInfo)));
        }

        items.add(UItem.asHeader(getString(R.string.PurpleSettingsFileHeader)));
        PurpleAppWideRemovalUI.add(items, currentAccount, current);
        PurpleAccountEditorUI.add(items, currentAccount);
        items.add(UItem.asButton(ROW_SYNC, getString(R.string.PurpleSyncTitle)));
        items.add(UItem.asButton(ROW_SEND, getString(R.string.PurpleSendToSaved)));
        items.add(UItem.asButton(ROW_IMPORT, getString(R.string.PurpleImportFromFile)));
        items.add(UItem.asButton(ROW_SHARE, getString(R.string.PurpleShareFile)));
        items.add(UItem.asButton(ROW_PATH, getString(R.string.PurpleFilePath),
                accountFilePath()));
        items.add(UItem.asShadow(fileStatus(state) + "\n"
                + getString(R.string.PurpleFilePathInfo)));

        // Its own block under the file rather than a line beside the Send
        // button, because it is a standing decision and the button is one
        // action: turning it on means every later save posts a document, which
        // is a different kind of thing to agree to than pressing Send once.
        final UItem autoSend =
                UItem.asCheck(ROW_AUTOSEND, getString(R.string.PurpleSendAfterSave));
        autoSend.checked = sendIntent != null && sendIntent.value;
        items.add(autoSend);
        scope(items, sendIntent);
        items.add(UItem.asShadow(getString(R.string.PurpleSendAfterSaveInfo)));

        // Under the file rather than under Work Mode: the label is a line in
        // settings.toml like any other, and the id beside it is the string a
        // ruleset in that file names to mean this phone.
        items.add(UItem.asButton(ROW_DEVICE, getString(R.string.PurpleThisDevice),
                deviceValue(state)));
        items.add(UItem.asShadow(getString(R.string.PurpleThisDeviceInfo)));

        items.add(UItem.asButton(ROW_NOTIFICATIONS, getString(R.string.PurpleNotificationsRow)));
        items.add(UItem.asShadow(getString(R.string.PurpleNotificationsInfo)));
        PurpleDiagnosticsUI.add(items);
        items.add(UItem.asCustomShadow(versionFooter));
    }

    /**
     * Who a trade was with.
     *
     * The bare id when the app has never heard of the user, which is the honest
     * answer rather than a blank: state.toml outlives a logout, and a record
     * whose person this install cannot name is still a record of a trade.
     */
    private CharSequence tradeName(long peer) {
        final TLRPC.User user = MessagesController.getInstance(currentAccount).getUser(peer);
        return (user == null) ? String.valueOf(peer) : UserObject.getUserName(user);
    }

    /**
     * What one trade read, and how long ago it read it.
     *
     * A trade that read nothing is still shown, and says so: the exposure
     * happened either way, and hiding the ones that came back empty would make
     * the log say the trade always works.
     */
    private static CharSequence tradeValue(PurpleCore.Trade trade) {
        final CharSequence what = (trade.wasOnlineUnix > 0)
                ? LocaleController.formatDateOnline(trade.wasOnlineUnix, null)
                : getString(R.string.PurpleTradeRowNothing);
        return formatString(R.string.PurpleTradeRowValue, what,
                PurpleLastSeen.ago(trade.readAtUnix));
    }

    /**
     * What this device is called, and what it is.
     *
     * Both, because they answer different questions: the label is what a person
     * reads on the ruleset rows, and the id is what has to be typed into the
     * file on the OTHER machine to aim a ruleset at this one. An unlabelled
     * device shows as itself, which is also what the core does with it.
     */
    private static CharSequence deviceValue(PurpleCore.Loaded state) {
        final String label = PurpleDevice.labelFor(state, PurpleDevice.id());
        return (label == null)
                ? PurpleDevice.id()
                : (label + " · " + PurpleDevice.id());
    }

    /**
     * What the file is doing right now, in one line.
     *
     * Four states, and the order matters: an unreadable file that left the last
     * good copy running is a different thing to say than a parse error, and a
     * warning count only means anything about a file that was read.
     */
    private String accountFilePath() {
        File file = org.telegram.messenger.purple.PurpleAccountSettings.fileForAccount(currentAccount);
        return file == null ? getString(R.string.PurpleAccountWriteHeld) : file.getAbsolutePath();
    }

    private static CharSequence fileStatus(PurpleCore.Loaded state) {
        if (state == null) {
            return getString(R.string.PurpleFileMissing);
        }
        if (PurpleGate.usedLastGood()) {
            return getString(R.string.PurpleSettingsFileLastGood);
        }
        if (!state.ok && !TextUtils.isEmpty(state.error)) {
            return formatString(R.string.PurpleSettingsFileError, state.error);
        }
        final int warnings = state.warnings.size();
        if (warnings == 0) {
            return getString(R.string.PurpleSettingsFileOk);
        }
        return formatPluralString("PurpleSettingsFileWarnings", warnings);
    }

    /**
     * Which presets Do Not Disturb moves between, from the file.
     *
     * A file that names no enter_preset is the one case worth a sentence of its
     * own: the parser has already turned focus sync off over it, so a row that
     * only said "off" would leave the user flipping a switch that snaps back.
     */
    private static CharSequence focusShadow(PurpleCore.Loaded state) {
        final String enter = state == null ? "" : state.focusSyncEnter;
        if (TextUtils.isEmpty(enter)) {
            return getString(R.string.PurpleFollowDndUnset);
        }
        final String exit = state == null ? "" : state.focusSyncExit;
        return formatString(R.string.PurpleFollowDndInfo, enter, exitLabel(exit));
    }

    /**
     * What leaving a focus mode goes back to.
     *
     * "previous" is a keyword and not a preset name, so it is spelled out
     * rather than quoted; an empty exit_preset means Normal, the same
     * fall-through the core takes.
     */
    private static String exitLabel(String exit) {
        if (TextUtils.isEmpty(exit)) {
            return getString(R.string.PurplePresetNormal);
        }
        return "previous".equalsIgnoreCase(exit)
                ? getString(R.string.PurpleFollowDndPrevious)
                : exit;
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        final PurpleWriter.Session writer = rowWriter;
        if (item.id == PurpleMediaReplySettingsActivity.ENTRY) {
            PurpleMediaReplySettingsActivity next = new PurpleMediaReplySettingsActivity();
            next.setCurrentAccount(currentAccount);
            presentFragment(next);
            return;
        }
        if (item.id == ROW_MEDIA_RECORDING || item.id == ROW_RECORDING_BIN) {
            recordingBinCount = -1;
            presentFragment(item.id == ROW_MEDIA_RECORDING ? new PurpleRecordingSettingsActivity() : new PurpleRecordingBinActivity());
            return;
        }
        if (item.id == PurpleTimePulseActivity.ENTRY) {
            final PurpleTimePulseActivity screen = new PurpleTimePulseActivity();
            screen.setCurrentAccount(currentAccount);
            presentFragment(screen);
            return;
        }
        if (PurpleArchiveUI.click(this, item.id)) return;
        if (PurpleDiagnosticsUI.click(this, item.id)) return;
        if (PurpleAccountEditorUI.click(this, item.id, rowCurrent())) return;
        if (PurpleAppWideRemovalUI.click(this, item.id, rowCurrent())) return;
        if (PurpleAccountSettingsRows.click(this, item.id, rowCurrent())) return;
        if (item.id == ROW_LAST_SEEN_REASONS || item.id == ROW_LAST_SEEN_TRADE || item.id == ROW_AUTOSEND) {
            PurpleAccountRowWrite.Intent intent = item.id == ROW_LAST_SEEN_REASONS ? reasonsIntent
                    : item.id == ROW_LAST_SEEN_TRADE ? tradeIntent : sendIntent;
            if (intent == null) {
                // Held: say why, with the button for what fixes it.
                PurpleWriterUI.explain(this, PurpleAccountRowWrite.refusal(currentAccount, rowCurrent()), this::rebuild);
                return;
            }
            write(intent.set(!item.checked));
            return;
        }
        if (PurplePeekWaitOptions.click(this, item, this::rebuild)) return;
        if (!org.telegram.messenger.purple.PurpleAccountOwner.legacyEditorAllowed(currentAccount)
                && item.id != ROW_PRESET && item.id != ROW_SEND && item.id != ROW_SHARE
                && item.id != ROW_IMPORT && item.id != ROW_PATH && item.id != ROW_SYNC
                && item.id != ROW_SCREEN_TIME && item.id != ROW_DEVICE && item.id != ROW_NOTIFICATIONS
                && item.id != ROW_LAST_SEEN_SKIP_CONFIRMATION
                && item.id != ROW_PEEK_DURATION && item.id != ROW_PEEK_DELAY && item.id != ROW_PEEK_EXIT && item.id != ROW_PEEK_READY_TIMEOUT
                && item.id != ROW_SCHEDULE && item.id != ROW_PREMIUM && item.id != ROW_SUGGESTIONS && item.id != ROW_VOICE_QUEUE
                && item.id != ROW_SEEK_STEP && item.id != ROW_AFTER_VOICE && item.id != ROW_RESUME_MUSIC
                && item.id != PurpleRoundPipSettings.ROW
                && item.id != ROW_FOCUS && item.id != ROW_PEEK_FOCUS) {
            String held = PurpleWriter.ownerRefusal();
            if (held != null) PurpleWriterUI.explain(this, held, this::rebuild);
            else error(getString(R.string.PurpleAccountWriteHeld));
            return;
        }
        // The switches write through the rows' session, or a fresh one when
        // the rows were built without one; when none can be had, the tap
        // says why rather than passing no session to the writer.
        final boolean writes = item.id == ROW_PREMIUM
                || item.id == ROW_SUGGESTIONS || item.id == ROW_FOCUS || item.id == ROW_VOICE_QUEUE
                || item.id == ROW_SEEK_STEP || item.id == ROW_AFTER_VOICE || item.id == ROW_RESUME_MUSIC
                || item.id == PurpleRoundPipSettings.ROW;
        final PurpleWriter.Session session = writes && writer == null
                ? PurpleWriterUI.captureOrExplain(this, true, this::rebuild) : writer;
        if (writes && session == null) return;
        switch (item.id) {
        case ROW_PEEK_FOCUS:
            PurplePeekControls.changeFocusPolicy(this, !item.checked);
            rebuild();
            break;
        case ROW_PEEK_DURATION:
            PurplePresetPicker.show(this);
            break;
        case ROW_PEEK_DELAY:
            editPeekScalar(false);
            break;
        case ROW_PEEK_READY_TIMEOUT:
            editPeekScalar(true);
            break;
        case ROW_PEEK_EXIT:
            PurplePeekControls.changeExitHidden(this, !item.checked);
            rebuild();
            break;
        case ROW_PRESET:
            PurplePresetPicker.show(this);
            break;
        case ROW_SCHEDULE:
            presentFragment(new PurpleScheduleActivity(currentAccount));
            break;
        case ROW_SCREEN_TIME:
            presentFragment(new PurpleScreenTimeActivity(0, currentAccount));
            break;
        case ROW_PREMIUM:
            write(PurpleWriter.setTableBool(session, "premium", "enabled_p", !item.checked, "premium switch"));
            break;
        case ROW_SUGGESTIONS:
            write(PurpleWriter.setTableBool(session,
                    "suggestions", "hide_invisible_p", !item.checked, "suggestions switch"));
            break;
        case ROW_VOICE_QUEUE:
            write(PurpleWriter.setTableBool(session,
                    "playback", "private_chat_queue_p", !item.checked, "voice queue switch"));
            break;
        case ROW_AFTER_VOICE:
            chooseAfterVoice(session);
            break;
        case ROW_RESUME_MUSIC:
            write(PurpleWriter.setTableBool(session, "playback", "resume_music_after_voice_p", !item.checked, "resume music switch"));
            break;
        case PurpleRoundPipSettings.ROW:
            PurpleRoundPipSettings.show(this, percent -> write(PurpleWriter.setFloatingRoundSizeMobile(session, percent)));
            break;
        case ROW_SEEK_STEP:
            chooseSeekStep(session);
            break;
        case ROW_FOCUS:
            write(PurpleWriter.setTableBool(session,
                    "focus_sync", "enabled_p", !item.checked, "focus sync switch"));
            break;
        case ROW_EDIT:
            presentFragment(new PurpleSettingsEditorActivity(currentAccount, false));
            break;
        case ROW_SYNC:
            presentFragment(new PurpleSyncActivity(currentAccount));
            break;
        case ROW_SEND:
            sendToSaved();
            break;
        case ROW_LAST_SEEN_SKIP_CONFIRMATION:
            PurpleLastSeenTrade.setNoAsk(!item.checked);
            listView.adapter.update(true);
            break;
        case ROW_IMPORT:
            startImportPicker();
            break;
        case ROW_SHARE:
            shareFile();
            break;
        case ROW_PATH:
            File accountFile = org.telegram.messenger.purple.PurpleAccountSettings.fileForAccount(currentAccount);
            if (accountFile != null && AndroidUtilities.addToClipboard(accountFile.getAbsolutePath())
                    && BulletinFactory.canShowBulletin(this)) {
                BulletinFactory.of(this)
                        .createCopyBulletin(getString(R.string.TextCopied))
                        .show();
            }
            break;
        case ROW_DEVICE:
            nameDevice();
            break;
        case ROW_NOTIFICATIONS:
            presentFragment(new NotificationsSettingsActivity());
            break;
        default:
            break;
        }
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        PurpleAccountRowWrite.Intent intent = item.id == ROW_LAST_SEEN_REASONS ? reasonsIntent
                : item.id == ROW_LAST_SEEN_TRADE ? tradeIntent : null;
        if (intent == null && (item.id == ROW_LAST_SEEN_REASONS || item.id == ROW_LAST_SEEN_TRADE)) {
            PurpleWriterUI.explain(this, PurpleAccountRowWrite.refusal(currentAccount, rowCurrent()), this::rebuild);
            return true;
        }
        if (intent == null || !intent.canReset() || getParentActivity() == null) return false;
        AlertDialog.Builder dialog = new AlertDialog.Builder(getParentActivity());
        dialog.setItems(new CharSequence[]{PurpleAccountSettingsRows.resetLabel()},
                (whichDialog, index) -> write(intent.reset()));
        dialog.setNegativeButton(getString(R.string.Cancel), null);
        showDialog(dialog.create());
        return true;
    }

    /**
     * Redraws after a write, and says why when there was not one.
     *
     * Rebuilding is what puts a switch back where the file is: fillItems reads
     * the gate again, so a refused write needs no undo of its own.
     */
    private void write(String error) {
        if (error != null && !PurpleWriterUI.explainHeld(this, error, this::rebuild)
                && BulletinFactory.canShowBulletin(this)) {
            BulletinFactory.of(this)
                    .createErrorBulletin(formatString(R.string.PurpleWriteFailed, error))
                    .show();
        }
        rebuild();
    }

    private CharSequence afterVoiceSummary(int mode) {
        return getString(mode == 0 ? R.string.PurpleAfterVoiceResume
                : mode == 2 ? R.string.PurpleAfterVoiceAllShort : R.string.PurpleAfterVoiceUnheardShort);
    }

    private CharSequence afterVoiceLabel(int mode) {
        return getString(mode == 0 ? R.string.PurpleAfterVoiceResume
                : mode == 2 ? R.string.PurpleAfterVoiceAll : R.string.PurpleAfterVoiceUnheard);
    }

    private void chooseAfterVoice(PurpleWriter.Session session) {
        if (getParentActivity() == null) return;
        final CharSequence[] labels = {afterVoiceLabel(0), afterVoiceLabel(1), afterVoiceLabel(2)};
        showDialog(new AlertDialog.Builder(getParentActivity()).setTitle(getString(R.string.PurpleAfterVoice)).setMessage(getString(R.string.PurpleAfterVoiceInfo))
                .setItems(labels, (d, which) -> write(PurpleWriter.setTableString(session,
                        "playback", "after_voice", org.telegram.messenger.purple.PurpleVoicePlayback.value(which), "after voice chooser")))
                .setNegativeButton(getString(R.string.Cancel), null).create());
    }

    /**
     * The Seek step chooser (F9): 5, 10, 15 or 30 s, written as {@code
     * [playback] seek_step}; the row shows the current step. After the write
     * every live strip relabels its seek buttons at once.
     */
    private void chooseSeekStep(PurpleWriter.Session session) {
        if (getParentActivity() == null) return;
        final int[] steps = org.telegram.messenger.purple.PurpleSeek.choices();
        final int current = org.telegram.messenger.purple.PurpleSeek.stepSeconds();
        final CharSequence[] labels = new CharSequence[steps.length];
        for (int i = 0; i < steps.length; i++) {
            labels[i] = formatString(R.string.PurpleSeekStepValue, steps[i]);
        }
        AlertDialog.Builder dialog = new AlertDialog.Builder(getParentActivity());
        dialog.setTitle(getString(R.string.PurpleSeekStep));
        dialog.setItems(labels, (d, which) -> {
            if (steps[which] == current) return;
            write(PurpleWriter.setTableString(session, "playback", "seek_step",
                    org.telegram.messenger.purple.PurpleSeek.settingValue(steps[which]), "seek step chooser"));
            PurpleRecordingStrip.relabelAll();
        });
        dialog.setNegativeButton(getString(R.string.Cancel), null);
        showDialog(dialog.create());
    }

    /** Rebuilds the rows from the file, which is also what trying a held write again means here. */
    private void rebuild() {
        if (listView != null) {
            listView.adapter.update(true);
        }
    }

    /**
     * Names this device, into {@code [devices]}.
     *
     * The table is {@code "<id>" = "<label>"}, so the id is the KEY, and
     * {@code setTableString} writes a key it has to add bare. That works
     * because an id is letters, digits and a hyphen, all of which a bare TOML
     * key allows; the core reads a key the user quoted just the same.
     *
     * An empty name writes an empty label rather than removing the line, which
     * the core and this screen both read as no name at all.
     */
    private void editPeekScalar(boolean readyTimeout) {
        Activity activity = getParentActivity();
        if (activity == null) return;
        PurpleWriter.Session writer = PurpleWriterUI.captureOrExplain(this, true, () -> editPeekScalar(readyTimeout));
        if (writer == null) return;
        PurpleGate.PeekSettings settings = PurpleGate.peekSettings(currentAccount);
        if (settings == null) {
            // The session read the files a moment ago, so this is a file
            // that changed or became unreadable since.
            PurpleWriterUI.explain(this, "files_changed", () -> editPeekScalar(readyTimeout));
            return;
        }
        if (!PurpleGate.currentPeekEditSettings(settings) || !writer.current()) {
            PurpleWriterUI.explain(this, "session_stale", () -> editPeekScalar(readyTimeout));
            return;
        }
        PurpleCore.Loaded state = settings.state;
        EditTextBoldCursor field = new EditTextBoldCursor(activity);
        field.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        field.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        field.setSingleLine(true);
        field.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        field.setPadding(AndroidUtilities.dp(20), 0, AndroidUtilities.dp(20), 0);
        field.setText(String.valueOf(readyTimeout ? state.clock.peekReadyTimeout : state.clock.peekStartDelay));
        field.selectAll();
        AlertDialog.Builder builder = new AlertDialog.Builder(activity);
        builder.setTitle(getString(readyTimeout ? R.string.PurplePeekReadyTimeout : R.string.PurplePeekStartDelay));
        builder.setMessage(getString(readyTimeout ? R.string.PurplePeekReadyTimeoutInfo : R.string.PurplePeekDelayInfo));
        builder.setView(field);
        builder.setPositiveButton(getString(R.string.Save), (dialog, which) -> {
            String value = field.getText().toString().trim();
            try {
                if (!value.matches("[0-9]+")) throw new NumberFormatException();
                int seconds = Integer.parseInt(value);
                if (readyTimeout) {
                    if (seconds < 10) throw new NumberFormatException();
                    PurplePeekControls.changeReadyTimeout(this, seconds, writer, settings);
                } else PurplePeekControls.changeDelay(this, seconds, writer, settings);
            } catch (NumberFormatException e) {
                write(getString(readyTimeout ? R.string.PurplePeekInvalidReadyTimeout : R.string.PurplePeekInvalidDelay));
            }
        });
        builder.setNegativeButton(getString(R.string.Cancel), null);
        PurpleWriterUI.show(this, builder.create(), writer);
    }

    private void nameDevice() {
        final Activity activity = getParentActivity();
        if (activity == null) {
            return;
        }
        // Asked before the name is typed, so a held write is not refused only at Save.
        final PurpleWriter.Session writer = PurpleWriterUI.captureOrExplain(this, true, this::nameDevice);
        if (writer == null) {
            return;
        }
        final PurpleCore.Loaded state = PurpleGate.state(currentAccount);
        final String known = PurpleDevice.labelFor(state, PurpleDevice.id());

        final EditTextBoldCursor field = new EditTextBoldCursor(activity);
        field.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        field.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        field.setHintTextColor(Theme.getColor(Theme.key_dialogTextHint));
        field.setBackgroundDrawable(null);
        field.setSingleLine(true);
        field.setHint(getString(R.string.PurpleThisDevice));
        field.setPadding(AndroidUtilities.dp(20), 0, AndroidUtilities.dp(20), 0);
        if (known != null) {
            field.setText(known);
        }

        final AlertDialog.Builder builder = new AlertDialog.Builder(activity);
        builder.setTitle(getString(R.string.PurpleThisDeviceTitle));
        builder.setMessage(PurpleDevice.id());
        builder.setView(field);
        builder.setPositiveButton(getString(R.string.Save), (dialog, which) -> write(
                PurpleWriter.setTableString(writer, "devices", PurpleDevice.id(),
                        field.getText().toString().trim(), "device label")));
        builder.setNegativeButton(getString(R.string.Cancel), null);
        PurpleWriterUI.show(this, builder.create(), writer);
    }

    // ---- the file, in and out ------------------------------------------------

    /**
     * Puts a copy in Saved Messages, so the desktop and the next phone can pick
     * it up through the same offer this build already answers.
     *
     * The send itself is {@link PurpleSync}'s, shared with the switch below it:
     * the caption, the staged name and the refusal of a file that does not
     * parse are what the other client matches on, so there is one copy of them.
     * All that is left here is saying how it went.
     */
    private void sendToSaved() {
        final String refusal = PurpleSync.sendToSavedMessages(
                currentAccount, PurpleSync.accountBytes(currentAccount));
        if (refusal != null) {
            error(refusal);
            return;
        }
        if (BulletinFactory.canShowBulletin(this)) {
            BulletinFactory.of(this)
                    .createSimpleBulletin(R.raw.info, getString(R.string.PurpleQueuedForSaved))
                    .show();
        }
    }

    private void startImportPicker() {
        importOrigin = org.telegram.messenger.purple.PurpleAccountFiles.capture(currentAccount);
        if (importOrigin == null || !org.telegram.messenger.purple.PurpleAccountOwner.legacyTransferOperation(currentAccount)) {
            error(getString(R.string.PurpleAccountWriteHeld));
            return;
        }
        try {
            final Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
            intent.setType("*/*");
            startActivityForResult(intent, REQUEST_IMPORT);
        } catch (Exception e) {
            FileLog.e(e);
            error(getString(R.string.PurpleImportFailed));
        }
    }

    @Override
    public void onActivityResultFragment(int requestCode, int resultCode, Intent data) {
        if (requestCode != REQUEST_IMPORT) return;
        final org.telegram.messenger.purple.PurpleAccountFiles.Identity opening = importOrigin;
        importOrigin = null;
        if (resultCode != Activity.RESULT_OK || data == null || data.getData() == null || isFinished) return;
        final Activity activity = getParentActivity();
        if (activity == null || opening == null || !opening.current()
                || !org.telegram.messenger.purple.PurpleAccountOwner.legacyTransferOperation(currentAccount)) return;
        // The date names the file in the question importFrom asks, and a file
        // off the disk has only now.
        final int date = (int) (System.currentTimeMillis() / 1000L);
        try {
            final String path = AndroidUtilities.getPath(data.getData());
            if (path != null && !path.startsWith("content://") && canOpen(path)) {
                // importFrom validates, shows the confirmation, keeps a backup and
                // refuses a file that does not parse - all of which this screen
                // would otherwise be repeating.
                PurpleSettings.importFrom(activity, new File(path), date, opening);
                return;
            }
            // Not a real path - a document provider's handle - or a real one
            // this app may not open: a file another app put in Download, picked
            // through the device's storage root, resolves to its path, but
            // scoped storage lets only the picker's grant read it. The bytes
            // come through that grant straight into memory, so a read that
            // fails partway leaves no copy of a file that may name chats. One
            // byte over the size limit is enough for importFrom to refuse it.
            final byte[] bytes;
            try (InputStream in = activity.getContentResolver().openInputStream(data.getData())) {
                bytes = readAtMost(in, PurpleSettings.MAX_SIZE + 1);
            }
            PurpleSettings.importFrom(activity, bytes, date, opening);
        } catch (Exception e) {
            FileLog.e(e);
            error(getString(R.string.PurpleImportFailed));
        }
    }

    private static byte[] readAtMost(InputStream in, long limit) throws IOException {
        if (in == null) {
            throw new IOException("The picked file has no stream");
        }
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        final byte[] buffer = new byte[8192];
        while (out.size() < limit) {
            final int read = in.read(buffer, 0, (int) Math.min(buffer.length, limit - out.size()));
            if (read < 0) {
                break;
            }
            out.write(buffer, 0, read);
        }
        return out.toByteArray();
    }

    /** Whether this app may read {@code path} itself, without the picker's grant. */
    private static boolean canOpen(String path) {
        try {
            new FileInputStream(path).close();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Hands the file to whatever else on the phone can take a text document. */
    private void shareFile() {
        if (!org.telegram.messenger.purple.PurpleAccountOwner.manualBackupAllowed(currentAccount, PurpleSync.accountBytes(currentAccount))) {
            error(getString(R.string.PurpleAccountWriteHeld));
            return;
        }
        final Activity activity = getParentActivity();
        final File source = PurpleSync.manualShareFile(currentAccount, PurpleSync.accountBytes(currentAccount));
        if (source == null) { error(getString(R.string.PurpleAccountWriteHeld)); return; }
        if (activity == null) {
            return;
        }
        if (!source.exists()) {
            error(getString(R.string.PurpleFileMissing));
            return;
        }
        try {
            final Uri uri = (Build.VERSION.SDK_INT >= 24)
                    ? FileProvider.getUriForFile(
                            activity, ApplicationLoader.getApplicationId() + ".provider", source)
                    : Uri.fromFile(source);
            final Intent intent = new Intent(Intent.ACTION_SEND);
            if (Build.VERSION.SDK_INT >= 24) {
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            }
            intent.setType("text/plain");
            intent.putExtra(Intent.EXTRA_STREAM, uri);
            activity.startActivity(Intent.createChooser(
                    intent, getString(R.string.PurpleShareFile)));
        } catch (Exception e) {
            FileLog.e(e);
            error(getString(R.string.PurpleImportFailed));
        }
    }

    private void error(CharSequence text) {
        if (BulletinFactory.canShowBulletin(this)) {
            BulletinFactory.of(this).createErrorBulletin(text).show();
        }
    }
}
