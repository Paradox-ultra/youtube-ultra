package paradox.dl;
import android.app.*; import android.content.*; import android.graphics.*; import android.graphics.drawable.*; import android.os.*; import android.view.*; import android.widget.*;
import java.io.*; import java.net.*; import java.util.*; import java.util.concurrent.*;
/** v10.13: Queue + offline Watch later page (Settings -> YouTube Ultra -> Queue & Watch later).
 *  Optimized: off-main-thread store load & MediaStore check, explicit loading/empty/error states with timeout recovery,
 *  shape-based skip of redundant rebuilds, bounded RGB_565 thumbnail cache + pool + multi-waiter dedup. */
public class QueueActivity extends Activity implements Store.Listener {
  private static final long LOAD_TIMEOUT_MS=6000;
  private static final ExecutorService THUMB_POOL=Executors.newFixedThreadPool(3, r -> { Thread t=new Thread(r,"ytultra-qthumbs"); t.setDaemon(true); t.setPriority(Thread.MIN_PRIORITY); return t; });
  static final android.util.LruCache<String,Bitmap> THUMBS=new android.util.LruCache<String,Bitmap>(6*1024*1024){ @Override protected int sizeOf(String k, Bitmap b){ return b.getByteCount(); } };
  static final Map<String,List<java.lang.ref.WeakReference<ImageView>>> WAITERS=new HashMap<>();

  Ui.Pal P; String cur=QueueStore.QUEUE; LinearLayout list, tabs; TextView tQ, tL; final Handler h=new Handler(Looper.getMainLooper());
  volatile boolean alive, loading; int loadSeq; String lastShape;
  int dp(float v){ return Ui.dp(this,v); }
  QueueStore store(){ return QueueRun.store(this); }
  @Override protected void onCreate(Bundle b){ P=Ui.pal(this); setTheme(P.dark? android.R.style.Theme_Material_NoActionBar: android.R.style.Theme_Material_Light_NoActionBar); super.onCreate(b);
    if ("later".equals(getIntent().getStringExtra("list"))) cur=QueueStore.LATER;
    LinearLayout root=new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(P.bg);
    LinearLayout bar=DownloadSettingsActivity.toolbar(this,P,"Queue & Watch later");
    FrameLayout more=new FrameLayout(this); GradientDrawable m=new GradientDrawable(); m.setShape(GradientDrawable.OVAL); m.setColor(0xFFFFFFFF);
    more.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(P.ripple), null, m)); more.setClickable(true); more.setContentDescription("More");
    ImageView mi=new ImageView(this); mi.setImageDrawable(new Ui.Icon(Ui.I_MORE,P.text)); more.addView(mi,new FrameLayout.LayoutParams(dp(24),dp(24),Gravity.CENTER));
    more.setOnClickListener(v -> menu(v)); bar.addView(more,new LinearLayout.LayoutParams(dp(48),dp(48))); root.addView(bar);
    tabs=new LinearLayout(this); tabs.setOrientation(LinearLayout.HORIZONTAL); tabs.setPadding(dp(12),dp(4),dp(12),dp(4));
    tQ=tab(QueueStore.QUEUE); tL=tab(QueueStore.LATER); tabs.addView(tQ,new LinearLayout.LayoutParams(0,dp(44),1f)); tabs.addView(tL,new LinearLayout.LayoutParams(0,dp(44),1f)); root.addView(tabs);
    root.addView(Ui.divider(this,P));
    list=new LinearLayout(this); list.setOrientation(LinearLayout.VERTICAL); ScrollView sv=new ScrollView(this); sv.setClipToPadding(false); sv.addView(list); root.addView(sv,new LinearLayout.LayoutParams(-1,0,1f));
    setContentView(root); Ui.themed(this); Ui.onInsets(sv,(tp,bt,l,r) -> sv.setPadding(l,0,r,bt)); }
  TextView tab(final String name){ TextView t=Ui.medium(this,"",15,P.sub); t.setGravity(Gravity.CENTER); t.setOnClickListener(v -> { if (cur.equals(name)) return; cur=name; lastShape=null; loadAsync(false); }); return t; }
  @Override protected void onResume(){ super.onResume(); alive=true; Store.listen(this); loadAsync(false); }
  @Override protected void onPause(){ super.onPause(); alive=false; loading=false; loadSeq++; Store.unlisten(this); h.removeCallbacksAndMessages(null); pending=false; }
  @Override protected void onDestroy(){ super.onDestroy(); alive=false; loading=false; loadSeq++; h.removeCallbacksAndMessages(null); }
  boolean pending;
  /** Coalesced to one refresh per 500 ms so download progress ticks never cause flicker. */
  @Override public void changed(){ h.post(() -> { if (!alive || pending) return; pending=true; h.postDelayed(() -> { pending=false; if (alive && !isFinishing()) loadAsync(false); }, 500); }); }
  void menu(View v){ PopupMenu pm=new PopupMenu(this,v); pm.getMenu().add(0,1,0,"Play all"); pm.getMenu().add(0,2,0,"Clear this list"); if (QueueStore.LATER.equals(cur)) pm.getMenu().add(0,3,0,"Download all"); pm.getMenu().add(0,4,0,"Open Downloads");
    pm.setOnMenuItemClickListener(it -> { switch (it.getItemId()) {
      case 1: QueueRun.play(this,cur,0); break;
      case 2: new AlertDialog.Builder(this, P.dark? android.R.style.Theme_DeviceDefault_Dialog_Alert: android.R.style.Theme_DeviceDefault_Light_Dialog_Alert).setTitle("Clear "+(QueueStore.LATER.equals(cur)? "Watch later": "Queue")+"?").setMessage("Downloaded files stay on the phone.").setPositiveButton("Clear",(d,w) -> { final String target=cur; QueueRun.IO.execute(() -> { store().clear(target); h.post(() -> { if (alive) { lastShape=null; loadAsync(false); } }); }); }).setNegativeButton("Cancel",null).show(); break;
      case 3: final String target=cur; final Context ac=getApplicationContext(); QueueRun.IO.execute(() -> { int n=0; Map<String,Store.Item> dl=QueueRun.downloadedMap(ac); for (QueueStore.Entry e: store().all(target)) if (!dl.containsKey(e.id) && QueueRun.startDownload(ac,e.id)) n++; final int cnt=n; h.post(() -> { if (alive) Toast.makeText(QueueActivity.this, cnt+" download"+(cnt==1?"":"s")+" started", Toast.LENGTH_SHORT).show(); }); }); break;
      case 4: startActivity(new Intent(this, DownloadsActivity.class)); break; }
      return true; }); pm.show(); }
  void showLoading(){
    if (list.getChildCount()>0) return;
    TextView tv=Ui.text(this, "Loading…", 15, P.sub, false);
    tv.setGravity(Gravity.CENTER); tv.setPadding(dp(24),dp(48),dp(24),dp(24));
    list.addView(tv);
  }
  void showError(String msg){
    list.removeAllViews();
    LinearLayout box=new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL); box.setGravity(Gravity.CENTER_HORIZONTAL); box.setPadding(dp(24),dp(48),dp(24),dp(24));
    TextView tv=Ui.text(this, msg, 15, P.sub, false); tv.setGravity(Gravity.CENTER); box.addView(tv);
    Button retry=Ui.button(this, "Retry"); LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2); lp.topMargin=dp(16);
    retry.setOnClickListener(v -> { lastShape=null; loadAsync(true); }); box.addView(retry, lp);
    list.addView(box);
  }
  void loadAsync(final boolean reloadFromDisk){
    final int seq=++loadSeq; final String tabName=cur; final Context ac=getApplicationContext();
    QueueStore s=store();
    if (!reloadFromDisk && !s.isLoaded() && list.getChildCount()==0) showLoading();
    loading=true;
    final Runnable timeout=() -> { if (alive && seq==loadSeq && loading) { loading=false; showError("Couldn't load "+(QueueStore.LATER.equals(tabName)? "Watch later": "Queue")+" in time."); } };
    h.postDelayed(timeout, LOAD_TIMEOUT_MS);
    QueueRun.IO.execute(() -> {
      try {
        if (reloadFromDisk) s.reload();
        final QueueStore.Snapshot snap=s.snapshot(tabName);
        final Map<String,Store.Item> dlMap=QueueRun.downloadedMap(ac);
        h.post(() -> {
          if (!alive || seq!=loadSeq || isFinishing()) return;
          h.removeCallbacks(timeout); loading=false;
          renderSnapshot(tabName, snap, dlMap);
        });
      } catch (Throwable t){
        h.post(() -> {
          if (!alive || seq!=loadSeq || isFinishing()) return;
          h.removeCallbacks(timeout); loading=false;
          showError("Couldn't load list: "+String.valueOf(t.getMessage()));
        });
      }
    });
  }
  String shapeOf(String tabName, QueueStore.Snapshot snap, Map<String,Store.Item> dlMap){
    StringBuilder b=new StringBuilder(128+snap.entries.size()*40);
    b.append(tabName).append('|').append(snap.queueSize).append('|').append(snap.laterSize).append('|').append(snap.version).append('|');
    for (QueueStore.Entry e: snap.entries) b.append(e.id).append(':').append(dlMap.containsKey(e.id)? '1':'0').append(':').append(e.title.hashCode()).append(',');
    return b.toString();
  }
  void renderSnapshot(String tabName, QueueStore.Snapshot snap, Map<String,Store.Item> dlMap){
    tQ.setText("Queue ("+snap.queueSize+")"); tL.setText("Watch later ("+snap.laterSize+")");
    boolean q=QueueStore.QUEUE.equals(tabName);
    tQ.setTextColor(q? P.text: P.sub); tL.setTextColor(q? P.sub: P.text);
    tQ.setBackground(q? Ui.round(P.chip, dp(22), 0): null); tL.setBackground(q? null: Ui.round(P.chip, dp(22), 0));
    String sh=shapeOf(tabName, snap, dlMap);
    if (sh.equals(lastShape)) return;
    lastShape=sh;
    list.removeAllViews();
    final List<QueueStore.Entry> es=snap.entries;
    if (es.isEmpty()) { TextView e=Ui.text(this, q? "Your queue is empty.\n\nOn any video: Download -> Add to queue, or Share -> “Add to queue (YouTube Ultra)”.": "Nothing saved for later.\n\nOn any video: Download -> Watch later, or Share -> “Watch later (YouTube Ultra)”. Saved videos can be downloaded and then play offline.", 15, P.sub, false); e.setPadding(dp(24),dp(32),dp(24),dp(24)); e.setLineSpacing(0,1.2f); list.addView(e); return; }
    for (int i=0;i<es.size();i++) list.addView(row(tabName, es, i, dlMap.containsKey(es.get(i).id)));
  }
  View row(final String tabName, final List<QueueStore.Entry> es, final int i, final boolean dl){ final QueueStore.Entry e=es.get(i);
    LinearLayout r=Ui.row(this,P,76); r.setPadding(dp(16),dp(8),dp(4),dp(8));
    TextView num=Ui.text(this,String.valueOf(i+1),13,P.sub,false); num.setGravity(Gravity.CENTER); r.addView(num,new LinearLayout.LayoutParams(dp(22),-2));
    ImageView th=new ImageView(this); th.setScaleType(ImageView.ScaleType.CENTER_CROP); th.setBackground(Ui.round(P.chip, dp(8), 0)); th.setClipToOutline(true); th.setOutlineProvider(ViewOutlineProvider.BACKGROUND);
    LinearLayout.LayoutParams tl=new LinearLayout.LayoutParams(dp(112),dp(63)); tl.leftMargin=dp(8); r.addView(th,tl); thumb(th,e);
    LinearLayout col=new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL); col.setPadding(dp(12),0,dp(4),0);
    TextView ti=Ui.text(this, e.title.isEmpty()? "YouTube video ("+e.id+")": e.title, 15, P.text, false); ti.setMaxLines(2); ti.setEllipsize(android.text.TextUtils.TruncateAt.END); col.addView(ti);
    String sub=(e.channel.isEmpty()? "": e.channel+" · ")+(dl? "Downloaded · plays offline": "Not downloaded"); TextView su=Ui.text(this,sub,12,dl? P.text: P.sub,false); su.setPadding(0,dp(2),0,0); su.setSingleLine(true); su.setEllipsize(android.text.TextUtils.TruncateAt.END); col.addView(su);
    r.addView(col,new LinearLayout.LayoutParams(0,-2,1f));
    FrameLayout mb=new FrameLayout(this); mb.setClickable(true); mb.setContentDescription("Options"); ImageView ic=new ImageView(this); ic.setImageDrawable(new Ui.Icon(Ui.I_MORE,P.sub)); mb.addView(ic,new FrameLayout.LayoutParams(dp(24),dp(24),Gravity.CENTER)); r.addView(mb,new LinearLayout.LayoutParams(dp(44),dp(44)));
    r.setOnClickListener(v -> QueueRun.play(this,tabName,i));
    mb.setOnClickListener(v -> { PopupMenu pm=new PopupMenu(this,v); pm.getMenu().add(0,1,0,"Play"); pm.getMenu().add(0,2,0,"Play next (move to top)"); if (i>0) pm.getMenu().add(0,3,0,"Move up"); if (i<es.size()-1) pm.getMenu().add(0,4,0,"Move down");
      if (!dl) pm.getMenu().add(0,5,0,"Download"); pm.getMenu().add(0,6,0,"Remove");
      pm.setOnMenuItemClickListener(it -> { final int id=it.getItemId();
        if (id==1) { QueueRun.play(this,tabName,i); return true; }
        if (id==5) { final Context ac=getApplicationContext(); QueueRun.IO.execute(() -> { boolean ok=QueueRun.startDownload(ac,e.id); h.post(() -> { if (alive) Toast.makeText(QueueActivity.this, ok? "Downloading…": "Couldn't start the download", Toast.LENGTH_SHORT).show(); }); }); return true; }
        QueueRun.IO.execute(() -> {
          QueueStore s=store();
          switch (id) {
            case 2: s.moveToFront(tabName,e.id); break;
            case 3: s.move(tabName,e.id,-1); break;
            case 4: s.move(tabName,e.id,+1); break;
            case 6: s.remove(tabName,e.id); break;
          }
          h.post(() -> { if (alive) { lastShape=null; loadAsync(false); } });
        });
        return true; }); pm.show(); });
    return r; }
  void thumb(final ImageView iv, final QueueStore.Entry e){
    Bitmap b=THUMBS.get(e.id); if (b!=null) { iv.setImageBitmap(b); return; }
    iv.setTag(e.id);
    boolean start=false;
    synchronized(WAITERS){
      List<java.lang.ref.WeakReference<ImageView>> ws=WAITERS.get(e.id);
      if (ws==null) { ws=new ArrayList<>(); WAITERS.put(e.id, ws); start=true; }
      ws.add(new java.lang.ref.WeakReference<>(iv));
    }
    if (!start) return;
    final int tw=dp(112), th=dp(63);
    THUMB_POOL.execute(() -> {
      Bitmap bm=null;
      HttpURLConnection u=null;
      InputStream in=null;
      try {
        u=(HttpURLConnection)new URL(e.thumb).openConnection();
        u.setConnectTimeout(5000); u.setReadTimeout(6000);
        if (u.getResponseCode()==200) {
          in=u.getInputStream();
          ByteArrayOutputStream bo=new ByteArrayOutputStream(8192);
          byte[] buf=new byte[8192]; int n;
          while((n=in.read(buf))>0) bo.write(buf,0,n);
          byte[] raw=bo.toByteArray();
          BitmapFactory.Options o=new BitmapFactory.Options(); o.inJustDecodeBounds=true;
          BitmapFactory.decodeByteArray(raw,0,raw.length,o);
          int ss=1; while (o.outWidth/(ss*2)>=tw && o.outHeight/(ss*2)>=th) ss*=2;
          o=new BitmapFactory.Options(); o.inSampleSize=ss; o.inPreferredConfig=Bitmap.Config.RGB_565;
          bm=BitmapFactory.decodeByteArray(raw,0,raw.length,o);
          if (bm!=null) THUMBS.put(e.id,bm);
        }
      } catch (Throwable t){}
      finally {
        if (in!=null) try { in.close(); } catch (Throwable ignored){}
        if (u!=null) try { u.disconnect(); } catch (Throwable ignored){}
      }
      final Bitmap result=bm;
      final List<java.lang.ref.WeakReference<ImageView>> notify;
      synchronized(WAITERS){ notify=WAITERS.remove(e.id); }
      if (result!=null && notify!=null) {
        h.post(() -> {
          for (java.lang.ref.WeakReference<ImageView> ref: notify) {
            ImageView target=ref.get();
            if (target!=null && e.id.equals(target.getTag()) && target.isAttachedToWindow()) target.setImageBitmap(result);
          }
        });
      }
    });
  }
}
