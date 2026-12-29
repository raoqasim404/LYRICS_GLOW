package com.ahmed.lyrics;
import android.app.Activity; import android.content.Intent; import android.net.Uri; import android.os.*; import android.provider.Settings; import android.widget.*;
public class Main extends Activity {
  LinearLayout l;
  public void onCreate(Bundle b){super.onCreate(b);l=new LinearLayout(this);l.setOrientation(1);l.setPadding(48,96,48,48);setContentView(l);}
  protected void onResume(){super.onResume();Listener.heal(this);AlignJob.schedule(this);draw();}
  public void onRequestPermissionsResult(int c,String[] p,int[] r){draw();}
  boolean has(String p){return checkSelfPermission(p)==0;}
  Stage stage;
  int dp(int n){return (int)(n*getResources().getDisplayMetrics().density);}
  void draw(){ l.removeAllViews(); l.setBackgroundColor(0xFF000000); l.setPadding(dp(16),dp(12),dp(16),dp(16)); getWindow().setNavigationBarColor(0xFF000000);
    stage=new Stage(this); stage.setClipToOutline(true); stage.setOutlineProvider(new android.view.ViewOutlineProvider(){public void getOutline(android.view.View v,android.graphics.Outline o){o.setRoundRect(0,0,v.getWidth(),v.getHeight(),dp(28));}});
    stage.setOnClickListener(new android.view.View.OnClickListener(){public void onClick(android.view.View v){act(5);}}); l.addView(stage,new LinearLayout.LayoutParams(-1,0,1));
    add("Design",10);
    String audio=Build.VERSION.SDK_INT>=33?"android.permission.READ_MEDIA_AUDIO":"android.permission.READ_EXTERNAL_STORAGE";
    if(!Listener.allowed(this))add("Allow notification access",1);
    if(!Settings.canDrawOverlays(this))add("Allow lock screen lyrics",2);
    if(!has(audio)||Build.VERSION.SDK_INT>=33&&!has("android.permission.POST_NOTIFICATIONS"))add("Allow notifications and music",3);
    if(Build.VERSION.SDK_INT>=30&&!Environment.isExternalStorageManager())add("Allow reading my .lrc files",4);
    if(!((PowerManager)getSystemService(POWER_SERVICE)).isIgnoringBatteryOptimizations(getPackageName()))add("Keep lyrics running (battery)",8);
    if(Build.MANUFACTURER.equalsIgnoreCase("Xiaomi")&&!getSharedPreferences("cfg",0).getBoolean("auto",false))add("Turn on Autostart",9);
    add("Show lyrics",5);add("More",6);add("Word sync status",11); if(Build.MANUFACTURER.equalsIgnoreCase("Xiaomi")&&!getSharedPreferences("cfg",0).getBoolean("xm",false))add("Xiaomi: allow Show on lock screen",7);}
  void act(int k){
    if(k==7)getSharedPreferences("cfg",0).edit().putBoolean("xm",true).apply();
    if(k==1)startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
    else if(k==2)startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+getPackageName())));
    else if(k==3)requestPermissions(Build.VERSION.SDK_INT>=33?new String[]{"android.permission.POST_NOTIFICATIONS","android.permission.READ_MEDIA_AUDIO"}:new String[]{"android.permission.READ_EXTERNAL_STORAGE"},1);
    else if(k==4)startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,Uri.parse("package:"+getPackageName())));
    else if(k==7)try{startActivity(new Intent("miui.intent.action.APP_PERM_EDITOR").putExtra("extra_pkgname",getPackageName()));}catch(Exception e){startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName())));}
    else if(k==8)startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,Uri.parse("package:"+getPackageName())));
    else if(k==9){getSharedPreferences("cfg",0).edit().putBoolean("auto",true).apply(); try{startActivity(new Intent().setClassName("com.miui.securitycenter","com.miui.permcenter.autostart.AutoStartManagementActivity"));}catch(Exception e){startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName())));}}
    else if(k==10)startActivity(new Intent(this,Design.class));
    else startActivity(new Intent(this,k==6?More.class:k==11?SyncStatus.class:Show.class));
  }
  android.graphics.drawable.GradientDrawable round(int c){android.graphics.drawable.GradientDrawable g=new android.graphics.drawable.GradientDrawable();g.setColor(c);g.setCornerRadius(dp(18));return g;}
  void add(String s,final int k){TextView b=new TextView(this);b.setText(k==5?"Full screen":k==6?"Settings":s);b.setGravity(17);b.setTextSize(16);b.setTypeface(null,1);
    b.setTextColor(k==5?0xFF000000:0xFFF5F3EE);b.setBackground(round(k==5?0xFFF5F3EE:0xFF1B1B1B));b.setOnClickListener(new android.view.View.OnClickListener(){public void onClick(android.view.View v){act(k);}});
    LinearLayout.LayoutParams q=new LinearLayout.LayoutParams(-1,dp(50));q.setMargins(dp(3),dp(6),dp(3),0);l.addView(b,q);}
}
