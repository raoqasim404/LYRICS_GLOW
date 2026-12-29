package com.ahmed.lyrics;
import android.content.Context; import android.media.AudioManager; import android.media.session.MediaController;
import android.support.v4.media.session.MediaControllerCompat; import android.support.v4.media.session.PlaybackStateCompat;
import java.util.*;
/** Uniform player-deck state: shuffle/repeat via MediaControllerCompat (the platform
 *  MediaController has no shuffle/repeat mode), volume via AudioManager, favourites locally. */
class Deck {
  private static MediaControllerCompat compat; private static Object token; private static MediaControllerCompat.Callback cb;
  private static volatile int shuffle=-1, repeat=-1;
  static MediaControllerCompat ensure(Context c){
    MediaController p=Listener.player; if(p==null)return null;
    Object t=p.getSessionToken();
    if(compat==null||t!=token){ token=t; shuffle=-1; repeat=-1;
      try{ if(compat!=null&&cb!=null)compat.unregisterCallback(cb); }catch(Exception e){}
      cb=new MediaControllerCompat.Callback(){
        public void onShuffleModeChanged(int m){shuffle=m;}
        public void onRepeatModeChanged(int m){repeat=m;}
        public void onSessionReady(){ try{shuffle=compat.getShuffleMode();repeat=compat.getRepeatMode();}catch(Exception e){} } };
      try{ compat=new MediaControllerCompat(c.getApplicationContext(),android.support.v4.media.session.MediaSessionCompat.Token.fromToken(t));
        compat.registerCallback(cb);
      }catch(Exception e){compat=null;} }
    return compat; }
  static boolean capableShuffle(){ try{ android.media.session.PlaybackState s=Listener.player.getPlaybackState();
    return s!=null&&(s.getActions()&PlaybackStateCompat.ACTION_SET_SHUFFLE_MODE)!=0; }catch(Exception e){return false;} }
  static boolean capableRepeat(){ try{ android.media.session.PlaybackState s=Listener.player.getPlaybackState();
    return s!=null&&(s.getActions()&PlaybackStateCompat.ACTION_SET_REPEAT_MODE)!=0; }catch(Exception e){return false;} }
  static int shuffleMode(Context c){ MediaControllerCompat m=ensure(c);
    if(m!=null&&shuffle!=PlaybackStateCompat.SHUFFLE_MODE_INVALID)return shuffle;
    if(m!=null)try{shuffle=m.getShuffleMode(); if(shuffle!=PlaybackStateCompat.SHUFFLE_MODE_INVALID)return shuffle;}catch(Exception e){}
    return c.getSharedPreferences("cfg",0).getBoolean("deckShuffle",false)?PlaybackStateCompat.SHUFFLE_MODE_ALL:PlaybackStateCompat.SHUFFLE_MODE_NONE; }
  static int repeatMode(Context c){ MediaControllerCompat m=ensure(c);
    if(m!=null&&repeat!=PlaybackStateCompat.REPEAT_MODE_INVALID)return repeat;
    if(m!=null)try{repeat=m.getRepeatMode(); if(repeat!=PlaybackStateCompat.REPEAT_MODE_INVALID)return repeat;}catch(Exception e){}
    return c.getSharedPreferences("cfg",0).getInt("deckRepeat",PlaybackStateCompat.REPEAT_MODE_NONE); }
  static void toggleShuffle(Context c){ int cur=shuffleMode(c);
    int next=cur==PlaybackStateCompat.SHUFFLE_MODE_ALL||cur==PlaybackStateCompat.SHUFFLE_MODE_GROUP?PlaybackStateCompat.SHUFFLE_MODE_NONE:PlaybackStateCompat.SHUFFLE_MODE_ALL;
    c.getSharedPreferences("cfg",0).edit().putBoolean("deckShuffle",next==PlaybackStateCompat.SHUFFLE_MODE_ALL).apply();
    MediaControllerCompat m=ensure(c); if(m!=null)try{m.getTransportControls().setShuffleMode(next);}catch(Exception e){}
    shuffle=next; }
  static void cycleRepeat(Context c){ int cur=repeatMode(c); int next;
    if(cur==PlaybackStateCompat.REPEAT_MODE_NONE)next=PlaybackStateCompat.REPEAT_MODE_ALL;
    else if(cur==PlaybackStateCompat.REPEAT_MODE_ALL||cur==PlaybackStateCompat.REPEAT_MODE_GROUP)next=PlaybackStateCompat.REPEAT_MODE_ONE;
    else next=PlaybackStateCompat.REPEAT_MODE_NONE;
    c.getSharedPreferences("cfg",0).edit().putInt("deckRepeat",next).apply();
    MediaControllerCompat m=ensure(c); if(m!=null)try{m.getTransportControls().setRepeatMode(next);}catch(Exception e){}
    repeat=next; }
  static boolean favourite(Context c,String id){ if(id==null||id.isEmpty())return false;
    return c.getSharedPreferences("cfg",0).getStringSet("favs",Collections.<String>emptySet()).contains(id); }
  static void toggleFavourite(Context c,String id){ if(id==null||id.isEmpty())return;
    android.content.SharedPreferences sp=c.getSharedPreferences("cfg",0);
    Set<String> s=new HashSet<>(sp.getStringSet("favs",Collections.<String>emptySet()));
    if(!s.remove(id))s.add(id); sp.edit().putStringSet("favs",s).apply(); }
  static AudioManager audio(Context c){return (AudioManager)c.getSystemService(Context.AUDIO_SERVICE);}
  static float volumeFrac(Context c){ AudioManager a=audio(c); if(a==null)return 0;
    int m=a.getStreamMaxVolume(AudioManager.STREAM_MUSIC); return m>0?a.getStreamVolume(AudioManager.STREAM_MUSIC)/(float)m:0; }
  static void setVolumeFrac(Context c,float f){ AudioManager a=audio(c); if(a==null)return;
    int m=a.getStreamMaxVolume(AudioManager.STREAM_MUSIC); a.setStreamVolume(AudioManager.STREAM_MUSIC,Math.round(Math.max(0,Math.min(1,f))*m),0); }
}
