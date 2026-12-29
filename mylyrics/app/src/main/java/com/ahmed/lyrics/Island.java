package com.ahmed.lyrics;
import android.app.*; import android.content.*; import android.media.MediaMetadata; import android.media.session.*; import android.os.SystemClock;
import android.os.Build; import java.util.*;
/** A media card of our own with the lyric line as its title. */
class Island {
  private static MediaSession s; private static String shown=""; private static long since; private static int strikes;
  static boolean enabled(Context c){return c.getSharedPreferences("cfg",0).getBoolean("pill2",true);}
  static List<String> parts(String line){List<String> out=new ArrayList<>();String cur="";
    for(String w:line.trim().split("\\s+")){if(!cur.isEmpty()&&cur.length()+w.length()+1>24){out.add(cur);cur=w;}else cur=cur.isEmpty()?w:cur+" "+w;} out.add(cur);return out;}
  static void hide(Context c){((NotificationManager)c.getSystemService(Context.NOTIFICATION_SERVICE)).cancel(1); if(s!=null){s.release();s=null;} shown="";since=0;}
  static MediaController.TransportControls t(){return Listener.player==null?null:Listener.player.getTransportControls();}
  static void update(final Context c,MediaController p){
    PlaybackState ps=p.getPlaybackState(); MediaMetadata m=p.getMetadata(); if(ps==null||m==null)return;
    boolean play=ps.getState()==PlaybackState.STATE_PLAYING; if(play){if(since==0)since=SystemClock.elapsedRealtime(); else if(SystemClock.elapsedRealtime()-since>5000)strikes=0;}
    else{ if(since!=0&&SystemClock.elapsedRealtime()-since<3000&&++strikes>=2){strikes=0;c.getSharedPreferences("cfg",0).edit().putBoolean("pill2",false).apply();hide(c);return;} since=0; }
    long pos=Listener.position(); List<Lyrics.Line> ls=Listener.lines; int i=Listener.index(pos);
    String song=""+m.getString(MediaMetadata.METADATA_KEY_TITLE), top=song, sub=Listener.status;
    if(!ls.isEmpty()){ top="• • •"; sub=song;
      if(i>=0&&!ls.get(i).s.isEmpty()){ List<String> a=parts(ls.get(i).s); long start=ls.get(i).t,end=i+1<ls.size()?ls.get(i+1).t:start+5000;
        long sung=Math.max(1,Math.min(end-start,ls.get(i).s.length()*90L+800)); int k=(int)Math.max(0,Math.min(a.size()-1,(pos-start)*a.size()/sung));
        top=a.get(k); sub=k+1<a.size()?a.get(k+1):i+1<ls.size()?ls.get(i+1).s:song; }
      else if(i+1<ls.size())sub=ls.get(i+1).s; }
    if(s==null){ s=new MediaSession(c,"lyrics"); s.setCallback(new MediaSession.Callback(){
        public void onPlay(){if(t()!=null)t().play();}
        public void onPause(){ // only a tap on the system's media controls may pause the player
          String who=Build.VERSION.SDK_INT>=28&&s!=null?s.getCurrentControllerInfo().getPackageName():"unknown";
          boolean ok=who.contains("systemui")&&since!=0&&SystemClock.elapsedRealtime()-since>3000;
          c.getSharedPreferences("cfg",0).edit().putString("who",who+(ok?" (allowed)":" (ignored)")).apply();
          if(ok&&t()!=null)t().pause();}
        public void onSkipToNext(){if(t()!=null)t().skipToNext();} public void onSkipToPrevious(){if(t()!=null)t().skipToPrevious();} public void onSeekTo(long x){if(t()!=null)t().seekTo(x);} });
      s.setActive(true); }
    String key=top+"|"+sub+"|"+play+"|"+ps.getLastPositionUpdateTime()+"|"+song; if(key.equals(shown))return; shown=key;
    android.graphics.Bitmap art=Cover.forSong(c,song,m.getString(MediaMetadata.METADATA_KEY_ARTIST),m.getLong(MediaMetadata.METADATA_KEY_DURATION));
    MediaMetadata.Builder b=new MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE,top).putString(MediaMetadata.METADATA_KEY_ARTIST,sub).putLong(MediaMetadata.METADATA_KEY_DURATION,m.getLong(MediaMetadata.METADATA_KEY_DURATION));
    if(art!=null)b.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART,art); s.setMetadata(b.build());
    s.setPlaybackState(new PlaybackState.Builder().setActions(PlaybackState.ACTION_PLAY|PlaybackState.ACTION_PAUSE|PlaybackState.ACTION_PLAY_PAUSE|PlaybackState.ACTION_SKIP_TO_NEXT|PlaybackState.ACTION_SKIP_TO_PREVIOUS|PlaybackState.ACTION_SEEK_TO)
      .setState(ps.getState(),ps.getPosition(),ps.getPlaybackSpeed(),ps.getLastPositionUpdateTime()).build());
    ((NotificationManager)c.getSystemService(Context.NOTIFICATION_SERVICE)).notify(1,new Notification.Builder(c,"l").setSmallIcon(android.R.drawable.ic_media_play).setContentTitle(top).setContentText(sub).setLargeIcon(art).setOnlyAlertOnce(true).setVisibility(Notification.VISIBILITY_PUBLIC)
      .setStyle(new Notification.MediaStyle().setMediaSession(s.getSessionToken())).setContentIntent(PendingIntent.getBroadcast(c,0,new Intent("com.ahmed.lyrics.FLOAT").setPackage(c.getPackageName()),PendingIntent.FLAG_IMMUTABLE)).build());
  }
}
