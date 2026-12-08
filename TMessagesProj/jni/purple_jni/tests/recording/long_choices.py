"""Run the production long-round send coordinator with controlled media and UI ports."""
import os
import pathlib
import subprocess


def run(root, output):
    output.mkdir(parents=True, exist_ok=False)
    prod = root / 'TMessagesProj/src/main/java'

    def put(name, content):
        path = output / (name.replace('.', '/') + '.java')
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(content)

    for name in ['ui.PurpleLongRoundSend', 'messenger.purple.PurpleLongRoundQueue',
                 'messenger.purple.PurpleLongRoundPlan', 'messenger.purple.PurpleLongRoundSelection']:
        name = 'org.telegram.' + name
        put(name, (prod / (name.replace('.', '/') + '.java')).read_text())

    put('android.R', 'package android; public class R {public static class id{public static final int content=1;}}')
    put('android.os.SystemClock', 'package android.os; public class SystemClock {public static long elapsedRealtime(){return 0;}}')
    put('android.widget.FrameLayout', 'package android.widget; public class FrameLayout {}')
    put('android.widget.Toast', '''package android.widget;
        public class Toast {public static final int LENGTH_LONG=1;
        public static Toast makeText(Object context,CharSequence message,int duration){return new Toast();}
        public void show(){}}''')
    put('android.app.Activity', '''package android.app; import android.widget.FrameLayout;
        public class Activity {public boolean isFinishing(){return false;}
        public FrameLayout findViewById(int id){return new FrameLayout();}}''')
    put('org.telegram.ui.ActionBar.BaseFragment', '''package org.telegram.ui.ActionBar;
        public class BaseFragment {public android.app.Activity getParentActivity(){return new android.app.Activity();}
        public Theme.ResourcesProvider getResourceProvider(){return null;}}''')
    put('org.telegram.ui.ActionBar.Theme', 'package org.telegram.ui.ActionBar; public class Theme {public interface ResourcesProvider{}}')
    put('org.telegram.ui.LaunchActivity', '''package org.telegram.ui; import org.telegram.ui.ActionBar.BaseFragment;
        public class LaunchActivity {public static BaseFragment top;
        public static BaseFragment getSafeLastFragment(){return top;}}''')
    put('org.telegram.ui.Components.Bulletin', '''package org.telegram.ui.Components;
        public class Bulletin {
          public static UndoButton cancel;
          public static Bulletin make(Object host,ProgressLayout layout,int timeout){return new Bulletin();}
          public Bulletin show(){return this;}public void hide(){}
          public static class ProgressLayout {
            public final Text textView=new Text();
            public ProgressLayout(Object context,Object provider){}
            public void setButton(UndoButton button){cancel=button;}
            public void setProgress(float progress){}
          }
          public static class Text{public void setText(CharSequence text){}}
          public static class UndoButton {
            public Runnable action;
            public UndoButton(Object context,boolean text,Object provider){}
            public UndoButton setText(CharSequence text){return this;}
            public UndoButton setUndoAction(Runnable action){this.action=action;return this;}
          }
        }''')
    put('org.telegram.ui.Components.BulletinFactory', '''package org.telegram.ui.Components;
        public class BulletinFactory {
          public static CharSequence error;
          public static BulletinFactory of(Object host){return new BulletinFactory();}
          public Bulletin createErrorBulletin(CharSequence notice){error=notice;return new Bulletin();}
        }''')
    put('org.telegram.ui.Components.AlertsCreator', '''package org.telegram.ui.Components;
        import java.util.function.Consumer;
        public class AlertsCreator {
          public static Consumer<Long> approval;
          public static int count,account,requests;
          public static long peer,prepaid;
          public static void ensurePaidMessageConfirmation(int a,long d,int n,Consumer<Long> f,long stars){
            requests++;account=a;peer=d;count=n;approval=f;prepaid=stars;
          }
        }''')
    put('org.telegram.messenger.R', '''package org.telegram.messenger; public class R {
        public static class string {
          public static final int PurpleLongRoundPreparing=1,Cancel=2,PurpleLongRoundProgress=3,
          PurpleLongRoundPrepareFailed=4,PurpleLongRoundSelectionInvalid=5,PurpleLongRoundFailed=6;
        }
      }''')
    put('org.telegram.messenger.LocaleController', '''package org.telegram.messenger; import java.util.Arrays;
        public class LocaleController {public static String getString(int resource){return Integer.toString(resource);}
        public static String formatString(int id,Object... args){return id+Arrays.toString(args);}}''')
    put('org.telegram.messenger.AndroidUtilities', '''package org.telegram.messenger;
        import java.util.concurrent.LinkedBlockingQueue;
        public class AndroidUtilities {
          public static final LinkedBlockingQueue<Runnable> main=new LinkedBlockingQueue<>();
          public static void runOnUIThread(Runnable task){main.add(task);}
          public static void runOnUIThread(Runnable task,long delay){}
          public static void cancelRunOnUIThread(Runnable task){}
        }''')
    put('org.telegram.messenger.ApplicationLoader', '''package org.telegram.messenger;
        public class ApplicationLoader {public static final Object applicationContext=new Object();}''')
    put('org.telegram.messenger.SendMessageChatArguments', '''package org.telegram.messenger;
        public class SendMessageChatArguments {
          public final long sendAs;
          public SendMessageChatArguments(long sendAs){this.sendAs=sendAs;}
        }''')
    put('org.telegram.messenger.FileLoader', '''package org.telegram.messenger; import java.io.File;
        public class FileLoader {public static final int MEDIA_DIR_DOCUMENT=1;
        public static File getDirectory(int id){return new File(".");}}''')
    put('org.telegram.messenger.UserConfig', '''package org.telegram.messenger;
        public class UserConfig{public static UserConfig getInstance(int a){return new UserConfig();}
        public long getClientUserId(){return 17;}}''')
    put('org.telegram.messenger.AccountInstance', '''package org.telegram.messenger;
        public class AccountInstance{public static AccountInstance getInstance(int a){return new AccountInstance();}}''')
    put('org.telegram.tgnet.TLRPC', 'package org.telegram.tgnet; public class TLRPC{public static class Message{}}')
    put('org.telegram.messenger.MessageObject', '''package org.telegram.messenger; import org.telegram.tgnet.TLRPC;
        public class MessageObject{ public MessageObject(int account,TLRPC.Message m,boolean a,boolean b){} }''')
    put('org.telegram.messenger.MessagesStorage', '''package org.telegram.messenger; import org.telegram.tgnet.TLRPC;
        public class MessagesStorage {public static MessagesStorage getInstance(int a){return new MessagesStorage();}
        public TLRPC.Message getMessage(long peer,long id){return new TLRPC.Message();}}''')
    put('org.telegram.messenger.SendMessagesHelper', '''package org.telegram.messenger;
        public class SendMessagesHelper {public static void prepareSendingVideo(Object... args){}}''')
    put('org.telegram.messenger.purple.PurpleRecordingEntry', '''package org.telegram.messenger.purple;
        public class PurpleRecordingEntry {
          public boolean round(){return true;}
          public int account=4;
          public long durationMs=180000,userId=17;
          public String id="source",media="fixture.mp4";
          public boolean once;
        }''')
    put('org.telegram.messenger.purple.PurpleRecordingSend', '''package org.telegram.messenger.purple;
        public class PurpleRecordingSend {public interface Done{void done(boolean sent);}}''')
    put('org.telegram.messenger.purple.PurpleRecordingSendAs', '''package org.telegram.messenger.purple;
        import org.telegram.messenger.SendMessageChatArguments;
        public class PurpleRecordingSendAs {
          public static boolean valid=true;
          public static boolean sameUser(int a,long u){return valid&&a==4&&u==17;}
          public static SendMessageChatArguments freeze(int a,long u,long d,SendMessageChatArguments args){
            return copyFrozen(a,u,d,args);
          }
          public static SendMessageChatArguments copyFrozen(int a,long u,long d,SendMessageChatArguments args){
            return sameUser(a,u)&&d==-32?new SendMessageChatArguments(args==null?0:args.sendAs):null;
          }
        }''')
    put('org.telegram.messenger.purple.PurpleRecordingDelivery', '''package org.telegram.messenger.purple;
        import org.telegram.messenger.SendMessageChatArguments;
        public class PurpleRecordingDelivery {
          public static Runnable acknowledge;
          public static int enqueues;
          public static void sendRetained(String id,int account,long user,long peer,SendMessageChatArguments args,
                  Runnable prepare,Runnable queued,Runnable failed){
            if(acknowledge!=null||account!=4||user!=17||peer!=-32||args==null)throw new AssertionError("delivery identity");
            enqueues++;acknowledge=queued;prepare.run();
          }
          public static void ack(){Runnable next=acknowledge;acknowledge=null;next.run();}
          public static void revoke(String id){acknowledge=null;}
        }''')
    put('org.telegram.messenger.purple.PurpleLongRoundDiagnostics', '''package org.telegram.messenger.purple;
        public class PurpleLongRoundDiagnostics {
          public static void timing(String stage,int part,long start){}
          public static void failure(String stage,int part,Exception e){}
        }''')
    put('org.telegram.messenger.purple.PurpleLongRoundMedia', '''package org.telegram.messenger.purple;
        import java.io.*;import java.util.concurrent.*;import java.util.concurrent.atomic.*;
        import java.util.function.*;
        public class PurpleLongRoundMedia {
          public static final Semaphore permits=new Semaphore(0), discarded=new Semaphore(0);
          public static int failure=-1;
          public static class Output {
            public final File file;
            Output(int part){file=new File("part-"+part);}
            public Object info(){return null;}
          }
          public static class Work {
            public final AtomicBoolean cancelled=new AtomicBoolean();
            public void discard(){discarded.release();}
            public void handed(File file){}
          }
          public static void prepare(File source,File dir,boolean circles,long a,long b,Work work,
                  IntConsumer planned,Consumer<Output> ready) throws Exception {
            planned.accept(circles?3:1);
            for(int i=0;i<(circles?3:1);++i){
              if(!permits.tryAcquire(3,TimeUnit.SECONDS))throw new AssertionError("fixture forgot to release worker");
              if(work.cancelled.get()||i==failure)throw new IOException();
              ready.accept(new Output(i));
            }
          }
        }''')

    put('org.telegram.ui.LongSendCases', '''package org.telegram.ui;
        import java.util.*;
        import java.util.concurrent.*;
        import org.telegram.messenger.*;
        import org.telegram.messenger.purple.*;
        import org.telegram.ui.ActionBar.BaseFragment;
        import org.telegram.ui.Components.*;
        public class LongSendCases {
          static int checks,finished;
          static final ArrayList<String> sent=new ArrayList<>();
          static final Set<SendMessageChatArguments> identities=new HashSet<>();
          static final PurpleRecordingEntry entry=new PurpleRecordingEntry();
          static final SendMessageChatArguments original=new SendMessageChatArguments(84);
          static void check(boolean ok,String name){checks++;if(!ok)throw new AssertionError(name);}
          static void tick()throws Exception{
            Runnable task=AndroidUtilities.main.poll(3,TimeUnit.SECONDS);
            if(task==null)throw new AssertionError("expected worker callback");
            task.run();
          }
          static void prepare()throws Exception{PurpleLongRoundMedia.permits.release();tick();}
          static void cleanup()throws Exception{
            if(!PurpleLongRoundMedia.discarded.tryAcquire(3,TimeUnit.SECONDS))throw new AssertionError("cleanup not scheduled");
          }
          static void start(){
            BaseFragment host=new BaseFragment();
            LaunchActivity.top=host;
            PurpleLongRoundSend.start(host,entry,4,17,-32,original,(output,args,stars)->{
              check(args!=original&&args.sendAs==84&&stars==9,"frozen send identity and per-part Stars");
              check(identities.add(args),"distinct arguments bind each delivery");
              sent.add(output.file.getName());
            },()->finished++,-1,-1,0);
          }
          public static void main(String[] args)throws Exception{
            start();
            tick();
            check(AlertsCreator.requests==1&&AlertsCreator.count==3&&AlertsCreator.account==4
              &&AlertsCreator.peer==-32&&AlertsCreator.prepaid==0,"one stock approval covers all parts");
            check(Bulletin.cancel!=null&&PurpleLongRoundSend.canCancel(entry.id),"non-modal cancel available");
            prepare();
            check(sent.isEmpty(),"first copy waits for paid approval");
            LaunchActivity.top=new BaseFragment();
            AlertsCreator.approval.accept(9L);
            check(sent.equals(List.of("part-0")),"first part sends while later copies are unprepared");
            prepare();
            prepare();
            check(sent.size()==1,"ready parts wait for prior local acknowledgement");
            AlertsCreator.approval.accept(9L);
            check(sent.size()==1,"duplicate approval cannot enqueue twice");
            PurpleRecordingDelivery.ack();
            check(sent.equals(List.of("part-0","part-1")),"part 2 queues after part 1");
            PurpleRecordingDelivery.ack();
            check(sent.equals(List.of("part-0","part-1","part-2")),"part 3 queues after part 2");
            PurpleRecordingDelivery.ack();
            cleanup();
            check(finished==1&&!PurpleLongRoundSend.canCancel(entry.id),"completion after final acknowledgement");

            sent.clear();
            start();
            tick();
            AlertsCreator.approval.accept(9L);
            prepare();
            PurpleRecordingDelivery.ack();
            prepare();
            Runnable late=PurpleRecordingDelivery.acknowledge;
            Bulletin.cancel.action.run();
            prepare();
            cleanup();
            late.run();
            check(sent.equals(List.of("part-0","part-1"))&&finished==1,"cancellation stops pending continuation");
            check("6[1]".contentEquals(BulletinFactory.error),"cancel after attempt reports partial queue");

            sent.clear();
            start();
            tick();
            var old=AlertsCreator.approval;
            start();
            prepare();
            cleanup();
            tick();
            old.accept(9L);
            check(sent.isEmpty(),"stale cancelled approval cannot send replacement");
            AlertsCreator.approval.accept(9L);
            prepare();
            check(sent.equals(List.of("part-0")),"replacement approval only starts its own request");
            PurpleRecordingDelivery.ack();
            PurpleLongRoundMedia.failure=1;
            prepare();
            cleanup();
            check("6[1]".contentEquals(BulletinFactory.error)&&finished==1,"pipeline failure preserves partial warning");

            sent.clear();
            PurpleLongRoundMedia.failure=-1;
            start();
            tick();
            AlertsCreator.approval.accept(9L);
            PurpleRecordingSendAs.valid=false;
            prepare();
            check(sent.isEmpty()&&!PurpleLongRoundSend.canCancel(entry.id),"identity change blocks an enqueue");
            PurpleLongRoundMedia.permits.release(2);
            tick();
            cleanup();
            System.out.println("LONG_ROUND_CHOICE_CHECKS="+checks);
          }
        }''')

    javac = pathlib.Path(os.environ['JAVA_HOME']) / 'bin/javac'
    classes = output / 'classes'
    subprocess.run([str(javac), '-d', str(classes), *map(str, output.rglob('*.java'))], check=True)
    subprocess.run([str(javac.with_name('java')), '-cp', str(classes), 'org.telegram.ui.LongSendCases'], check=True)
