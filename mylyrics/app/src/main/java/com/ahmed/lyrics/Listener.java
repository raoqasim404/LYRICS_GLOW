package com.ahmed.lyrics;
import android.app.*; import android.content.*; import android.database.ContentObserver; import android.media.MediaMetadata; import android.media.session.*; import android.os.*; import android.provider.*; import android.service.notification.NotificationListenerService;
import java.util.*; import java.io.File; import java.nio.file.Files;
public class Listener extends NotificationListenerService {
  static volatile List<Lyrics.Line> lines=new ArrayList<>(); static volatile String title="",status="Play a song"; static volatile MediaController player; static volatile long offset;
  private final Handler h=new Handler(Looper.getMainLooper()); private String song="",shown=""; private long posted;
  static long position(){ MediaController p=player; PlaybackState s=p==null?null:p.getPlaybackState(); if(s==null)return 0;
    long pos=s.getPosition(); if(s.getState()==PlaybackState.STATE_PLAYING)pos+=(long)((SystemClock.elapsedRealtime()-s.getLastPositionUpdateTime())*s.getPlaybackSpeed()); return pos+offset-delay; }
  static volatile boolean connected,reload; static volatile String curT,curA,plain=""; static volatile long delay; static long healed=-30000;
  private final java.util.concurrent.ExecutorService sync=java.util.concurrent.Executors.newSingleThreadExecutor(new java.util.concurrent.ThreadFactory(){public Thread newThread(final Runnable r){return new Thread(){public void run(){android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);r.run();}};}});
  static boolean allowed(Context c){String s=android.provider.Settings.Secure.getString(c.getContentResolver(),"enabled_notification_listeners");return s!=null&&s.contains(c.getPackageName()+"/");}
  /** Android often leaves the listener unbound after an update: toggle it and ask again. */
  static void heal(Context c){ if(connected||!allowed(c)||SystemClock.elapsedRealtime()-healed<30000)return; healed=SystemClock.elapsedRealtime(); ComponentName n=new ComponentName(c,Listener.class); android.content.pm.PackageManager p=c.getPackageManager();
    p.setComponentEnabledSetting(n,2,1); p.setComponentEnabledSetting(n,1,1); requestRebind(n); }
  static String problem(Context c){ return !allowed(c)?"Turn on notification access (button 1)":!connected?"Reconnecting to your music player…":!plain.isEmpty()?plain:status; }
  static int index(long pos){int i=-1;for(Lyrics.Line l:lines){if(l.t>pos)break;i++;}return i;}
  private final BroadcastReceiver off=new BroadcastReceiver(){public void onReceive(Context c,Intent i){ h.removeCallbacks(again); Float.hide(); if(!playing()||Show.visible||SystemClock.elapsedRealtime()-Show.left<1500)return;
    Show.dismissed=false; lockScreen(false); h.postDelayed(again,700); }};
    private final Runnable again=new Runnable(){public void run(){if(!Show.visible&&!Show.dismissed&&((KeyguardManager)getSystemService(KEYGUARD_SERVICE)).isKeyguardLocked())lockScreen(true);}};
  private void lockScreen(boolean fallback){ if(!playing()||lines.isEmpty()||!getSharedPreferences("cfg",0).getBoolean("lock",true))return; Intent i=new Intent(this,Show.class).putExtra("off",true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK|Intent.FLAG_ACTIVITY_NO_ANIMATION);
    if(!fallback&&Settings.canDrawOverlays(this)){try{startActivity(i);}catch(Exception e){} return;}
    NotificationManager n=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);
    NotificationChannel ch=new NotificationChannel("fs","Lock screen launcher",NotificationManager.IMPORTANCE_HIGH);ch.setSound(null,null);ch.enableVibration(false);n.createNotificationChannel(ch);
    n.notify(3,new Notification.Builder(this,"fs").setSmallIcon(android.R.drawable.ic_media_play).setContentTitle("Lyrics").setCategory(Notification.CATEGORY_ALARM).setFullScreenIntent(PendingIntent.getActivity(this,3,i,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT),true).setTimeoutAfter(3000).build()); }
  private final ContentObserver added=new ContentObserver(h){public void onChange(boolean s){h.removeCallbacks(scan);h.postDelayed(scan,15000);}};
  private final Runnable scan=new Runnable(){public void run(){new Thread(){public void run(){android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);Lyrics.library(getApplicationContext());}}.start();}};
  static boolean playing(){MediaController p=player;return p!=null&&p.getPlaybackState()!=null&&p.getPlaybackState().getState()==PlaybackState.STATE_PLAYING;}
  private final Runnable tick=new Runnable(){public void run(){try{poll();}catch(Exception e){status="Player error: "+e.getClass().getSimpleName();}h.postDelayed(this,250);}};
  private final java.util.concurrent.ExecutorService fast=java.util.concurrent.Executors.newCachedThreadPool();
  private void note(String t){ NotificationManager n=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);
    if(!playing()){n.cancel(1);shown="";return;}
    int i=index(position()); String now=i<0?(lines.isEmpty()&&plain.isEmpty()?status:"• • •"):lines.get(i).s;
    if((t+now).equals(shown))return; shown=t+now;
    n.notify(1,new Notification.Builder(this,"l2").setSmallIcon(android.R.drawable.ic_media_play).setContentTitle(now.isEmpty()?"• • •":now).setContentText(t).setVisibility(Notification.VISIBILITY_PUBLIC).setOnlyAlertOnce(true).setOngoing(true)
      .setContentIntent(PendingIntent.getBroadcast(this,0,new Intent("com.ahmed.lyrics.FLOAT").setPackage(getPackageName()),PendingIntent.FLAG_IMMUTABLE)).build()); }
  private static String read(File f){ if(f==null||!f.canRead())return null; try{byte[] b=Files.readAllBytes(f.toPath()); String t=new String(b,"UTF-8"); if(t.contains("\uFFFD"))t=new String(b,b.length>1&&(b[0]==-1||b[0]==-2)?"UTF-16":"windows-1252"); return t;}catch(Exception e){return null;} }
  /** Saved copies first (instant); the internet only when nothing is stored. */
  private void find(final String ft,final String fa,final long fd,final String fid,final int attempt){
    new Thread(){public void run(){ try{ Context c=getApplicationContext();
      File saved=Lyrics.file(c,ft,fa); String picked=read(new File(saved.getPath()+".pick")), path=Audio.path(c,ft,fd), text=picked;
      if(text==null&&path!=null&&path.lastIndexOf('.')>0)text=read(new File(path.substring(0,path.lastIndexOf('.'))+".lrc"));
      if(Lyrics.parse(text).isEmpty()&&picked==null)text=read(saved);
      if(Lyrics.parse(text).isEmpty()&&picked==null)text=read(Audio.lrc(path,ft,fa));
      if(Lyrics.parse(text).isEmpty()&&picked==null)text=Lyrics.get(c,ft,fa,fd);
      if(Lyrics.parse(text).isEmpty()&&picked==null){String w=read(new File(saved.getPath()+".w")); if(w!=null&&!w.isEmpty())text=w;}
      final List<Lyrics.Line> r=Lyrics.parse(text); if(picked==null&&fd>0&&!r.isEmpty()){long last=r.get(r.size()-1).t; if(last>fd+5000||last<fd/2)r.clear();} if(!fid.equals(song))return; publish(fid,r);
      if(r.isEmpty()){ String words=picked!=null?picked:Timed.plain(ft,fa,fd); if(words!=null&&fid.equals(song))plain=Roman.text(words);
        if(attempt<2)h.postDelayed(new Runnable(){public void run(){if(fid.equals(song))find(ft,fa,fd,fid,attempt+1);}},20000); }
      else if(path!=null)time(path,r,"v2|"+path+"|"+text.hashCode(),fid);
    }catch(Throwable e){publish(fid,new ArrayList<Lyrics.Line>());} }}.start();
  }
  /** Timing correction runs afterwards, so it never delays the words. */
  private void time(final String path,final List<Lyrics.Line> r,final String k,final String fid){
    sync.execute(new Runnable(){public void run(){ try{ if(!fid.equals(song))return; SharedPreferences sp=getSharedPreferences("a",0); long o=sp.getLong(k,0);
      if(!sp.contains(k)){ float[] on=Audio.onsets(path); o=Audio.offset(on,r); if(on!=null)sp.edit().putLong(k,o).apply(); }
      if(fid.equals(song))offset=-o; }catch(Throwable e){} }});
  }
  private boolean online(){android.net.ConnectivityManager m=(android.net.ConnectivityManager)getSystemService(CONNECTIVITY_SERVICE);return m.getActiveNetwork()!=null;}
  private void publish(final String id,final List<Lyrics.Line> r){h.post(new Runnable(){public void run(){if(id.equals(song)){lines=r;status=r.isEmpty()?online()?"No synced lyrics found":"No internet: will retry":"";}}});}
  private final Runnable hourly=new Runnable(){public void run(){scan.run();h.postDelayed(this,21600000);}};
  private final BroadcastReceiver tap=new BroadcastReceiver(){public void onReceive(Context c,Intent i){if(Float.open!=null)Float.hide();else{Float.hidden="";Float.show(getApplicationContext());}}};
  public void onListenerConnected(){
    try{ NotificationChannel k=new NotificationChannel("run","Running",NotificationManager.IMPORTANCE_MIN); ((NotificationManager)getSystemService(NOTIFICATION_SERVICE)).createNotificationChannel(k);
      startForeground(9,new Notification.Builder(this,"run").setSmallIcon(android.R.drawable.ic_media_play).setContentTitle("Lyrics ready").build()); }catch(Exception e){} if(Build.VERSION.SDK_INT>=33)registerReceiver(tap,new IntentFilter("com.ahmed.lyrics.FLOAT"),4); else registerReceiver(tap,new IntentFilter("com.ahmed.lyrics.FLOAT")); connected=true; song="";
    registerReceiver(off,new IntentFilter(Intent.ACTION_SCREEN_OFF));
    getContentResolver().registerContentObserver(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,true,added);
    ((NotificationManager)getSystemService(NOTIFICATION_SERVICE)).createNotificationChannel(new NotificationChannel("l","Current lyric",NotificationManager.IMPORTANCE_LOW));
    NotificationChannel ch=new NotificationChannel("l2","Lyrics on lock screen",NotificationManager.IMPORTANCE_DEFAULT); ch.setSound(null,null); ch.enableVibration(false); ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC); ((NotificationManager)getSystemService(NOTIFICATION_SERVICE)).createNotificationChannel(ch); h.post(tick); h.post(scan); new Thread(){public void run(){Audio.lrc(null,"warm","");}}.start(); h.postDelayed(hourly,21600000); }
  public void onListenerDisconnected(){Island.hide(this);try{requestRebind(new ComponentName(this,Listener.class));}catch(Exception e){}((NotificationManager)getSystemService(NOTIFICATION_SERVICE)).cancel(1);shown="";Float.hide();connected=false;h.removeCallbacksAndMessages(null);try{unregisterReceiver(tap);unregisterReceiver(off);getContentResolver().unregisterContentObserver(added);}catch(Exception e){}}
  private void poll(){
    MediaController pick=null;
    for(MediaController c:((MediaSessionManager)getSystemService(MEDIA_SESSION_SERVICE)).getActiveSessions(new ComponentName(this,Listener.class))){
      if(c.getPackageName().equals(getPackageName())||c.getMetadata()==null||c.getPackageName().matches(".*(whatsapp|telegram).*"))continue; long len=c.getMetadata().getLong(MediaMetadata.METADATA_KEY_DURATION); if(len>0&&len<45000)continue; if(pick==null)pick=c; if(c.getPlaybackState()!=null&&c.getPlaybackState().getState()==PlaybackState.STATE_PLAYING){pick=c;break;} }
    player=pick; if(pick==null){Island.hide(this);Float.hide();((NotificationManager)getSystemService(NOTIFICATION_SERVICE)).cancel(1);shown="";song="";lines=new ArrayList<>();status="Press play in your music player";shown="";((NotificationManager)getSystemService(NOTIFICATION_SERVICE)).cancel(1);return;}
    MediaMetadata m=pick.getMetadata(); String t=m.getString(MediaMetadata.METADATA_KEY_TITLE), a=m.getString(MediaMetadata.METADATA_KEY_ARTIST); long d=m.getLong(MediaMetadata.METADATA_KEY_DURATION);
    if(t==null)return; String id=t+"|"+a; curT=t; curA=a; if(reload){reload=false;song="";}
    long wait=0; for(android.media.AudioDeviceInfo o:((android.media.AudioManager)getSystemService(AUDIO_SERVICE)).getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS))if(o.getType()==8||o.getType()==26)wait=getSharedPreferences("cfg",0).getLong("bt",150); delay=wait;
    if(!id.equals(song)){ song=id; title=t; lines=new ArrayList<>(); status="Finding lyrics…"; plain=""; offset=0;
      find(t,a,d,id,0); }
    if(Island.enabled(this))Island.update(this,pick); else note(t);
  }
  static String id(){MediaController p=player;if(p==null||p.getMetadata()==null)return"";return p.getMetadata().getString(MediaMetadata.METADATA_KEY_TITLE)+"|"+p.getMetadata().getString(MediaMetadata.METADATA_KEY_ARTIST);}
}
