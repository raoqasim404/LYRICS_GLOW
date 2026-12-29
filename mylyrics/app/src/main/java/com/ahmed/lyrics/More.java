package com.ahmed.lyrics;
import android.app.*; import android.os.*; import android.content.DialogInterface; import android.view.View; import android.widget.*;
import java.io.*; import java.nio.file.*; import java.util.*; import java.util.zip.*; import org.json.*;
public class More extends Activity {
  LinearLayout l; Button bt;
  public void onCreate(Bundle b){super.onCreate(b);l=new LinearLayout(this);l.setOrientation(1);l.setPadding(40,48,40,48);l.setBackgroundColor(0xFF000000);getWindow().setNavigationBarColor(0xFF000000);setContentView(l);
    add("Change lyrics for this song",1); bt=add("",0); add("Bluetooth: show lyrics later (+50 ms)",2); add("Bluetooth: show lyrics sooner (−50 ms)",3); add("Back up lyrics",4); add("Restore lyrics",5); add("Lyrics in music pill: "+(Island.enabled(this)?"ON":"OFF"),6); add("Word-by-word sync status",7); add("Last pause request: "+getSharedPreferences("cfg",0).getString("who","none"),0); label();}
  Button add(String s,final int k){Button b=new Button(this);b.setText(s);b.setAllCaps(false);b.setEnabled(k!=0);b.setOnClickListener(new View.OnClickListener(){public void onClick(View v){act(k);}});android.graphics.drawable.GradientDrawable g=new android.graphics.drawable.GradientDrawable();g.setColor(k==0?0xFF000000:0xFF1B1B1B);g.setCornerRadius(48);b.setBackground(g);b.setStateListAnimator(null);b.setTextColor(k==0?0x88F5F3EE:0xFFF5F3EE);LinearLayout.LayoutParams q=new LinearLayout.LayoutParams(-1,0,1);q.setMargins(0,10,0,10);l.addView(b,q);return b;}
  long delay(){return getSharedPreferences("cfg",0).getLong("bt",150);}
  void label(){bt.setText("Bluetooth delay: "+delay()+" ms");}
  void say(final String s){runOnUiThread(new Runnable(){public void run(){Toast.makeText(More.this,s,1).show();}});}
  void act(int k){
    if(k==6){getSharedPreferences("cfg",0).edit().putBoolean("pill2",!Island.enabled(this)).apply(); Island.hide(this); recreate();} else if(k==7)startActivity(new android.content.Intent(this,SyncStatus.class)); else if(k==1)choose(); else if(k==2||k==3){getSharedPreferences("cfg",0).edit().putLong("bt",Math.max(0,Math.min(600,delay()+(k==2?50:-50)))).apply();label();}
    else backup(k==4); }
  void backup(boolean save){
    File z=new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),"MyLyrics-backup.zip");
    try{ int n=0;
      if(save){try(ZipOutputStream o=new ZipOutputStream(new FileOutputStream(z))){for(File f:getFilesDir().listFiles())if(f.isFile()&&f.getName().contains(".lrc")&&!f.getName().endsWith(".miss")){o.putNextEntry(new ZipEntry(f.getName()));Files.copy(f.toPath(),o);n++;}} say(n+" files saved to Downloads");}
      else{try(ZipInputStream in=new ZipInputStream(new FileInputStream(z))){for(ZipEntry e;(e=in.getNextEntry())!=null;){Files.copy(in,new File(getFilesDir(),new File(e.getName()).getName()).toPath(),StandardCopyOption.REPLACE_EXISTING);n++;}} Listener.reload=true; say(n+" files restored");}
    }catch(Exception e){say(save?"Backup failed. Allow file access first.":"No readable backup in Downloads");} }
  void choose(){
    final String t=Listener.curT,a=Listener.curA; if(t==null){say("Play a song first");return;}
    say("Searching…"); new Thread(){public void run(){try{
      String artist=a==null||a.contains("unknown")?"":a; String body; File all=new File(Lyrics.file(More.this,t,a).getPath()+".all");
      try{body=Timed.http("search?q="+Lyrics.enc(Lyrics.clean(t)+" "+artist)); Files.write(all.toPath(),body.getBytes("UTF-8"));}catch(Exception offline){body=new String(Files.readAllBytes(all.toPath()),"UTF-8");}
      final JSONArray r=new JSONArray(body);
      final List<String> names=new ArrayList<>(),texts=new ArrayList<>(); names.add("Automatic (undo my choice)");texts.add(null);
      for(int i=0;i<r.length()&&names.size()<16;i++){JSONObject j=r.getJSONObject(i); boolean s=!j.isNull("syncedLyrics"); if(!s&&j.isNull("plainLyrics"))continue;
        int d=(int)j.optDouble("duration"); names.add(j.optString("trackName")+" · "+j.optString("artistName")+String.format(Locale.US," · %d:%02d",d/60,d%60)+(s?" · synced":" · plain")); texts.add(j.getString(s?"syncedLyrics":"plainLyrics"));}
      runOnUiThread(new Runnable(){public void run(){ if(isFinishing())return; new AlertDialog.Builder(More.this).setTitle(t).setItems(names.toArray(new String[0]),new DialogInterface.OnClickListener(){public void onClick(DialogInterface x,int i){
        try{File f=new File(Lyrics.file(More.this,t,a).getPath()+".pick"); if(texts.get(i)==null)f.delete(); else Files.write(f.toPath(),texts.get(i).getBytes("UTF-8")); Listener.reload=true; say("Done");}catch(Exception e){say("Could not save");}}}).show();}});
    }catch(Exception e){say("Search failed. Check your internet.");}}}.start(); }
}
