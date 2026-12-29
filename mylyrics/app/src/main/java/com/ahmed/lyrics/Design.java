package com.ahmed.lyrics;
import android.app.Activity; import android.os.Bundle; import android.view.View; import android.widget.*;
public class Design extends Activity {
  Stage stage; final Button[] b=new Button[5];
  public void onCreate(Bundle s){super.onCreate(s); float d=getResources().getDisplayMetrics().density; getWindow().setNavigationBarColor(0xFF000000);
    LinearLayout l=new LinearLayout(this);l.setOrientation(1);l.setBackgroundColor(0xFF000000);l.setPadding((int)(14*d),(int)(10*d),(int)(14*d),(int)(14*d));
    stage=new Stage(this); l.addView(stage,new LinearLayout.LayoutParams(-1,0,1));
    for(int n=0;n<5;n++){final int k=n; b[n]=new Button(this);b[n].setAllCaps(false);b[n].setStateListAnimator(null);b[n].setTextColor(0xFFF5F3EE);
      android.graphics.drawable.GradientDrawable g=new android.graphics.drawable.GradientDrawable();g.setColor(0xFF1B1B1B);g.setCornerRadius(18*d);b[n].setBackground(g);
      b[n].setOnClickListener(new View.OnClickListener(){public void onClick(View v){next(k);}}); LinearLayout.LayoutParams q=new LinearLayout.LayoutParams(-1,(int)(46*d));q.topMargin=(int)(7*d);l.addView(b[n],q);}
    setContentView(l); label();}
  boolean lock(){return getSharedPreferences("cfg",0).getBoolean("lock",true);}
  void label(){b[0].setText("Look:  "+Stage.NAMES[Stage.look(this)]);b[1].setText("Motion:  "+Stage.MOTION[Stage.get(this,"motion")]);b[2].setText("Text:  "+Stage.SIZE[Stage.get(this,"size")]);
    b[3].setText("Align:  "+Stage.ALIGN[Stage.get(this,"align")]);b[4].setText("Lock screen lyrics:  "+(lock()?"On":"Off"));}
  void next(int k){ if(k==0)Stage.look(this,Stage.look(this)+1); else if(k==4)getSharedPreferences("cfg",0).edit().putBoolean("lock",!lock()).apply();
    else{String key=k==1?"motion":k==2?"size":"align"; Stage.put(this,key,(Stage.get(this,key)+1)%(k==1?5:3));} label();stage.invalidate();}
}
