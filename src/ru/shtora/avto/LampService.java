package ru.shtora.avto;
import android.app.*;
import android.bluetooth.*;
import android.content.*;
import android.os.*;
import java.util.*;

/** Держит связь со шторой и переключает режимы по таймеру. */
public class LampService extends Service {
  static final UUID SVC=UUID.fromString("0000fff0-0000-1000-8000-00805f9b34fb");
  static final UUID WR=UUID.fromString("0000fff3-0000-1000-8000-00805f9b34fb");
  static final UUID NT=UUID.fromString("0000fff4-0000-1000-8000-00805f9b34fb");
  static final UUID CCC=UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
  static final String STOP="ru.shtora.avto.STOP";
  static LampService self;
  static Runnable listener;

  final Handler h=new Handler(Looper.getMainLooper());
  final ArrayDeque<byte[]> queue=new ArrayDeque<byte[]>();
  SharedPreferences prefs;
  BluetoothGatt gatt; BluetoothGattCharacteristic ch;
  boolean ready, wanted, running, pumping;
  String status="Не подключено", current="";
  int pos=-1, tries=0, lastItem=-1;
  PowerManager.WakeLock wl;

  class LB extends Binder {}
  @Override public IBinder onBind(Intent i){ return new LB(); }
  @Override public void onCreate(){
    self=this; prefs=getSharedPreferences("p",MODE_PRIVATE); Texts.load(prefs); Texts.font(getAssets());
    wl=((PowerManager)getSystemService(POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"shtora:auto");
    wl.setReferenceCounted(false);
  }
  @Override public int onStartCommand(Intent i,int fl,int id){
    if(i!=null && STOP.equals(i.getAction())) stopAuto();
    return START_NOT_STICKY;
  }
  @Override public void onDestroy(){ h.removeCallbacksAndMessages(null); closeGatt(); if(wl.isHeld()) wl.release(); self=null; }

  void say(String s){ status=s; changed(); }
  void changed(){ if(listener!=null) listener.run(); }

  void connect(String mac){ prefs.edit().putString("mac",mac).apply(); wanted=true; tries=0; open(); }
  final Runnable reopen=new Runnable(){ public void run(){ open(); } };
  final Runnable timeout=new Runnable(){ public void run(){ if(!ready) lost(); } };

  void open(){
    h.removeCallbacks(reopen); h.removeCallbacks(timeout); closeGatt();
    String mac=prefs.getString("mac",null);
    BluetoothAdapter a=BluetoothAdapter.getDefaultAdapter();
    if(mac==null||!wanted) return;
    if(a==null||!a.isEnabled()){ say("Включите Bluetooth"); h.postDelayed(reopen,5000); return; }
    say("Подключаюсь…");
    try{
      gatt=a.getRemoteDevice(mac).connectGatt(this,false,cb,BluetoothDevice.TRANSPORT_LE);
      h.postDelayed(timeout,15000);
    }catch(SecurityException e){ wanted=false; say("Нет разрешения на Bluetooth"); }
  }
  void closeGatt(){
    ready=false; ch=null; queue.clear(); mtu=23; endText(false);
    BluetoothGatt g=gatt; gatt=null;
    if(g!=null) try{ g.disconnect(); g.close(); }catch(Exception e){}
  }
  void lost(){
    h.removeCallbacks(timeout); closeGatt();
    if(!wanted) return;
    tries++;
    if(!running && tries>=4){ wanted=false; say("Не удалось подключиться. Закройте LotusLamp X и попробуйте снова"); return; }
    say("Связь потеряна, пробую снова…");
    h.removeCallbacks(reopen); h.postDelayed(reopen,Math.min(30000,2000*tries));
  }

  final BluetoothGattCallback cb=new BluetoothGattCallback(){
    @Override public void onConnectionStateChange(final BluetoothGatt g,final int st,final int ns){
      h.post(new Runnable(){ public void run(){
        if(g!=gatt) return;
        log("conn st "+st+" -> "+ns);
        if(ns==BluetoothProfile.STATE_CONNECTED && st==0){
          // как в LotusLamp X
          h.postDelayed(new Runnable(){ public void run(){
            if(g!=gatt) return;
            asked=false;
            if(!g.requestMtu(512)) discover(g);
            else h.postDelayed(new Runnable(){ public void run(){ discover(g); }},2500);
          }},400);
        } else if(ns==BluetoothProfile.STATE_DISCONNECTED) lost();
      }});
    }
    @Override public void onMtuChanged(final BluetoothGatt g,final int mtu,final int st){
      h.post(new Runnable(){ public void run(){ log("mtu "+mtu+" st "+st); LampService.this.mtu=st==0?mtu:23; discover(g); }});
    }
    @Override public void onServicesDiscovered(final BluetoothGatt g,int st){
      h.post(new Runnable(){ public void run(){
        if(g!=gatt||ready) return;
        BluetoothGattService s=g.getService(SVC);
        ch=s==null?null:s.getCharacteristic(WR);
        h.removeCallbacks(timeout);
        for(BluetoothGattService x:g.getServices()) for(BluetoothGattCharacteristic c:x.getCharacteristics())
          log(id(x.getUuid())+"/"+id(c.getUuid())+" props "+Integer.toHexString(c.getProperties()));
        if(ch==null){ wanted=false; stopAuto(); closeGatt(); say("Другой тип контроллера. Скопируйте отчёт"); return; }
        BluetoothGattCharacteristic n=s.getCharacteristic(NT);
        if(n!=null) try{
          g.setCharacteristicNotification(n,true);
          BluetoothGattDescriptor d=n.getDescriptor(CCC);
          if(d!=null){ d.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE); g.writeDescriptor(d); }
        }catch(SecurityException e){}
        h.postDelayed(new Runnable(){ public void run(){
          if(g!=gatt||ready) return;
          ready=true; tries=0; say("Подключено");
          send(Proto.clock());
          if(running && lastItem>=0) apply(lastItem);
        }},700);
      }});
    }
    @Override public void onCharacteristicWrite(BluetoothGatt g,BluetoothGattCharacteristic c,final int st){
      h.post(new Runnable(){ public void run(){ log("  st "+st); }});
    }
    @Override public void onCharacteristicChanged(BluetoothGatt g,BluetoothGattCharacteristic c){
      final byte[] v=c.getValue(); h.post(new Runnable(){ public void run(){ log("<- "+hex(v)); if(v!=null&&v.length>=3&&v[0]==0x66) ack((v[1]&255)<<8|v[2]&255); }});
    }
  };
  boolean asked;
  void discover(BluetoothGatt g){ if(g==gatt && !asked && !ready){ asked=true; g.discoverServices(); } }

  final ArrayDeque<String> logs=new ArrayDeque<String>();
  void log(String l){ logs.add(l); if(logs.size()>140) logs.poll(); }
  static String id(UUID u){ return u.toString().substring(4,8); }
  static String hex(byte[] b){ if(b==null) return "-"; StringBuilder o=new StringBuilder(); for(byte x:b) o.append(String.format("%02X",x)); return o.toString(); }

  void send(byte[] b){ if(!ready) return; queue.add(b); if(!pumping){ pumping=true; h.post(pump); } }
  int fails=0;
  final Runnable pump=new Runnable(){ public void run(){
    byte[] b=queue.peek();
    if(b==null||!ready||ch==null){ pumping=false; return; }
    boolean ok=false;
    try{
      int pr=ch.getProperties(); boolean canNo=(pr&BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE)!=0;
      ch.setWriteType(canNo?BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE:BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
      ch.setValue(b); ok=gatt.writeCharacteristic(ch);
    }catch(SecurityException e){}
    if(ok||++fails>5){ log("-> "+(b.length>24?hex(Arrays.copyOf(b,12))+"… "+b.length+" б":hex(b))+(ok?"":" ОШИБКА")); queue.poll(); fails=0; }
    h.postDelayed(this,120);
  }};

  /** Код пункта: режим = номер, картинка = 1000 + номер. */
  void apply(int item){
    dropText(); lastItem=item; current=Items.title(item);
    if(item>=Texts.BASE) startText(Texts.find(item));
    else send(item>=1000?Proto.picture(item-1000):Proto.mode(item));
    changed();
  }

  // Загрузка надписи: каждый кусок ждёт ответа 66 с его номером, конец кадра ещё и 66FFFF
  int mtu=23, pi, comps, tries2; boolean got, ending, border; Texts.T cur; List<Texts.Pack> packs; int frames;
  void startText(Texts.T x){
    if(x==null||x.t.length()==0||!ready){ schedule(); return; }
    List<byte[]> f=Texts.frames(x); frames=f.size(); packs=Texts.packs(f,Math.max(12,Math.min(500,mtu-10))); cur=x; tries2=0; ending=false; border=false;
    log("## текст, кадров "+frames+", кусков "+packs.size()); pi=0; push();
  }
  void push(){ got=false; comps=0; send(packs.get(pi).b); h.removeCallbacks(late); h.postDelayed(late,2500); }
  final Runnable late=new Runnable(){ public void run(){
    if(cur==null) return;
    if(ending){ sent(); return; }
    log("нет ответа на кусок "+pi);
    if(++tries2<3){ pi=0; push(); } else endText(true);
  }};
  void ack(int seq){
    if(cur==null) return;
    if(ending){ if(seq==0xFFFF){ h.removeCallbacks(late); h.postDelayed(late,150); } return; }
    Texts.Pack p=packs.get(pi);
    if(seq==p.seq) got=true; else if(seq==0xFFFF) comps++; else return;
    if(p.last ? (got&&comps>0||comps>1) : got) {
      if(++pi<packs.size()) push();
      else { ending=true; send(border?Proto.f(0x55,0xB6,4,0,0,0,0,0x88):Texts.end(cur,frames)); h.removeCallbacks(late); h.postDelayed(late,1000); }
    }
  }
  /** Надпись загружена: теперь узор, если выбран, и цвета. */
  void sent(){
    if(cur==null) return;
    if(!border && cur.frame<6){
      border=true; ending=false; tries2=0; pi=0;
      send(Texts.set(6,255)); packs=Texts.packs(Collections.singletonList(Texts.part(Texts.border(cur.frame),0,true)),Math.max(12,Math.min(500,mtu-10))); push();
    } else finishText();
  }
  void finishText(){
    if(cur==null) return;
    int c=Texts.CV[cur.color];
    if(cur.color==0) send(Texts.set(3,0)); else send(Proto.f(0x55,0xD7,1,c>>16&255,c>>8&255,c&255,255,255,255,255));
    if(cur.frame<6){ send(Texts.set(4,0)); send(Texts.set(5,1)); } else { send(Texts.set(5,0)); send(Texts.set(4,0)); }
    endText(false);
  }
  void dropText(){ cur=null; h.removeCallbacks(late); }
  void endText(boolean failed){
    if(cur==null) return; dropText();
    if(failed){ log("текст не загружен"); say("Текст не загрузился. Скопируйте отчёт"); }
    schedule();
  }
  void schedule(){ h.removeCallbacks(tick); if(running) h.postDelayed(tick,prefs.getInt("sec",30)*1000L); }

  static ArrayList<Integer> picked(SharedPreferences p){
    ArrayList<Integer> l=new ArrayList<Integer>();
    for(String s:p.getString("list3","").split(",")) if(s.length()>0) l.add(Integer.parseInt(s));
    return l;
  }
  void startAuto(){
    running=true; pos=-1; wl.acquire();
    startForeground(1,build());
    if(!ready && !wanted){ wanted=true; tries=0; open(); }
    send(Proto.power(true)); h.removeCallbacks(tick); h.post(tick);
  }
  void stopAuto(){
    running=false; h.removeCallbacks(tick);
    if(wl.isHeld()) wl.release();
    stopForeground(true); stopSelf(); changed();
  }
  final Runnable tick=new Runnable(){ public void run(){
    if(!running) return;
    ArrayList<Integer> l=picked(prefs);
    if(l.isEmpty()){ stopAuto(); return; }
    int n=l.size();
    if(prefs.getBoolean("shuffle",false) && n>1){
      int next=new Random().nextInt(n-1); if(pos>=0 && next>=pos) next++; pos=next;
    } else pos=(pos+1)%n;
    int it=l.get(pos); apply(it);
    if(it<Texts.BASE) schedule(); // для текста отсчёт идёт после загрузки
  }};

  Notification build(){
    NotificationManager nm=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);
    Notification.Builder b=new Notification.Builder(this);
    if(Build.VERSION.SDK_INT>=26) try{ // классы новее, чем SDK сборки
      Class<?> c=Class.forName("android.app.NotificationChannel");
      Object nc=c.getConstructor(String.class,CharSequence.class,int.class).newInstance("quiet","Работа в фоне",1); // самая низкая важность
      c.getMethod("setShowBadge",boolean.class).invoke(nc,false);
      c.getMethod("setSound",android.net.Uri.class,android.media.AudioAttributes.class).invoke(nc,null,null);
      NotificationManager.class.getMethod("deleteNotificationChannel",String.class).invoke(nm,"auto");
      NotificationManager.class.getMethod("createNotificationChannel",c).invoke(nm,nc);
      Notification.Builder.class.getMethod("setChannelId",String.class).invoke(b,"quiet");
    }catch(Exception e){ throw new RuntimeException(e); }
    PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE);
    PendingIntent stop=PendingIntent.getService(this,1,new Intent(this,LampService.class).setAction(STOP),PendingIntent.FLAG_IMMUTABLE);
    return b.setSmallIcon(android.R.drawable.ic_menu_rotate).setContentTitle("Автосмена шторы")
      .setContentText("Работает в фоне").setPriority(Notification.PRIORITY_MIN).setOnlyAlertOnce(true).setShowWhen(false).setVisibility(Notification.VISIBILITY_SECRET).setOngoing(true).setContentIntent(open).addAction(0,"Остановить",stop).build();
  }
}
