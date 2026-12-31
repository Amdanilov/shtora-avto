package ru.shtora.avto;
import android.content.SharedPreferences;
import android.graphics.*;
import java.io.ByteArrayOutputStream;
import java.util.*;
import org.json.*;

/** Свои надписи и их превращение в кадры 20x20 для шторы. */
final class Texts {
  static final int BASE=10000, W=20;
  static final String[] CN={"Радуга","Белый","Красный","Оранжевый","Жёлтый","Зелёный","Голубой","Синий","Розовый"};
  static final int[] CV={0,0xFFFFFF,0xFF0000,0xFF6000,0xFFD000,0x00FF00,0x00D0FF,0x0030FF,0xFF20A0};
  static final String[] EN={"Бежит влево","Бежит вправо","По буквам вверх","По буквам вниз","По буквам, мигает","По буквам"};
  static final int[] EV={1,2,3,4,5,0};
  static final class T { int id,color,effect,speed,frame; String t; }
  static final ArrayList<T> all=new ArrayList<T>();

  static void load(SharedPreferences p){
    all.clear();
    try{ JSONArray a=new JSONArray(p.getString("texts","[]"));
      for(int i=0;i<a.length();i++){ JSONObject o=a.getJSONObject(i); T t=new T(); t.id=o.getInt("id"); t.t=o.getString("t"); t.color=o.getInt("c"); t.effect=o.getInt("e"); t.speed=o.getInt("s"); t.frame=o.optInt("f",0); all.add(t); }
    }catch(JSONException e){}
  }
  static void save(SharedPreferences p){
    JSONArray a=new JSONArray();
    try{ for(T t:all) a.put(new JSONObject().put("id",t.id).put("t",t.t).put("c",t.color).put("e",t.effect).put("s",t.speed).put("f",t.frame)); }catch(JSONException e){}
    p.edit().putString("texts",a.toString()).apply();
  }
  static T find(int item){ for(T t:all) if(t.id==item-BASE) return t; return null; }
  static int nextId(){ int m=0; for(T t:all) m=Math.max(m,t.id); return m+1; }

  static final String[] FN={"Плюсики","Кирпичики","Волна","Полосы","Сердечки","Уголки","Без узора"};
  static final int FTOP=3; // строки 3..16 под текст, по три сверху и снизу под узор
  static final HashMap<Character,byte[]> glyphs=new HashMap<Character,byte[]>(); // [ширина, 14 строк]
  static void font(android.content.res.AssetManager m){
    if(!glyphs.isEmpty()) return;
    try{ java.io.DataInputStream in=new java.io.DataInputStream(new java.io.BufferedInputStream(m.open("f.bin")));
      try{ while(true){ int c=in.readUnsignedShort(); byte[] g=new byte[15]; in.readFully(g); glyphs.put((char)c,g); } }catch(java.io.EOFException e){} in.close();
    }catch(java.io.IOException e){}
  }
  static byte[] sys(char ch){ // буквы нет в точечном шрифте
    byte[] g=new byte[15]; Paint p=new Paint(); p.setAntiAlias(false); p.setTextSize(11); p.setColor(-1);
    Bitmap b=Bitmap.createBitmap(8,14,Bitmap.Config.ARGB_8888); new Canvas(b).drawText(String.valueOf(ch),0,11,p);
    g[0]=(byte)Math.max(1,Math.min(8,Math.round(p.measureText(String.valueOf(ch)))));
    for(int y=0;y<14;y++) for(int x=0;x<8;x++) if(Color.alpha(b.getPixel(x,y))>127) g[y+1]|=(byte)(128>>x);
    glyphs.put(ch,g); return g;
  }
  /** Точки надписи: [строка][столбец], ширина кратна 20. */
  static int[][] raster(T x){
    boolean run=x.effect<2; int n=x.t.length(), w=0; byte[][] g=new byte[n][]; int[] at=new int[n];
    for(int i=0;i<n;i++){ g[i]=glyphs.get(x.t.charAt(i)); if(g[i]==null) g[i]=sys(x.t.charAt(i));
      if(run){ at[i]=w; w+=g[i][0]+2; } else at[i]=i*W+(W-g[i][0])/2; }
    if(!run) w=n*W;
    int[][] r=new int[W][Math.max(1,(w+W-1)/W)*W];
    for(int i=0;i<n;i++) for(int y=0;y<14;y++) for(int c=0;c<g[i][0];c++) if((g[i][y+1]&(128>>c))!=0){
      int gx=at[i]+c, col=CV[x.color]; if(x.color==0) col=Color.HSVToColor(new float[]{(gx/4*24)%360,1,1})&0xFFFFFF;
      r[FTOP+y][gx]=col; }
    return r;
  }
  static byte[] part(int[][] r,int from,boolean right){
    byte[] d=new byte[W*W*3]; int k=0;
    for(int i=0;i<W;i++) for(int y=0;y<W;y++,k+=3){ int c=r[y][from+(right?W-1-i:i)]; d[k]=(byte)(c>>16); d[k+1]=(byte)(c>>8); d[k+2]=(byte)c; }
    return rle(d);
  }
  /** Кадры: столбцы слева направо, в столбце точки сверху вниз, затем сжатие повторов. */
  static List<byte[]> frames(T x){ int[][] r=raster(x); List<byte[]> o=new ArrayList<byte[]>(); for(int f=0;f<r[0].length;f+=W) o.add(part(r,f,false)); return o; }

  static final int[] RB={0xFF0000,0xFF8000,0xFFFF00,0x00FF00,0x00FFFF,0x0050FF,0xFF00FF};
  static void dot(int[][] p,int x,int y,int c){ if(x>=0&&x<W&&y>=0&&y<W) p[y][x]=c; }
  static void line(int[][] p,int x,int y,int n,int c){ for(int i=0;i<n;i++) dot(p,x+i,y,c); }
  /** Узор сверху и снизу. */
  static int[][] border(int f){
    int[][] p=new int[W][W]; int B=W-1;
    if(f==0){ int[] a={0xACCAFF,0xFF30DC,0x7E50FF,0xFF2A00}, m={0x50FF40,0xFF2A00,0xFF30DC,0xFFE600};
      for(int x=0,i=0;x<W;x+=4,i=(i+1)%4) for(int y=1;y<W;y+=B-2){ dot(p,x+1,y,m[i]); dot(p,x,y,a[i]); dot(p,x+2,y,a[i]); dot(p,x+1,y-1,a[i]); dot(p,x+1,y+1,a[i]); } }
    else if(f==1){ int g=0x23DC1C,o=0xFF6600; for(int x=0;x<W;x+=4) for(int s=0;s<2;s++){ int a=s==0?0:B,d=s==0?1:-1;
      dot(p,x+2,a,g); dot(p,x,a+d,g); dot(p,x+2,a+d,g); dot(p,x+1,a+2*d,g); dot(p,x+2,a+2*d,o); } }
    else if(f==2) for(int x=0;x<W;x+=4) for(int s=0;s<2;s++){ int a=s==0?0:B,d=s==0?1:-1,c=0xFF00FF; dot(p,x,a,c); dot(p,x+1,a+d,c); dot(p,x+2,a+2*d,c); dot(p,x+3,a+d,c); }
    else if(f==3){ int c=0xFF00FF,e=0x00FFFF; line(p,0,0,W,c); line(p,0,1,W,e); line(p,0,B-1,W,e); line(p,0,B,W,c); for(int x=2;x<W;x+=5){ dot(p,x,2,e); dot(p,x,B-2,e); } }
    else if(f==4) for(int x=0,i=0;x<W;x+=5,i++){ int c=RB[(i+5)%7]; dot(p,x,0,c); dot(p,x+2,0,c); line(p,x,1,3,c); dot(p,x+1,2,c); dot(p,x,B-2,c); dot(p,x+2,B-2,c); line(p,x,B-1,3,c); dot(p,x+1,B,c); }
    else if(f==5) for(int x=0,i=0;x<W;x+=5,i++){ int c=RB[(i+3)%7],e=RB[(i+6)%7]; dot(p,x,0,c); line(p,x+1,1,2,c); dot(p,x,2,c); dot(p,x,B-2,e); line(p,x+1,B-1,2,e); dot(p,x,B,e); }
    return p;
  }
  static Bitmap preview(T x,int cols){
    int[][] r=raster(x), b=border(x.frame); int w=Math.min(cols,r[0].length), q=6; Bitmap m=Bitmap.createBitmap(cols*q,W*q,Bitmap.Config.ARGB_8888); Canvas c=new Canvas(m); c.drawColor(0xFF000000); Paint p=new Paint(1);
    int off=(cols-w)/2;
    for(int y=0;y<W;y++) for(int i=0;i<cols;i++){ int v=y<3||y>16?b[y][i%W]:i>=off&&i<off+w?r[y][i-off]:0; p.setColor(v==0?0xFF1C1B26:0xFF000000|v); c.drawCircle(i*q+q/2f,y*q+q/2f,q*.4f,p); }
    return m;
  }
  static byte[] rle(byte[] d){
    ByteArrayOutputStream o=new ByteArrayOutputStream();
    for(int i=0;i<d.length;){ int n=1; while(i+n*3<d.length&&n<255&&d[i]==d[i+n*3]&&d[i+1]==d[i+n*3+1]&&d[i+2]==d[i+n*3+2]) n++;
      o.write(n); o.write(d[i]); o.write(d[i+1]); o.write(d[i+2]); i+=n*3; }
    return o.toByteArray();
  }
  static final class Pack { byte[] b; int seq; boolean last; }
  static List<Pack> packs(List<byte[]> fr,int limit){
    List<Pack> r=new ArrayList<Pack>(); int seq=0;
    for(byte[] d:fr){ int parts=(d.length+limit-1)/limit;
      for(int i=0;i<parts;i++,seq++){ int off=i*limit,len=Math.min(limit,d.length-off); byte[] b=new byte[len+7];
        b[0]=0x55; b[1]=(byte)0xB1; b[2]=(byte)(seq>>8); b[3]=(byte)seq; b[4]=(byte)parts; b[5]=(byte)(len>>8); b[6]=(byte)len;
        System.arraycopy(d,off,b,7,len); Pack k=new Pack(); k.b=b; k.seq=seq; k.last=i==parts-1; r.add(k); } }
    return r;
  }
  static byte[] end(T x,int frames){ int c=Math.min(65535,frames*64); return Proto.f(0x55,0xB6,3,EV[x.effect],Math.max(1,Math.min(10,x.speed)),c&255,c>>8,0x88); }
  static byte[] set(int sub,int p){ return Proto.f(0x55,0xD7,sub,p,255,255,255,255,255,255); }
}
