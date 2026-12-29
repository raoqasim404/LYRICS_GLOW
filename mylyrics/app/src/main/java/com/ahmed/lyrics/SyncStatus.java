package com.ahmed.lyrics;
import android.app.Activity; import android.os.Bundle; import android.view.View; import android.widget.*;
import java.text.SimpleDateFormat; import java.util.*;
/** Word-sync models + alignment progress. Models are downloaded by the user once;
 *  after that, aligning happens automatically while the phone charges. */
public class SyncStatus extends Activity {
  TextView body; final android.os.Handler h=new android.os.Handler(android.os.Looper.getMainLooper());
  public void onCreate(Bundle s){ super.onCreate(s); float d=getResources().getDisplayMetrics().density;
    setTitle("Word sync status"); getWindow().setNavigationBarColor(0xFF000000);
    LinearLayout l=new LinearLayout(this); l.setOrientation(1); l.setBackgroundColor(0xFF000000);
    l.setPadding((int)(18*d),(int)(14*d),(int)(18*d),(int)(14*d)); setContentView(l);
    body=new TextView(this); body.setTextColor(0xFFF5F3EE); body.setTextSize(15);
    l.addView(body,new LinearLayout.LayoutParams(-1,0,1));
    btn(l,"Check models again",1); btn(l,"Start aligning now",2); btn(l,"Close",3); refresh(); }
  void btn(LinearLayout l,String s,final int k){ Button b=new Button(this); b.setText(s); b.setAllCaps(false);
    b.setStateListAnimator(null); b.setTextColor(0xFFF5F3EE);
    android.graphics.drawable.GradientDrawable g=new android.graphics.drawable.GradientDrawable();
    g.setColor(0xFF1B1B1B); g.setCornerRadius(48); b.setBackground(g);
    b.setOnClickListener(new View.OnClickListener(){public void onClick(View v){ act(k); }});
    LinearLayout.LayoutParams q=new LinearLayout.LayoutParams(-1,(int)(48*getResources().getDisplayMetrics().density));
    q.topMargin=(int)(8*getResources().getDisplayMetrics().density); l.addView(b,q); }
  void act(int k){ if(k==3)finish();
    else if(k==1)refresh();
    else if(k==2){ if(!Aligner.ready(this)){ Toast.makeText(this,"Download the 3 model files first (see below)",Toast.LENGTH_LONG).show(); refresh(); return; }
      Aligner.startNow(this); Toast.makeText(this,"Aligning started — it also runs automatically while charging",Toast.LENGTH_SHORT).show(); refresh(); } }
  void refresh(){ android.content.SharedPreferences sp=getSharedPreferences("align",0);
    StringBuilder b=new StringBuilder();
    b.append("MODELS\n").append(Aligner.report(this)).append("\n\n");
    b.append("STATUS\n");
    b.append(sp.getString("status","Not started yet — download the models above, then open this screen while charging."));
    String cur=sp.getString("current",""); if(!cur.isEmpty())b.append("\n♪ ").append(cur);
    int done=sp.getInt("done",0),total=sp.getInt("total",0);
    if(total>0)b.append("\nProgress: ").append(done).append(" / ").append(total);
    String err=sp.getString("error",""); if(!err.isEmpty())b.append("\nLast problem: ").append(err);
    long up=sp.getLong("updated",0);
    if(up>0)b.append("\nUpdated ").append(new SimpleDateFormat("HH:mm",Locale.US).format(new Date(up)));
    b.append("\n\nHow it works: once the 3 files are in place, MyLyrics queues every song that has synced lyrics but no word timings, separates the vocals and forced-aligns each word while your phone is charging, then saves word-by-word timings. Songs you already have word timings for are skipped. Nothing is overwritten unless alignment succeeds.");
    body.setText(b.toString()); }
  protected void onResume(){ super.onResume(); refresh(); h.postDelayed(new Runnable(){public void run(){ if(!isFinishing()){refresh(); h.postDelayed(this,3000);} }},3000); }
  protected void onPause(){ super.onPause(); h.removeCallbacksAndMessages(null); }
}
