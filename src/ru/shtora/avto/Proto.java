package ru.shtora.avto;
import java.util.Calendar;
/** Команды штор ELK-LAMPLS (кадры 55 ..). */
final class Proto {
  static byte[] f(int... v){ byte[] b=new byte[v.length]; for(int i=0;i<v.length;i++) b[i]=(byte)v[i]; return b; }
  static byte[] picture(int n){ return f(0x55,0xB4,n&255,n>>8&255); }
  static byte[] mode(int n){ return f(0x55,0xD4,n,1,255,255,255,255,255,255,255); }
  static byte[] power(boolean on){ return f(0x55,0xB2,on?1:0); }
  static byte[] bright(int v){ return f(0x55,0xB8,Math.max(1,Math.min(100,v)),255,255,255,255,255,255,255); }
  static byte[] clock(){ Calendar c=Calendar.getInstance();
    return f(0x55,6,0xC1,c.get(Calendar.HOUR_OF_DAY),c.get(Calendar.MINUTE),c.get(Calendar.SECOND),c.get(Calendar.DAY_OF_WEEK)-1,255,255); }
}
