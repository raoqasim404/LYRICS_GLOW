package com.ahmed.lyrics;
import android.content.Context; import android.database.Cursor; import android.net.Uri; import android.provider.MediaStore;
import java.io.*; import java.net.*; import java.nio.file.*; import java.util.*; import java.util.regex.*; import org.json.*;
class Lyrics {
  static class Line { long t; String s; long[] w; Line(long t,String s){this.t=t;this.s=s;} }
  static String clean(String s){ if(s==null)return""; return s.replaceAll("(?i)\\.(mp3|m4a|flac)$","").replaceAll("\\([^)]*\\)|\\[[^\\]]*\\]","").replaceAll("(?i)\\b(official|lyrics?|video|audio|\\d+kbps)\\b|\\|.*$","").replace('_',' ').trim(); }
  static String key(String s){ return s.toLowerCase().replaceAll("[^\\p{L}\\p{M}\\p{N}]",""); }
  static File file(Context c,String title,String artist){ return new File(c.getFilesDir(),Integer.toHexString((key(clean(title))+"|"+key(artist==null?"":artist)).hashCode())+".lrc"); }
  /** Cached text, else best LRCLIB match: title must agree, duration within 4 s. Null if none. Blocking. */
  static String get(Context c,String title,String artist,long durMs){
    File f=file(c,title,artist);
    try{
      if(f.exists())return new String(Files.readAllBytes(f.toPath()),"UTF-8");
      String t=clean(title), a=artist==null||artist.contains("unknown")?"":artist;
      if(a.isEmpty()&&t.contains(" - ")){String[] p=t.split(" - ",2);a=p[0].trim();t=p[1].trim();}
      String best=null; double top=0;
      for(String q:new String[]{"track_name="+enc(t)+"&artist_name="+enc(a),"q="+enc(t+" "+a),"q="+enc(t)}){
        HttpURLConnection h=(HttpURLConnection)new URL("https://lrclib.net/api/search?"+q).openConnection();
        h.setConnectTimeout(8000);h.setReadTimeout(12000);h.setRequestProperty("User-Agent","MyLyrics/1.0");
        ByteArrayOutputStream o=new ByteArrayOutputStream(); try(InputStream in=h.getInputStream()){byte[] b=new byte[8192];for(int n;(n=in.read(b))>0;)o.write(b,0,n);}
        JSONArray r=new JSONArray(o.toString("UTF-8")); if(r.length()>0)Files.write(new File(f.getPath()+".all").toPath(),o.toByteArray());
        for(int i=0;i<r.length();i++){ JSONObject j=r.getJSONObject(i);
          if(j.isNull("syncedLyrics")||!Roman.readable(j.optString("syncedLyrics")))continue;
          String n=key(clean(j.optString("trackName"))), w=key(t), ja=key(j.optString("artistName")); if(n.isEmpty()||w.isEmpty())continue; boolean inName=!ja.isEmpty()&&w.contains(ja); if(!(n.equals(w)||inName&&w.replace(ja,"").equals(n)||!a.isEmpty()&&(n.contains(w)||w.contains(n))))continue;
          double diff=durMs>0?Math.abs(j.optDouble("duration")-durMs/1000.0):3; if(diff>4)continue;
          boolean art=inName||!a.isEmpty()&&key(j.optString("artistName")).contains(key(a.split("[,&;]")[0]));
          if(!art&&(durMs<=0||diff>2))continue;
          double s=10-diff+(Roman.indic(j.optString("syncedLyrics"))?0:4)+(art?5:0)+(n.equals(w)?3:0); if(s>top){top=s;best=j.getString("syncedLyrics");}
        }
        if(best!=null)break;
      }
      if(best!=null)Files.write(f.toPath(),best.getBytes("UTF-8"));
      return best;
    }catch(Exception e){return null;}
  }
  static String enc(String s)throws Exception{return URLEncoder.encode(s,"UTF-8");}
  static List<Line> parse(String text){
    List<Line> out=new ArrayList<>(); if(text==null)return out;
    Pattern tag=Pattern.compile("\\[(\\d+):(\\d+(?:[.:]\\d+)?)\\]"), off=Pattern.compile("\\[offset:\\s*([+-]?\\d+)\\]"); long shift=0;
    for(String l:Roman.text(text).replace("\uFEFF","").split("\n")){ l=l.trim(); Matcher o=off.matcher(l); if(o.find())shift=Long.parseLong(o.group(1).replace("+",""));
      Matcher m=tag.matcher(l); List<Long> at=new ArrayList<>(); int end=0;
      while(m.find()&&m.start()==end){at.add(Long.parseLong(m.group(1))*60000+Math.round(Double.parseDouble(m.group(2).replace(':','.'))*1000));end=m.end();}
      String raw=l.substring(end), w=raw.replaceAll("<\\d+:\\d+(\\.\\d+)?>","").trim(); long[] exact=null;
      Matcher e=Pattern.compile("<(\\d+):(\\d+(?:\\.\\d+)?)>\\s*[^<\\s]").matcher(raw); List<Long> ws=new ArrayList<>();
      while(e.find())ws.add(Long.parseLong(e.group(1))*60000+Math.round(Double.parseDouble(e.group(2))*1000));
      if(!w.isEmpty()&&ws.size()==w.split("\\s+").length){exact=new long[ws.size()];for(int k=0;k<exact.length;k++)exact[k]=ws.get(k)-shift;}
      w=Roman.fix(w); for(long t:at){Line x=new Line(t,w); if(at.size()==1)x.w=exact; out.add(x);} }
    for(Line x:out)x.t=Math.max(0,x.t-shift);
    Collections.sort(out,new Comparator<Line>(){public int compare(Line x,Line y){return Long.compare(x.t,y.t);}}); return out;
  }
  static boolean music(String path,long dur){String p=path==null?"":path.toLowerCase(); return dur>=60000&&!p.matches(".*(whatsapp|telegram|recording|voice|/call|ringtone|notification).*");}
  /** Fetch lyrics only for songs that have none; a miss is retried after 3 days. */
  static synchronized int library(Context c){
    int got=0; android.app.NotificationManager nm=(android.app.NotificationManager)c.getSystemService(Context.NOTIFICATION_SERVICE);
    try(Cursor q=c.getContentResolver().query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,new String[]{"title","artist","duration","_data"},null,null,null)){
      while(q!=null&&q.moveToNext()){ String t=q.getString(0),a=q.getString(1); long d=q.getLong(2);
        File miss=new File(file(c,t,a).getPath()+".miss");
        if(!music(q.getString(3),d)||file(c,t,a).exists()||System.currentTimeMillis()-miss.lastModified()<259200000L||Audio.lrc(q.getString(3),t,a)!=null)continue;
        if(android.os.Build.VERSION.SDK_INT>=26)nm.notify(2,new android.app.Notification.Builder(c,"l2").setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle("Getting lyrics "+(q.getPosition()+1)+"/"+q.getCount()).setContentText(t).setOnlyAlertOnce(true).build());
        if(get(c,t,a,d)!=null)got++; else if(((android.net.ConnectivityManager)c.getSystemService(Context.CONNECTIVITY_SERVICE)).getActiveNetwork()!=null){miss.delete();miss.createNewFile();} else break;
        Thread.sleep(400); }
    }catch(Exception e){} nm.cancel(2); return got;
  }
}
