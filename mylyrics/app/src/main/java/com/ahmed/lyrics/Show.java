package com.ahmed.lyrics;
import android.app.Activity; import android.os.*; import android.text.*; import android.text.style.ForegroundColorSpan; import android.view.*;
public class Show extends Activity implements Runnable {
  static volatile boolean visible,dismissed; static volatile long left;
  final Handler h=new Handler(Looper.getMainLooper()); GestureDetector taps; boolean on; Stage stage;
  /** Current line with already-sung words lit (when word timings exist). */
  static SpannableString fill(Lyrics.Line l,long pos){
    if(l==null||l.s==null||l.s.isEmpty())return new SpannableString("• • •"); if(l.w==null)return new SpannableString(l.s);
    String[] words=l.s.trim().split("\\s+"); if(words.length!=l.w.length||words.length==0)return new SpannableString(l.s);
    SpannableStringBuilder b=new SpannableStringBuilder();
    for(int k=0;k<words.length;k++){ if(k>0)b.append(' '); int st=b.length(); b.append(words[k]);
      if(pos>=l.w[k])b.setSpan(new ForegroundColorSpan(0xFFFFD76A),st,b.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE); }
    return new SpannableString(b); }
  public void finish(){dismissed=true;super.finish();overridePendingTransition(0,0);}
  void immersive(){getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY|View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_LAYOUT_STABLE|View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN|View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);}
  public void onWindowFocusChanged(boolean f){super.onWindowFocusChanged(f);if(f)immersive();}
  public void onCreate(Bundle b){super.onCreate(b); overridePendingTransition(0,0); getWindow().setWindowAnimations(0); boolean off=getIntent().getBooleanExtra("off",false); on=off;
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED|(off?WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON|WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON:0));
    if(Build.VERSION.SDK_INT>=27){setShowWhenLocked(true); if(off)setTurnScreenOn(true);}
    if(off){WindowManager.LayoutParams p=getWindow().getAttributes();p.screenBrightness=0.3f;getWindow().setAttributes(p);}
    if(Build.VERSION.SDK_INT>=28){WindowManager.LayoutParams w=getWindow().getAttributes();w.layoutInDisplayCutoutMode=1;getWindow().setAttributes(w);} getWindow().addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS); getWindow().setStatusBarColor(0);
    stage=new Stage(this); stage.controls=true; setContentView(stage); getWindow().setNavigationBarColor(0); immersive();
    taps=new GestureDetector(this,new GestureDetector.SimpleOnGestureListener(){
      public boolean onDown(MotionEvent e){return true;}
      public boolean onSingleTapUp(MotionEvent e){control(stage.button(e.getX(),e.getY()));return true;}
      public boolean onDoubleTapEvent(MotionEvent e){if(e.getActionMasked()==MotionEvent.ACTION_UP){if(stage.button(e.getX(),e.getY())>=0)control(stage.button(e.getX(),e.getY()));else finish();}return true;}});}
  void control(int k){ if(k<0||Listener.player==null)return; android.media.session.MediaController.TransportControls t=Listener.player.getTransportControls();
    if(k==0)t.skipToPrevious(); else if(k==2)t.skipToNext(); else if(k==1){ if(Listener.playing())t.pause(); else t.play(); }
    else if(k==3)Deck.toggleShuffle(this); else if(k==4)Deck.cycleRepeat(this); else if(k==5)Deck.toggleFavourite(this,Listener.id());
    stage.invalidate(); }
  float downX,downY;
  public boolean onTouchEvent(MotionEvent e){ float d=getResources().getDisplayMetrics().density;
    if(stage.deckTouch(e))return true; // seek / volume drags are consumed here, never treated as look swipes
    if(e.getActionMasked()==MotionEvent.ACTION_DOWN){downX=e.getX();downY=e.getY();}
    else if(e.getActionMasked()==MotionEvent.ACTION_UP){float dx=e.getX()-downX,dy=e.getY()-downY;
      if(Math.abs(dx)>45*d&&Math.abs(dx)>Math.abs(dy)){Stage.look(this,Stage.look(this)+(dx<0?1:-1));stage.invalidate();} else if(Math.abs(dy)>90*d)finish();}
    return taps.onTouchEvent(e);}
  protected void onResume(){super.onResume();visible=true;((android.app.NotificationManager)getSystemService(NOTIFICATION_SERVICE)).cancel(3);Float.hide();Listener.heal(this);run();}
  protected void onPause(){super.onPause();visible=false;left=SystemClock.elapsedRealtime();h.removeCallbacks(this);}
  public void run(){ h.removeCallbacks(this); boolean play=Listener.playing(); if(play!=on){on=play; if(play)getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);} if(getIntent().getBooleanExtra("off",false)&&Listener.lines.isEmpty()&&(Listener.status.startsWith("No ")))finish(); else h.postDelayed(this,500); }
}
