package com.ahmed.lyrics;
import android.content.Context; import android.database.Cursor; import android.media.*; import android.os.Environment; import android.provider.MediaStore;
import java.io.File; import java.nio.*; import java.util.*;
class Audio {
  static final int FRAME=20; // ms per envelope value
  private static Map<String,File> index; private static long indexed;
  static String path(Context c,String title,long dur){
    String best=null; long near=3000;
    try(Cursor q=c.getContentResolver().query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,new String[]{"_data","duration"},"title=?",new String[]{title},null)){
      while(q!=null&&q.moveToNext()){long d=Math.abs(q.getLong(1)-dur); if(dur<=0||d<near){near=d;best=q.getString(0);}}
    }catch(Exception e){} return best; }
  static String stem(String p){int s=p.lastIndexOf('/'),d=p.lastIndexOf('.');return p.substring(s+1,d>s?d:p.length());}
  private static void walk(File dir,int depth){ File[] f=dir.listFiles(); if(f==null||depth>6)return;
    for(File x:f){ if(x.isDirectory()){if(!x.getName().equals("Android")&&!x.getName().startsWith("."))walk(x,depth+1);}
      else if(x.getName().toLowerCase().endsWith(".lrc"))index.put(Lyrics.key(Lyrics.clean(stem(x.getName()))),x); } }
  /** The user's own .lrc: beside the song first, else same name anywhere on the phone. */
  static synchronized File lrc(String song,String title,String artist){
    if(song!=null){File f=new File(song.substring(0,song.lastIndexOf('.')<0?song.length():song.lastIndexOf('.'))+".lrc"); if(f.canRead())return f;}
    if(index==null||System.currentTimeMillis()-indexed>600000){index=new HashMap<>();indexed=System.currentTimeMillis();walk(Environment.getExternalStorageDirectory(),0);}
    String a=artist==null||artist.contains("unknown")?"":artist;
    for(String n:new String[]{song==null?"":stem(song),title,a+title,title+a}){File f=index.get(Lyrics.key(Lyrics.clean(n))); if(f!=null)return f;}
    return null; }
  /** Onset strength of the voice band (about 300-3000 Hz) for the first 150 s. */
  static float[] onsets(String file){
    float[] env=new float[480000/FRAME]; int used=0; MediaExtractor x=new MediaExtractor(); MediaCodec m=null;
    try{ x.setDataSource(file); MediaFormat f=null;
      for(int i=0;i<x.getTrackCount();i++)if(x.getTrackFormat(i).getString(MediaFormat.KEY_MIME).startsWith("audio/")){x.selectTrack(i);f=x.getTrackFormat(i);break;}
      int rate=f.getInteger(MediaFormat.KEY_SAMPLE_RATE),ch=f.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
      m=MediaCodec.createDecoderByType(f.getString(MediaFormat.KEY_MIME)); m.configure(f,null,null,0); m.start();
      MediaCodec.BufferInfo info=new MediaCodec.BufferInfo(); boolean in=false; double lo=0,hi=0,sum=0,slo=0,shi=0,side=0; int n=0,idle=0;
      while(used<env.length&&idle<500){
        if(!in){int i=m.dequeueInputBuffer(5000); if(i>=0){int s=x.readSampleData(m.getInputBuffer(i),0); if(s<0){m.queueInputBuffer(i,0,0,0,MediaCodec.BUFFER_FLAG_END_OF_STREAM);in=true;}else{m.queueInputBuffer(i,0,s,x.getSampleTime(),0);x.advance();}}}
        int o=m.dequeueOutputBuffer(info,5000);
        if(o==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){rate=m.getOutputFormat().getInteger(MediaFormat.KEY_SAMPLE_RATE);ch=m.getOutputFormat().getInteger(MediaFormat.KEY_CHANNEL_COUNT);}
        if(o<0){idle++;continue;} idle=0;
        ShortBuffer p=m.getOutputBuffer(o).order(ByteOrder.nativeOrder()).asShortBuffer();
        double al=1-Math.exp(-2*Math.PI*3000/rate),ah=1-Math.exp(-2*Math.PI*300/rate); int per=rate*FRAME/1000;
        for(int i=0;i+ch<=info.size/2&&used<env.length;i+=ch){double v=0;for(int k=0;k<ch;k++)v+=p.get(i+k);v/=ch*32768.0;
          lo+=al*(v-lo);hi+=ah*(lo-hi);double b=lo-hi;sum+=b*b; if(ch==2){double d=(p.get(i)-p.get(i+1))/65536.0;slo+=al*(d-slo);shi+=ah*(slo-shi);double g=slo-shi;side+=g*g;} if(++n==per){env[used++]=(float)Math.log(1e-6+Math.max(sum-side,sum*0.1)/n);sum=0;side=0;n=0;}}
        m.releaseOutputBuffer(o,false); if((info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0)break;
      }
    }catch(Exception e){return null;}finally{if(m!=null)m.release();x.release();}
    return rise(Arrays.copyOf(env,used)); }
  static float[] rise(float[] e){float[] r=new float[e.length];for(int i=5;i<e.length;i++){float past=(e[i-1]+e[i-2]+e[i-3]+e[i-4]+e[i-5])/5;r[i]=Math.max(0,e[i]-past);}return r;}
  /** Shift (ms) that best lines up lyric starts with onsets; 0 unless the peak clearly beats chance and no shift. */
  static long offset(float[] on,List<Lyrics.Line> ls){
    if(on==null||on.length<1000)return 0; int R=8000/FRAME; double[] s=new double[2*R+1]; double mean=0,sq=0;int best=R;
    for(int o=-R;o<=R;o++){double t=0;int n=0;
      for(Lyrics.Line l:ls){if(l.s.isEmpty())continue;int i=(int)(l.t/FRAME)+o;if(i<3||i+3>=on.length)continue;float p=0;for(int k=-3;k<=3;k++)p=Math.max(p,on[i+k]*(1-Math.abs(k)/6f));t+=p;n++;}
      s[o+R]=n<6?0:t/n; mean+=s[o+R];sq+=s[o+R]*s[o+R]; if(s[o+R]>s[best])best=o+R;}
    mean/=s.length; double sd=Math.sqrt(Math.max(1e-12,sq/s.length-mean*mean));
    if((s[best]-mean)/sd<3.5||s[best]<s[R]*1.25)return 0;
    return (long)(best-R)*FRAME; }
}
