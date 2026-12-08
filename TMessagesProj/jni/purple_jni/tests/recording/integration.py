"""Compile exact recording adapters against inert UI and transport boundaries."""
import os, pathlib, runpy, shutil, subprocess

def run(root, output, baseline_helper=None):
    tests = pathlib.Path(__file__).parent
    java_root = root / 'TMessagesProj/src/main/java/org/telegram'
    compiler = pathlib.Path(os.environ['JAVA_HOME']) / 'bin/javac'
    dest = output / 'integration'
    dest.mkdir()
    for source in (tests / 'round-host').rglob('*.java'):
        target = dest / source.relative_to(tests / 'round-host')
        target.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(source, target)
    shutil.copyfile(baseline_helper or java_root / 'ui/PurpleRoundRecording.java', dest / 'org/telegram/ui/PurpleRoundRecording.java')
    for name in ['PurpleRecordingDelivery.java', 'PurpleRecordingDockState.java']:
        shutil.copyfile(java_root / 'messenger/purple' / name, dest / 'org/telegram/messenger/purple' / name)
    def put(name, text):
        target = dest / name
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(text)
    put('org/telegram/messenger/purple/PurpleMediaTrace.java', 'package org.telegram.messenger.purple;public class PurpleMediaTrace{public enum Step{CHAT_HIDDEN,CHAT_VISIBLE}public static void event(int a,int g,Step s){}}')
    put('org/telegram/tgnet/TLRPC.java', 'package org.telegram.tgnet; public class TLRPC { public static class TL_document {} public static class Message {public int id,local_id;} }')
    put('org/telegram/tgnet/tl/TL_stories.java', 'package org.telegram.tgnet.tl; public class TL_stories { public static class StoryItem {} }')
    put('org/telegram/messenger/SendMessagesHelper.java', """package org.telegram.messenger;
import org.telegram.tgnet.*; import org.telegram.tgnet.tl.*;
public class SendMessagesHelper {
 public static int sends;
 public static SendMessageParams last;
 public static void prepareSendingVideo(Object... args) {
  sends++; last=new SendMessageParams(); last.peer=(Long)args[5];last.sendMessageChatArguments=(SendMessageChatArguments)args[19];last.scheduleDate=(Integer)args[14];
  TLRPC.Message msg=new TLRPC.Message();msg.id=msg.local_id=-sends;
  org.telegram.messenger.purple.PurpleRecordingDelivery.queued(1,last,msg);
 }
 public static class SendMessageParams {
  public TLRPC.TL_document document; public long peer, monoForumPeer, effect_id, payStars;
  public int scheduleDate; public String path; public MessageObject replyToMsg, replyToTopMsg;
  public SendMessageChatArguments sendMessageChatArguments;
  public MessageSuggestionParams suggestionParams; public TL_stories.StoryItem replyToStoryItem;
  public static SendMessageParams of(TLRPC.TL_document doc,Object v,String path,long peer,MessageObject reply,MessageObject top,Object a,Object b,Object c,Object d,boolean n,int date,int repeat,int ttl,Object e,Object f,boolean g) {
   SendMessageParams p=new SendMessageParams(); p.document=doc;p.path=path;p.peer=peer;p.replyToMsg=reply;p.replyToTopMsg=top;return p;
  }
 }
}""")
    enter = (java_root / 'ui/Components/ChatActivityEnterView.java').read_text()
    branch = enter[enter.index('MediaController.getInstance().cleanRecording(false);', enter.index('private void sendMessageInternal') if 'private void sendMessageInternal' in enter else 0):]
    start = branch.index('SendMessagesHelper.SendMessageParams params =')
    stop = branch.index('sendButton.setEffect(effectId = 0);', start)
    direct = branch[start:stop]
    hook = 'if (!org.telegram.messenger.purple.PurpleRecordingVoicePreview.apply(currentAccount, params)) return;'
    if hook in branch:
        assert branch.index(hook) > branch.index('applyStoryToSendMessageParams(params);')
        direct += hook
    voice = java_root / 'messenger/purple/PurpleRecordingVoicePreview.java'
    if voice.exists():
        shutil.copyfile(voice, dest / 'org/telegram/messenger/purple/PurpleRecordingVoicePreview.java')
    else:
        put('org/telegram/messenger/purple/PurpleRecordingVoicePreview.java', 'package org.telegram.messenger.purple; public class PurpleRecordingVoicePreview { public static void remember(Object... args) {} }')
    mc = (java_root / 'messenger/MediaController.java').read_text()
    resumed = mc.split('if (sendAfterDone == 1) {', 1)[1]
    resumed = resumed[:resumed.index('SendMessagesHelper.getInstance(recordingCurrentAccount).sendMessage(params);')]
    resumed = resumed[resumed.index('SendMessagesHelper.SendMessageParams params ='):]
    put('org/telegram/ui/VoicePreviewCases.java', """package org.telegram.ui;
import org.telegram.messenger.*; import org.telegram.messenger.purple.*;
import org.telegram.tgnet.*; import org.telegram.tgnet.tl.*;
public class VoicePreviewCases {
 int currentAccount=1; long dialog_id=100, effectId=17, payStars=2;
 boolean notify=true,voiceOnce=true; int scheduleDate=0;
 TLRPC.TL_document audioToSend=new TLRPC.TL_document(); String audioToSendPath="trimmed.ogg";
 MessageObject replyingMessageObject=new MessageObject(); ChatActivity parentFragment=new ChatActivity();
 SendMessagesHelper.SendMessageParams sent;
 MessageObject getThreadMessage(){return new MessageObject();}
 long getSendMonoForumPeerId(){return 99;}
 MessageSuggestionParams getSendMessageSuggestionParams(){return new MessageSuggestionParams();}
 void directSend(){""" + direct + """ sent=params; }
 void resumeSend(MessageObject recordReplyingMsg, MessageObject recordReplyingTopMsg, SendMessageChatArguments recordSendMessageChatArguments, TL_stories.StoryItem recordReplyingStory, MessageSuggestionParams recordMonoForumSuggestionParams) {
  TLRPC.TL_document recordingAudio=audioToSend; java.io.File file=new java.io.File(audioToSendPath);
  long recordDialogId=dialog_id,recordMonoForumPeerId=7,sendAfterDonePayStars=payStars;
  boolean sendAfterDoneNotify=notify,sendAfterDoneOnce=voiceOnce; int sendAfterDoneScheduleDate=scheduleDate;
 """ + resumed + """ sent=params;
 }
 static int checks;
 static void check(boolean value){checks++;if(!value)throw new AssertionError("voice check "+checks);}
 public static void main(String[] args) {
  VoicePreviewCases view=new VoicePreviewCases();
  MessageObject reply=new MessageObject(),top=new MessageObject();
  SendMessageChatArguments sender=new SendMessageChatArguments();
  TL_stories.StoryItem story=new TL_stories.StoryItem();
  MessageSuggestionParams suggestion=new MessageSuggestionParams();
  PurpleRecordingVoicePreview.remember(1,view.audioToSend,100L,reply,top,story,sender,7L,suggestion);
  view.directSend();
  check(view.sent.replyToMsg==reply);check(view.sent.replyToTopMsg==top);
  check(view.sent.sendMessageChatArguments==sender);check(view.sent.replyToStoryItem==story);
  check(view.sent.monoForumPeer==7);check(view.sent.suggestionParams==suggestion);
  check(view.sent.path.equals("trimmed.ogg"));check(view.sent.effect_id==17);check(view.sent.payStars==2);
  view.resumeSend(reply,top,sender,story,suggestion);
  check(view.sent.replyToMsg==reply);check(view.sent.replyToTopMsg==top);
  check(view.sent.sendMessageChatArguments==sender);check(view.sent.replyToStoryItem==story);
  check(view.sent.monoForumPeer==7);check(view.sent.suggestionParams==suggestion);
  view.sent=null;view.currentAccount=2;view.directSend();check(view.sent==null);
  System.out.println("VOICE_PREVIEW_CHECKS="+checks);
 }
}""")
    dock = (java_root / 'messenger/purple/PurpleRecordingDock.java').read_text()
    block = runpy.run_path(str(tests / 'lifetime.py'))['block']
    runpy.run_path(str(tests / 'preview_surface.py'))['run'](java_root, output / 'preview-surface', block)
    native_update = block(enter, '    protected void updateRecordInterface(int recordState, boolean animated)')
    canceled_guard = block(native_update, 'if (recordIsCanceled && recordState == RECORD_STATE_PREPARING)')
    inactive_guard = block(native_update, 'if (recordInterfaceState == 0)')
    import re
    pause_limit = re.search(r'float hidePause = hidePauseT.set\((.*?)\);', enter, re.S)[1]
    put('RoundComposerCases.java', """import java.util.ArrayList;
public final class RoundComposerCases {
    static final int RECORD_STATE_ENTER=0, RECORD_STATE_PREPARING=1, RECORD_STATE_CANCEL=2, VISIBLE=0;
    boolean voiceOnce=true, isInVideoMode=true, recordingAudioVideo=true, calledRecordRunnable;
    boolean sendButtonVisible=true, recordIsCanceled;
    int recordInterfaceState=1, lastRecordState;
    long millisecondsRecorded, pausePreviewPendingUntil;
    float snap;
    int prepares, entrances, checks;
    Object audioToSend;
    VideoEditedInfo videoToSendMessageObject;
    String audioToSendPath;
    boolean animatedPreview;
    final Slide slideText=new Slide();
    final Circle recordCircle=new Circle();
    final Controls controlsView=new Controls();
    final Timeline videoTimelineView=new Timeline();
    final Timer recordTimerView=new Timer();
    static final class Bitmap {}
    static final class VideoEditedInfo { long estimatedDuration=89_305; }
    static final class Slide { float cancel; void setCancelToProgress(float v){cancel=v;} }
    static final class Circle {
        float controlsScale;
        void resetLockTranslation(boolean lock){controlsScale=0;}
        void setControlsScale(float v){controlsScale=v;}
    }
    static final class Controls {
        int visibility;
        float alpha=1;
        final Period periodDrawable=new Period();
        void setVisibility(int v){visibility=v;}
        void setAlpha(float v){alpha=v;}
    }
    static final class Period {
        boolean once;
        void setValue(int value,boolean v,boolean animated){once=v;}
    }
    static final class Timeline {
        String path;
        int visibility=8;
        void setVideoPath(String p){path=p;}
        void setKeyframes(ArrayList<Bitmap> f){}
        void setVisibility(int v){visibility=v;}
        void setMinProgressDiff(float diff){}
    }
    static final class Timer { long purpleRoundLimitMs=300_000; }
    void isRecordingStateChanged(){}
    void checkSendButton(boolean v){}
    void createRecordCircle(){}
    void createRecordPanel(){}
    void setSnapAnimationProgress(float v){snap=v;}
    void updateRecordInterface(int recordState,boolean animated) {
        if (recordState==RECORD_STATE_ENTER) {
            entrances++;recordInterfaceState=1;recordIsCanceled=false;voiceOnce=false;
            return;
        }
""" + canceled_guard + "\n" + inactive_guard + """
        recordInterfaceState=0;
        if (recordState==RECORD_STATE_PREPARING) {
            prepares++;animatedPreview=animated;
        } else {
            recordIsCanceled=true;controlsView.visibility=8;controlsView.alpha=0;
            sendButtonVisible=false;
        }
    }
""" + "\n".join(block(enter, signature) for signature in [
        '    private void showRoundPreview(', '    public void purpleRestoreRoundUi(', '    public void purpleReleaseRecordUi()'
    ]) + """
    boolean hidePause(){return """ + pause_limit + """;}
    void check(boolean value,String what){checks++;if(!value)throw new AssertionError(what);}
    void test() {
        purpleReleaseRecordUi();
        check(recordIsCanceled && !recordingAudioVideo,"compact release reaches canceled composer");
        var preview=new Object[]{7,new VideoEditedInfo(),"retained.mp4",new ArrayList<Bitmap>()};
        purpleRestoreRoundUi(preview);
        check(prepares==1 && entrances==0 && !animatedPreview && !recordIsCanceled,"restores prepared UI directly");
        check(!recordingAudioVideo && millisecondsRecorded==89_305,"preserves paused take duration");
        check("retained.mp4".equals(videoTimelineView.path) && videoTimelineView.visibility==VISIBLE,"shows retained timeline");
        check(controlsView.visibility==VISIBLE && controlsView.alpha==1 && recordCircle.controlsScale==1,"shows native controls");
        check(sendButtonVisible && calledRecordRunnable && snap==1,"restores locked actions");
        check(voiceOnce && controlsView.periodDrawable.once,"retains view-once");
        check(!hidePause(),"keeps Resume visible after a minute below the configured cap");
        millisecondsRecorded=299_001;
        check(hidePause(),"hides Resume at the take's duration limit");
        purpleRestoreRoundUi(null);
        check(recordingAudioVideo && entrances==1 && prepares==1 && !recordIsCanceled,"restores active UI without replaying preview");
        check(sendButtonVisible && slideText.cancel==1 && voiceOnce,"restores active locked controls");
        System.out.println("ROUND_COMPOSER_RESTORE_CHECKS="+checks);
    }
    public static void main(String[] args){new RoundComposerCases().test();}
}""")
    dock_stub = dest / 'org/telegram/messenger/purple/PurpleRecordingDock.java'
    stub = dock_stub.read_text().replace('package org.telegram.messenger.purple;',
            'package org.telegram.messenger.purple; import org.telegram.messenger.*;')
    dock_stub.write_text(stub.rstrip().removesuffix('}') + """
 public static int voiceOpens;
 public static class ApplicationLoader {
  public static final ApplicationLoader applicationContext=new ApplicationLoader();
  public void startActivity(Object intent){voiceOpens++;}
 }
 private static Object openIntent(){return new Object();}
 public static Host owner;
 private static Host host(int guid){return guid==state.guid?owner:null;}
""" + '\n'.join(block(dock, name) for name in ['public interface Host', 'public static void open(', 'public static boolean shown()']) + '}')
    put('android/view/View.java', 'package android.view;public class View {public static final int VISIBLE=0,INVISIBLE=4;}')
    sources = sorted(dest.rglob('*.java'))
    subprocess.run([str(compiler), '-d', str(dest / 'classes'), *map(str, sources)], check=True)
    for klass, args in [('RoundComposerCases', []), ('org.telegram.ui.RoundDockOpenCases', []), ('org.telegram.ui.LongRoundReviewCases', []), ('org.telegram.ui.RoundReviewCases', ['backdrop']), ('org.telegram.ui.RoundReviewCases', ['destroy']), ('org.telegram.ui.RoundReviewCases', ['paid']), ('org.telegram.ui.VoicePreviewCases', []), ('org.telegram.ui.PaymentCancelCases', []), ('org.telegram.ui.PaymentNextCaptureCases', []), ('org.telegram.ui.CompletionBoundaryCases', [])]:
        subprocess.run([str(compiler.with_name('java')), '-cp', str(dest / 'classes'), klass, *args], check=True)
    mc = (java_root / 'messenger/MediaController.java').read_text()
    assert 'PurpleRecordingVoicePreview.remember(recordingCurrentAccount, recordingAudio,' in mc
    assert mc.count('params.sendMessageChatArguments = recordSendMessageChatArguments;') == 2
    camera = (java_root / 'ui/Components/InstantCameraView2.java').read_text()
    assert 'PurpleRecordingDock.beginRoundFinish(currentAccount, recordingGuid)' in camera
    for method in ['public void cancel(boolean byGesture) {', 'public void destroy(boolean async) {']:
        assert camera.split(method, 1)[1].lstrip().startswith('if (org.telegram.messenger.purple.PurpleRecordingDock.roundFinalizing(currentAccount, recordingGuid)) return;')
    strip = (java_root / 'ui/PurpleRecordingStripView.java').read_text()
    assert strip.count('v -> open()') == 3 and strip.count('this::open') == 2
    assert 'PurpleRecordingDock.open(generation);' in strip
    assert 'setOnLongClickListener(v -> { PurpleRecordingDock.preview(generation); return true; });' in strip
    hooks = (java_root / 'ui/PurpleChatHooks.java').read_text()
    assert 'public void roundOpen() { roundRecording.open(); }' in hooks
    assert 'public boolean roundDocked() { return roundRecording.docked(); }' in hooks
    chooser = dock.split('public static void chooseTarget(long generation) {', 1)[1]
    assert chooser.index('startActivity(openIntent());') < chooser.index('LaunchActivity.getLastFragment()')
    foreground = dock.split('public static void foreground() {', 1)[1].split('private static void paidSend', 1)[0]
    assert foreground.index('ApplicationLoader.mainInterfacePaused') < foreground.index('chooseTarget(generation)')
    assert 'if (valid(generation)) chooseTarget(generation);' in foreground
    assert 'foregroundTarget = -1;' in dock.split('private static void clear() {',1)[1]
    sending = (java_root / 'messenger/SendMessagesHelper.java').read_text()
    assert sending.index('PurpleRecordingDelivery.queued(currentAccount, sendMessageParams, newMsg);') > sending.index('MessagesStorage.getInstance(currentAccount).putMessages(arr, false, true, false, 0, mode, threadMessageId);')
    assert 'PurpleRecordingDelivery.allowed(arguments)' in (java_root / 'messenger/purple/PurpleRecordingSendAs.java').read_text()
    assert 'roundErrorReason(currentAccount, recordingGuid)' in (java_root / 'ui/Components/InstantCameraView2.java').read_text()
    assert 'PurpleRecordingSnapshotHandoff.stop(now, key, reason, target,' in (java_root / 'messenger/purple/PurpleRecordingRegistry.java').read_text()
    print('RECORDING_INTEGRATION_PINS=16')
    runpy.run_path(str(tests / 'retry_identity.py'))['run'](root, output / 'retry-identity')
    runpy.run_path(str(tests / 'ordinary_snapshot.py'))['run'](root, output / 'ordinary-snapshot')
