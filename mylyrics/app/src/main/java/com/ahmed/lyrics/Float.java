package com.ahmed.lyrics;
import android.content.Context; import android.graphics.drawable.GradientDrawable; import android.os.*; import android.view.*; import android.widget.TextView;
/** Top pill: tap opens lyrics, tap again shrinks, drag to the bottom closes until the next song. */
class Float implements Runnable {
  static Float open; static String hidden=""; final Context c; final WindowManager wm; final TextView v; final WindowManager.LayoutParams p; final Handler h=new Handler(Looper.getMainLooper()); boolean big;
  static void show(Context c){ if(open==null&&android.provider.Settings.canDrawOverlays(c))try{open=new Float(c);}catch(Exception e){} }
  static void hide(){ if(open!=null)open.close(); }
  Float(Context ctx){ c=ctx; wm=(WindowManager)c.getSystemService(Context.WINDOW_SERVICE); v=new TextView(c);
    v.setTextColor(0xFFF5F3EE);v.setTypeface(null,1);v.setGravity(Gravity.CENTER);
    GradientDrawable bg=new GradientDrawable();bg.setColor(0xF2000000);bg.setCornerRadius(60);v.setBackground(bg);
    p=new WindowManager.LayoutParams(-2,-2,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,-3);
    p.gravity=Gravity.TOP|Gravity.CENTER_HORIZONTAL; size();
    final int slop=ViewConfiguration.get(c).getScaledTouchSlop();
    v.setOnTouchListener(new View.OnTouchListener(){float x,y;int px,py;boolean moved;public boolean onTouch(View view,MotionEvent e){
      int a=e.getActionMasked(); float dx=e.getRawX()-x,dy=e.getRawY()-y;
      if(a==0){x=e.getRawX();y=e.getRawY();px=p.x;py=p.y;moved=false;}
      else if(a==2&&open!=null&&(moved||Math.hypot(dx,dy)>slop)){moved=true;p.x=px+(int)dx;p.y=py+(int)dy;wm.updateViewLayout(v,p);}
      else if(a==1&&open!=null){ if(!moved){big=!big;size();wm.updateViewLayout(v,p);} else if(e.getRawY()>c.getResources().getDisplayMetrics().heightPixels*0.8f){hidden=Listener.id();close();} }
      return true;}});
    wm.addView(v,p); h.post(this); }
  void size(){ int screen=c.getResources().getDisplayMetrics().widthPixels; p.width=big?(int)(screen*0.92):-2; v.setTextSize(big?20:13); v.setPadding(big?40:36,big?32:10,big?40:36,big?32:10); }
  public void run(){ long pos=Listener.position();java.util.List<Lyrics.Line> ls=Listener.lines;int i=Listener.index(pos);
    if(!big)v.setText("♪ Lyrics");
    else v.setText(i>=0&&i<ls.size()?Show.fill(ls.get(i),pos):ls.isEmpty()?(Listener.plain.isEmpty()?Listener.status:"No timed lyrics for this song"):"• • •");
    h.postDelayed(this,big?80:500); }
  void close(){ if(open!=this)return; open=null; h.removeCallbacks(this); try{wm.removeView(v);}catch(Exception e){} }
}
