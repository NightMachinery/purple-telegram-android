package org.telegram.ui; import org.telegram.messenger.*; public class ChatActivity {public static class ReplyQuote {} public Camera instantCameraView=new Camera(); public Enter chatActivityEnterView=new Enter(); public boolean backdrop=true, paused, isFinished; public Layout layout;
 public Layout getParentLayout(){return layout;} public boolean isRemovingFromStack(){return false;}
 public static class Layout {
  public final java.util.ArrayList<ChatActivity> stack=new java.util.ArrayList<>();
  public boolean transitioning;
  public int closes;
  public java.util.List<ChatActivity> getFragmentStack(){return stack;}
  public ChatActivity getLastFragment(){return stack.get(stack.size()-1);}
  public boolean isSwipeInProgress(){return false;}
  public boolean checkTransitionAnimation(){return false;}
  public boolean isTransitionAnimationInProgress(){return transitioning;}
  public void removeFragmentFromStack(int i){stack.remove(i).isFinished=true;}
  public void closeLastFragment(boolean animated,boolean forceNoAnimation){
   if(animated||!forceNoAnimation)throw new AssertionError("restore without animation");
   closes++;removeFragmentFromStack(stack.size()-1);getLastFragment().paused=false;
  }
 }
 public int cleanup; public void purpleRoundSent(boolean clean){backdrop=false; if(clean)cleanup++;} public class Camera {public int hidden,visibility,pauseCalls,sendCalls,discardCalls; public boolean paused;
 public int getVisibility(){return visibility;}
 public boolean isPaused(){return paused;} public void togglePause(){pauseCalls++;paused=!paused;}
 public void send(int s,boolean n,int d,int r,int ttl,int ef,long st){sendCalls++;} public void cancel(boolean g){discardCalls++;} public void hideCamera(boolean a){hidden++;} public void setVisibility(int v){visibility=v;}} public class Enter {public CharSequence text=""; public CharSequence getFieldText(){return text;}public Object[] preview;public void purpleRestoreRoundUi(Object[] a){preview=a;}} public int getCurrentAccount(){return 1;} public long getDialogId(){return 100;} public int getClassGuid(){return 7;} public MessageObject getReplyMessage(){return null;} public MessageObject getThreadMessage(){return null;} public ReplyQuote getReplyQuote(){return null;} public SendMessageChatArguments getMessageChatSendParams(){return null;} public long getSendMonoForumPeerId(){return 0;} public MessageSuggestionParams getSendMessageSuggestionParams(){return null;} public boolean isPaused(){return paused;}}