package com.ahmed.lyrics;
import java.util.*;
class Words {
  static String save(List<Lyrics.Line> ls){StringBuilder b=new StringBuilder();for(Lyrics.Line l:ls){if(l.w!=null)for(long t:l.w)b.append(t).append(',');b.append(';');}return b.toString();}
  static boolean load(String s,List<Lyrics.Line> ls){if(s==null)return false;String[] p=s.split(";",-1);if(p.length<ls.size())return false;
    for(int i=0;i<ls.size();i++){if(p[i].isEmpty())continue;String[] v=p[i].split(",");long[] w=new long[v.length];for(int k=0;k<v.length;k++)w[k]=Long.parseLong(v[k]);ls.get(i).w=w;}return true;}
  static int weight(String w){int n=0;boolean v=false;for(char c:w.toLowerCase().toCharArray()){boolean is="aeiouy".indexOf(c)>=0;if(is&&!v)n++;v=is;}return n>0?n:Math.max(1,w.length()/2);}
  /** Start of every word (lyric-clock ms). Dynamic programming: pick ordered audio onsets, penalised by distance from the syllable estimate. */
  static void align(float[] on,List<Lyrics.Line> ls,long shift){
    for(int i=0;i<ls.size();i++){ Lyrics.Line l=ls.get(i); if(l.w!=null||l.s.isEmpty())continue;
      String[] w=l.s.split("\\s+"); int n=w.length,total=0; for(String x:w)total+=weight(x);
      long gap=(i+1<ls.size()?ls.get(i+1).t:l.t+5000)-l.t, span=Math.max(1,Math.min(gap*9/10,total*450L));
      long[] at=new long[n]; double[] e=new double[n]; int c=0; for(int k=0;k<n;k++){e[k]=span*(double)c/total;at[k]=l.t+(long)e[k];c+=weight(w[k]);}
      l.w=at; int a=(int)((l.t+shift)/20), F=(int)(Math.min(gap,span+1200)/20);
      if(on==null||a<0||a+F>on.length||F<n*4+1||n<2)continue;
      float max=1e-6f; for(int f=0;f<F;f++)max=Math.max(max,on[a+f]);
      double[][] D=new double[n][F]; int[][] from=new int[n][F];
      for(double[] r:D)Arrays.fill(r,-1e18); D[0][0]=0;
      for(int k=1;k<n;k++){ double best=-1e18; int arg=0, sig=(int)Math.max(12,span*weight(w[k])/total/20);
        for(int f=4;f<F;f++){ if(D[k-1][f-4]>best){best=D[k-1][f-4];arg=f-4;}
          double d=(f-e[k]/20)/sig; D[k][f]=best+on[a+f]/max-0.5*d*d; from[k][f]=arg; }}
      int f=0; for(int j=1;j<F;j++)if(D[n-1][j]>D[n-1][f])f=j;
      for(int k=n-1;k>0;k--){at[k]=l.t+f*20L;f=from[k][f];}
    }
  }
}
