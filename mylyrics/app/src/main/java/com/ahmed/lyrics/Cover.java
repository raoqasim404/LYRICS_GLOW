package com.ahmed.lyrics;
import android.content.Context; import android.database.Cursor; import android.graphics.Bitmap; import android.graphics.BitmapFactory;
import android.media.MediaMetadata; import android.media.MediaMetadataRetriever; import android.net.Uri; import android.provider.MediaStore;
import java.io.*; import java.net.*; import java.nio.file.*; import java.util.concurrent.*;
/** Cover art for the playing song: session art, then our cache, MediaStore album art,
 *  embedded file tags, then an online lookup (iTunes, then Deezer). Cached per song. */
class Cover implements Runnable {
  private static volatile String key=""; private static volatile Bitmap bmp; private static volatile boolean loading;
  private static final ExecutorService ex=Executors.newSingleThreadExecutor();
  static Bitmap forSong(Context c,String title,String artist,long dur){
    if(title==null||title.isEmpty())return null;
    String k=title+"|"+(artist==null?"":artist);
    if(!k.equals(key)){key=k;bmp=null;loading=false;}
    if(bmp!=null)return bmp;
    try{ if(Listener.player!=null&&Listener.player.getMetadata()!=null){ MediaMetadata m=Listener.player.getMetadata();
      Bitmap s=m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART); if(s==null)s=m.getBitmap(MediaMetadata.METADATA_KEY_ART);
      if(s!=null){bmp=down(s);return bmp;} } }catch(Exception e){}
    synchronized(Cover.class){ if(!loading){loading=true; ex.execute(new Cover(c,title,artist,dur,k));} }
    return null; }
  static Bitmap down(Bitmap b){ if(b==null)return null; int w=b.getWidth(),h=b.getHeight(),m=Math.max(w,h); if(m<=720)return b;
    float s=720f/m; return Bitmap.createScaledBitmap(b,Math.max(1,(int)(w*s)),Math.max(1,(int)(h*s)),true); }
  static Bitmap decode(byte[] bytes,int max){ if(bytes==null||bytes.length==0)return null;
    BitmapFactory.Options o=new BitmapFactory.Options(); o.inJustDecodeBounds=true; BitmapFactory.decodeByteArray(bytes,0,bytes.length,o);
    int s=1; while(Math.max(o.outWidth,o.outHeight)/(s*2)>=max)s*=2;
    o.inJustDecodeBounds=false; o.inSampleSize=s; try{return down(BitmapFactory.decodeByteArray(bytes,0,bytes.length,o));}catch(Exception e){return null;} }
  static File cacheFile(Context c,String title,String artist){ File dir=new File(c.getFilesDir(),"art"); dir.mkdirs();
    return new File(dir,Integer.toHexString(((title==null?"":title)+"|"+(artist==null?"":artist)).hashCode())+".jpg"); }
  private final Context c; private final String title,artist,myKey; private final long dur;
  Cover(Context c,String t,String a,long d,String k){this.c=c.getApplicationContext();title=t;artist=a==null?"":a;dur=d;myKey=k;}
  public void run(){
    Bitmap b=null;
    try{
      File cf=cacheFile(c,title,artist);
      if(cf.exists())b=decode(Files.readAllBytes(cf.toPath()),720);
      if(b==null)b=mediastore();
      if(b==null)b=embedded();
      if(b==null)b=online();
      if(b!=null){ try{ ByteArrayOutputStream o=new ByteArrayOutputStream(); b.compress(Bitmap.CompressFormat.JPEG,86,o); Files.write(cf.toPath(),o.toByteArray()); }catch(Exception e){} }
    }catch(Exception e){}
    synchronized(Cover.class){ loading=false; if(myKey.equals(key)&&b!=null)bmp=b; } }
  private Bitmap mediastore(){
    try(Cursor q=c.getContentResolver().query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
        new String[]{"album_id","duration"},"title=?",new String[]{title},null)){
      long album=-1,best=Long.MAX_VALUE;
      while(q!=null&&q.moveToNext()){ long d=Math.abs(q.getLong(1)-dur); if(dur<=0||d<best){best=d;album=q.getLong(0);} }
      if(album>0){ Uri u=Uri.withAppendedPath(MediaStore.Audio.Albums.EXTERNAL_CONTENT_URI,String.valueOf(album));
        try(InputStream in=c.getContentResolver().openInputStream(u)){ if(in!=null)return decode(readAll(in),720); } }
    }catch(Exception e){} return null; }
  private Bitmap embedded(){
    try{ String path=Audio.path(c,title,dur); if(path==null)return null;
      MediaMetadataRetriever r=new MediaMetadataRetriever(); r.setDataSource(path);
      byte[] pic=r.getEmbeddedPicture(); r.release(); return decode(pic,720);
    }catch(Exception e){return null;} }
  static byte[] readAll(InputStream in)throws Exception{ ByteArrayOutputStream o=new ByteArrayOutputStream(); byte[] b=new byte[16384];
    for(int n;(n=in.read(b))>0;)o.write(b,0,n); return o.toByteArray(); }
  static byte[] http(String url)throws Exception{ HttpURLConnection h=(HttpURLConnection)new URL(url).openConnection();
    h.setConnectTimeout(8000); h.setReadTimeout(12000); h.setRequestProperty("User-Agent","MyLyrics/4.6");
    try(InputStream in=h.getInputStream()){return readAll(in);} }
  private Bitmap online(){
    String t=Lyrics.clean(title), a=artist.contains("unknown")?"":artist;
    try{ String q=Lyrics.enc(a.isEmpty()?t:t+" "+a);
      org.json.JSONArray r=new org.json.JSONObject(new String(http("https://itunes.apple.com/search?term="+q+"&entity=song&limit=6"),"UTF-8")).optJSONArray("results");
      if(r!=null)for(int i=0;i<r.length();i++){ org.json.JSONObject j=r.getJSONObject(i);
        if(!same(j.optString("trackName"),t)||dur>0&&Math.abs(j.optLong("trackTimeMillis",-1)-dur)>4000)continue;
        String art=j.optString("artworkUrl100",""); if(art.isEmpty())continue;
        Bitmap b=decode(http(art.replace("100x100bb.jpg","600x600bb.jpg")),720); if(b!=null)return b; }
    }catch(Exception e){}
    try{ String q=Lyrics.enc(a.isEmpty()?t:t+" "+a);
      org.json.JSONArray r=new org.json.JSONObject(new String(http("https://api.deezer.com/search?q="+q),"UTF-8")).optJSONArray("data");
      if(r!=null)for(int i=0;i<r.length();i++){ org.json.JSONObject j=r.getJSONObject(i);
        if(!same(j.optString("title"),t))continue;
        String art=j.optJSONObject("album")==null?"":j.getJSONObject("album").optString("cover_big","");
        if(art.isEmpty())continue; Bitmap b=decode(http(art),720); if(b!=null)return b; }
    }catch(Exception e){}
    return null; }
  static boolean same(String found,String want){ String f=Lyrics.key(Lyrics.clean(found)),w=Lyrics.key(want);
    return !f.isEmpty()&&!w.isEmpty()&&(f.equals(w)||f.contains(w)||w.contains(f)); }
}
