"""Run production long-output preparation with FFmpeg codec and inert Android/queue ports."""
import pathlib, os, subprocess, json

def run(root, output):
    output.mkdir(parents=True, exist_ok=False)
    java = root / 'TMessagesProj/src/main/java/org/telegram'
    def put(name, text):
        p = output / name
        p.parent.mkdir(parents=True, exist_ok=True)
        p.write_text(text)
    for name in ['PurpleLongRoundPlan', 'PurpleLongRoundSelection', 'PurpleLongRoundMedia', 'PurpleLongRoundCopy', 'PurpleLongRoundQueue', 'PurpleLongRoundAudioInput', 'PurpleRecordingFiles']:
        put('org/telegram/messenger/purple/' + name + '.java', (java / ('messenger/purple/' + name + '.java')).read_text())
    for diagnostic in ['PurpleLongRoundDiagnostics','PurpleDiagLogStore']:
        put('org/telegram/messenger/purple/'+diagnostic+'.java', (root/'TMessagesProj/src/main/java/org/telegram/messenger/purple'/(diagnostic+'.java')).read_text())
    put('org/telegram/messenger/purple/PurpleDiagLog.java','package org.telegram.messenger.purple;public class PurpleDiagLog{public static PurpleDiagLogStore.Field reason(String s){return PurpleDiagLogStore.reason(s);}public static PurpleDiagLogStore.Field code(String k,String v){return PurpleDiagLogStore.code(k,v);}public static PurpleDiagLogStore.Field count(String k,int v){return PurpleDiagLogStore.count(k,v);}public static PurpleDiagLogStore.Field flag(String k,boolean v){return PurpleDiagLogStore.flag(k,v);}public static void event(String a,String b,PurpleDiagLogStore.Field...c){}}')
    put('org/telegram/messenger/purple/PurpleMediaTrace.java', 'package org.telegram.messenger.purple;public class PurpleMediaTrace{public enum Step{RESUME_REQUEST,PAUSE_REQUEST,STOP_REQUEST,DEADLINE,FAILURE,AUDIO_INPUT_EOS,AUDIO_OUTPUT_EOS,VIDEO_INPUT_EOS,VIDEO_OUTPUT_EOS,MUXER_COMPLETE,DRAIN_RETURNED,ENCODER_RELEASE_RETURNED,FLIP_FIRST_FRAME,SPLIT_CANCELLED,SPLIT_CLEANUP,SPLIT_CREATED}public static class Take{public void event(Step s){}public void event(Step s,boolean b){}}public static Take begin(int a,int g,String b,long c){return new Take();}public static Take operation(String b){return new Take();}public static Take enter(Take t){return null;}public static void leave(Take t){}public static void decorate(java.util.ArrayList<PurpleDiagLogStore.Field> f){}}')
    put('android/os/SystemClock.java', 'package android.os; public class SystemClock {public static long elapsedRealtime(){return System.nanoTime()/1000000;}}')
    put('org/telegram/messenger/VideoEditedInfo.java', '''package org.telegram.messenger;
      public class VideoEditedInfo {public long startTime,endTime,estimatedSize,estimatedDuration;public boolean roundVideo,muted;
       public int resultWidth,originalWidth,resultHeight,originalHeight,rotationValue,framerate;public String originalPath;
       public boolean needConvert(){return true;}}''')
    put('org/telegram/messenger/MediaController.java', '''package org.telegram.messenger;
      public class MediaController {public interface VideoConvertorListener{boolean checkConversionCanceled();void didWriteData(long size,float progress);}}''')
    put('android/media/MediaFormat.java', '''package android.media; import java.util.*;
      public class MediaFormat {public static final String KEY_MIME="mime",KEY_DURATION="duration";Map<String,Object> m=new HashMap<>();String source;int track;
       public String getString(String k){return (String)m.get(k);}public long getLong(String k){return (Long)m.get(k);}public boolean containsKey(String k){return m.containsKey(k);}}''')
    put('android/media/MediaCodec.java', """package android.media; public class MediaCodec {
       public static final int BUFFER_FLAG_END_OF_STREAM=4,BUFFER_FLAG_KEY_FRAME=1;
       public static class BufferInfo {public int size,flags;public long time;public void set(int o,int s,long t,int f){size=s;time=t;flags=f;}}
      }""")
    put('android/media/Probe.java', '''package android.media; import java.util.*;
      public class Probe {public static String exec(String... args)throws Exception{Process p=new ProcessBuilder(args).redirectError(ProcessBuilder.Redirect.INHERIT).start();String s=new String(p.getInputStream().readAllBytes());if(p.waitFor()!=0)throw new Exception("media tool failed");return s.trim();}
       static Map<String,String> facts(String path,String stream)throws Exception{Map<String,String> m=new HashMap<>();String s=exec("ffprobe","-v","error","-select_streams",stream,"-show_entries","stream=width,height,duration,codec_name","-of","default=noprint_wrappers=1",path);for(String l:s.split("\\n")){String[] pair=l.split("=",2);if(pair.length==2)m.put(pair[0],pair[1]);}return m;}
       static long micros(String seconds){return (long)Math.ceil(Double.parseDouble(seconds)*1000000);}}
    ''')
    put('android/media/MediaMetadataRetriever.java', '''package android.media; import java.util.*;
      public class MediaMetadataRetriever {public static final int METADATA_KEY_DURATION=1,METADATA_KEY_VIDEO_WIDTH=2,METADATA_KEY_VIDEO_HEIGHT=3,METADATA_KEY_VIDEO_ROTATION=4;Map<String,String> facts;String path;
       public void setDataSource(String path)throws Exception{this.path=path;facts=Probe.facts(path,"v:0");}
       public String extractMetadata(int key){try{if(key==1)return Long.toString((Probe.micros(Probe.exec("ffprobe","-v","error","-show_entries","format=duration","-of","default=noprint_wrappers=1:nokey=1",path))+999)/1000);if(key==2)return facts.get("width");if(key==3)return facts.get("height");return "0";}catch(Exception e){throw new RuntimeException(e);}}
       public void release(){}}
    ''')
    put('android/media/MediaExtractor.java', r'''package android.media; import java.nio.*;import java.util.*;
      public class MediaExtractor {
       public static final int SEEK_TO_PREVIOUS_SYNC=0,SAMPLE_FLAG_SYNC=1;
       String path;int track,pos;List<String> packets;
       public void setDataSource(String path){this.path=path;}
       public int getTrackCount(){try{return Probe.facts(path,"a:0").isEmpty()?1:2;}catch(Exception e){throw new RuntimeException(e);}}
       public MediaFormat getTrackFormat(int i){try{Map<String,String> f=Probe.facts(path,i==0?"v:0":"a:0");MediaFormat m=new MediaFormat();m.source=path;m.track=i;m.m.put("mime",i==0?"video/avc":"audio/mp4a-latm");m.m.put("duration",Probe.micros(f.get("duration")));return m;}catch(Exception e){throw new RuntimeException(e);}}
       public void selectTrack(int track){this.track=track;try{String all=Probe.exec("ffprobe","-v","error","-select_streams",track==0?"v:0":"a:0","-show_packets","-show_entries","packet=pts_time,flags","-of","csv=p=0",path);packets=new ArrayList<>();for(String l:all.split("\n")){if(l.contains(",")&&!l.startsWith("-")&&!l.startsWith("Skip"))packets.add(l);}pos=0;}catch(Exception e){throw new RuntimeException(e);}}
       public void unselectTrack(int i){packets=null;}
       public void seekTo(long time,int mode){pos=0;for(int i=0;i<packets.size()&&at(i)<=time;i++){if(sync(i))pos=i;}}
       private long at(int i){return Probe.micros(packets.get(i).split(",")[0]);}
       private boolean sync(int i){return packets.get(i).contains("K");}
       public long getSampleTime(){return pos>=packets.size()?-1:at(pos);}
       public int getSampleFlags(){return sync(pos)?1:0;}
       public int readSampleData(ByteBuffer b,int off){b.putLong(off,getSampleTime());b.putInt(off+8,track);return 12;}
       public boolean advance(){return ++pos<packets.size();}public void release(){}
      }''')
    put('android/media/MediaMuxer.java', '''package android.media;
      import java.io.*;import java.nio.*;import java.util.*;
      public class MediaMuxer {
       public static boolean disabled=true;
       public static int copies;
       public static class OutputFormat{public static final int MUXER_OUTPUT_MPEG_4=0;}
       static class Track {MediaFormat format;long first=-1,last=-1,offset,end=-1;Track(MediaFormat f){format=f;}}
       final String path;final List<Track> tracks=new ArrayList<>();
       public MediaMuxer(String path,int format)throws IOException{this.path=path;if(disabled)throw new IOException("inert remux");}
       public void setOrientationHint(int rotation){}
       public int addTrack(MediaFormat format){tracks.add(new Track(format));return tracks.size()-1;}
       public void start(){}
       public void writeSampleData(int index,ByteBuffer data,MediaCodec.BufferInfo info){
         Track track=tracks.get(index);
         if(info.flags==MediaCodec.BUFFER_FLAG_END_OF_STREAM){
           if(info.size!=0||info.time<=track.last)throw new AssertionError("explicit packet end");
           track.end=info.time;return;
         }
         long pts=data.getLong(0);int sourceTrack=data.getInt(8);
         if(sourceTrack!=track.format.track||info.size!=12||info.time<=track.last)throw new AssertionError("packet transfer");
         if(track.first<0){track.first=pts;track.offset=pts-info.time;
           if(index==0&&info.flags!=MediaCodec.BUFFER_FLAG_KEY_FRAME)throw new AssertionError("opening video sync");
           if(index==1&&info.time>22000)throw new AssertionError("at most one AAC packet before audio starts");}
         if(pts-info.time!=track.offset)throw new AssertionError("inconsistent timestamp origin");
         track.last=info.time;
       }
       public void stop(){try{
         Track video=tracks.get(0);
         if(video.end<=video.last)throw new AssertionError("video range");
         for(Track track:tracks)if(track.offset!=video.offset||track.first<video.offset||track.end<=track.last)
           throw new AssertionError("common timeline");
         List<String> args=new ArrayList<>(List.of("ffmpeg","-v","error","-y"));
         args.addAll(List.of("-ss",seconds(video.offset),"-i",video.format.source,"-map","0:v:0"));
         if(tracks.size()>1){
           Track audio=tracks.get(1);
           args.addAll(8,List.of("-ss",seconds(audio.first),"-itsoffset",seconds(audio.first-audio.offset),"-i",audio.format.source));
           args.addAll(List.of("-map","1:a:0"));
         }
         args.addAll(List.of("-t",seconds(video.end),"-c","copy",path));
         Probe.exec(args.toArray(new String[0]));copies++;
       }catch(Exception e){throw new RuntimeException(e);}}
       static String seconds(long us){return String.format(java.util.Locale.ROOT,"%.6f",us/1000000.0);}
       public void release(){}
      }''')
    put('org/telegram/messenger/video/AudioRecoder.java', 'package org.telegram.messenger.video; public class AudioRecoder {public AudioRecoder(java.util.ArrayList<org.telegram.messenger.video.audio_input.AudioInput> inputs,long duration){}}')
    for name in ['AudioInput', 'BlankAudioInput']:
        put('org/telegram/messenger/video/audio_input/' + name + '.java', (java/('messenger/video/audio_input/'+name+'.java')).read_text())
    put('org/telegram/messenger/video/AudioConversions.java', '''package org.telegram.messenger.video;
      public class AudioConversions {public static int usToShorts(long us,int rate,int channels){return (int)(us*rate*channels/1000000);}public static long bytesToUs(int size,int rate,int channels){return size*1000000L/(rate*channels*2);}}''')
    put('org/telegram/messenger/video/AudioBufferConverter.java', '''package org.telegram.messenger.video; import java.nio.*;
      public class AudioBufferConverter {public ShortBuffer convert(ShortBuffer b,int a,int c,int d,int e){ShortBuffer out=ShortBuffer.allocate(b.remaining());out.put(b).flip();return out;}}''')
    put('org/telegram/messenger/video/AudioDecoder.java', '''package org.telegram.messenger.video; import java.nio.*; import java.io.*;
      public class AudioDecoder {public static int released;int index;long start,end;
       public AudioDecoder(String p,int t)throws IOException{}public void setStartTimeUs(long v){start=v;}public void setEndTimeUs(long v){end=v;}
       public int getSampleRate(){return 1000;}public int getChannelCount(){return 1;}public int getBitrateRate(){return 16000;}public void start(){}public void release(){released++;}
       public DecodedBufferData decode(){DecodedBufferData d=new DecodedBufferData();if(index==3)return d;d.index=index;d.presentationTimeUs=index*10000;d.size=20;d.byteBuffer=ByteBuffer.allocate(20);for(int i=0;i<10;i++)d.byteBuffer.putShort((short)(index*10+i));d.byteBuffer.flip();index++;return d;}
       public void releaseOutputBuffer(int i){}public static class DecodedBufferData{public int index=-1,size,flags;public long presentationTimeUs;public ByteBuffer byteBuffer;}}
    ''')
    put('org/telegram/messenger/video/MediaCodecVideoConvertor.java', '''package org.telegram.messenger.video;
      import java.io.*;import java.util.*;import org.telegram.messenger.*;import org.telegram.messenger.video.audio_input.*;import android.media.Probe;
      public class MediaCodecVideoConvertor {public static int calls,failAt=-1;public static Runnable hook;public static java.util.List<long[]> ranges=new java.util.ArrayList<>();
       public boolean convertVideo(ConvertVideoParams p){calls++;ranges.add(new long[]{p.start,p.end});try{if(hook!=null)hook.run();if(p.cb.checkConversionCanceled()||calls==failAt)return true;
        boolean sourceAudio=!Probe.exec("ffprobe","-v","error","-select_streams","a:0","-show_entries","stream=codec_name","-of","csv=p=0",p.path).isEmpty();boolean silence=!sourceAudio&&p.circle;
        if(!p.compress||sourceAudio&&p.purpleAudioInput==null||silence&&!(p.purpleAudioInput instanceof BlankAudioInput)||!sourceAudio&&!p.circle&&p.purpleAudioInput!=null||p.purpleAudioInput!=null&&p.purpleAudioDurationUs!=p.end-p.start||p.duration!=(p.end-p.start+999)/1000)throw new AssertionError("production conversion contract");
        if(silence){p.purpleAudioInput.start(48000,1);for(int i=0;i<480;i++)if(p.purpleAudioInput.getNext()!=0)throw new AssertionError("silence input");
         Probe.exec("ffmpeg","-v","error","-y","-i",p.path,"-f","lavfi","-i","anullsrc=r=48000:cl=mono","-ss",Double.toString(p.start/1000000.0),"-t",Double.toString((p.end-p.start)/1000000.0),"-map","0:v:0","-map","1:a:0","-c:v","libx264","-preset","ultrafast","-profile:v","baseline","-bf","0","-r","30","-pix_fmt","yuv420p","-c:a","aac","-movflags","+faststart",p.file.toString());return false;}
        Probe.exec("ffmpeg","-v","error","-y","-i",p.path,"-ss",Double.toString(p.start/1000000.0),"-t",Double.toString((p.end-p.start)/1000000.0),"-c:v","libx264","-preset","ultrafast","-profile:v","baseline","-bf","0","-r","30","-pix_fmt","yuv420p","-c:a","aac","-b:a","128k","-movflags","+faststart",p.file.toString());return p.cb.checkConversionCanceled();
       }catch(Exception e){throw new RuntimeException(e);}}
       public static class ConvertVideoParams {public AudioInput purpleAudioInput;public long purpleAudioDurationUs,start,end,duration;String path;File file;boolean compress,circle;MediaController.VideoConvertorListener cb;
        public static ConvertVideoParams of(String path,File file,long offset,int rotation,boolean secret,int w,int h,int rw,int rh,int fps,int bitrate,int original,long start,long end,long avatar,boolean compress,long duration,MediaController.VideoConvertorListener cb,VideoEditedInfo info){ConvertVideoParams p=new ConvertVideoParams();p.path=path;p.file=file;p.start=start;p.end=end;p.duration=duration;p.compress=compress;p.circle=info.roundVideo;p.cb=cb;return p;}}}
    ''')
    put('LongOutputCases.java', '''import java.io.*;import java.nio.file.*;import java.util.*;import org.telegram.messenger.purple.*;import org.telegram.messenger.video.*;
      public class LongOutputCases {static int checks;static void check(boolean ok,String name){checks++;if(!ok)throw new AssertionError(name);}
       static byte[] hash(File f)throws Exception{return java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(f.toPath()));}
       public static void main(String[] args)throws Exception{
        File source=new File(args[0]),directory=new File(args[1]);byte[] original=hash(source);
        int copied=0;
        for(int arg:new int[]{3,4,5}){
          File fixture=new File(args[arg]);
          android.media.MediaMuxer.disabled=false;
          int converts=MediaCodecVideoConvertor.calls;
          PurpleLongRoundMedia.Work split=new PurpleLongRoundMedia.Work();
          List<PurpleLongRoundMedia.Output> result=new ArrayList<>();
          long started=System.nanoTime();
          PurpleLongRoundMedia.prepare(fixture,directory,true,-1,-1,split,
              countPlanned->check(countPlanned==(arg==4?4:2),"frozen part count"),output->{
                result.add(output);
                System.out.printf("HOST_READY_MS=%d %d %d%n",arg,result.size(),(System.nanoTime()-started)/1000000);
              });
          check(MediaCodecVideoConvertor.calls==converts,"new capture uses only stream copy");
          check(result.size()==(arg==4?4:2),"publishes every copy");
          for(PurpleLongRoundMedia.Output part:result){
            check(part.facts.durationMs<=60000&&part.circle&&!part.info().needConvert(),"bounded stream-copy output");
            System.out.printf("COPIED_PART=%d %s%n",arg,part.file);
            copied++;
          }
        }
        check(android.media.MediaMuxer.copies==copied,"every copied part went through muxer");
        android.media.MediaMuxer.disabled=true;
        File sparse=new File(args[6]);
        PurpleLongRoundMedia.Work fallback=new PurpleLongRoundMedia.Work();
        android.media.MediaMuxer.disabled=false;
        int previous=MediaCodecVideoConvertor.calls;
        List<PurpleLongRoundMedia.Output> mixed=PurpleLongRoundMedia.prepare(sparse,directory,true,fallback);
        check(mixed.size()==2&&MediaCodecVideoConvertor.calls==previous+1,"sparse historical capture re-encodes only the part lacking an opening sync");
        fallback.discard();
        android.media.MediaMuxer.disabled=true;
        for(long duration:new long[]{58000,58001,59000,60001,60100,75000,119001,180000,300000,305000,600000,605000}){PurpleLongRoundPlan p=new PurpleLongRoundPlan(duration);long end=0;for(int i=0;i<p.count;i++){check(p.startUs(i)==end,"exact consecutive boundary");end=p.endUs(i);check(end-p.startUs(i)<=58000000,"conservative part bound");p.validatePart(i,(end-p.startUs(i)+999)/1000);}check(end==duration*1000,"full source coverage");}
        check(new PurpleLongRoundPlan(58000).count==1&&new PurpleLongRoundPlan(58001).count==2,"split at the 58-second planning boundary");
        check(new PurpleLongRoundPlan(600000).count==11,"ten minutes uses eleven balanced parts");
        for(long bad:new long[]{-1,0,799,605001,Long.MAX_VALUE}){try{new PurpleLongRoundPlan(bad);throw new AssertionError("bad plan admitted");}catch(IllegalArgumentException expected){checks++;}}
        PurpleLongRoundQueue q=new PurpleLongRoundQueue(3);check(q.begin()==-1,"no unreviewed send");check(q.confirm()&&!q.confirm(),"one approval");check(q.begin()==0&&q.begin()==-1,"only one pending part");check(q.acknowledge(0)&&!q.acknowledge(0),"exactly once acknowledgement");check(q.begin()==1,"ordered next part");q.stop();check(!q.acknowledge(1)&&q.begin()==-1&&q.queued==1,"uncertain failure stops without blind retry");
        PurpleLongRoundAudioInput audio=new PurpleLongRoundAudioInput("inert",0);audio.setStartTimeUs(10000);audio.setEndTimeUs(30000);audio.start(1000,1);int count=0;while(audio.hasRemaining()){check(audio.getNext()==10+count,"prior sync PCM excluded");count++;}check(count==20,"audio boundary coverage");audio.release();audio.release();audio.start(1000,1);check(audio.hasRemaining()&&audio.getNext()==10,"codec retry reconstructs audio decoder");audio.release();
        PurpleLongRoundMedia.Work ordinary=new PurpleLongRoundMedia.Work();List<PurpleLongRoundMedia.Output> copy=PurpleLongRoundMedia.prepare(source,directory,false,ordinary);check(copy.size()==1&&!copy.get(0).info().roundVideo&&!copy.get(0).info().needConvert(),"ordinary full video with honest flag and no reconversion");check(Arrays.equals(hash(copy.get(0).file),original),"ordinary preserves all original bytes");
        check(PurpleLongRoundMedia.infoForQueue(copy.get(0).info())==null,"ready ordinary video has no edit info to reconstruct");
        var stockInfo=new org.telegram.messenger.VideoEditedInfo();
        check(PurpleLongRoundMedia.infoForQueue(stockInfo)==stockInfo,"stock conversion info is preserved");
        ordinary.discard();
        PurpleLongRoundMedia.Work circles=new PurpleLongRoundMedia.Work();List<PurpleLongRoundMedia.Output> parts=PurpleLongRoundMedia.prepare(source,directory,true,circles);check(parts.size()==new PurpleLongRoundPlan(PurpleLongRoundMedia.inspect(source,false).durationMs).count,"all planned parts prepared");for(PurpleLongRoundMedia.Output part:parts){check(part.circle&&part.info().roundVideo&&!part.info().needConvert()&&part.facts.durationMs<=60000,"honest independently prepared circle");var circleInfo=part.info();check(PurpleLongRoundMedia.infoForQueue(circleInfo)==circleInfo,"round metadata stays available to the native sender");System.out.println("DERIVED_PART="+part.file);}
        PurpleLongRoundMedia.Work cancelled=new PurpleLongRoundMedia.Work();cancelled.cancelled.set(true);try{PurpleLongRoundMedia.prepare(source,directory,true,cancelled);throw new AssertionError("cancel ignored");}catch(IOException expected){checks++;}cancelled.discard();
        MediaCodecVideoConvertor.failAt=MediaCodecVideoConvertor.calls+2;PurpleLongRoundMedia.Work failed=new PurpleLongRoundMedia.Work();try{PurpleLongRoundMedia.prepare(source,directory,true,failed);throw new AssertionError("failure ignored");}catch(IOException expected){checks++;}failed.discard();MediaCodecVideoConvertor.failAt=-1;
        PurpleLongRoundMedia.Work interrupted=new PurpleLongRoundMedia.Work();MediaCodecVideoConvertor.hook=()->interrupted.cancelled.set(true);try{PurpleLongRoundMedia.prepare(source,directory,true,interrupted);throw new AssertionError("mid encode cancel ignored");}catch(IOException expected){checks++;}interrupted.discard();MediaCodecVideoConvertor.hook=null;
        int selectionChecks=0;
        PurpleLongRoundSelection full=new PurpleLongRoundSelection(180000,-1,-1);check(full.startUs==0&&full.endUs==180000000,"estimate is never a selection");selectionChecks++;
        for(long[] bad:new long[][]{{-2,-1},{0,0},{1000000,500000},{0,180000001},{179500000,-1}}){try{new PurpleLongRoundSelection(180000,bad[0],bad[1]);throw new AssertionError("invalid range widened");}catch(PurpleLongRoundSelection.Invalid expected){selectionChecks++;}}
        MediaCodecVideoConvertor.ranges.clear();PurpleLongRoundMedia.Work selected=new PurpleLongRoundMedia.Work();
        List<PurpleLongRoundMedia.Output> one=PurpleLongRoundMedia.prepare(source,directory,true,10000000,11000000,selected);
        check(one.size()==1&&one.get(0).facts.durationMs<=1150,"genuine explicit one-second selection only");selectionChecks++;
        check(MediaCodecVideoConvertor.ranges.size()==1&&MediaCodecVideoConvertor.ranges.get(0)[0]==10000000&&MediaCodecVideoConvertor.ranges.get(0)[1]==11000000,"actual converter receives selected us, not full source");selectionChecks++;
        System.out.println("DERIVED_PART="+one.get(0).file);
        MediaCodecVideoConvertor.ranges.clear();PurpleLongRoundMedia.Work selectedLong=new PurpleLongRoundMedia.Work();
        List<PurpleLongRoundMedia.Output> range=PurpleLongRoundMedia.prepare(source,directory,true,10250000,130750000,selectedLong);
        long boundary=10250000;for(long[] interval:MediaCodecVideoConvertor.ranges){check(interval[0]==boundary&&interval[1]>interval[0],"selected source interval has no gap or overlap");boundary=interval[1];selectionChecks++;}
        check(boundary==130750000&&range.size()==3,"only selected 120.5s covered through all parts");selectionChecks++;
        for(PurpleLongRoundMedia.Output output:range)System.out.println("DERIVED_PART="+output.file);
        MediaCodecVideoConvertor.ranges.clear();PurpleLongRoundMedia.Work selectedVideo=new PurpleLongRoundMedia.Work();
        List<PurpleLongRoundMedia.Output> video=PurpleLongRoundMedia.prepare(source,directory,false,10000000,11000000,selectedVideo);
        check(video.size()==1&&!video.get(0).circle&&video.get(0).facts.durationMs<=1150&&MediaCodecVideoConvertor.ranges.size()==1,"ordinary video honors same explicit trim instead of copying full source");selectionChecks++;
        System.out.println("DERIVED_PART="+video.get(0).file);
        check(Arrays.equals(original,hash(source)),"all selections preserve full original bytes");selectionChecks++;
        File mutedSource=new File(args[2]);byte[] mutedHash=hash(mutedSource);int releases=AudioDecoder.released;int mutedChecks=0;
        check(PurpleLongRoundMedia.inspect(mutedSource,false).audioTrack<0,"native V2 materialized mute is video-only");mutedChecks++;
        PurpleLongRoundMedia.Work mutedCopy=new PurpleLongRoundMedia.Work();List<PurpleLongRoundMedia.Output> muteCopy=PurpleLongRoundMedia.prepare(mutedSource,directory,false,mutedCopy);
        check(muteCopy.size()==1&&muteCopy.get(0).facts.audioTrack<0&&muteCopy.get(0).info().muted&&Arrays.equals(mutedHash,hash(muteCopy.get(0).file)),"ordinary mute preserves actual silent native bytes");mutedChecks++;
        System.out.println("SILENT_VIDEO="+muteCopy.get(0).file);
        PurpleLongRoundMedia.Work mutedSelected=new PurpleLongRoundMedia.Work();List<PurpleLongRoundMedia.Output> muteRange=PurpleLongRoundMedia.prepare(mutedSource,directory,false,10000000,11000000,mutedSelected);
        check(muteRange.size()==1&&muteRange.get(0).facts.audioTrack<0&&muteRange.get(0).facts.durationMs<=1150,"selected ordinary remains silent");mutedChecks++;
        System.out.println("SILENT_VIDEO="+muteRange.get(0).file);
        PurpleLongRoundMedia.Work mutedCircles=new PurpleLongRoundMedia.Work();List<PurpleLongRoundMedia.Output> muteParts=PurpleLongRoundMedia.prepare(mutedSource,directory,true,10000000,71000000,mutedCircles);
        check(muteParts.size()==2,"muted selected interval splits to circles");mutedChecks++;
        for(PurpleLongRoundMedia.Output output:muteParts){check(output.facts.audioTrack>=0&&output.facts.durationMs<=60000,"muted circle uses explicit AAC silence");mutedChecks++;System.out.println("SILENT_CIRCLE="+output.file);}
        check(AudioDecoder.released==releases,"no original-audio decoder for video-only source");mutedChecks++;
        check(Arrays.equals(mutedHash,hash(mutedSource))&&Arrays.equals(original,hash(source)),"mute preserves both full originals");mutedChecks++;
        System.out.println("LONG_ROUND_MUTED_CHECKS="+mutedChecks);
        System.out.println("LONG_ROUND_SELECTION_CHECKS="+selectionChecks);
        check(source.isFile()&&Arrays.equals(original,hash(source)),"full original survives success cancel failure and retry");System.out.println("LONG_ROUND_OUTPUT_CHECKS="+checks);
       }}''')
    compiler=pathlib.Path(os.environ['JAVA_HOME'])/'bin/javac'
    subprocess.run([str(compiler),'-d',str(output/'classes'),*map(str,output.rglob('*.java'))],check=True)
    source=output/'source-179967.mp4'
    subprocess.run(['ffmpeg','-v','error','-y','-f','lavfi','-i','testsrc2=size=160x160:rate=30','-f','lavfi','-i','sine=frequency=997:sample_rate=48000','-t','179.967','-c:v','libx264','-preset','ultrafast','-profile:v','baseline','-bf','0','-pix_fmt','yuv420p','-c:a','aac','-b:a','128k',str(source)],check=True)
    muted=output/'native-muted.mp4'
    subprocess.run(['ffmpeg','-v','error','-y','-i',str(source),'-map','0:v:0','-c','copy','-an',str(muted)],check=True)
    fixtures = []
    for name, duration, rate, gop, audio in [
        ("dense-70", 70, 30, 30, True), ("slow-180", 180, 3, 3, True),
        ("muted-70", 70, 3, 3, False), ("old-sparse-70", 70, 30, 3000, True),
    ]:
        fixture = output / (name + ".mp4")
        audio_input = ['-f','lavfi','-i','sine=frequency=997:sample_rate=48000'] if audio else []
        subprocess.run(['ffmpeg','-v','error','-y','-f','lavfi','-i',f'testsrc2=size=128x128:rate={rate}',
                        *audio_input,'-t',str(duration),'-c:v','libx264','-preset','ultrafast','-profile:v','baseline',
                        '-bf','0','-g',str(gop),'-sc_threshold','0','-pix_fmt','yuv420p',
                        '-c:a','aac','-b:a','128k',str(fixture)],check=True)
        fixtures.append(fixture)
    sender=(java/'messenger/SendMessagesHelper.java').read_text()
    assert 'PurpleLongRoundMedia.infoForQueue(videoEditedInfo), finalPath, dialogId' in sender
    native=(java/'utils/recorder/round/RoundVideoSession.java').read_text()
    view=(java/'ui/Components/InstantCameraView2.java').read_text()
    assert 'finish(!muted)' in view and 'includeAudio' in native and 'replaceWithFinalRange' in native
    derived=output/'derived';derived.mkdir()
    result=subprocess.run([str(compiler.with_name('java')),'-cp',str(output/'classes'),'LongOutputCases',str(source),str(derived),str(muted),*map(str,fixtures)],check=True,text=True,stdout=subprocess.PIPE)
    print(result.stdout,end='')
    def video_packets(path):
        return subprocess.check_output(['ffprobe','-v','error','-select_streams','v:0','-show_packets',
                                        '-show_entries','packet=data_hash','-show_data_hash','SHA256',
                                        '-of','csv=p=0',str(path)],text=True).splitlines()

    copied = []
    video_streams = {index: [] for index in (3, 4, 5)}
    for line in result.stdout.splitlines():
        if not line.startswith("COPIED_PART="):
            continue
        fixture_index, filename = line.split('=',1)[1].split(' ',1)
        data = json.loads(subprocess.check_output(['ffprobe','-v','error','-show_format','-show_streams','-of','json',filename],text=True))
        assert float(data['format']['duration']) <= 60
        assert {stream['codec_name'] for stream in data['streams']} == ({'h264'} if fixture_index == '5' else {'h264','aac'})
        subprocess.run(['ffmpeg','-v','error','-xerror','-i',filename,'-f','null','-'],check=True)
        video_streams[int(fixture_index)].extend(video_packets(filename))
        copied.append(filename)
    for index, packets in video_streams.items():
        assert packets == video_packets(fixtures[index - 3]), 'split must preserve every original AVC packet in order'
    print('LONG_ROUND_COPY_DECODE_CHECKS='+str(len(copied)))
    evidence=[]
    for line in result.stdout.splitlines():
        if not line.startswith('DERIVED_PART='):continue
        part=pathlib.Path(line.split('=',1)[1])
        data=json.loads(subprocess.check_output(['ffprobe','-v','error','-show_format','-show_streams','-of','json',str(part)],text=True))
        assert float(data['format']['duration'])<=60
        assert {s['codec_name'] for s in data['streams']}=={'h264','aac'}
        subprocess.run(['ffmpeg','-v','error','-xerror','-i',str(part),'-f','null','-'],check=True)
        evidence.append({'file':part.name,'duration':data['format']['duration'],'streams':[{k:s.get(k) for k in ['codec_name','duration','start_time','nb_frames']} for s in data['streams']]})
    silent=[]
    for line in result.stdout.splitlines():
        if not line.startswith(('SILENT_VIDEO=','SILENT_CIRCLE=')):continue
        kind,path=line.split('=',1);part=pathlib.Path(path)
        data=json.loads(subprocess.check_output(['ffprobe','-v','error','-show_format','-show_streams','-of','json',str(part)],text=True))
        codecs={stream['codec_name'] for stream in data['streams']}
        assert codecs==({'h264','aac'} if kind=='SILENT_CIRCLE' else {'h264'})
        subprocess.run(['ffmpeg','-v','error','-xerror','-i',str(part),'-f','null','-'],check=True)
        if kind=='SILENT_CIRCLE':
            pcm=subprocess.check_output(['ffmpeg','-v','error','-i',str(part),'-map','0:a:0','-f','s16le','-'])
            assert pcm and not any(pcm), 'muted AAC contains nonzero PCM'
        silent.append({'file':part.name,'kind':kind,'duration':data['format']['duration'],'codecs':sorted(codecs)})
    assert len(silent)==4
    (output/'decoded-muted.json').write_text(json.dumps(silent,indent=2)+'\n')
    print('LONG_ROUND_MUTED_DECODE_CHECKS='+str(len(silent)))
    (output/'decoded-parts.json').write_text(json.dumps(evidence,indent=2)+'\n')
    print('LONG_ROUND_DECODE_CHECKS='+str(len(evidence)))
