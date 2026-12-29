package com.ahmed.lyrics;
import android.content.Context; import android.graphics.*; import android.media.MediaMetadata; import android.os.SystemClock; import android.text.*; import android.text.style.ForegroundColorSpan; import android.view.MotionEvent; import android.view.View;
import java.io.InputStream; import java.util.Locale; import java.util.Random;
/** Lyric canvas: 12 original looks + 10 live FINAL templates (F01-F10), five motions, adjustable type.
 *  One uniform working deck on every look. Lyrics are always laid out inside a safe zone that
 *  ends above the deck, so lines can never collide with each other, the deck, or any button. */
class Stage extends View {
  static final String[] NAMES={"Ink","Paper","Poster","Cover","Tape","Sunset","Forest","Cobalt","News","Blush","Chalk","Noir",
    "F01 Gotham Spires","F02 Rose Requiem","F03 First-Person Meadow","F04 Sepia Drift","F05 Split Frame",
    "F06 Commuter","F07 Golden Cassette","F08 Midnight Collage","F09 Ghost Lyrics","F10 Sketchbook"};
  static final String[] MOTION={"Rise","Fade","Zoom","Slide","Typewriter"}, SIZE={"Small","Medium","Large"}, ALIGN={"Auto","Left","Centre"};
  private static final int[] BG={0xFF000000,0xFFEDE6D8,0xFFD9381E,0xFF101010,0xFFE3A512,0xFFF1E4CF,0xFF0F3D2E,0xFF1438B8,0xFFDEDCD5,0xFFF2C4BE,0xFF25302B,0xFF0B0B0B,
      0xFF05070D,0xFF1A0E08,0xFF1E3A12,0xFF171008,0xFF101014,0xFF14100A,0xFF201205,0xFF000000,0xFF050508,0xFF1D3557},
    FG={0xFFF5F3EE,0xFF17140F,0xFFFFF6EA,0xFFFFFFFF,0xFF111111,0xFF2A140A,0xFFF0E6CC,0xFFFFF8E7,0xFF141414,0xFF3A1216,0xFFEDEDE4,0xFFF2EFE8,
      0xFFF2EFE6,0xFFFFF4E0,0xFFFFFFFF,0xFFFFFFFF,0xFFFFFFFF,0xFFFFFFFF,0xFF3D2210,0xFFFFFFFF,0xFFFFFFFF,0xFFF5F2E8},
    AC={0xFFF5F3EE,0xFFC4382B,0xFF7E1C0C,0xFFFFFFFF,0xFF111111,0xFFF0642B,0xFFC89B3C,0xFFFFC933,0xFF141414,0xFFB0303F,0xFF8FA398,0xFFC9A45C,
      0xFF9DB8E8,0xFFE8A0A8,0xFFBFE3A8,0xFFE8B45A,0xFFFFC94D,0xFF7FD4FF,0xFFB3541E,0xFFFF4D6D,0xFFB7C9FF,0xFFFFE9A8},
    DECO={0,2,0,4,3,1,5,1,5,0,2,5,0,0,0,0,0,0,0,0,0,0};
  private static final String[] FACE={"sans-serif","serif","sans-serif-condensed","sans-serif-medium","monospace","serif","serif","sans-serif","serif","cursive","casual","serif",
      "serif","serif","sans-serif-medium","serif","sans-serif","sans-serif-condensed","cursive","sans-serif","sans-serif-light","casual"};
  private static final boolean[] CENTRE={false,false,false,true,false,true,false,false,false,false,false,true,
      true,true,true,true,true,false,true,false,false,true};
  // FINAL templates: cover-art plate {x0,y0,x1,y1,rotation}, lyrics safe zone, particle kind
  private static final float[][] ART={
    {0.375f,0.045f,0.625f,0.175f,0},{0.040f,0.040f,0.260f,0.170f,-3},{0.075f,0.375f,0.300f,0.475f,0},
    {0.500f,0.340f,0.930f,0.600f,-7},{0.045f,0.395f,0.270f,0.525f,0},{0.050f,0.050f,0.240f,0.160f,-2},
    {0.310f,0.500f,0.630f,0.665f,-2},{0.580f,0.640f,0.860f,0.810f,5},{0.085f,0.270f,0.330f,0.500f,0},{0.700f,0.100f,0.920f,0.270f,-2}};
  private static final float[][] ZONE={
    {0.07f,0.36f,0.93f,0.66f},{0.06f,0.60f,0.94f,0.87f},{0.06f,0.10f,0.94f,0.32f},{0.06f,0.06f,0.94f,0.30f},
    {0.06f,0.66f,0.94f,0.91f},{0.06f,0.36f,0.62f,0.64f},{0.06f,0.07f,0.94f,0.36f},{0.06f,0.07f,0.94f,0.50f},
    {0.40f,0.28f,0.96f,0.66f},{0.08f,0.36f,0.92f,0.70f}};
  private static final int[] PARTICLE={0,1,2,2,3,4,3,3,4,2}; // rain, petals, drift, twinkle, streaks
  private static final int[] SCRIM={0xE604060C,0xD91A0B06,0x80070A04,0xC20F0804,0xC2050508,0xC21A1208,0x66FFF0D0,0xC2000000,0xCC05050A,0xB0142C4B};
  private static Bitmap[] plates;
  private final TextPaint p=new TextPaint(Paint.ANTI_ALIAS_FLAG); private final float d;
  private String line="",song=""; private long changed; boolean controls; private float prog; private int last=-1; private long lookAt;
  private boolean dragSeek,dragVol; private float dragSeekFrac,dragVolFrac;
  Stage(Context c){super(c);d=getResources().getDisplayMetrics().density; p.setFilterBitmap(true);}

  // ---------- deck geometry ----------
  float deckH(){ int H=getHeight(); return Math.max(118*d,Math.min(196*d,H*0.34f)); }
  float deckTop(){ return getHeight()-10*d-deckH(); }
  float seekY(){ return deckTop()+deckH()*0.21f; }
  float trackX0(){ return 26*d; } float trackX1(){ return getWidth()-26*d; }
  float transportY(){ return deckTop()+deckH()*0.53f; }
  float unit(){ return Math.min(82*d,getWidth()*0.185f); }
  float bottomY(){ return deckTop()+deckH()*0.85f; }
  float volX0(){ return 62*d; } float volX1(){ return getWidth()-104*d; }
  /** 0 prev, 1 play/pause, 2 next, 3 shuffle, 4 repeat, 5 favourite; -1 none. Seek/volume drags go through deckTouch. */
  int button(float x,float y){ if(!controls||getWidth()==0)return -1; float W=getWidth(),mid=W/2f,ty=transportY(),u=unit(),by=bottomY();
    if(Math.hypot(x-mid,y-ty)<40*d)return 1;
    if(Math.hypot(x-(mid-u),y-ty)<36*d)return 0;
    if(Math.hypot(x-(mid+u),y-ty)<36*d)return 2;
    if(Math.hypot(x-(mid-2*u),y-ty)<36*d)return 3;
    if(Math.hypot(x-(mid+2*u),y-ty)<36*d)return 4;
    if(Math.hypot(x-(W-48*d),y-by)<30*d)return 5;
    return -1; }
  boolean deckTouch(MotionEvent e){ if(!controls||getWidth()==0)return false;
    int a=e.getActionMasked(); float x=e.getX(),y=e.getY();
    if(a==MotionEvent.ACTION_DOWN){
      if(Math.abs(y-seekY())<18*d&&x>=trackX0()-16*d&&x<=trackX1()+16*d){dragSeek=true;dragSeekFrac=frac(x,trackX0(),trackX1());invalidate();return true;}
      if(Math.abs(y-bottomY())<22*d&&x>=volX0()-12*d&&x<=volX1()+12*d){dragVol=true;dragVolFrac=frac(x,volX0(),volX1());Deck.setVolumeFrac(getContext(),dragVolFrac);invalidate();return true;}
      return false; }
    if(dragSeek){ if(a==MotionEvent.ACTION_MOVE)dragSeekFrac=frac(x,trackX0(),trackX1());
      else if(a==MotionEvent.ACTION_UP){ dragSeekFrac=frac(x,trackX0(),trackX1());
        MediaMetadata m=Listener.player==null?null:Listener.player.getMetadata(); long dur=m==null?0:m.getLong(MediaMetadata.METADATA_KEY_DURATION);
        if(dur>0&&Listener.player!=null)Listener.player.getTransportControls().seekTo((long)(dragSeekFrac*dur)); dragSeek=false; }
      else if(a==MotionEvent.ACTION_CANCEL)dragSeek=false; else return true;
      invalidate(); return true; }
    if(dragVol){ if(a==MotionEvent.ACTION_MOVE||a==MotionEvent.ACTION_UP){dragVolFrac=frac(x,volX0(),volX1());Deck.setVolumeFrac(getContext(),dragVolFrac); if(a==MotionEvent.ACTION_UP)dragVol=false;}
      else if(a==MotionEvent.ACTION_CANCEL)dragVol=false; else return true;
      invalidate(); return true; }
    return false; }
  static float frac(float x,float a,float b){ return b<=a?0:Math.max(0,Math.min(1,(x-a)/(b-a))); }
  static String fmt(long ms){ if(ms<0)ms=0; return String.format(Locale.US,"%d:%02d",ms/60000,ms/1000%60); }

  // ---------- template plates / particles / light ----------
  Bitmap plate(int f){ if(plates==null){ plates=new Bitmap[10];
      for(int i=0;i<10;i++){ try(InputStream in=getContext().getAssets().open("templates/f"+String.format(Locale.US,"%02d",i+1)+".jpg")){ plates[i]=BitmapFactory.decodeStream(in); }catch(Exception e){} } }
    return plates[f]; }
  static float rnd(int seed,int i,int k){ float v=(float)Math.sin(seed*127.1f+i*311.7f+k*74.7f)*43758.5453f; return v-(float)Math.floor(v); }
  void drawPlate(Canvas c,int f,float tSec){ Bitmap b=plate(f); if(b==null){c.drawColor(BG[12+f]);return;}
    int W=getWidth(),H=getHeight(); float zb=1.06f+0.05f*(float)Math.sin(tSec/7f+f*1.3f);
    float sc=Math.max(W/(float)b.getWidth(),H/(float)b.getHeight())*zb, dw=b.getWidth()*sc, dh=b.getHeight()*sc;
    float ox=(W-dw)/2+W*0.012f*(float)Math.sin(tSec/11f+f*2f), oy=(H-dh)/2+H*0.012f*(float)Math.cos(tSec/13f+f);
    p.setAlpha(255); p.setStyle(Paint.Style.FILL); p.setShader(null); c.drawBitmap(b,null,new RectF(ox,oy,ox+dw,oy+dh),p); }
  void glow(Canvas c,int f,float tSec){ int W=getWidth(),H=getHeight();
    float gx=W*(0.5f+0.32f*(float)Math.sin(tSec*0.11f+f*2.1f)), gy=H*0.16f, gr=Math.max(W,H)*0.55f;
    int col=AC[12+f]; Shader sh=new RadialGradient(gx,gy,gr,col&0x00FFFFFF|(170<<24),col&0x00FFFFFF,Shader.TileMode.CLAMP);
    p.setStyle(Paint.Style.FILL); p.setShader(sh); p.setAlpha(52); c.drawRect(0,0,W,H,p); p.setShader(null); p.setAlpha(255);
    if(f==0){ long ph=(long)tSec*1000%9000; if(ph<140||ph>250&&ph<360){ p.setColor(0xFFFFFFFF); p.setAlpha((int)(70*(1-ph%250/250f))); c.drawRect(0,0,W,H,p); p.setAlpha(255);
      p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(2.2f*d); p.setColor(0xE6DCEEFF); p.setShadowLayer(18*d,0,0,0xFFBFD4FF);
      Path bolt=new Path(); float bx=W*0.52f; bolt.moveTo(bx,0); bolt.lineTo(bx-W*0.045f,H*0.13f); bolt.lineTo(bx+W*0.008f,H*0.14f);
      bolt.lineTo(bx-W*0.06f,H*0.30f); bolt.lineTo(bx+W*0.02f,H*0.16f); bolt.lineTo(bx-W*0.015f,H*0.15f); bolt.lineTo(bx+W*0.03f,H*0.34f);
      c.drawPath(bolt,p); p.clearShadowLayer(); p.setStyle(Paint.Style.FILL);} } }
  void particles(Canvas c,int f,float tSec){ int W=getWidth(),H=getHeight(),kind=PARTICLE[f]; int N=64;
    p.setStyle(Paint.Style.FILL);
    for(int i=0;i<N;i++){ float bx=rnd(f,i,0),by=rnd(f,i,1),sz=rnd(f,i,2),sp=rnd(f,i,3),ph=rnd(f,i,4)*6.283f;
      float tw=0.5f+0.5f*(float)Math.sin(tSec*(1.2f+sz)+ph);
      if(kind==0){ float y=((by+tSec*(0.30f+sp*0.45f))%1f)*H, x=(bx*W+y*0.05f)%W; p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1.2f*d);
        p.setColor(0xFFAFCBEE); p.setAlpha((int)(40+90*sp)); c.drawLine(x,y,x-3.5f*d,y+(13+9*sz)*d,p); p.setStyle(Paint.Style.FILL); }
      else if(kind==1){ float y=((by+tSec*(0.015f+sp*0.035f))%1f)*H, x=(bx+0.02f*(float)Math.sin(tSec*0.7f+ph))*W, s=(2.5f+3.5f*sz)*d;
        c.save(); c.translate(x,y); c.rotate(ph*57f+tSec*22f*(sp-0.4f)); p.setColor(sz>0.5f?0xFFE8A0A8:0xFFC4455A); p.setAlpha((int)(120+100*tw));
        c.drawOval(new RectF(-s,-s*0.6f,s,s*0.6f),p); c.restore(); }
      else if(kind==2){ float y=(((by-tSec*(0.008f+sp*0.02f))%1f)+1f)%1f*H, x=(bx+0.015f*(float)Math.sin(tSec*0.3f+ph))*W;
        p.setColor(0xFFFFFFFF); p.setAlpha((int)(30+110*tw)); c.drawCircle(x,y,(0.8f+1.8f*sz)*d,p); }
      else if(kind==3){ float x=bx*W,y=by*H,r=(0.9f+1.7f*sz)*d; p.setColor(f==6?0xFFFFD98A:0xFFFFFFFF); p.setAlpha((int)(25+150*tw));
        if(sz>0.72f){ Path st=new Path(); float R=r*2.6f; st.moveTo(x,y-R); st.lineTo(x+r*0.24f,y-r*0.24f); st.lineTo(x+R,y); st.lineTo(x+r*0.24f,y+r*0.24f);
          st.lineTo(x,y+R); st.lineTo(x-r*0.24f,y+r*0.24f); st.lineTo(x-R,y); st.lineTo(x-r*0.24f,y-r*0.24f); st.close(); c.drawPath(st,p); }
        else c.drawCircle(x,y,r,p); }
      else { float y=by*H, x=((((bx-tSec*(0.05f+sp*0.11f))%1f)+1f)%1f)*W, len=(26+64*sz)*d;
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1.1f*d); p.setColor(f==8?0xFFB7C9FF:0xFFFFE2B0); p.setAlpha((int)(22+60*tw));
        c.drawLine(x,y,x+len,y,p); p.setStyle(Paint.Style.FILL); } }
    p.setAlpha(255); }
  void scrim(Canvas c,int f){ float[] z=ZONE[f]; float x0=z[0]*getWidth()-8*d,x1=z[2]*getWidth()+8*d,y0=z[1]*getHeight()-8*d,y1=z[3]*getHeight()+8*d;
    if(y1>deckTop()-6*d)y1=deckTop()-6*d; if(y1<=y0)return;
    int col=SCRIM[f]; int a=(col>>>24)&0xFF;
    Shader sh=new LinearGradient(0,y0,0,y1,new int[]{col&0xFFFFFF|(a/2<<24),col,col&0xFFFFFF|(a*3/5<<24)},new float[]{0,0.35f,1},Shader.TileMode.CLAMP);
    p.setStyle(Paint.Style.FILL); p.setShader(sh); p.setAlpha(255);
    c.drawRoundRect(new RectF(x0,y0,x1,y1),18*d,18*d,p); p.setShader(null); }
  void drawArt(Canvas c,int f,Bitmap cover,float tSec){ float[] r=ART[f]; float W=getWidth(),H=getHeight();
    float x0=r[0]*W,x1=r[2]*W,y0=r[1]*H,y1=r[3]*H;
    float lim=deckTop()-10*d; if(y1>lim){ float hh=y1-y0; y0=Math.max(6*d,lim-hh); y1=Math.min(lim,y0+hh); }
    float cx=(x0+x1)/2,cy=(y0+y1)/2;
    float fy=(float)Math.sin(tSec/2.6f+f*1.7f)*3*d, rot=r[4]+(float)Math.sin(tSec/5.2f+f)*1.2f;
    c.save(); c.translate(cx,cy+fy); c.rotate(rot); c.translate(-cx,-cy);
    p.setStyle(Paint.Style.FILL); p.setShader(null); p.setAlpha(140); p.setColor(0xFF000000);
    c.drawRoundRect(new RectF(x0+3*d,y0+5*d,x1+3*d,y1+5*d),10*d,10*d,p); p.setAlpha(255);
    Path clip=new Path(); clip.addRoundRect(new RectF(x0,y0,x1,y1),10*d,10*d,Path.Direction.CW);
    if(cover!=null){ float sc=Math.max((x1-x0)/cover.getWidth(),(y1-y0)/cover.getHeight());
      float dw=cover.getWidth()*sc,dh=cover.getHeight()*sc;
      c.save(); c.clipPath(clip); p.setFilterBitmap(true);
      c.drawBitmap(cover,null,new RectF(cx-dw/2,cy-dh/2,cx+dw/2,cy+dh/2),p); c.restore(); }
    else { int acc=AC[12+f]; Shader sh=new LinearGradient(x0,y0,x1,y1,acc,0xFF14141C,Shader.TileMode.CLAMP);
      p.setShader(sh); c.save(); c.clipPath(clip); c.drawRect(x0,y0,x1,y1,p); c.restore(); p.setShader(null);
      p.setColor(0xFFFFFFFF); p.setAlpha(230); p.setTypeface(Typeface.create("sans-serif",Typeface.BOLD)); p.setTextSize(Math.min(x1-x0,y1-y0)*0.42f); p.setTextAlign(Paint.Align.CENTER);
      c.drawText("♪",cx,cy+p.getTextSize()*0.36f,p); p.setTextAlign(Paint.Align.LEFT); }
    p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1.5f*d); p.setColor(0xAAFFFFFF); p.setAlpha(255);
    c.drawRoundRect(new RectF(x0,y0,x1,y1),10*d,10*d,p); p.setStyle(Paint.Style.FILL); c.restore(); }

  // ---------- text layout (guaranteed fit inside the safe zone) ----------
  static class Lay{ StaticLayout l; float h,size; }
  Lay measure(CharSequence s,float width,float size,int color,int alpha,int look,boolean centre,float ls){
    Lay o=new Lay(); o.size=size; if(s==null||s.length()==0||width<=0)return o;
    TextPaint tp=new TextPaint(Paint.ANTI_ALIAS_FLAG); tp.setFilterBitmap(true);
    String face=FACE[look]; tp.setTypeface(Typeface.create(face,face.contains("light")?Typeface.NORMAL:look==11?Typeface.BOLD_ITALIC:Typeface.BOLD));
    tp.setColor(color); tp.setAlpha(alpha); tp.setTextSize(size);
    o.l=StaticLayout.Builder.obtain(s,0,s.length(),tp,(int)width)
      .setAlignment(centre?Layout.Alignment.ALIGN_CENTER:Layout.Alignment.ALIGN_NORMAL).setLineSpacing(0,ls).build();
    o.h=o.l.getHeight(); return o; }
  boolean centreFor(int look){ int al=get(getContext(),"align"); return al==2||al==0&&CENTRE[look]; }
  CharSequence buildSeq(Lyrics.Line l,String fallback,long pos,int hi){
    if(l==null||l.w==null||l.s==null||l.s.isEmpty())return fallback;
    String[] words=l.s.trim().split("\\s+"); if(words.length!=l.w.length||words.length==0)return fallback;
    SpannableStringBuilder b=new SpannableStringBuilder();
    for(int k=0;k<words.length;k++){ if(k>0)b.append(' '); int st=b.length(); b.append(words[k]);
      if(pos>=l.w[k])b.setSpan(new ForegroundColorSpan(hi),st,b.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE); }
    return b; }
  /** Current + previous + next stacked inside [zx0,zy0]-[zx1,zy1]; shrinks to fit, or draws current alone centred. Never crosses zy1. */
  void lyrics(Canvas c,int look,Lyrics.Line curLine,String cur,String prev,String next,long pos,
              float zx0,float zy0,float zx1,float zy1,float anchorY,float t,float e,int mo){
    float zw=zx1-zx0,zh=zy1-zy0; if(zw<=0||zh<=0)return;
    CharSequence seq=buildSeq(curLine,cur,pos,AC[look]);
    if(mo==4)seq=seq.subSequence(0,Math.min(seq.length(),(int)Math.ceil(cur.length()*t)));
    boolean cen=centreFor(look); float ls=look==2?0.95f:1.08f;
    float big=Math.min(getWidth()*(look==2?0.155f:look==4?0.085f:look>=12?0.102f:0.11f),getHeight()*0.09f)*(0.82f+0.18f*get(getContext(),"size"));
    Lay cl=null,pv=null,nx=null; float total=0;
    for(float sf=1;sf>=0.52f;sf-=0.09f){
      cl=measure(seq,zw,big*sf,FG[look],mo==4?255:(int)(255*e),look,cen,ls);
      pv=prev==null||prev.isEmpty()?null:measure(prev,zw,big*0.5f*sf,FG[look],75,look,cen,ls);
      nx=next==null||next.isEmpty()?null:measure(next,zw,big*0.55f*sf,FG[look],110,look,cen,ls);
      total=(pv!=null?pv.h+18*d:0)+cl.h+(nx!=null?16*d+nx.h:0);
      if(total<=zh)break; }
    if(total>zh){ float cy=zy0+Math.max(0,(zh-cl.h)/2); drawLay(c,cl,zx0,cy); return; }
    float stackTop=anchorY-(pv!=null?pv.h+18*d:0);
    if(stackTop<zy0)stackTop=zy0;
    if(stackTop+total>zy1)stackTop=zy1-total;
    if(stackTop<zy0)stackTop=zy0;
    float y=stackTop;
    if(pv!=null){ drawLay(c,pv,zx0,y); y+=pv.h+18*d; }
    float dy=mo==0?(1-e)*30*d:0, dx=mo==3?(1-e)*getWidth()*0.35f:0;
    c.save(); if(mo==2){float z=0.82f+0.18f*e; c.scale(z,z,getWidth()/2f,y+cl.h/2);}
    if(dx!=0||dy!=0)c.translate(dx,dy);
    drawLay(c,cl,zx0,y); c.restore();
    y+=cl.h; if(nx!=null){ float ny=y+16*d; if(look<12)ny=Math.max(ny,Math.min(getHeight()*0.58f,zy1-nx.h)); drawLay(c,nx,zx0,ny); } }
  void drawLay(Canvas c,Lay o,float x,float y){ if(o==null||o.l==null)return; c.save(); c.translate(x,y); o.l.draw(c); c.restore(); }
  /** Short single-line helper (look label, template name). */
  void text(Canvas c,CharSequence s,float x,float y,float maxH,float size,int color,int alpha,int look,boolean bottom){
    if(s==null||s.length()==0)return; float w=getWidth()-60*d; if(w<=0)return;
    Lay o=measure(s,w,size,color,alpha,look,centreFor(look),1.08f);
    float sc=1; while(o.h>maxH&&o.size>=11*d){ sc*=0.9f; o=measure(s,w,size*sc,color,alpha,look,centreFor(look),1.08f); }
    drawLay(c,o,30*d+x,bottom?y-o.h:y); }

  // ---------- vinyl / legacy decoration ----------
  private void tri(Canvas c,float x,float y,float s,int dir){Path t=new Path();t.moveTo(x-s*dir*0.6f,y-s);t.lineTo(x+s*dir*0.8f,y);t.lineTo(x-s*dir*0.6f,y+s);t.close();c.drawPath(t,p);}
  private void vinyl(Canvas c,int look,int W,int H,long pos,Bitmap art){ float x=W/2f,y=H*0.155f,r=Math.min(W*0.19f,H*0.095f); c.save(); c.rotate((pos%6000)*0.06f,x,y);
    p.setStyle(Paint.Style.FILL); p.setShader(null); p.setColor(0xFF151515); c.drawCircle(x,y,r,p); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(d); p.setColor(0xFF343434); for(float g=r*0.56f;g<r*0.96f;g+=r*0.09f)c.drawCircle(x,y,g,p); p.setStyle(Paint.Style.FILL);
    if(art!=null){Path o=new Path();o.addCircle(x,y,r*0.48f,Path.Direction.CW);c.save();c.clipPath(o);p.setAlpha(255);c.drawBitmap(art,null,new RectF(x-r*0.48f,y-r*0.48f,x+r*0.48f,y+r*0.48f),p);c.restore();} else{p.setColor(AC[look]);c.drawCircle(x,y,r*0.48f,p);}
    p.setColor(BG[look]); c.drawCircle(x,y,r*0.05f,p); p.setColor(0x66FFFFFF); c.drawCircle(x,y-r*0.76f,r*0.035f,p); c.restore(); }
  private void deco(Canvas c,int look,int W,int H){
    p.setStyle(Paint.Style.FILL); p.setShader(null); p.setColor(AC[look]);
    if(DECO[look]==1){p.setAlpha(look==5?255:70); c.drawCircle(W*0.82f,H*(0.21f-0.12f*prog),W*(0.23f+0.012f*(float)Math.sin(SystemClock.elapsedRealtime()/900.0)),p);}
    else if(DECO[look]==2){p.setAlpha(36); for(float y=H*0.08f;y<H*0.94f;y+=34*d)c.drawRect(0,y,W,y+d,p); p.setAlpha(120); c.drawRect(18*d,0,19.5f*d,H,p);}
    else if(DECO[look]==3){p.setAlpha(255); for(int k=0;k<3;k++)c.drawRect(0,H*0.07f+k*13*d,W*Math.min(1,0.25f+prog*0.75f+k*0.04f),H*0.07f+k*13*d+7*d,p);}
    else if(DECO[look]==5){p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1.5f*d); p.setAlpha(170); c.drawRect(14*d,14*d,W-14*d,H-14*d,p); c.drawRect(19*d,19*d,W-19*d,H-19*d,p); p.setStyle(Paint.Style.FILL);} }

  // ---------- icons ----------
  void rr(Canvas c,float x0,float y0,float x1,float y1,float r,int color){ p.setStyle(Paint.Style.FILL); p.setShader(null); p.setColor(color); p.setAlpha(255); c.drawRoundRect(new RectF(x0,y0,x1,y1),r,r,p); }
  void line(Canvas c,float x0,float y0,float x1,float y1,float w,int color){ p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(w); p.setStrokeCap(Paint.Cap.ROUND); p.setColor(color); p.setAlpha(255); c.drawLine(x0,y0,x1,y1,p); p.setStyle(Paint.Style.FILL); }
  void iconSkip(Canvas c,float cx,float cy,float s,int dir,int color){ p.setStyle(Paint.Style.FILL); p.setShader(null); p.setColor(color); p.setAlpha(255);
    tri(c,cx-dir*s*0.25f,cy,s*0.85f,dir); c.drawRect(dir>0?cx+s*0.35f:cx-s*0.75f,cy-s*0.85f,dir>0?cx+s*0.75f:cx-s*0.35f,cy+s*0.85f,p); }
  void iconShuffle(Canvas c,float cx,float cy,float s,int color){ p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(2.1f*d); p.setStrokeCap(Paint.Cap.ROUND); p.setColor(color); p.setAlpha(255);
    Path a=new Path(); a.moveTo(cx-s,cy-s*0.5f); a.cubicTo(cx-s*0.25f,cy-s*0.5f,cx+s*0.25f,cy+s*0.5f,cx+s*0.72f,cy+s*0.5f); c.drawPath(a,p);
    Path b=new Path(); b.moveTo(cx-s,cy+s*0.5f); b.cubicTo(cx-s*0.25f,cy+s*0.5f,cx+s*0.25f,cy-s*0.5f,cx+s*0.72f,cy-s*0.5f); c.drawPath(b,p);
    line(c,cx+s*0.72f,cy+s*0.5f,cx+s*1.08f,cy+s*0.5f,2.1f*d,color); line(c,cx+s*0.72f,cy+s*0.5f,cx+s*0.95f,cy+s*0.18f,2.1f*d,color); line(c,cx+s*0.72f,cy+s*0.5f,cx+s*0.95f,cy+s*0.82f,2.1f*d,color);
    line(c,cx+s*0.72f,cy-s*0.5f,cx+s*1.08f,cy-s*0.5f,2.1f*d,color); line(c,cx+s*0.72f,cy-s*0.5f,cx+s*0.95f,cy-s*0.82f,2.1f*d,color); line(c,cx+s*0.72f,cy-s*0.5f,cx+s*0.95f,cy-s*0.18f,2.1f*d,color);
    p.setStyle(Paint.Style.FILL); }
  void iconRepeat(Canvas c,float cx,float cy,float s,int color,boolean one){ p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(2.1f*d); p.setStrokeCap(Paint.Cap.ROUND); p.setColor(color); p.setAlpha(255);
    RectF oval=new RectF(cx-s,cy-s,cx+s,cy+s); c.drawArc(oval,-55,255,false,p);
    float ex=cx+s*(float)Math.cos(Math.toRadians(200)), ey=cy+s*(float)Math.sin(Math.toRadians(200));
    p.setStyle(Paint.Style.FILL); Path ah=new Path(); ah.moveTo(ex+s*0.42f,ey-s*0.1f); ah.lineTo(ex-s*0.28f,ey+s*0.3f); ah.lineTo(ex+s*0.12f,ey+s*0.48f); ah.close(); c.drawPath(ah,p);
    if(one){ p.setColor(color); p.setTypeface(Typeface.create("sans-serif",Typeface.BOLD)); p.setTextSize(11*d); p.setTextAlign(Paint.Align.CENTER); p.setAlpha(255); c.drawText("1",cx,cy+4*d,p); p.setTextAlign(Paint.Align.LEFT);} }
  void iconVolume(Canvas c,float cx,float cy,float s,float lvl,int color){ p.setStyle(Paint.Style.FILL); p.setShader(null); p.setColor(color); p.setAlpha(255);
    Path sp=new Path(); sp.moveTo(cx-s*0.8f,cy-s*0.28f); sp.lineTo(cx-s*0.25f,cy-s*0.28f); sp.lineTo(cx+s*0.35f,cy-s*0.85f); sp.lineTo(cx+s*0.35f,cy+s*0.85f); sp.lineTo(cx-s*0.25f,cy+s*0.28f); sp.lineTo(cx-s*0.8f,cy+s*0.28f); sp.close(); c.drawPath(sp,p);
    p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1.9f*d); p.setStrokeCap(Paint.Cap.ROUND);
    if(lvl>0.04f){ p.setAlpha((int)(90+150*lvl)); c.drawArc(new RectF(cx+s*0.15f,cy-s*0.5f,cx+s*0.95f,cy+s*0.5f),-52,104,false,p); }
    if(lvl>0.5f){ p.setAlpha(200); c.drawArc(new RectF(cx+s*0.35f,cy-s*0.85f,cx+s*1.55f,cy+s*0.85f),-52,104,false,p); }
    p.setAlpha(255); p.setStyle(Paint.Style.FILL); }
  void iconHeart(Canvas c,float cx,float cy,float s,boolean filled,int color){ Path h=new Path();
    h.moveTo(cx,cy+s*0.88f); h.cubicTo(cx-s*1.45f,cy+s*0.05f,cx-s*0.82f,cy-s*1.05f,cx,cy-s*0.32f);
    h.cubicTo(cx+s*0.82f,cy-s*1.05f,cx+s*1.45f,cy+s*0.05f,cx,cy+s*0.88f); h.close();
    p.setShader(null);
    if(filled){ p.setStyle(Paint.Style.FILL); p.setColor(color); p.setAlpha(255); c.drawPath(h,p); }
    else { p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1.9f*d); p.setColor(color); p.setAlpha(210); c.drawPath(h,p); }
    p.setStyle(Paint.Style.FILL); p.setAlpha(255); }

  // ---------- uniform deck ----------
  void deck(Canvas c,int look,long pos,long dur){
    float W=getWidth(),dh=deckH(),top=deckTop(),x0=12*d,x1=W-12*d,y1=getHeight()-10*d;
    rr(c,x0,top,x1,y1,26*d,0xD90B0B13);
    p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1*d); p.setColor(0x2BFFFFFF); p.setAlpha(255); c.drawRoundRect(new RectF(x0,top,x1,y1),26*d,26*d,p); p.setStyle(Paint.Style.FILL);
    int acc=AC[look];
    // title / artist
    MediaMetadata m=Listener.player==null?null:Listener.player.getMetadata();
    String artist=m==null?"":m.getString(MediaMetadata.METADATA_KEY_ARTIST);
    String title=song+(artist==null||artist.isEmpty()?"":"  ·  "+artist);
    p.setTypeface(Typeface.create("sans-serif-medium",Typeface.BOLD)); p.setTextSize(12.5f*d); p.setColor(0xE6FFFFFF); p.setAlpha(255);
    String shown=TextUtils.ellipsize(title==null?"":title,p,(x1-x0)-48*d,TextUtils.TruncateAt.END).toString();
    p.setTextAlign(Paint.Align.CENTER); c.drawText(shown,W/2f,top+19*d,p); p.setTextAlign(Paint.Align.LEFT);
    // seek line
    float sy=seekY(),tx0=trackX0(),tx1=trackX1();
    float f=dur>0?Math.max(0,Math.min(1,pos/(float)dur)):0; if(dragSeek)f=dragSeekFrac;
    line(c,tx0,sy,tx1,sy,4*d,0x33FFFFFF); if(f>0)line(c,tx0,sy,tx0+(tx1-tx0)*f,sy,4*d,acc);
    p.setColor(0xFFFFFFFF); p.setAlpha(255); c.drawCircle(tx0+(tx1-tx0)*f,sy,7.5f*d,p);
    p.setColor(0xFFD8D8E2); p.setTypeface(Typeface.create("sans-serif",Typeface.NORMAL)); p.setTextSize(11*d);
    long shownPos=dragSeek&&(dur>0)?(long)(dragSeekFrac*dur):pos;
    c.drawText(fmt(shownPos),tx0,sy+19*d,p);
    String tot=fmt(dur); float tw=p.measureText(tot); c.drawText(tot,tx1-tw,sy+19*d,p);
    // transport
    float ty=transportY(),mid=W/2f,u=unit();
    Context ctx=getContext();
    int sh=Deck.shuffleMode(ctx), rp=Deck.repeatMode(ctx);
    int idle=0xB8FFFFFF;
    iconShuffle(c,mid-2*u,ty,13*d,sh==android.support.v4.media.session.PlaybackStateCompat.SHUFFLE_MODE_ALL||sh==android.support.v4.media.session.PlaybackStateCompat.SHUFFLE_MODE_GROUP?acc:idle);
    iconSkip(c,mid-u,ty,11*d,-1,0xFFFFFFFF);
    iconSkip(c,mid+u,ty,11*d,1,0xFFFFFFFF);
    iconRepeat(c,mid+2*u,ty,13*d,rp==android.support.v4.media.session.PlaybackStateCompat.REPEAT_MODE_NONE?idle:acc,rp==android.support.v4.media.session.PlaybackStateCompat.REPEAT_MODE_ONE);
    p.setColor(0xFFFFFFFF); p.setAlpha(255); c.drawCircle(mid,ty,27*d,p);
    p.setColor(0xFF14141C);
    if(Listener.playing()){c.drawRect(mid-8*d,ty-10*d,mid-3*d,ty+10*d,p);c.drawRect(mid+3*d,ty-10*d,mid+8*d,ty+10*d,p);}
    else tri(c,mid,ty,11*d,1);
    // volume + favourite
    float by=bottomY(); float vf=dragVol?dragVolFrac:Deck.volumeFrac(ctx);
    iconVolume(c,36*d,by,12*d,vf,0xE6FFFFFF);
    float vx0=volX0(),vx1=volX1();
    line(c,vx0,by,vx1,by,3.5f*d,0x33FFFFFF); if(vf>0)line(c,vx0,by,vx0+(vx1-vx0)*vf,by,3.5f*d,acc);
    p.setColor(0xFFFFFFFF); p.setAlpha(255); c.drawCircle(vx0+(vx1-vx0)*vf,by,6.5f*d,p);
    boolean fav=Deck.favourite(ctx,Listener.id());
    iconHeart(c,W-48*d,by,13*d,fav,fav?0xFFFF4D6D:0xE6FFFFFF);
    p.setAlpha(255); }
  static int get(Context c,String k){return c.getSharedPreferences("cfg",0).getInt(k,k.equals("size")?1:0);}
  static void put(Context c,String k,int v){c.getSharedPreferences("cfg",0).edit().putInt(k,v).apply();}
  static int look(Context c){return get(c,"look")%NAMES.length;}
  static void look(Context c,int n){put(c,"look",(n+NAMES.length)%NAMES.length);}
  protected void onDraw(Canvas c){
    int look=look(getContext()),W=getWidth(),H=getHeight(); if(W==0||H==0)return;
    MediaMetadata m=Listener.player==null?null:Listener.player.getMetadata();
    String title=Listener.title;
    long dur=m==null?0:m.getLong(MediaMetadata.METADATA_KEY_DURATION);
    String artist=m==null?"":m.getString(MediaMetadata.METADATA_KEY_ARTIST);
    if(!title.equals(song))song=title;
    Bitmap cover=Cover.forSong(getContext(),title,artist,dur);
    long now=SystemClock.elapsedRealtime(); float tSec=now/1000f;
    long pos=Listener.position();
    prog=dur<=0?0:Math.max(0,Math.min(1,pos/(float)dur));
    float zx0,zy0,zx1,zy1,anchorY;
    if(look>=12){ int f=look-12;
      c.drawColor(BG[look]); drawPlate(c,f,tSec); glow(c,f,tSec); scrim(c,f); particles(c,f,tSec);
      drawArt(c,f,cover,tSec);
      float[] z=ZONE[f]; zx0=z[0]*W; zx1=z[2]*W; zy0=z[1]*H; zy1=Math.min(z[3]*H,deckTop()-16*d);
      // keep the art plate clear of the deck too
      anchorY=zy0+(zy1-zy0)*0.36f;
    } else {
      c.drawColor(BG[look]);
      if(look==3&&cover!=null){float k=Math.max(W/(float)cover.getWidth(),H/(float)cover.getHeight())*(1.1f+0.08f*(float)Math.sin(now/7000.0)); p.setAlpha(255); p.setFilterBitmap(true); p.setShader(null);
        c.drawBitmap(cover,null,new RectF((W-cover.getWidth()*k)/2,(H-cover.getHeight()*k)/2,(W+cover.getWidth()*k)/2,(H+cover.getHeight()*k)/2),p); c.drawColor(0xB8000000);}
      deco(c,look,W,H); if(look==0||look==9||look==11)vinyl(c,look,W,H,pos,cover);
      zx0=30*d; zx1=W-30*d; zy0=(look==0||look==9||look==11)?H*0.27f:H*0.13f; zy1=deckTop()-16*d; anchorY=H*0.30f;
    }
    java.util.List<Lyrics.Line> ls=Listener.lines; int i=Listener.index(pos);
    String cur,prev="",next=""; Lyrics.Line curLine=null;
    if(ls.isEmpty()){ if(Listener.plain.isEmpty())cur=Listener.problem(getContext());
      else{String[] a=Listener.plain.split("\n"); int pages=(a.length+5)/6, pg=(int)Math.max(0,Math.min(pages-1,pos*pages/Math.max(1,dur))); StringBuilder b=new StringBuilder(); for(int n=pg*6;n<Math.min(a.length,pg*6+6);n++)b.append(a[n]).append('\n'); cur=b.toString().trim();} }
    else{ curLine=i>=0?ls.get(i):null; cur=curLine!=null&&!curLine.s.isEmpty()?curLine.s:"• • •"; if(i>0)prev=ls.get(i-1).s; if(i+1<ls.size())next=ls.get(i+1).s; }
    if(look==2)cur=cur.toUpperCase();
    if(!cur.equals(line)){line=cur;changed=now;}
    int mo=get(getContext(),"motion"); float t=Math.min(1,(now-changed)/(mo==4?700f:340f)), e=1-(1-t)*(1-t)*(1-t);
    if(look==2&&curLine!=null)curLine=null; // uppercased display keeps original text; highlight only on natural case looks
    lyrics(c,look,curLine,cur,prev,next,pos,zx0,zy0,zx1,zy1,anchorY,t,e,mo);
    deck(c,look,pos,dur);
    if(controls){ if(look!=last){last=look;lookAt=now;}
      if(now-lookAt<1500)text(c,(look+1)+" / "+NAMES.length+"  "+NAMES[look],0,H*0.035f,40*d,13*d,FG[look],200,look,false);}
    postInvalidateDelayed(t<1?16:Listener.playing()?33:250); }
}
