package com.ahmed.lyrics;
import android.content.Context; import android.database.Cursor; import android.media.*; import android.os.*;
import android.provider.MediaStore;
import ai.onnxruntime.*;
import java.io.*; import java.nio.*; import java.nio.file.*; import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean; import java.util.concurrent.*;
import org.json.*;
/** Automatic word-by-word alignment. The user downloads htdemucs.onnx, mms.onnx and
 *  mms_vocab.json once (Mes51/potlyrics-align); after that this runs by itself while the
 *  phone is charging (AlignJob), writing enhanced LRC timings it can always fall back from:
 *  a failure never overwrites existing synced lyrics. */
class Aligner {
  static final String[] MODELS={"htdemucs.onnx","mms.onnx","mms_vocab.json"};
  static final AtomicBoolean running=new AtomicBoolean(); static volatile boolean stop;
  static final ExecutorService ex=Executors.newSingleThreadExecutor();
  static String read(File f){ if(f==null||!f.canRead())return null; try{return new String(Files.readAllBytes(f.toPath()),"UTF-8");}catch(Exception e){return null;} }
  static List<File> dirs(Context c){ List<File> out=new ArrayList<>();
    try{ File e=c.getExternalFilesDir(null); if(e!=null)out.add(new File(e,"models")); }catch(Exception e){}
    out.add(new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),"MyLyricsModels"));
    out.add(new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),"models"));
    out.add(new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),""));
    out.add(new File(Environment.getExternalStorageDirectory(),"MyLyrics/models"));
    try{ File e=c.getExternalFilesDir(null); if(e!=null)out.add(e); }catch(Exception e){}
    return out; }
  static File find(Context c,String name){ for(File d:dirs(c)){ File f=new File(d,name); if(f.isFile())return f; } return null; }
  static boolean ready(Context c){ for(String m:MODELS)if(find(c,m)==null)return false; return true; }
  static String sizeOf(long n){ if(n<1024)return n+" B"; if(n<1048576)return (n/1024)+" KB"; return String.format(Locale.US,"%.1f MB",n/1048576.0); }
  static String head(File f){ try{ byte[] b=new byte[256]; int n; try(InputStream in=new FileInputStream(f)){ n=in.read(b); } return n>0?new String(b,0,n,"UTF-8"):""; }catch(Exception e){ return ""; } }
  static String report(Context c){ StringBuilder b=new StringBuilder();
    for(String m:MODELS){ File f=find(c,m); b.append(f==null?"✗ ":f.length()>0?"✓ ":"✗ (empty) ").append(m);
      if(f!=null){ b.append("  ·  ").append(sizeOf(f.length())).append("  ·  ").append(f.getParentFile().getName());
        String h=head(f);
        if(h.startsWith("version https://git-lfs"))b.append("\n   ⚠ This is a Git LFS pointer file, not the real model. Re-download it from the repo page (open the file, then tap Download).");
        else if(h.contains("<!DOCTYPE")||h.contains("<html"))b.append("\n   ⚠ This looks like a web page, not the model file. Re-download it from the repo page (open the file, then tap Download).");
        else if(m.endsWith(".onnx")&&f.length()<1000000)b.append("\n   ⚠ Suspiciously small for a model file — likely a pointer/stub. Re-download the real file from the repo page."); }
      b.append('\n'); }
    b.append("\nDownload all three from huggingface.co → Mes51/potlyrics-align (open each file, then tap Download), then put them in Download/MyLyricsModels (or Download itself).");
    return b.toString(); }
  static void status(Context c,String s,String cur,int done,int total,String err){
    c.getSharedPreferences("align",0).edit().putString("status",s).putString("current",cur==null?"":cur)
      .putInt("done",done).putInt("total",total).putString("error",err==null?"":err).putLong("updated",System.currentTimeMillis()).apply(); }
  static String shortErr(Throwable e){ String m=e.getMessage(); String s=e.getClass().getSimpleName()+(m==null?"":": "+m.replace('\n',' ')); return s.length()>220?s.substring(0,220)+"…":s; }
  static void startAsync(Context c,Runnable done){ if(!running.compareAndSet(false,true)){ if(done!=null)done.run(); return; } stop=false;
    ex.execute(new Runnable(){public void run(){ try{ processQueue(c.getApplicationContext()); }
      catch(Throwable e){ try{status(c,"Stopped with an error","",0,0,shortErr(e));}catch(Exception ignored){} }
      finally{ running.set(false); if(done!=null)done.run(); } }}); }
  static void startNow(Context c){ startAsync(c,null); }

  static void processQueue(Context c){
    if(!ready(c)){ status(c,"Models missing — see Sync status","",0,0,""); return; }
    PowerManager pm=(PowerManager)c.getSystemService(Context.POWER_SERVICE);
    PowerManager.WakeLock wl=pm==null?null:pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"MyLyrics:align");
    try{ if(wl!=null)wl.acquire(45*60*1000L); }catch(Exception e){}
    OrtEnvironment env=null; OrtSession demucs=null,mms=null;
    try{
      status(c,"Loading models…","",0,0,"");
      List<String[]> songs=new ArrayList<>(); // title, artist, path, durMs
      try(Cursor q=c.getContentResolver().query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
          new String[]{"title","artist","duration","_data"},null,null,null)){
        while(q!=null&&q.moveToNext()){ String p=q.getString(3); long d=q.getLong(2);
          if(Lyrics.music(p,d))songs.add(new String[]{q.getString(0),q.getString(1),p,String.valueOf(d)}); } }
      List<String[]> todo=new ArrayList<>();
      for(String[] s:songs)if(needs(c,s[0],s[1],s[2],Long.parseLong(s[3])))todo.add(s);
      if(todo.isEmpty()){ status(c,"All songs already word-timed ✓","",0,songs.size(),""); return; }
      env=OrtEnvironment.getEnvironment();
      OrtSession.SessionOptions opt=new OrtSession.SessionOptions();
      try{ opt.setIntraOpNumThreads(2); }catch(Exception e){}
      try{ mms=env.createSession(find(c,MODELS[1]).getAbsolutePath(),opt); }
      catch(Exception e){ status(c,"Could not load mms.onnx — see below","",0,todo.size(),"mms.onnx: "+shortErr(e)); return; }
      int done=0;
      for(String[] s:todo){ if(stop)break;
        long dur=Long.parseLong(s[3]);
        status(c,"Aligning while charging…",s[0],done,todo.size(),"");
        try{ if(processSong(c,env,mms,s[0],s[1],s[2],dur))done++; }
        catch(Throwable e){ status(c,"Aligning while charging…",s[0],done,todo.size(),s[0]+": "+shortErr(e)); }
        }
      status(c,stop?"Stopped":"Finished ✓  "+done+" of "+todo.size()+" songs word-timed","",done,todo.size(),"");
    }catch(Throwable e){ status(c,"Aligner stopped — details below","",0,0,shortErr(e)); }
    finally{ try{if(demucs!=null)demucs.close();}catch(Exception e){} try{if(mms!=null)mms.close();}catch(Exception e){}
      try{if(wl!=null&&wl.isHeld())wl.release();}catch(Exception e){} }
  }
  static boolean needs(Context c,String title,String artist,String path,long dur){
    File cache=Lyrics.file(c,title,artist); File w=new File(cache.getPath()+".w");
    if(w.exists()&&w.length()>0)return false;
    if(lyricsText(c,title,artist,path,dur,false)!=null)return true;
    // no lyrics yet: only fetch online at most once per 3 days per song
    String k="try_"+cache.getName();
    long last=c.getSharedPreferences("align",0).getLong(k,0);
    if(System.currentTimeMillis()-last<259200000L)return false;
    c.getSharedPreferences("align",0).edit().putLong(k,System.currentTimeMillis()).apply();
    return lyricsText(c,title,artist,path,dur,true)!=null; }
  static String lyricsText(Context c,String title,String artist,String path,long dur,boolean fetch){
    File cache=Lyrics.file(c,title,artist);
    String pick=read(new File(cache.getPath()+".pick")); if(!Lyrics.parse(pick).isEmpty())return pick;
    String saved=read(cache); if(!Lyrics.parse(saved).isEmpty())return saved;
    File aside=Audio.lrc(path,title,artist); String s=read(aside); if(!Lyrics.parse(s).isEmpty())return s;
    if(fetch){ String net=Lyrics.get(c,title,artist,dur); if(!Lyrics.parse(net).isEmpty())return net; }
    return null; }
  static boolean processSong(Context c,OrtEnvironment env,OrtSession mms,String title,String artist,String path,long dur)throws Exception{
    if(dur>540000)return false; // very long files are skipped: aligning them would need too much memory
    String text=lyricsText(c,title,artist,path,dur,true); if(text==null)return false;
    List<Lyrics.Line> lines=Lyrics.parse(text); if(lines.isEmpty())return false;
    float[] mono44=decode44(path); if(mono44==null||mono44.length<44100)return false;
    float[] vocals=mono44;
    OrtSession demucs=null;
    try{ OrtSession.SessionOptions dopt=new OrtSession.SessionOptions(); dopt.setIntraOpNumThreads(2);
      demucs=env.createSession(find(c,MODELS[0]).getAbsolutePath(),dopt);
      try{ vocals=demucsRun(env,demucs,mono44); }catch(Exception e){ vocals=mono44; }
    }catch(Exception e){ vocals=mono44; }
    finally{ try{if(demucs!=null)demucs.close();}catch(Exception e){} }
    mono44=null; // free the mix before the (large) alignment step; only the vocals are needed now
    if(stop)return false;
    float[] voc16=resample(vocals,44100,16000); vocals=null;
    Map<String,Integer> vocab=readVocab(read(find(c,MODELS[2])));
    if(vocab.isEmpty())throw new IllegalStateException("vocab");
    long[][] wt=mmsAlign(env,mms,voc16,lines,vocab,dur); voc16=null;
    if(wt==null)throw new IllegalStateException("mms");
    StringBuilder out=new StringBuilder();
    for(int i=0;i<lines.size();i++){ Lyrics.Line l=lines.get(i);
      out.append('[').append(Timed.stamp(l.t)).append(']');
      String[] words=l.s.trim().isEmpty()?new String[0]:l.s.trim().split("\\s+");
      if(words.length==0||wt[i]==null){ out.append(l.s); }
      else for(int k=0;k<words.length;k++){ if(k>0)out.append(' '); out.append('<').append(Timed.stamp(wt[i][k])).append('>').append(words[k]); }
      out.append('\n'); }
    File cache=Lyrics.file(c,title,artist);
    Files.write(new File(cache.getPath()+".w").toPath(),out.toString().getBytes("UTF-8"));
    if(!new File(cache.getPath()+".pick").exists())Files.write(cache.toPath(),out.toString().getBytes("UTF-8"));
    return true; }

  // ---------- audio decode ----------
  static float[] decode44(String file)throws Exception{
    List<Float> all=new ArrayList<>(); MediaExtractor x=new MediaExtractor(); MediaCodec m=null;
    try{ x.setDataSource(file); MediaFormat f=null;
      for(int i=0;i<x.getTrackCount();i++)if(x.getTrackFormat(i).getString(MediaFormat.KEY_MIME).startsWith("audio/")){x.selectTrack(i);f=x.getTrackFormat(i);break;}
      if(f==null)return null;
      int rate=f.getInteger(MediaFormat.KEY_SAMPLE_RATE),ch=Math.max(1,f.getInteger(MediaFormat.KEY_CHANNEL_COUNT));
      m=MediaCodec.createDecoderByType(f.getString(MediaFormat.KEY_MIME)); m.configure(f,null,null,0); m.start();
      MediaCodec.BufferInfo info=new MediaCodec.BufferInfo(); boolean in=false; int idle=0;
      int cap=1<<19; try{ if(f.containsKey(MediaFormat.KEY_DURATION)){ long want=(long)(f.getLong(MediaFormat.KEY_DURATION)/1000000.0*rate*1.05)+rate; if(want>cap)cap=(int)Math.min((long)rate*540,want); } }catch(Exception e){}
      float[] buf=new float[cap]; int n=0;
      while(idle<400){ if(!in){int i=m.dequeueInputBuffer(5000); if(i>=0){int s=x.readSampleData(m.getInputBuffer(i),0);
          if(s<0){m.queueInputBuffer(i,0,0,0,MediaCodec.BUFFER_FLAG_END_OF_STREAM);in=true;} else{m.queueInputBuffer(i,0,s,x.getSampleTime(),0);x.advance();}}}
        int o=m.dequeueOutputBuffer(info,5000);
        if(o==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){rate=m.getOutputFormat().getInteger(MediaFormat.KEY_SAMPLE_RATE);ch=Math.max(1,m.getOutputFormat().getInteger(MediaFormat.KEY_CHANNEL_COUNT));}
        if(o<0){idle++;continue;} idle=0;
        ShortBuffer pb=m.getOutputBuffer(o).order(ByteOrder.nativeOrder()).asShortBuffer();
        for(int i=0;i+ch<=info.size/2;i+=ch){ float v=0; for(int k=0;k<ch;k++)v+=pb.get(i+k);
          if(n>=buf.length)buf=Arrays.copyOf(buf,buf.length*2); buf[n++]=v/(ch*32768f); }
        m.releaseOutputBuffer(o,false); if((info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0)break;
        if(n>rate*540)break; }
      return resample(Arrays.copyOf(buf,n),rate,44100);
    }finally{ if(m!=null)m.release(); x.release(); } }
  static float[] resample(float[] in,int from,int to){ if(in==null||in.length==0||from==to)return in;
    int n=Math.max(1,(int)((long)in.length*to/from)); float[] out=new float[n]; double step=(double)from/to;
    for(int i=0;i<n;i++){ double pos=i*step; int a=(int)pos,b=Math.min(in.length-1,a+1); float f=(float)(pos-a); out[i]=in[a]*(1-f)+in[b]*f; }
    return out; }

  // ---------- HTDemucs ----------
  static float[] demucsRun(OrtEnvironment env,OrtSession ses,float[] mono)throws Exception{
    String name=ses.getInputNames().iterator().next();
    Exception last=null;
    for(int ch:new int[]{2,1})for(int seg:new int[]{343980,44100*8,44100*10}){ if(stop)throw new InterruptedException();
      try{ return demucsSegs(env,ses,name,mono,ch,seg); }catch(InterruptedException e){ throw e; }catch(Exception e){ last=e; } }
    throw last==null?new IllegalStateException("demucs"):last; }
  static float[] demucsSegs(OrtEnvironment env,OrtSession ses,String name,float[] mono,int ch,int seg)throws Exception{
    int hop=seg>88200?seg-44100:seg; float[] out=new float[mono.length];
    for(int start=0;;start+=hop){ if(stop)throw new InterruptedException();
      int end=Math.min(mono.length,start+seg);
      float[] input=new float[ch*seg];
      for(int i=0;i<seg;i++){ float v=start+i<mono.length?mono[start+i]:0; for(int k=0;k<ch;k++)input[k*seg+i]=v; }
      float[] src;
      try(OnnxTensor tensor=OnnxTensor.createTensor(env,FloatBuffer.wrap(input),new long[]{1,ch,seg})){
        try(OrtSession.Result r=ses.run(Collections.singletonMap(name,tensor))){ src=extractVocals(r.get(0).getValue(),seg); } }
      int fade=seg-hop;
      for(int i=0;i<seg&&start+i<mono.length;i++){ float w=1f;
        if(fade>0){ if(start>0&&i<fade)w=Math.min(w,i/(float)fade); if(end<mono.length&&i>=seg-fade)w=Math.min(w,(seg-1-i)/(float)fade); }
        out[start+i]+=src[i]*w; }
      if(end>=mono.length)break; }
    return out; }
  static float[] extractVocals(Object o,int seg)throws Exception{
    List<float[]> cands=new ArrayList<>();
    if(o instanceof float[][][]){ float[][][] a=(float[][][])o;
      if(a.length==1)cands.addAll(vocalsFrom2d(a[0]));
      else if(a.length<=16)for(float[][] row:a)cands.addAll(vocalsFrom2d(row));
      else cands.addAll(vocalsFromColumns(a)); }
    else if(o instanceof float[][])cands.addAll(vocalsFrom2d((float[][])o));
    else if(o instanceof float[])cands.add((float[])o);
    if(cands.isEmpty())throw new IllegalStateException("demucs output");
    float[] best=cands.get(0); float bs=bandScore(best,44100);
    for(int i=1;i<cands.size();i++){ float s=bandScore(cands.get(i),44100); if(s>bs){bs=s;best=cands.get(i);} }
    if(best.length==seg)return best; return Arrays.copyOf(best,Math.min(seg,best.length)); }
  static List<float[]> vocalsFrom2d(float[][] a){
    List<float[]> out=new ArrayList<>(); if(a.length==0)return out;
    if(a.length<=16){ out.addAll(Arrays.asList(a)); }
    else { int ch=a[0].length; if(ch>1&&ch<=16)for(int k=0;k<ch;k++){ float[] col=new float[a.length]; for(int i=0;i<a.length;i++)col[i]=a[i][k]; out.add(col);} else out.add(flatten2(a)); }
    return out; }
  static List<float[]> vocalsFromColumns(float[][][] a){ List<float[]> out=new ArrayList<>();
    int ch=a[0][0].length; if(ch>1&&ch<=16)for(int k=0;k<ch;k++){ float[] col=new float[a.length]; for(int i=0;i<a.length;i++)col[i]=a[i][0][k]; out.add(col);} return out; }
  static float[] flatten2(float[][] a){ int n=0; for(float[] r:a)n+=r.length; float[] o=new float[n]; int p=0; for(float[] r:a){System.arraycopy(r,0,o,p,r.length);p+=r.length;} return o; }
  static float bandScore(float[] x,int rate){ if(x==null||x.length<100)return 0;
    double al=1-Math.exp(-2*Math.PI*3000/rate),ah=1-Math.exp(-2*Math.PI*300/rate),lo=0,hi=0,sum=0; int n=Math.min(x.length,220500);
    for(int i=0;i<n;i++){ lo+=al*(x[i]-lo); hi+=ah*(lo-hi); double b=lo-hi; sum+=b*b; }
    return (float)(sum/n); }

  // ---------- MMS forced alignment ----------
  static Map<String,Integer> readVocab(String text){
    Map<String,Integer> v=new HashMap<>(); if(text==null)return v;
    try{ Object root=new JSONTokener(text).nextValue(); vocabInto(root,v); }catch(Exception e){}
    if(v.isEmpty())try{ JSONObject o=new JSONObject(text); vocabInto(o,v); }catch(Exception e){}
    return v; }
  static void vocabInto(Object o,Map<String,Integer> v){
    if(o instanceof JSONObject){ JSONObject j=(JSONObject)o;
      if(j.has("vocab"))vocabInto(j.opt("vocab"),v);
      else { Iterator<String> it=j.keys(); while(it.hasNext()){ String k=it.next(); v.put(k,j.optInt(k,-1)); } } }
    else if(o instanceof JSONArray){ JSONArray a=(JSONArray)o; for(int i=0;i<a.length();i++)v.put(a.optString(i),i); } }
  static long[][] mmsAlign(OrtEnvironment env,OrtSession ses,float[] voc,List<Lyrics.Line> lines,Map<String,Integer> vocab,long dur)throws Exception{
    String name=ses.getInputNames().iterator().next();
    float[][] logits=null; Exception last=null;
    for(long[] shape:new long[][]{{1,voc.length},{1,1,voc.length}}){
      try(OnnxTensor tensor=OnnxTensor.createTensor(env,FloatBuffer.wrap(voc),shape)){
        try(OrtSession.Result r=ses.run(Collections.singletonMap(name,tensor))){ logits=toLogits(r.get(0).getValue()); }
        last=null; break; }catch(Exception e){ last=e; } }
    if(logits==null)throw last==null?new IllegalStateException("mms"):last;
    int blank=vocab.containsKey("<pad>")?vocab.get("<pad>"):0;
    List<Integer> decId=new ArrayList<>(); List<Long> decMs=new ArrayList<>(); int prev=-999;
    for(int tI=0;tI<logits.length;tI++){ float[] row=logits[tI]; int am=0; for(int k=1;k<row.length;k++)if(row[k]>row[am])am=k;
      if(am!=blank&&am!=prev){decId.add(am);decMs.add(tI*20L);} prev=am==blank?-999:am; }
    if(decId.isEmpty())return null;
    Integer sepId=null; for(String s:new String[]{"▁","|"," "})if(vocab.containsKey(s)){sepId=vocab.get(s);break;}
    List<Integer> exp=new ArrayList<>(),expWord=new ArrayList<>(),expSep=new ArrayList<>(); List<int[]> wordLine=new ArrayList<>();
    int gw=0;
    for(int li=0;li<lines.size();li++){ String[] words=lines.get(li).s.trim().isEmpty()?new String[0]:lines.get(li).s.trim().split("\\s+");
      for(int wi=0;wi<words.length;wi++){ boolean firstTok=true;
        if(wi>0&&sepId!=null){exp.add(sepId);expWord.add(gw);expSep.add(1);}
        int firstIdx=-1;
        for(char ch:words[wi].toLowerCase(Locale.US).toCharArray()){
          if(!Character.isLetterOrDigit(ch)&&ch!='\'')continue;
          Integer id=vocab.get(String.valueOf(ch)); if(id==null)continue;
          if(firstTok){firstIdx=exp.size();firstTok=false;}
          exp.add(id);expWord.add(gw);expSep.add(0); }
        wordLine.add(new int[]{li,gw,firstIdx,wi}); gw++; } }
    if(exp.isEmpty())return null;
    int E=exp.size(),D=decId.size();
    if((long)E*D>25000000L)throw new IllegalStateException("alignment too large");
    byte[][] bt=new byte[E+1][D+1];
    float[] prevR=new float[D+1],curR=new float[D+1];
    for(int j=1;j<=D;j++){prevR[j]=prevR[j-1]+0.45f;bt[0][j]=2;}
    for(int i=1;i<=E;i++){ curR[0]=prevR[0]+0.9f; bt[i][0]=1;
      for(int j=1;j<=D;j++){ float sub=exp.get(i-1).equals(decId.get(j-1))?0:1.3f;
        float dg=prevR[j-1]+sub, up=prevR[j]+0.9f, lf=curR[j-1]+0.45f;
        if(dg<=up&&dg<=lf){curR[j]=dg;bt[i][j]=0;} else if(up<=lf){curR[j]=up;bt[i][j]=1;} else {curR[j]=lf;bt[i][j]=2;} }
      float[] tmp=prevR; prevR=curR; curR=tmp; }
    long[] expTime=new long[E]; boolean[] has=new boolean[E];
    int i=E,j=D;
    while(i>0||j>0){ byte b=bt[i][j];
      if(i>0&&j>0&&b==0){ expTime[i-1]=decMs.get(j-1); has[i-1]=true; i--; j--; }
      else if(i>0&&(j==0||b==1))i--; else j--; }
    for(int k=0;k<E;k++)if(!has[k]){ int p=k-1,n=k+1; while(p>=0&&!has[p])p--; while(n<E&&!has[n])n++;
      if(p>=0&&n<E)expTime[k]=expTime[p]+(expTime[n]-expTime[p])*(k-p)/Math.max(1,n-p);
      else if(n<E)expTime[k]=n==0?0:expTime[n]*k/Math.max(1,n);
      else if(p>=0)expTime[k]=expTime[p]+(k-p)*60L; else expTime[k]=0; }
    long[][] out=new long[lines.size()][];
    for(int li=0;li<lines.size();li++){ String[] words=lines.get(li).s.trim().isEmpty()?new String[0]:lines.get(li).s.trim().split("\\s+"); out[li]=new long[words.length]; }
    long winEnd0=dur>0?dur:Long.MAX_VALUE;
    for(int[] wl:wordLine){ int li=wl[0],fi=wl[2],wi=wl[3];
      String[] words=lines.get(li).s.trim().split("\\s+");
      long t=fi>=0?expTime[fi]:-1;
      long start=lines.get(li).t, end=li+1<lines.size()?lines.get(li+1).t:start+10000; if(end>winEnd0)end=winEnd0; if(end<=start)end=start+5000;
      if(t<start||t>=end||t<0){ int tot=0; for(String w:words)tot+=Words.weight(w); int cum=0;
        for(int k=0;k<wi;k++)cum+=Words.weight(words[k]);
        t=start+(long)((end-start)*0.9*cum/Math.max(1,tot)); }
      if(wi>0)t=Math.max(t,out[li][wi-1]);
      out[li][wi]=t; }
    return out; }
  static float[][] toLogits(Object o){
    if(o instanceof float[][][]) { float[][][] a=(float[][][])o;
      if(a.length==1)return a[0];
      if(a[0].length>0&&a[0][0]!=null&&a[0][0].length>1000){ /* unreachable guard */ }
      return a[0]; }
    if(o instanceof float[][])return (float[][])o;
    return null; }
}
