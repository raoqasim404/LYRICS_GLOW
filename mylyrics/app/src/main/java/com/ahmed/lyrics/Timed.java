package com.ahmed.lyrics;
import android.content.Context; import java.io.*; import java.net.*; import java.nio.file.*; import java.util.*; import org.json.*;
/** Real word-by-word timings from LRCLIB "lyricsfile", converted to enhanced LRC. */
class Timed {
  static String get(Context c,String title,String artist,long dur){
    File f=new File(Lyrics.file(c,title,artist).getPath()+".w");
    try{
      if(f.exists()){String s=new String(Files.readAllBytes(f.toPath()),"UTF-8"); if(!s.isEmpty())return s; if(System.currentTimeMillis()-f.lastModified()<259200000L)return null;}
      if(dur<=0)return null;
      String t=Lyrics.clean(title), a=artist==null||artist.contains("unknown")?"":artist;
      JSONArray r=new JSONArray(http("search?q="+Lyrics.enc(t+" "+a))); String out=null; int asked=0;
      for(int i=0;i<r.length()&&out==null;i++){ JSONObject j=r.getJSONObject(i);
        String n=Lyrics.key(Lyrics.clean(j.optString("trackName"))), ja=Lyrics.key(j.optString("artistName")), w=Lyrics.key(t);
        boolean same=!n.isEmpty()&&(n.equals(w)&&(a.isEmpty()||ja.contains(Lyrics.key(a.split("[,&;]")[0])))||!ja.isEmpty()&&w.contains(ja)&&w.replace(ja,"").equals(n));
        if(!same||Math.abs(j.optDouble("duration")-dur/1000.0)>(a.isEmpty()?2:3))continue;
        if(!j.isNull("lyricsfile"))out=convert(j.getString("lyricsfile"));
        if(out==null&&asked++<2)try{JSONObject g=new JSONObject(http("get?track_name="+Lyrics.enc(j.getString("trackName"))+"&artist_name="+Lyrics.enc(j.getString("artistName"))+"&album_name="+Lyrics.enc(j.optString("albumName"))+"&duration="+Math.round(j.optDouble("duration"))));
          if(!g.isNull("lyricsfile"))out=convert(g.getString("lyricsfile"));}catch(FileNotFoundException e){}
      }
      Files.write(f.toPath(),(out==null?"":out).getBytes("UTF-8")); return out;
    }catch(Exception e){return null;}
  }
  /** Unsynced text, shown when no timed version exists. */
  static String plain(String title,String artist,long dur){
    try{String t=Lyrics.key(Lyrics.clean(title)),a=artist==null||artist.contains("unknown")?"":Lyrics.key(artist.split("[,&;]")[0]);
      JSONArray r=new JSONArray(http("search?q="+Lyrics.enc(Lyrics.clean(title))));
      for(int i=0;i<r.length();i++){JSONObject j=r.getJSONObject(i); String n=Lyrics.key(Lyrics.clean(j.optString("trackName"))),ja=Lyrics.key(j.optString("artistName"));
        boolean same=n.equals(t)&&(a.isEmpty()||ja.contains(a))||!ja.isEmpty()&&t.replace(ja,"").equals(n)&&t.contains(ja);
        if(same&&!j.isNull("plainLyrics")&&(dur<=0||Math.abs(j.optDouble("duration")-dur/1000.0)<=4))return j.getString("plainLyrics");}
    }catch(Exception e){} return null; }
  static String http(String q)throws Exception{ HttpURLConnection h=(HttpURLConnection)new URL("https://lrclib.net/api/"+q).openConnection();
    h.setConnectTimeout(6000);h.setReadTimeout(8000);h.setRequestProperty("User-Agent","MyLyrics/1.6");
    ByteArrayOutputStream o=new ByteArrayOutputStream(); try(InputStream in=h.getInputStream()){byte[] b=new byte[8192];for(int n;(n=in.read(b))>0;)o.write(b,0,n);} return o.toString("UTF-8"); }
  static String value(String v){v=v.trim(); if(v.length()>1&&v.startsWith("\""))return v.substring(1,v.length()-1).replace("\\\"","\""); if(v.length()>1&&v.startsWith("'"))return v.substring(1,v.length()-1).replace("''","'"); return v;}
  static String stamp(long ms){return String.format(Locale.US,"%02d:%02d.%03d",ms/60000,ms/1000%60,ms%1000);}
  static String convert(String y){
    StringBuilder out=new StringBuilder(); List<String> text=new ArrayList<>(); List<Long> at=new ArrayList<>(); int base=-1; boolean in=false,word=false,join=false,any=false; String w=null;
    for(String raw:(y+"\nend:").split("\n")){ String s=raw.trim(); if(s.isEmpty())continue; int ind=raw.indexOf(s.charAt(0));
      if(!in){in=s.equals("lines:");continue;}
      boolean item=s.startsWith("- "); if(item&&base<0)base=ind;
      boolean done=ind==0&&!item;
      if(done||item&&ind==base){ if(!at.isEmpty()&&text.size()==at.size()){out.append('[').append(stamp(at.get(0))).append(']');for(int k=0;k<at.size();k++)out.append('<').append(stamp(at.get(k))).append('>').append(text.get(k)).append(' ');out.append('\n');any=true;}
        text.clear();at.clear();word=false;join=false; if(done)break; }
      else if(item)word=true;
      if(item)s=s.substring(2).trim();
      if(!word)continue;
      if(s.startsWith("text:")){w=value(s.substring(5));}
      else if(s.startsWith("start_ms:")&&w!=null){ if(join&&!text.isEmpty())text.set(text.size()-1,text.get(text.size()-1)+w.trim()); else if(!w.trim().isEmpty()){text.add(w.trim().replace(" ",""));at.add(Long.parseLong(s.substring(9).trim()));} join=!w.endsWith(" "); w=null; }
    }
    return any?out.toString():null;
  }
}
