package ru.shtora.avto;
import android.Manifest;
import android.app.*;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.*;
import android.location.LocationManager;
import android.os.*;
import android.util.LruCache;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;

public class MainActivity extends Activity {
  static final int BG=0xFF14132B, CARD=0xFF25234A, ACC=0xFF7C5CFF, TXT=0xFFF2F1FF, DIM=0xFFB4B1D6, GOLD=0xFFFFD35C;
  static final int[] SECS={5,10,15,30,60,120,300,600};
  static final String[] SECN={"5 секунд","10 секунд","15 секунд","30 секунд","1 минута","2 минуты","5 минут","10 минут"};
  static final String[] TABS={"Анимации","Картинки","Режимы","Текст","Мои"};
  SharedPreferences prefs; LampService s; Handler h=new Handler(Looper.getMainLooper());
  TextView status,hint; Button connect,start; Button[] tabs=new Button[5];
  int tab=0; ArrayList<Object> rows=new ArrayList<Object>(); ArrayList<Integer> picked; BaseAdapter ad;
  BluetoothLeScanner scanner; AlertDialog dlg;
  Context lotus; final ExecutorService io=Executors.newFixedThreadPool(2);
  final LruCache<Integer,Drawable> pics=new LruCache<Integer,Drawable>(120);
  final Set<Integer> none=Collections.newSetFromMap(new ConcurrentHashMap<Integer,Boolean>()), busy=new HashSet<Integer>();

  final ServiceConnection sc=new ServiceConnection(){
    public void onServiceConnected(ComponentName n,IBinder b){ s=LampService.self; refresh(); }
    public void onServiceDisconnected(ComponentName n){ s=null; }
  };
  int dp(int v){ return Math.round(v*getResources().getDisplayMetrics().density); }
  GradientDrawable round(int c){ GradientDrawable g=new GradientDrawable(); g.setColor(c); g.setCornerRadius(dp(14)); return g; }
  Button btn(String t,int c,View.OnClickListener l){
    Button b=new Button(this); b.setText(t); b.setAllCaps(false); b.setTextColor(TXT); b.setTextSize(16);
    b.setBackground(round(c)); b.setStateListAnimator(null); b.setMinHeight(dp(50)); b.setMinWidth(0); b.setMinimumWidth(0); b.setOnClickListener(l); return b;
  }
  TextView text(String t,int size,int c){ TextView v=new TextView(this); v.setText(t); v.setTextSize(size); v.setTextColor(c); return v; }
  LinearLayout.LayoutParams lp(int top){ LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2); p.topMargin=dp(top); return p; }
  LinearLayout.LayoutParams col(int left){ LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,dp(48),1); p.leftMargin=dp(left); return p; }
  void toast(String t){ Toast.makeText(this,t,Toast.LENGTH_LONG).show(); }

  @Override protected void onCreate(Bundle st){
    super.onCreate(st);
    prefs=getSharedPreferences("p",MODE_PRIVATE); picked=LampService.picked(prefs); Texts.load(prefs); Texts.font(getAssets());
    try{ lotus=createPackageContext("com.szelk.ledlamppro",0); }catch(Exception e){}
    getWindow().setStatusBarColor(BG); getWindow().setNavigationBarColor(BG);
    LinearLayout top=new LinearLayout(this); top.setOrientation(LinearLayout.VERTICAL); top.setPadding(dp(16),dp(12),dp(16),dp(8));
    top.addView(text("Штора: автосмена",24,TXT));
    status=text("",15,DIM); top.addView(status,lp(4));
    connect=btn("",CARD,new View.OnClickListener(){ public void onClick(View v){ find(); }}); top.addView(connect,lp(12));
    start=btn("",ACC,new View.OnClickListener(){ public void onClick(View v){ toggle(); }}); top.addView(start,lp(8));
    LinearLayout pw=new LinearLayout(this);
    pw.addView(btn("Включить",CARD,new View.OnClickListener(){ public void onClick(View v){ if(ok()) s.send(Proto.power(true)); }}),col(0));
    pw.addView(btn("Выключить",CARD,new View.OnClickListener(){ public void onClick(View v){ if(ok()){ if(s.running) s.stopAuto(); s.send(Proto.power(false)); } }}),col(8));
    top.addView(pw,lp(8));

    LinearLayout row=new LinearLayout(this); row.setGravity(Gravity.CENTER_VERTICAL);
    row.addView(text("Менять каждые",16,TXT));
    Spinner sp=new Spinner(this);
    ArrayAdapter<String> sa=new ArrayAdapter<String>(this,android.R.layout.simple_spinner_item,SECN);
    sa.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item); sp.setAdapter(sa);
    int cur=prefs.getInt("sec",30); for(int i=0;i<SECS.length;i++) if(SECS[i]==cur) sp.setSelection(i);
    sp.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
      public void onItemSelected(AdapterView<?> a,View v,int i,long id){ prefs.edit().putInt("sec",SECS[i]).apply(); }
      public void onNothingSelected(AdapterView<?> a){}
    });
    row.addView(sp,new LinearLayout.LayoutParams(0,dp(48),1)); top.addView(row,lp(8));
    Switch sh=new Switch(this); sh.setText("В случайном порядке"); sh.setTextSize(16); sh.setTextColor(TXT); sh.setMinHeight(dp(48));
    sh.setChecked(prefs.getBoolean("shuffle",false));
    sh.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener(){ public void onCheckedChanged(CompoundButton b,boolean on){ prefs.edit().putBoolean("shuffle",on).apply(); }});
    top.addView(sh,lp(0));
    LinearLayout br=new LinearLayout(this); br.setGravity(Gravity.CENTER_VERTICAL); br.addView(text("Яркость",16,TXT));
    SeekBar sb=new SeekBar(this); sb.setMax(99); sb.setProgress(prefs.getInt("bright",100)-1); sb.setContentDescription("Яркость");
    sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
      public void onProgressChanged(SeekBar b,int v,boolean u){} public void onStartTrackingTouch(SeekBar b){}
      public void onStopTrackingTouch(SeekBar b){ int v=b.getProgress()+1; prefs.edit().putInt("bright",v).apply(); if(ok()) s.send(Proto.bright(v)); }});
    br.addView(sb,col(0)); top.addView(br,lp(0));

    LinearLayout tr=new LinearLayout(this);
    final float[] ww={1.25f,1.25f,1.1f,.9f,.7f};
    for(int i=0;i<5;i++){ final int k=i; tabs[i]=btn(TABS[i],CARD,new View.OnClickListener(){ public void onClick(View v){ tab=k; load(); }});
      tabs[i].setTextSize(12); tabs[i].setSingleLine(); tabs[i].setPadding(0,0,0,0); LinearLayout.LayoutParams tp=col(i>0?5:0); tp.weight=ww[i]; tr.addView(tabs[i],tp); }
    top.addView(tr,lp(12));
    hint=text("",14,DIM); top.addView(hint,lp(8));

    ListView lv=new ListView(this); lv.setBackgroundColor(BG); lv.setDivider(null); lv.setSelector(android.R.color.transparent); lv.setFitsSystemWindows(true);
    lv.addHeaderView(top,null,false);
    Button rep=btn("Скопировать отчёт",CARD,new View.OnClickListener(){ public void onClick(View v){ report(); }});
    LinearLayout ft=new LinearLayout(this); ft.setPadding(dp(16),dp(24),dp(16),dp(24)); ft.addView(rep,new LinearLayout.LayoutParams(-1,-2)); lv.addFooterView(ft,null,false);
    ad=new BaseAdapter(){
      public int getCount(){ return rows.size(); } public Object getItem(int i){ return rows.get(i); } public long getItemId(int i){ return i; }
      public int getViewTypeCount(){ return 4; } public int getItemViewType(int i){ Object o=rows.get(i); return o instanceof Head?0:o instanceof int[]?1:o instanceof String?2:3; }
      public View getView(int i,View cv,ViewGroup p){ Object o=rows.get(i);
        return o instanceof Head?head((Head)o,cv):o instanceof int[]?cells((int[])o,cv):o instanceof String?addRow(cv):textRow((Texts.T)o,cv); }
    };
    lv.setAdapter(ad); setContentView(lv); load(); refresh();
    bindService(new Intent(this,LampService.class),sc,BIND_AUTO_CREATE);
  }
  @Override protected void onStart(){ super.onStart(); LampService.listener=new Runnable(){ public void run(){ if(s==null) s=LampService.self; refresh(); }}; refresh(); }
  @Override protected void onStop(){ super.onStop(); LampService.listener=null; stopScan(); }
  @Override protected void onDestroy(){ super.onDestroy(); io.shutdownNow(); unbindService(sc); }

  static final class Head { String t; int[] all; Head(String t,int[] a){ this.t=t; all=a; } }
  void group(String t,int[] ids){
    rows.add(new Head(t,ids));
    for(int i=0;i<ids.length;i+=3) rows.add(Arrays.copyOfRange(ids,i,Math.min(ids.length,i+3)));
  }
  static int[] pic(int[] a){ int[] r=new int[a.length]; for(int i=0;i<a.length;i++) r[i]=1000+a[i]; return r; }
  void load(){
    rows.clear();
    if(tab==0) for(int c=0;c<5;c++) group(Items.CAT[c],pic(Items.ANIM[c]));
    else if(tab==1) for(int c=0;c<5;c++) group(Items.SCAT[c],pic(Items.STAT[c]));
    else if(tab==2) group("Переливы",Items.MODE);
    else if(tab==3){ rows.add("add"); rows.addAll(Texts.all); }
    else if(!picked.isEmpty()){ int[] a=new int[picked.size()]; for(int i=0;i<a.length;i++) a[i]=picked.get(i); group("В автосмене",a); }
    for(int i=0;i<5;i++) tabs[i].setBackground(round(i==tab?ACC:CARD));
    hint.setText(tab==3?"Нажмите на надпись, чтобы показать её на шторе. «＋» добавляет в автосмену.":tab==4&&picked.isEmpty()?"Пока пусто. Добавьте картинки или текст кнопкой «＋» на других вкладках.":"Нажмите на картинку, чтобы показать её на шторе. «＋» добавляет в автосмену.");
    ad.notifyDataSetChanged();
  }
  View head(final Head d,View cv){
    LinearLayout r=(LinearLayout)cv;
    if(r==null){ r=new LinearLayout(this); r.setGravity(Gravity.CENTER_VERTICAL); r.setPadding(dp(18),dp(10),dp(16),0);
      r.addView(text("",18,TXT),new LinearLayout.LayoutParams(0,-2,1));
      TextView a=text("",15,0xFFB9A8FF); a.setGravity(Gravity.CENTER); a.setMinHeight(dp(48)); a.setPadding(dp(10),0,0,0); r.addView(a); }
    ((TextView)r.getChildAt(0)).setText(d.t);
    boolean f=true; for(int x:d.all) f&=picked.contains(x); final boolean full=f;
    TextView a=(TextView)r.getChildAt(1); a.setText(full?"Убрать все":"Выбрать все");
    a.setOnClickListener(new View.OnClickListener(){ public void onClick(View v){
      for(int x:d.all){ picked.remove(Integer.valueOf(x)); if(!full) picked.add(x); } save(); }});
    return r;
  }
  View cells(int[] ids,View cv){
    LinearLayout r=(LinearLayout)cv;
    if(r==null){ r=new LinearLayout(this); r.setPadding(dp(12),dp(4),dp(12),dp(4));
      for(int i=0;i<3;i++){
        LinearLayout c=new LinearLayout(this); c.setOrientation(LinearLayout.VERTICAL);
        FrameLayout f=new FrameLayout(this); ImageView iv=new ImageView(this); iv.setScaleType(ImageView.ScaleType.FIT_CENTER); iv.setPadding(dp(6),dp(6),dp(6),dp(6)); f.addView(iv,new FrameLayout.LayoutParams(-1,-1));
        TextView t=text("",14,TXT); t.setGravity(Gravity.CENTER); t.setPadding(dp(6),0,dp(6),0); f.addView(t,new FrameLayout.LayoutParams(-1,-1));
        c.addView(f,new LinearLayout.LayoutParams(-1,dp(108)));
        TextView b=text("",18,TXT); b.setGravity(Gravity.CENTER); c.addView(b,new LinearLayout.LayoutParams(-1,dp(44)));
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1); p.setMargins(dp(4),0,dp(4),0); r.addView(c,p); } }
    for(int i=0;i<3;i++){
      LinearLayout c=(LinearLayout)r.getChildAt(i); c.setVisibility(i<ids.length?View.VISIBLE:View.INVISIBLE); if(i>=ids.length) continue;
      final int it=ids[i]; FrameLayout f=(FrameLayout)c.getChildAt(0); ImageView iv=(ImageView)f.getChildAt(0); TextView t=(TextView)f.getChildAt(1), b=(TextView)c.getChildAt(1);
      boolean now=s!=null&&s.lastItem==it, on=picked.contains(it);
      GradientDrawable g=round(CARD); if(now) g.setStroke(dp(3),GOLD); f.setBackground(g);
      boolean pic=it>=1000&&it<Texts.BASE; Drawable m=pic?pics.get(it):null;
      if(iv.getDrawable()!=m){ iv.setImageDrawable(null); iv.setImageDrawable(m); }
      if(m instanceof Animatable) ((Animatable)m).start();
      t.setText(m==null?Items.title(it):""); if(pic&&m==null) fetch(it);
      f.setContentDescription("Показать: "+Items.title(it));
      f.setOnClickListener(new View.OnClickListener(){ public void onClick(View v){ test(it); }});
      b.setText(on?"✓":"＋"); b.setTextColor(on?GOLD:DIM); b.setContentDescription((on?"Убрать из автосмены: ":"Добавить в автосмену: ")+Items.title(it));
      b.setOnClickListener(new View.OnClickListener(){ public void onClick(View v){ if(!picked.remove(Integer.valueOf(it))) picked.add(it); save(); }});
    }
    return r;
  }
  /** Миниатюры берутся из установленного на телефоне LotusLamp X. */
  void fetch(final int it){
    if(lotus==null||none.contains(it)||!busy.add(it)) return;
    io.execute(new Runnable(){ public void run(){
      Drawable m=null;
      try{ android.content.res.Resources r=lotus.getResources(); int id=r.getIdentifier(Items.res(it),"drawable",lotus.getPackageName());
        if(id==0 && "5.23.03".equals(getPackageManager().getPackageInfo(lotus.getPackageName(),0).versionName))
          for(int[] x:Items.RID) if(x[0]==it-1000) id=x[1];
        if(id!=0) m=moving(r,id);
      }catch(Throwable e){}
      final Drawable q=m;
      h.post(new Runnable(){ public void run(){ busy.remove(it); if(q==null) none.add(it); else { pics.put(it,q); ad.notifyDataSetChanged(); } }});
    }});
  }
  /** Живая картинка (Android 9 и новее), иначе первый кадр. */
  Drawable moving(android.content.res.Resources r,int id){
    if(Build.VERSION.SDK_INT>=28) try{ // классы новее, чем SDK сборки
      Class<?> d=Class.forName("android.graphics.ImageDecoder"), sr=Class.forName("android.graphics.ImageDecoder$Source");
      Object src=d.getMethod("createSource",android.content.res.Resources.class,int.class).invoke(null,r,id);
      Drawable o=(Drawable)d.getMethod("decodeDrawable",sr).invoke(null,src);
      if(o instanceof Animatable) o.getClass().getMethod("setRepeatCount",int.class).invoke(o,-1);
      if(o!=null) return o;
    }catch(Throwable e){}
    Bitmap b=BitmapFactory.decodeResource(r,id); if(b==null) return null;
    BitmapDrawable bd=new BitmapDrawable(getResources(),b); bd.setFilterBitmap(false); return bd;
  }
  View addRow(View cv){
    if(cv!=null) return cv;
    LinearLayout r=new LinearLayout(this); r.setPadding(dp(16),dp(10),dp(16),dp(6));
    r.addView(btn("＋ Новый текст",ACC,new View.OnClickListener(){ public void onClick(View v){ edit(null); }}),new LinearLayout.LayoutParams(-1,-2)); return r;
  }
  View textRow(final Texts.T x,View cv){
    LinearLayout w=(LinearLayout)cv;
    if(w==null){ w=new LinearLayout(this); w.setPadding(dp(16),dp(4),dp(16),dp(4)); LinearLayout r=new LinearLayout(this); r.setGravity(Gravity.CENTER_VERTICAL); w.addView(r,new LinearLayout.LayoutParams(-1,-2));
      LinearLayout c=new LinearLayout(this); c.setOrientation(LinearLayout.VERTICAL); c.setPadding(dp(14),dp(10),dp(4),dp(10));
      ImageView pv=new ImageView(this); pv.setAdjustViewBounds(true); pv.setPadding(0,0,0,dp(6)); c.addView(text("",18,TXT)); c.addView(text("",13,DIM)); c.addView(pv,0); r.addView(c,new LinearLayout.LayoutParams(0,-2,1));
      for(int i=0;i<2;i++){ TextView b=text("",20,DIM); b.setGravity(Gravity.CENTER); r.addView(b,new LinearLayout.LayoutParams(dp(52),dp(56))); } }
    LinearLayout r=(LinearLayout)w.getChildAt(0), c=(LinearLayout)r.getChildAt(0); final int it=Texts.BASE+x.id; boolean on=picked.contains(it);
    GradientDrawable g=round(CARD); if(s!=null&&s.lastItem==it) g.setStroke(dp(3),GOLD); r.setBackground(g);
    ((ImageView)c.getChildAt(0)).setImageBitmap(Texts.preview(x,60)); ((TextView)c.getChildAt(1)).setText(x.t); ((TextView)c.getChildAt(2)).setText(Texts.CN[x.color]+" · "+Texts.EN[x.effect]);
    c.setOnClickListener(new View.OnClickListener(){ public void onClick(View v){ test(it); }});
    TextView e=(TextView)r.getChildAt(1), b=(TextView)r.getChildAt(2);
    e.setText("✎"); e.setContentDescription("Изменить: "+x.t); e.setOnClickListener(new View.OnClickListener(){ public void onClick(View v){ edit(x); }});
    b.setText(on?"✓":"＋"); b.setTextColor(on?GOLD:DIM); b.setContentDescription((on?"Убрать из автосмены: ":"Добавить в автосмену: ")+x.t);
    b.setOnClickListener(new View.OnClickListener(){ public void onClick(View v){ if(!picked.remove(Integer.valueOf(it))) picked.add(it); save(); }});
    return w;
  }
  Spinner choose(String[] a,int sel){ Spinner sp=new Spinner(this); ArrayAdapter<String> x=new ArrayAdapter<String>(this,android.R.layout.simple_spinner_item,a);
    x.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item); sp.setAdapter(x); sp.setSelection(sel); return sp; }
  void edit(final Texts.T old){
    LinearLayout l=new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); l.setPadding(dp(22),dp(8),dp(22),0);
    final ImageView pv=new ImageView(this); pv.setAdjustViewBounds(true); l.addView(pv,new LinearLayout.LayoutParams(-1,-2));
    final EditText t=new EditText(this); t.setHint("Например: С Новым годом!"); t.setSingleLine(); t.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(60)}); if(old!=null) t.setText(old.t); l.addView(t);
    l.addView(text("Цвет",14,DIM),lp(12)); final Spinner c=choose(Texts.CN,old==null?0:old.color); l.addView(c,new LinearLayout.LayoutParams(-1,dp(48)));
    l.addView(text("Узор сверху и снизу",14,DIM),lp(8)); final Spinner f=choose(Texts.FN,old==null?0:old.frame); l.addView(f,new LinearLayout.LayoutParams(-1,dp(48)));
    l.addView(text("Движение",14,DIM),lp(8)); final Spinner e=choose(Texts.EN,old==null?0:old.effect); l.addView(e,new LinearLayout.LayoutParams(-1,dp(48)));
    l.addView(text("Скорость",14,DIM),lp(8)); final SeekBar v=new SeekBar(this); v.setMax(9); v.setProgress(old==null?5:old.speed-1); l.addView(v,new LinearLayout.LayoutParams(-1,dp(48)));
    final Runnable up=new Runnable(){ public void run(){ Texts.T x=new Texts.T(); x.t=t.getText().toString(); if(x.t.length()==0) x.t="Текст"; x.color=c.getSelectedItemPosition(); x.frame=f.getSelectedItemPosition(); x.effect=0; pv.setImageBitmap(Texts.preview(x,60)); }};
    t.addTextChangedListener(new android.text.TextWatcher(){ public void beforeTextChanged(CharSequence q,int a,int b,int n){} public void onTextChanged(CharSequence q,int a,int b,int n){} public void afterTextChanged(android.text.Editable q){ up.run(); }});
    AdapterView.OnItemSelectedListener ch=new AdapterView.OnItemSelectedListener(){ public void onItemSelected(AdapterView<?> a,View w,int i,long id){ up.run(); } public void onNothingSelected(AdapterView<?> a){} };
    c.setOnItemSelectedListener(ch); f.setOnItemSelectedListener(ch); up.run();
    ScrollView scr=new ScrollView(this); scr.addView(l);
    AlertDialog.Builder b=new AlertDialog.Builder(this).setTitle(old==null?"Новый текст":"Изменить текст").setView(scr).setNegativeButton("Отмена",null)
      .setPositiveButton("Сохранить",new DialogInterface.OnClickListener(){ public void onClick(DialogInterface d,int w){
        String q=t.getText().toString().trim(); if(q.length()==0){ toast("Текст пустой, не сохранил"); return; }
        Texts.T x=old; if(x==null){ x=new Texts.T(); x.id=Texts.nextId(); Texts.all.add(x); picked.add(Texts.BASE+x.id); }
        x.t=q; x.color=c.getSelectedItemPosition(); x.effect=e.getSelectedItemPosition(); x.frame=f.getSelectedItemPosition(); x.speed=v.getProgress()+1; Texts.save(prefs); save(); load();
        if(s!=null&&s.ready&&!s.running) s.apply(Texts.BASE+x.id); }});
    if(old!=null) b.setNeutralButton("Удалить",new DialogInterface.OnClickListener(){ public void onClick(DialogInterface d,int w){ Texts.all.remove(old); Texts.save(prefs); picked.remove(Integer.valueOf(Texts.BASE+old.id)); save(); load(); }});
    b.show();
  }
  void refresh(){
    if(status==null) return;
    boolean run=s!=null&&s.running;
    status.setText(s==null?"Не подключено":s.status+(s.current.length()>0&&s.ready?" · "+s.current:""));
    connect.setText(s!=null&&s.ready?"Выбрать другую штору":"Подключить штору");
    start.setText(run?"Остановить автосмену":"Запустить автосмену ("+picked.size()+")");
    ad.notifyDataSetChanged();
  }
  void save(){
    StringBuilder b=new StringBuilder(); for(int x:picked){ if(b.length()>0) b.append(','); b.append(x); }
    prefs.edit().putString("list3",b.toString()).apply();
    if(tab==4) load(); refresh();
  }
  boolean ok(){ if(s!=null&&s.ready) return true; toast("Сначала подключите штору"); return false; }
  void test(int it){ if(!ok()) return; if(s.running){ toast("Сначала остановите автосмену"); return; } s.apply(it); }
  void report(){
    StringBuilder b=new StringBuilder("Штора Авто 3.3, Android "+Build.VERSION.RELEASE+", "+Build.MANUFACTURER+" "+Build.MODEL+"\n");
    b.append("Состояние: ").append(s==null?"-":s.status).append(", миниатюр нет: ").append(none.size()).append('\n');
    if(s!=null) for(String l:s.logs) b.append(l).append('\n');
    ((ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("report",b));
    toast("Отчёт скопирован. Вставьте его в чат");
  }
  void toggle(){
    if(s==null) return;
    if(s.running){ s.stopAuto(); return; }
    if(picked.size()<2){ toast("Добавьте кнопкой «＋» хотя бы две картинки или надписи"); return; }
    if(!ok()) return;
    startService(new Intent(this,LampService.class)); s.startAuto(); refresh();
  }

  boolean allowed(){
    ArrayList<String> need=new ArrayList<String>();
    String[] w=Build.VERSION.SDK_INT>=31?new String[]{"android.permission.BLUETOOTH_SCAN","android.permission.BLUETOOTH_CONNECT"}:new String[]{Manifest.permission.ACCESS_FINE_LOCATION};
    for(String p:w) if(checkSelfPermission(p)!=PackageManager.PERMISSION_GRANTED) need.add(p);
    if(need.isEmpty()) return true;
    if(Build.VERSION.SDK_INT>=33) need.add("android.permission.POST_NOTIFICATIONS");
    requestPermissions(need.toArray(new String[0]),7); return false;
  }
  @Override public void onRequestPermissionsResult(int c,String[] p,int[] r){
    if(r.length==0) return;
    for(int i=0;i<p.length;i++) if(r[i]!=0 && !p[i].endsWith("NOTIFICATIONS")){ toast("Без этого разрешения штору не найти. Его можно включить в настройках приложения"); return; }
    find();
  }
  void find(){
    if(s==null||!allowed()) return;
    if(s.running) s.stopAuto();
    BluetoothAdapter a=BluetoothAdapter.getDefaultAdapter();
    if(a==null){ toast("В телефоне нет Bluetooth"); return; }
    if(!a.isEnabled()){ toast("Включите Bluetooth и нажмите ещё раз"); return; }
    if(Build.VERSION.SDK_INT<31){ LocationManager lm=(LocationManager)getSystemService(LOCATION_SERVICE);
      if(!lm.isProviderEnabled("gps")&&!lm.isProviderEnabled("network")){ toast("Включите геолокацию: без неё Android не ищет Bluetooth-устройства"); return; } }
    s.wanted=false; s.closeGatt(); s.say("Ищу штору…");
    final ArrayList<String> macs=new ArrayList<String>();
    final ArrayAdapter<String> names=new ArrayAdapter<String>(this,android.R.layout.simple_list_item_1);
    stopScan(); scanner=a.getBluetoothLeScanner(); if(scanner==null) return;
    dlg=new AlertDialog.Builder(this).setTitle("Ищу… Выберите свою штору").setAdapter(names,new DialogInterface.OnClickListener(){
      public void onClick(DialogInterface d,int i){ String m=macs.get(i); stopScan(); s.connect(m); }})
      .setNegativeButton("Отмена",null).create();
    dlg.setOnDismissListener(new DialogInterface.OnDismissListener(){ public void onDismiss(DialogInterface d){ stopScan(); if(s!=null&&!s.wanted) s.say("Не подключено"); }});
    dlg.show();
    scan=new ScanCallback(){
      @Override public void onScanResult(int t,ScanResult r){
        String n=r.getScanRecord()==null?null:r.getScanRecord().getDeviceName();
        if(n==null) try{ n=r.getDevice().getName(); }catch(SecurityException e){}
        if(n==null) return; String u=n.toUpperCase(Locale.ROOT);
        if(!(u.contains("ELK")||u.contains("LAMP")||u.contains("LED"))) return;
        String m=r.getDevice().getAddress(); if(macs.contains(m)) return;
        macs.add(m); names.add(n);
      }
      @Override public void onScanFailed(int e){ toast("Поиск не запустился. Выключите и включите Bluetooth"); }
    };
    try{ scanner.startScan(null,new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(),scan); }
    catch(SecurityException e){ dlg.dismiss(); toast("Нет разрешения на Bluetooth"); return; }
    final AlertDialog mine=dlg;
    h.postDelayed(new Runnable(){ public void run(){ if(mine.isShowing()&&macs.isEmpty()){ mine.dismiss(); toast("Штора не найдена. Полностью закройте LotusLamp X: штора держит связь только с одним приложением"); }}},15000);
  }
  ScanCallback scan;
  void stopScan(){ if(scanner!=null&&scan!=null) try{ scanner.stopScan(scan); }catch(Exception e){} scan=null; }
}
