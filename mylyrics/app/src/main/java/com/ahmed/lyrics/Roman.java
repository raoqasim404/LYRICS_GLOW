package com.ahmed.lyrics;
/** Hindi (Devanagari) text written out in Roman letters. Other text is returned unchanged. */
class Roman {
  private static final String CONS="कखगघङचछजझञटठडढणतथदधनपफबभमयरलवशषसह";
  private static final String[] C="k kh g gh n ch chh j jh n t th d dh n t th d dh n p ph b bh m y r l v sh sh s h".split(" ");
  private static final String VOW="अआइईउऊऋएऐओऔऑ", MAT="ािीुूृेैोौॉ";
  private static final String[] V="a aa i ee u oo ri e ai o au o".split(" "), M="a i ee u oo ri e ai o au o".split(" ");
  static String text(String in){
    if(in==null||!in.matches("(?s).*[\\u0900-\\u097F].*"))return in;
    String s=java.text.Normalizer.normalize(in,java.text.Normalizer.Form.NFD); StringBuilder o=new StringBuilder(); int n=s.length(); boolean vowelBefore=false;
    for(int i=0;i<n;i++){ char c=s.charAt(i); int k=CONS.indexOf(c);
      if(k>=0){ String r=C[k]; int j=i+1;
        if(j<n&&s.charAt(j)=='़'){ r=c=='क'?"q":c=='ज'?"z":c=='फ'?"f":c=='ड'?"r":c=='ढ'?"rh":c=='ग'?"gh":r; j++; }
        o.append(r); char x=j<n?s.charAt(j):' '; int m=MAT.indexOf(x);
        if(m>=0){o.append(M[m]);vowelBefore=true;i=j;}
        else if(x=='्'){vowelBefore=false;i=j;}
        else{ boolean end=!(x>='\u0900'&&x<='\u0963'); boolean drop=end?o.length()>r.length()&&letterBefore(s,i):vowelBefore&&CONS.indexOf(x)>=0&&j+1<n&&MAT.indexOf(s.charAt(j+1))>=0;
          if(!drop)o.append('a'); vowelBefore=!drop; i=j-1; }
      } else if(VOW.indexOf(c)>=0){o.append(V[VOW.indexOf(c)]);vowelBefore=true;}
      else if(c=='ं'||c=='ँ')o.append('n'); else if(c=='ः')o.append('h'); else if(c=='।'||c=='॥')o.append('.');
      else if(c>='०'&&c<='९')o.append((char)('0'+c-'०')); else if(c=='़'||c=='्')continue; else{o.append(c);vowelBefore=false;} }
    return o.toString(); }
  private static boolean letterBefore(String s,int i){return i>0&&s.charAt(i-1)>='\u0900'&&s.charAt(i-1)<='\u0963';}
  static boolean indic(String s){return s!=null&&s.matches("(?s).*[\\u0900-\\u097F].*");}
  /** Only scripts that can be shown: Latin, Urdu (Arabic) and Hindi, which is converted. */
  static boolean readable(String s){ if(s==null)return false; for(int i=0;i<s.length();i++){char c=s.charAt(i); if(!Character.isLetter(c))continue; Character.UnicodeScript u=Character.UnicodeScript.of(c);
      if(u!=Character.UnicodeScript.LATIN&&u!=Character.UnicodeScript.ARABIC&&u!=Character.UnicodeScript.DEVANAGARI&&u!=Character.UnicodeScript.COMMON)return false;} return true; }
  static String fix(String s){return text(s);}
}
