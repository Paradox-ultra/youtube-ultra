package paradox.ui;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;
import android.util.LruCache;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.schabi.newpipe.extractor.Image;
import org.schabi.newpipe.extractor.InfoItem;
import org.schabi.newpipe.extractor.ListExtractor;
import org.schabi.newpipe.extractor.Page;
import org.schabi.newpipe.extractor.ServiceList;
import org.schabi.newpipe.extractor.channel.ChannelInfo;
import org.schabi.newpipe.extractor.channel.ChannelInfoItem;
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabInfo;
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabs;
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler;
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem;
import org.schabi.newpipe.extractor.stream.StreamInfoItem;
import paradox.dl.Account;
import paradox.dl.Innertube;
import paradox.dl.Net;

/** v10.23 Glass channel page, built after the concept video: full-photo hero instead of a banner, stats row, white Subscribe
 *  pill + glass share button, light tabs with a dot, "Latest" mixed grid, big featured cards with view / length chips,
 *  a horizontal playlist row, a podcast card with a listen button, "Channels you may like" subscribe cards and the floating
 *  bar. Data: NewPipe Extractor (already in the app for downloads) + one InnerTube browse call (handle, video count,
 *  your subscription) and subscription/subscribe|unsubscribe with your signed-in session. */
public final class ChannelActivity extends Activity {
  static final String TAG="YTUltraChannel";
  static final int BG=0xFF000000, CARD=0xFF121214, CARD2=0xFF1A1A1C, BAR=0xFF201F20, TEXT=0xFFFFFFFF, SUB=0xFF9A9A9F, DIM=0xFF6E6E73, LINE=0x1FFFFFFF;
  static final ExecutorService IO=Executors.newFixedThreadPool(4, r -> { Thread t=new Thread(r,"ytultra-channel"); t.setDaemon(true); return t; });
  static final LruCache<String,Bitmap> IMG=new LruCache<String,Bitmap>(28*1024*1024){ @Override protected int sizeOf(String k, Bitmap b){ return b.getByteCount(); } };
  final Handler h=new Handler(Looper.getMainLooper());
  String id; ChannelInfo info; String handle, videoCount; Boolean subscribed; float d; int W;
  LinearLayout page, tabRow, content; ScrollView scroll; TextView subBtnText; ImageView subBtnIcon; View subBtn;
  final List<String> tabNames=new ArrayList<>(); final List<ListLinkHandler> tabLinks=new ArrayList<>(); int curTab=0;
  final java.util.HashMap<String,List<InfoItem>> cache=new java.util.HashMap<>(); final java.util.HashMap<String,Page> next=new java.util.HashMap<>();
  boolean loadingMore;

  public static void open(Activity from, String channelId){
    try { Intent i=new Intent(from, ChannelActivity.class).putExtra("id", channelId); from.startActivity(i); from.overridePendingTransition(android.R.anim.fade_in,0); }
    catch (Throwable t){ Log.e(TAG,"open",t); } }

  int dp(float v){ return Math.round(v*d); }

  @Override protected void onCreate(Bundle b){
    setTheme(android.R.style.Theme_Material_NoActionBar); super.onCreate(b);
    d=getResources().getDisplayMetrics().density; W=getResources().getDisplayMetrics().widthPixels;
    id=getIntent().getStringExtra("id");
    Window w=getWindow(); w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS); w.setStatusBarColor(Color.TRANSPARENT); w.setNavigationBarColor(BG);
    w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE|View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
    w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(BG));
    FrameLayout root=new FrameLayout(this); root.setBackgroundColor(BG);
    scroll=new ScrollView(this); scroll.setVerticalScrollBarEnabled(false); scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
    page=new LinearLayout(this); page.setOrientation(LinearLayout.VERTICAL); scroll.addView(page,new FrameLayout.LayoutParams(-1,-2));
    root.addView(scroll,new FrameLayout.LayoutParams(-1,-1));
    root.addView(Glass.floatingBar(this, -1), Glass.floatingBarParams(this));
    setContentView(root);
    page.addView(loading(), new LinearLayout.LayoutParams(-1, getResources().getDisplayMetrics().heightPixels));
    scroll.getViewTreeObserver().addOnScrollChangedListener(() -> { View c=scroll.getChildAt(0); if (c!=null && scroll.getScrollY()+scroll.getHeight()>c.getHeight()-dp(600)) more(); });
    load();
  }

  View loading(){ FrameLayout f=new FrameLayout(this); android.widget.ProgressBar p=new android.widget.ProgressBar(this);
    p.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(0xFF8A8A8E)); f.addView(p,new FrameLayout.LayoutParams(dp(36),dp(36),Gravity.CENTER)); return f; }

  void load(){
    IO.execute(() -> {
      try { Net.init(); ChannelInfo ci=ChannelInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/channel/"+id);
        browse();
        final List<String> names=new ArrayList<>(); final List<ListLinkHandler> links=new ArrayList<>();
        for (ListLinkHandler t: ci.getTabs()){ String f= t.getContentFilters().isEmpty()? "": t.getContentFilters().get(0); String n=tabName(f); if (n!=null){ names.add(n); links.add(t); } }
        for (int i=0;i<links.size();i++){ String f=links.get(i).getContentFilters().get(0);
          if (f.equals(ChannelTabs.VIDEOS) || f.equals(ChannelTabs.PLAYLISTS) || f.equals(ChannelTabs.SHORTS) || f.equals(ChannelTabs.CHANNELS)) fetch(names.get(i), links.get(i)); }
        h.post(() -> { info=ci; tabNames.clear(); tabNames.add("Home"); tabNames.addAll(names); tabLinks.clear(); tabLinks.add(null); tabLinks.addAll(links); build(); });
      } catch (Throwable t){ Log.e(TAG,"load",t); h.post(() -> failed(t)); } });
  }
  static String tabName(String f){ switch (f){ case ChannelTabs.VIDEOS: return "Videos"; case ChannelTabs.SHORTS: return "Shorts"; case ChannelTabs.LIVESTREAMS: return "Live";
    case ChannelTabs.PLAYLISTS: return "Playlists"; case ChannelTabs.CHANNELS: return "Channels"; default: return null; } }
  void fetch(String name, ListLinkHandler l){ try { ChannelTabInfo ti=ChannelTabInfo.getInfo(ServiceList.YouTube, l); synchronized (cache){ cache.put(name, new ArrayList<>(ti.getRelatedItems())); if (ti.hasNextPage()) next.put(name, ti.getNextPage()); } }
    catch (Throwable t){ Log.w(TAG,"tab "+name,t); synchronized (cache){ cache.put(name, new ArrayList<InfoItem>()); } } }

  /** One InnerTube browse (signed in when possible): @handle, "N videos" and whether you are subscribed. */
  void browse(){
    try { Map<String,String> acc=Account.headers(); Innertube.Client c=Innertube.ANDROID;
      String body="{\"context\":{\"client\":{\"clientName\":\""+c.name+"\",\"clientVersion\":\""+c.version+"\",\"osName\":\"Android\",\"osVersion\":\"11\",\"androidSdkVersion\":30,\"hl\":\"en\",\"gl\":\"US\"}},\"browseId\":\""+id+"\"}";
      Innertube.Reply r=Innertube.http.post("https://youtubei.googleapis.com/youtubei/v1/browse?prettyPrint=false", Innertube.headers(c, acc, null), body);
      String s=r.body==null? "": r.body;
      Matcher m=Pattern.compile("\"(@[A-Za-z0-9._\\-]{2,40})\"").matcher(s); if (m.find()) handle=m.group(1);
      m=Pattern.compile("\"([0-9][0-9.,]*[KMB]?) videos?\"").matcher(s); if (m.find()) videoCount=m.group(1);
      if (acc!=null){ m=Pattern.compile("\"subscribed\"\\s*:\\s*(true|false)").matcher(s); if (m.find()) subscribed="true".equals(m.group(1)); }
    } catch (Throwable t){ Log.w(TAG,"browse",t); } }

  void failed(Throwable t){ page.removeAllViews(); LinearLayout l=col(); l.setGravity(Gravity.CENTER); l.setPadding(dp(32),0,dp(32),0);
    l.addView(text("Couldn't load this channel",17,TEXT,true)); TextView m=text(String.valueOf(t.getMessage()),13,SUB,false); m.setPadding(0,dp(6),0,dp(18)); l.addView(m);
    TextView yt=pill("Open in YouTube", true); yt.setOnClickListener(v -> openInYouTube()); l.addView(yt,new LinearLayout.LayoutParams(-2,dp(44)));
    page.addView(l,new LinearLayout.LayoutParams(-1, getResources().getDisplayMetrics().heightPixels)); }

  void openInYouTube(){ Glass.skipChannel=id; startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/channel/"+id)).setPackage(getPackageName())); finish(); }

  // ------------------------------------------------------------------------------------------------ page
  void build(){
    page.removeAllViews();
    page.addView(hero());
    // stats
    LinearLayout stats=row(); stats.setPadding(dp(16),dp(18),dp(16),0);
    stat(stats, count(info.getSubscriberCount()), "Subscribers", true);
    stat(stats, videoCount!=null? videoCount: "—", "Videos", true);
    stat(stats, String.valueOf(links(info.getDescription())), "Links", false);
    page.addView(stats);
    // description
    String desc=info.getDescription(); if (desc!=null && !desc.trim().isEmpty()){
      final TextView t=text(desc.trim(),13.5f,0xFFC9C9CE,false); t.setMaxLines(2); t.setEllipsize(TextUtils.TruncateAt.END); t.setLineSpacing(dp(2),1f);
      t.setPadding(dp(16),dp(14),dp(16),0); t.setOnClickListener(v -> { boolean open=t.getMaxLines()==2; t.setMaxLines(open? 40: 2); }); page.addView(t); }
    // subscribe + share
    LinearLayout act=row(); act.setPadding(dp(16),dp(16),dp(16),dp(6));
    subBtn=subscribeButton(); act.addView(subBtn,new LinearLayout.LayoutParams(0,dp(46),1));
    View share=circle("ytultra_ic_share", dp(46), CARD2); share.setOnClickListener(v -> share());
    LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(dp(46),dp(46)); sp.leftMargin=dp(10); act.addView(share,sp);
    page.addView(act);
    // tabs
    HorizontalScrollView hs=new HorizontalScrollView(this); hs.setHorizontalScrollBarEnabled(false); hs.setOverScrollMode(View.OVER_SCROLL_NEVER);
    tabRow=row(); tabRow.setPadding(dp(8),dp(10),dp(8),0); hs.addView(tabRow); page.addView(hs);
    for (int i=0;i<tabNames.size();i++){ final int k=i; View t=tab(tabNames.get(i)); t.setOnClickListener(v -> select(k)); tabRow.addView(t); }
    content=col(); page.addView(content);
    View pad=new View(this); page.addView(pad,new LinearLayout.LayoutParams(-1,dp(120)));
    select(0);
  }

  View hero(){
    int hh=Math.round(W*1.08f);
    FrameLayout f=new FrameLayout(this);
    ImageView img=new ImageView(this); img.setScaleType(ImageView.ScaleType.CENTER_CROP); img.setBackgroundColor(CARD);
    String banner=best(info.getBanners()), avatar=best(info.getAvatars());
    image(banner!=null? banner: avatar, img, W);
    f.addView(img,new FrameLayout.LayoutParams(-1,hh));
    View top=new View(this); top.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0x99000000,0x00000000}));
    f.addView(top,new FrameLayout.LayoutParams(-1,dp(140)));
    View bot=new View(this); bot.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0x00000000,0x66000000,0xE6000000,0xFF000000}));
    FrameLayout.LayoutParams bl=new FrameLayout.LayoutParams(-1,Math.round(hh*0.62f),Gravity.BOTTOM); f.addView(bot,bl);
    // top bar: back + name, bell, search
    LinearLayout bar=row(); bar.setPadding(dp(16),statusBar()+dp(8),dp(16),0); bar.setGravity(Gravity.CENTER_VERTICAL);
    View back=circle("ytultra_ic_back", dp(38), 0x59000000); back.setOnClickListener(v -> onBackPressed()); bar.addView(back,new LinearLayout.LayoutParams(dp(38),dp(38)));
    TextView nm=text(shortName(info.getName()),16,TEXT,true); nm.setPadding(dp(12),0,0,0); nm.setSingleLine(); nm.setEllipsize(TextUtils.TruncateAt.END);
    bar.addView(nm,new LinearLayout.LayoutParams(0,-2,1));
    View bell=circle("ytultra_ic_bell", dp(38), 0x59000000); bell.setOnClickListener(v -> openInYouTube()); bar.addView(bell,new LinearLayout.LayoutParams(dp(38),dp(38)));
    View srch=circle("ytultra_ic_search", dp(38), 0x59000000); LinearLayout.LayoutParams sl=new LinearLayout.LayoutParams(dp(38),dp(38)); sl.leftMargin=dp(10);
    srch.setOnClickListener(v -> { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/channel/"+id+"/search")).setPackage(getPackageName())); });
    bar.addView(srch,sl);
    f.addView(bar,new FrameLayout.LayoutParams(-1,-2,Gravity.TOP));
    // identity
    LinearLayout who=row(); who.setPadding(dp(16),0,dp(16),dp(4)); who.setGravity(Gravity.CENTER_VERTICAL);
    ImageView av=new ImageView(this); av.setScaleType(ImageView.ScaleType.CENTER_CROP); round(av, -1); image(avatar, av, dp(52));
    GradientDrawable ring=new GradientDrawable(); ring.setShape(GradientDrawable.OVAL); ring.setStroke(dp(1.5f),0xFFFFFFFF); ring.setColor(0xFF000000);
    FrameLayout avf=new FrameLayout(this); avf.setBackground(ring); avf.setPadding(dp(2),dp(2),dp(2),dp(2)); avf.addView(av,new FrameLayout.LayoutParams(-1,-1));
    who.addView(avf,new LinearLayout.LayoutParams(dp(52),dp(52)));
    LinearLayout names=col(); names.setPadding(dp(12),0,0,0);
    LinearLayout l1=row(); l1.setGravity(Gravity.CENTER_VERTICAL);
    TextView n=text(info.getName(),19,TEXT,true); n.setSingleLine(); n.setEllipsize(TextUtils.TruncateAt.END); l1.addView(n,new LinearLayout.LayoutParams(0,-2,1f){ { weight=0; width=-2; } });
    if (info.isVerified()){ ImageView ck=icon("ytultra_ic_verified", TEXT, 17); LinearLayout.LayoutParams cl=new LinearLayout.LayoutParams(dp(17),dp(17)); cl.leftMargin=dp(6); l1.addView(ck,cl); }
    names.addView(l1);
    names.addView(text(handle!=null? handle: "", 13, SUB, false));
    who.addView(names,new LinearLayout.LayoutParams(0,-2,1));
    f.addView(who,new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));
    return f;
  }

  View subscribeButton(){
    LinearLayout b=row(); b.setGravity(Gravity.CENTER);
    GradientDrawable bg=new GradientDrawable(); bg.setColor(0xFFFFFFFF); bg.setCornerRadius(dp(23));
    b.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x22000000), bg, null));
    subBtnIcon=icon("ytultra_ic_bell", 0xFF000000, 17); b.addView(subBtnIcon,new LinearLayout.LayoutParams(dp(17),dp(17)));
    subBtnText=text("",14.5f,0xFF000000,true); subBtnText.setPadding(dp(8),0,dp(4),0); b.addView(subBtnText);
    ImageView chev=icon("ytultra_ic_chevron_down", 0xFF000000, 15); b.addView(chev,new LinearLayout.LayoutParams(dp(15),dp(15)));
    b.setTag(chev); refreshSub(b);
    b.setOnClickListener(v -> toggleSub());
    return b; }
  void refreshSub(View b){ boolean on=Boolean.TRUE.equals(subscribed); subBtnText.setText(on? "Subscribed": "Subscribe");
    subBtnIcon.setVisibility(on? View.VISIBLE: View.GONE); ((View)b.getTag()).setVisibility(on? View.VISIBLE: View.GONE); }
  void toggleSub(){
    final Map<String,String> acc=Account.headers();
    if (acc==null){ openInYouTube(); return; } // signed out: YouTube asks you to sign in
    final boolean want=!Boolean.TRUE.equals(subscribed); subscribed=want; refreshSub(subBtn);
    IO.execute(() -> { boolean ok=subscribe(id, want, acc); if (!ok) h.post(() -> { subscribed=!want; refreshSub(subBtn); android.widget.Toast.makeText(this,"Couldn't change the subscription",android.widget.Toast.LENGTH_SHORT).show(); }); });
  }
  static boolean subscribe(String channelId, boolean on, Map<String,String> acc){
    try { Innertube.Client c=Innertube.ANDROID;
      String body="{\"context\":{\"client\":{\"clientName\":\""+c.name+"\",\"clientVersion\":\""+c.version+"\",\"osName\":\"Android\",\"osVersion\":\"11\",\"androidSdkVersion\":30,\"hl\":\"en\",\"gl\":\"US\"}},\"channelIds\":[\""+channelId+"\"]}";
      Innertube.Reply r=Innertube.http.post("https://youtubei.googleapis.com/youtubei/v1/subscription/"+(on? "subscribe": "unsubscribe")+"?prettyPrint=false", Innertube.headers(c, acc, null), body);
      return r.code>=200 && r.code<300; } catch (Throwable t){ Log.w(TAG,"subscribe",t); return false; } }

  void share(){ try { Intent i=new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "https://www.youtube.com/"+(handle!=null? handle: "channel/"+id));
    startActivity(Intent.createChooser(i,"Share channel")); } catch (Throwable t){} }

  // ------------------------------------------------------------------------------------------------ tabs
  View tab(String name){ FrameLayout f=new FrameLayout(this); f.setPadding(dp(10),dp(6),dp(10),dp(14));
    TextView t=text(name,14.5f,SUB,true); f.addView(t,new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER_HORIZONTAL));
    View dot=new View(this); GradientDrawable g=new GradientDrawable(); g.setShape(GradientDrawable.OVAL); g.setColor(TEXT); dot.setBackground(g); dot.setVisibility(View.INVISIBLE);
    FrameLayout.LayoutParams dl=new FrameLayout.LayoutParams(dp(5),dp(5),Gravity.CENTER_HORIZONTAL|Gravity.BOTTOM); dl.bottomMargin=-dp(8); f.addView(dot,dl);
    f.setClipChildren(false); return f; }
  void select(int k){
    curTab=k;
    for (int i=0;i<tabRow.getChildCount();i++){ ViewGroup t=(ViewGroup)tabRow.getChildAt(i); ((TextView)t.getChildAt(0)).setTextColor(i==k? TEXT: SUB); t.getChildAt(1).setVisibility(i==k? View.VISIBLE: View.INVISIBLE); }
    content.removeAllViews(); String n=tabNames.get(k);
    if (k==0){ home(); return; }
    List<InfoItem> items; synchronized (cache){ items=cache.get(n); }
    if (items==null){ content.addView(loading(), new LinearLayout.LayoutParams(-1,dp(200))); final ListLinkHandler l=tabLinks.get(k);
      IO.execute(() -> { fetch(n,l); h.post(() -> { if (curTab==k) select(k); }); }); return; }
    render(n, items, content);
  }
  void more(){
    if (loadingMore || curTab==0 || info==null) return; final String n=tabNames.get(curTab); final Page p; synchronized (cache){ p=next.get(n); } if (p==null) return;
    loadingMore=true; final int k=curTab; final ListLinkHandler l=tabLinks.get(k);
    IO.execute(() -> { try { ListExtractor.InfoItemsPage<InfoItem> pg=ChannelTabInfo.getMoreItems(ServiceList.YouTube, l, p);
        synchronized (cache){ cache.get(n).addAll(pg.getItems()); if (pg.hasNextPage()) next.put(n,pg.getNextPage()); else next.remove(n); }
        h.post(() -> { loadingMore=false; if (curTab==k){ int y=scroll.getScrollY(); select(k); scroll.post(() -> scroll.scrollTo(0,y)); } });
      } catch (Throwable t){ Log.w(TAG,"more",t); h.post(() -> loadingMore=false); } });
  }
  void render(String n, List<InfoItem> items, LinearLayout into){
    if (items.isEmpty()){ TextView e=text("Nothing here yet",14,SUB,false); e.setGravity(Gravity.CENTER); into.addView(e,new LinearLayout.LayoutParams(-1,dp(160))); return; }
    if (n.equals("Shorts")){ grid(items, into, 2, 16/9f); return; }
    if (n.equals("Playlists")){ for (InfoItem it: items) into.addView(listRow(it)); return; }
    if (n.equals("Channels")){ HorizontalScrollView hs=hscroll(); LinearLayout r=row(); r.setPadding(dp(16),dp(12),dp(6),0); hs.addView(r);
      for (InfoItem it: items) if (it instanceof ChannelInfoItem) r.addView(channelCard((ChannelInfoItem)it)); into.addView(hs); return; }
    for (InfoItem it: items) into.addView(bigVideo(it));
  }

  // ------------------------------------------------------------------------------------------------ Home tab
  void home(){
    List<InfoItem> vids=get("Videos"), lists=get("Playlists"), shorts=get("Shorts"), chans=get("Channels");
    // Latest: newest uploads, playlists and Shorts together
    List<InfoItem> mix=new ArrayList<>(); int a=0,b=0,c=0;
    while (mix.size()<12 && (a<Math.min(6,vids.size()) || b<Math.min(3,lists.size()) || c<Math.min(4,shorts.size()))){
      if (a<Math.min(6,vids.size())) mix.add(vids.get(a++)); if (c<Math.min(4,shorts.size())) mix.add(shorts.get(c++));
      if (b<Math.min(3,lists.size())) mix.add(lists.get(b++)); }
    if (!mix.isEmpty()){ content.addView(header("Latest","ytultra_ic_radio", () -> select(Math.max(0,tabNames.indexOf("Videos"))))); content.addView(masonry(mix)); }
    // Featured: big cards
    if (!vids.isEmpty()){ content.addView(header("Featured",null,null)); content.addView(featured(vids.subList(0,Math.min(5,vids.size())))); }
    // Playlists row + podcast card
    if (!lists.isEmpty()){ content.addView(header("Playlists",null, () -> select(tabNames.indexOf("Playlists"))));
      HorizontalScrollView hs=hscroll(); LinearLayout r=row(); r.setPadding(dp(16),0,dp(6),0); hs.addView(r);
      for (InfoItem it: lists.subList(0,Math.min(10,lists.size()))) r.addView(playlistCard(it)); content.addView(hs);
      InfoItem pod=null; for (InfoItem it: lists) if (it.getName()!=null && it.getName().toLowerCase(Locale.ROOT).contains("podcast")){ pod=it; break; }
      if (pod!=null) content.addView(podcast(pod)); }
    // Channels you may like
    List<ChannelInfoItem> cl=new ArrayList<>(); for (InfoItem it: chans) if (it instanceof ChannelInfoItem) cl.add((ChannelInfoItem)it);
    if (!cl.isEmpty()){ content.addView(header("Channels you may like",null, () -> select(tabNames.indexOf("Channels"))));
      HorizontalScrollView hs=hscroll(); LinearLayout r=row(); r.setPadding(dp(16),0,dp(6),0); hs.addView(r); for (ChannelInfoItem it: cl) r.addView(channelCard(it)); content.addView(hs); }
  }
  List<InfoItem> get(String n){ synchronized (cache){ List<InfoItem> l=cache.get(n); return l==null? new ArrayList<InfoItem>(): new ArrayList<>(l); } }

  View header(String title, String iconRes, final Runnable more){
    LinearLayout r=row(); r.setGravity(Gravity.CENTER_VERTICAL); r.setPadding(dp(16),dp(26),dp(12),dp(12));
    if (iconRes!=null){ ImageView ic=icon(iconRes, TEXT, 17); LinearLayout.LayoutParams il=new LinearLayout.LayoutParams(dp(17),dp(17)); il.rightMargin=dp(8); r.addView(ic,il); }
    r.addView(text(title,17,TEXT,true),new LinearLayout.LayoutParams(0,-2,1));
    if (more!=null){ ImageView ch=icon("ytultra_ic_chevron_right", SUB, 18); r.addView(ch,new LinearLayout.LayoutParams(dp(18),dp(18))); r.setOnClickListener(v -> more.run()); }
    return r; }

  /** "Latest": 3-column masonry of mixed tiles (tall Shorts, medium playlists, square videos), title over a soft fade. */
  View masonry(List<InfoItem> items){
    LinearLayout cols=row(); cols.setPadding(dp(16)-dp(3),0,dp(16)-dp(3),0); cols.setGravity(Gravity.TOP);
    LinearLayout[] c=new LinearLayout[3]; int[] hgt=new int[3]; int cw=(W-dp(32))/3;
    for (int i=0;i<3;i++){ c[i]=col(); cols.addView(c[i],new LinearLayout.LayoutParams(0,-2,1)); }
    for (InfoItem it: items){ boolean isShort=it.getUrl()!=null && it.getUrl().contains("/shorts/"); boolean pl=it instanceof PlaylistInfoItem;
      int th=Math.round(cw*(isShort? 1.62f: pl? 1.34f: 1.08f)); int k=0; for (int i=1;i<3;i++) if (hgt[i]<hgt[k]) k=i; hgt[k]+=th;
      String sub= pl? "Playlist, "+((PlaylistInfoItem)it).getStreamCount()+" videos": (it instanceof StreamInfoItem? count(((StreamInfoItem)it).getViewCount())+" views": "");
      c[k].addView(tile(it, th, it.getName(), sub, cw)); }
    return cols; }
  View tile(final InfoItem it, int th, String title, String sub, int cw){
    FrameLayout f=new FrameLayout(this); round(f, dp(14)); f.setBackgroundColor(CARD);
    ImageView im=new ImageView(this); im.setScaleType(ImageView.ScaleType.CENTER_CROP); image(best(it.getThumbnails()), im, cw); f.addView(im,new FrameLayout.LayoutParams(-1,-1));
    View fade=new View(this); fade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0x00000000,0x00000000,0xCC000000})); f.addView(fade,new FrameLayout.LayoutParams(-1,-1));
    LinearLayout t=col(); t.setPadding(dp(8),0,dp(8),dp(8));
    TextView tt=text(title,11.5f,TEXT,true); tt.setMaxLines(2); tt.setEllipsize(TextUtils.TruncateAt.END); t.addView(tt);
    if (!sub.isEmpty()) t.addView(text(sub,10,0xFFBDBDC2,false));
    f.addView(t,new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));
    f.setOnClickListener(v -> openItem(it)); press(f);
    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,th); lp.setMargins(dp(3),dp(3),dp(3),dp(3)); f.setLayoutParams(lp); return f; }

  /** Big featured cards, snapping pager with dots; chips (views, length, share) under each. */
  View featured(List<InfoItem> vids){
    final int cw=W-dp(32), ch=Math.round(cw*1.02f);
    LinearLayout wrap=col();
    final HorizontalScrollView hs=hscroll(); LinearLayout r=row(); r.setPadding(dp(16),0,dp(16),0); hs.addView(r);
    final LinearLayout dots=row(); dots.setGravity(Gravity.CENTER);
    final List<View> cards=new ArrayList<>();
    for (int i=0;i<vids.size();i++){ final InfoItem it=vids.get(i);
      LinearLayout card=col(); LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(cw,-2); if (i>0) cp.leftMargin=dp(10);
      FrameLayout img=new FrameLayout(this); round(img, dp(22)); img.setBackgroundColor(CARD);
      ImageView im=new ImageView(this); im.setScaleType(ImageView.ScaleType.CENTER_CROP); image(best(it.getThumbnails()), im, cw); img.addView(im,new FrameLayout.LayoutParams(-1,-1));
      View top=new View(this); top.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0x99000000,0x00000000})); img.addView(top,new FrameLayout.LayoutParams(-1,dp(110)));
      LinearLayout head=row(); head.setGravity(Gravity.CENTER_VERTICAL); head.setPadding(dp(14),dp(14),dp(14),0);
      ImageView av=new ImageView(this); av.setScaleType(ImageView.ScaleType.CENTER_CROP); round(av,-1); image(best(info.getAvatars()), av, dp(30)); head.addView(av,new LinearLayout.LayoutParams(dp(30),dp(30)));
      LinearLayout hn=col(); hn.setPadding(dp(9),0,dp(6),0); TextView ht=text(it.getName(),13,TEXT,true); ht.setSingleLine(); ht.setEllipsize(TextUtils.TruncateAt.END); hn.addView(ht);
      hn.addView(text(handle!=null? handle: info.getName(),11,0xFFD0D0D4,false)); head.addView(hn,new LinearLayout.LayoutParams(0,-2,1));
      TextView sp=new TextView(this); sp.setText(Boolean.TRUE.equals(subscribed)? "Subscribed": "Subscribe"); sp.setTextColor(TEXT); sp.setTextSize(11.5f); sp.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
      GradientDrawable sg=new GradientDrawable(); sg.setColor(0x33FFFFFF); sg.setStroke(dp(0.8f),0x40FFFFFF); sg.setCornerRadius(dp(14)); sp.setBackground(sg); sp.setPadding(dp(12),dp(6),dp(12),dp(6));
      sp.setOnClickListener(v -> toggleSub()); head.addView(sp);
      img.addView(head,new FrameLayout.LayoutParams(-1,-2,Gravity.TOP));
      LinearLayout pd=row(); pd.setGravity(Gravity.CENTER); for (int k=0;k<vids.size();k++){ View dt=new View(this); GradientDrawable g=new GradientDrawable(); g.setShape(GradientDrawable.OVAL); g.setColor(k==i? TEXT: 0x66FFFFFF); dt.setBackground(g);
        LinearLayout.LayoutParams dl=new LinearLayout.LayoutParams(dp(5),dp(5)); dl.setMargins(dp(2.5f),0,dp(2.5f),0); pd.addView(dt,dl); }
      FrameLayout.LayoutParams pl=new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM); pl.bottomMargin=dp(12); img.addView(pd,pl);
      img.setOnClickListener(v -> openItem(it)); card.addView(img,new LinearLayout.LayoutParams(-1,ch));
      TextView desc=text(it.getName(),13.5f,0xFFD8D8DC,false); desc.setMaxLines(2); desc.setEllipsize(TextUtils.TruncateAt.END); desc.setPadding(dp(2),dp(12),dp(2),dp(10)); card.addView(desc);
      LinearLayout chips=row(); chips.setGravity(Gravity.CENTER_VERTICAL);
      if (it instanceof StreamInfoItem){ StreamInfoItem s=(StreamInfoItem)it;
        if (s.getViewCount()>=0) chips.addView(chip("ytultra_ic_eye", count(s.getViewCount())+" views"));
        if (s.getDuration()>0){ View cd=chip("ytultra_ic_clock", dur(s.getDuration())); ((LinearLayout.LayoutParams)cd.getLayoutParams()).leftMargin=dp(8); chips.addView(cd); } }
      View gap=new View(this); chips.addView(gap,new LinearLayout.LayoutParams(0,1,1));
      View shc=chip("ytultra_ic_share","Share"); shc.setOnClickListener(v -> { try { startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,it.getUrl()),"Share")); } catch (Throwable t){} });
      chips.addView(shc); card.addView(chips);
      r.addView(card,cp); cards.add(card); }
    hs.setOnTouchListener((v,e) -> { if (e.getActionMasked()==MotionEvent.ACTION_UP || e.getActionMasked()==MotionEvent.ACTION_CANCEL){
        final int step=cw+dp(10); final int k=Math.round(hs.getScrollX()/(float)step); hs.post(() -> hs.smoothScrollTo(k*step,0)); } return false; });
    wrap.addView(hs); return wrap; }
  View chip(String ic, String label){ LinearLayout c=row(); c.setGravity(Gravity.CENTER_VERTICAL); c.setPadding(dp(11),dp(7),dp(12),dp(7));
    GradientDrawable g=new GradientDrawable(); g.setColor(CARD2); g.setCornerRadius(dp(16)); c.setBackground(g);
    c.addView(icon(ic, 0xFFD0D0D4, 14),new LinearLayout.LayoutParams(dp(14),dp(14))); TextView t=text(label,12,0xFFD0D0D4,false); t.setPadding(dp(6),0,0,0); c.addView(t);
    c.setLayoutParams(new LinearLayout.LayoutParams(-2,-2)); return c; }

  View playlistCard(final InfoItem it){
    int cw=Math.round(W*0.47f); LinearLayout c=col(); LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(cw,-2); lp.rightMargin=dp(10); c.setLayoutParams(lp);
    FrameLayout img=new FrameLayout(this); round(img,dp(14)); img.setBackgroundColor(CARD);
    ImageView im=new ImageView(this); im.setScaleType(ImageView.ScaleType.CENTER_CROP); image(best(it.getThumbnails()), im, cw); img.addView(im,new FrameLayout.LayoutParams(-1,-1));
    if (it instanceof PlaylistInfoItem){ LinearLayout b=row(); b.setGravity(Gravity.CENTER_VERTICAL); b.setPadding(dp(7),dp(3),dp(8),dp(3));
      GradientDrawable g=new GradientDrawable(); g.setColor(0xB3000000); g.setCornerRadius(dp(8)); b.setBackground(g);
      b.addView(icon("ytultra_ic_list",TEXT,13),new LinearLayout.LayoutParams(dp(13),dp(13))); TextView n=text(" "+((PlaylistInfoItem)it).getStreamCount(),11.5f,TEXT,true); b.addView(n);
      FrameLayout.LayoutParams bl=new FrameLayout.LayoutParams(-2,-2,Gravity.BOTTOM|Gravity.END); bl.setMargins(0,0,dp(8),dp(8)); img.addView(b,bl); }
    c.addView(img,new LinearLayout.LayoutParams(-1,Math.round(cw*9/16f)));
    TextView t=text(it.getName(),12.5f,TEXT,true); t.setMaxLines(2); t.setEllipsize(TextUtils.TruncateAt.END); t.setPadding(dp(2),dp(8),dp(2),0); c.addView(t);
    c.setOnClickListener(v -> openItem(it)); press(c); return c; }

  View podcast(final InfoItem it){
    LinearLayout c=row(); c.setGravity(Gravity.CENTER_VERTICAL); c.setPadding(dp(10),dp(10),dp(10),dp(10));
    GradientDrawable g=new GradientDrawable(); g.setColor(CARD); g.setCornerRadius(dp(18)); g.setStroke(dp(0.8f),LINE); c.setBackground(g);
    ImageView im=new ImageView(this); im.setScaleType(ImageView.ScaleType.CENTER_CROP); round(im,dp(12)); image(best(it.getThumbnails()), im, dp(64)); c.addView(im,new LinearLayout.LayoutParams(dp(64),dp(64)));
    LinearLayout t=col(); t.setPadding(dp(12),0,dp(10),0); TextView n=text(it.getName(),14,TEXT,true); n.setSingleLine(); n.setEllipsize(TextUtils.TruncateAt.END); t.addView(n);
    if (it instanceof PlaylistInfoItem) t.addView(text(((PlaylistInfoItem)it).getStreamCount()+" episodes",12,SUB,false)); c.addView(t,new LinearLayout.LayoutParams(0,-2,1));
    View listen=circle("ytultra_ic_headphones", dp(52), CARD2); GradientDrawable lg=new GradientDrawable(); lg.setColor(CARD2); lg.setCornerRadius(dp(14)); listen.setBackground(lg);
    listen.setOnClickListener(v -> openItem(it)); c.addView(listen,new LinearLayout.LayoutParams(dp(52),dp(52)));
    c.setOnClickListener(v -> openItem(it));
    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2); lp.setMargins(dp(16),dp(18),dp(16),0); c.setLayoutParams(lp); return c; }

  View channelCard(final ChannelInfoItem it){
    final int cw=Math.round(W*0.44f), chh=Math.round(cw*1.3f);
    final FrameLayout c=new FrameLayout(this); round(c,dp(20)); c.setBackgroundColor(CARD);
    final ImageView blur=new ImageView(this); blur.setScaleType(ImageView.ScaleType.CENTER_CROP); c.addView(blur,new FrameLayout.LayoutParams(-1,-1));
    View veil=new View(this); veil.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0x22000000,0x55000000})); c.addView(veil,new FrameLayout.LayoutParams(-1,-1));
    LinearLayout col=col(); col.setGravity(Gravity.CENTER_HORIZONTAL); col.setPadding(dp(12),dp(18),dp(12),dp(12));
    ImageView av=new ImageView(this); av.setScaleType(ImageView.ScaleType.CENTER_CROP); round(av,-1);
    GradientDrawable ring=new GradientDrawable(); ring.setShape(GradientDrawable.OVAL); ring.setStroke(dp(2),0x80FFFFFF); FrameLayout af=new FrameLayout(this); af.setBackground(ring); af.setPadding(dp(3),dp(3),dp(3),dp(3)); af.addView(av,new FrameLayout.LayoutParams(-1,-1));
    col.addView(af,new LinearLayout.LayoutParams(dp(76),dp(76)));
    TextView n=text(it.getName(),14,TEXT,true); n.setSingleLine(); n.setEllipsize(TextUtils.TruncateAt.END); n.setGravity(Gravity.CENTER); n.setPadding(0,dp(10),0,0); col.addView(n,new LinearLayout.LayoutParams(-1,-2));
    TextView s=text(it.getSubscriberCount()>=0? count(it.getSubscriberCount())+" subscribers": "",11.5f,0xFFE0E0E4,false); s.setGravity(Gravity.CENTER); col.addView(s,new LinearLayout.LayoutParams(-1,-2));
    View sp=new View(this); col.addView(sp,new LinearLayout.LayoutParams(1,0,1));
    final TextView btn=pill("Subscribe", false); col.addView(btn,new LinearLayout.LayoutParams(-1,dp(38)));
    btn.setOnClickListener(v -> { Map<String,String> acc=Account.headers(); if (acc==null){ openUrl(it.getUrl()); return; }
      final boolean on=!"Subscribed".contentEquals(btn.getText()); btn.setText(on? "Subscribed": "Subscribe"); final String cid=channelId(it.getUrl());
      IO.execute(() -> { if (!subscribe(cid,on,acc)) h.post(() -> btn.setText(on? "Subscribe": "Subscribed")); }); });
    c.addView(col,new FrameLayout.LayoutParams(-1,-1));
    String a=best(it.getThumbnails());
    image(a, av, dp(70)); loadBitmap(a, dp(70), bm -> { if (bm!=null){ blur.setImageBitmap(Bitmap.createScaledBitmap(bm,6,6,true)); } });
    c.setOnClickListener(v -> { String cid=channelId(it.getUrl()); if (cid!=null) open(this,cid); });
    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(cw,chh); lp.rightMargin=dp(10); c.setLayoutParams(lp); return c; }

  View bigVideo(final InfoItem it){
    LinearLayout c=col(); c.setPadding(dp(16),dp(14),dp(16),dp(4));
    int iw=W-dp(32); FrameLayout img=new FrameLayout(this); round(img,dp(18)); img.setBackgroundColor(CARD);
    ImageView im=new ImageView(this); im.setScaleType(ImageView.ScaleType.CENTER_CROP); image(best(it.getThumbnails()), im, iw); img.addView(im,new FrameLayout.LayoutParams(-1,-1));
    if (it instanceof StreamInfoItem && ((StreamInfoItem)it).getDuration()>0){ TextView du=text(dur(((StreamInfoItem)it).getDuration()),11.5f,TEXT,true);
      GradientDrawable g=new GradientDrawable(); g.setColor(0xB3000000); g.setCornerRadius(dp(8)); du.setBackground(g); du.setPadding(dp(7),dp(3),dp(7),dp(3));
      FrameLayout.LayoutParams dl=new FrameLayout.LayoutParams(-2,-2,Gravity.BOTTOM|Gravity.END); dl.setMargins(0,0,dp(10),dp(10)); img.addView(du,dl); }
    c.addView(img,new LinearLayout.LayoutParams(-1,Math.round(iw*9/16f)));
    TextView t=text(it.getName(),15,TEXT,true); t.setMaxLines(2); t.setEllipsize(TextUtils.TruncateAt.END); t.setPadding(dp(2),dp(10),dp(2),0); c.addView(t);
    if (it instanceof StreamInfoItem){ StreamInfoItem s=(StreamInfoItem)it; String meta=(s.getViewCount()>=0? count(s.getViewCount())+" views": "")+(s.getTextualUploadDate()!=null? " · "+s.getTextualUploadDate(): "");
      TextView m=text(meta,12.5f,SUB,false); m.setPadding(dp(2),dp(3),dp(2),dp(6)); c.addView(m); }
    c.setOnClickListener(v -> openItem(it)); press(c); return c; }

  View listRow(final InfoItem it){
    LinearLayout r=row(); r.setPadding(dp(16),dp(8),dp(16),dp(8)); r.setGravity(Gravity.CENTER_VERTICAL);
    FrameLayout img=new FrameLayout(this); round(img,dp(12)); img.setBackgroundColor(CARD);
    ImageView im=new ImageView(this); im.setScaleType(ImageView.ScaleType.CENTER_CROP); image(best(it.getThumbnails()), im, dp(160)); img.addView(im,new FrameLayout.LayoutParams(-1,-1));
    if (it instanceof PlaylistInfoItem){ TextView n=text("≡ "+((PlaylistInfoItem)it).getStreamCount(),11,TEXT,true); GradientDrawable g=new GradientDrawable(); g.setColor(0xB3000000); g.setCornerRadius(dp(7)); n.setBackground(g); n.setPadding(dp(6),dp(2),dp(6),dp(2));
      FrameLayout.LayoutParams nl=new FrameLayout.LayoutParams(-2,-2,Gravity.BOTTOM|Gravity.END); nl.setMargins(0,0,dp(6),dp(6)); img.addView(n,nl); }
    r.addView(img,new LinearLayout.LayoutParams(dp(150),dp(84)));
    LinearLayout t=col(); t.setPadding(dp(12),0,0,0); TextView n=text(it.getName(),14,TEXT,true); n.setMaxLines(3); n.setEllipsize(TextUtils.TruncateAt.END); t.addView(n);
    t.addView(text(info.getName()+" · Playlist",12,SUB,false)); r.addView(t,new LinearLayout.LayoutParams(0,-2,1));
    r.setOnClickListener(v -> openItem(it)); press(r); return r; }

  void grid(List<InfoItem> items, LinearLayout into, int cols, float ratio){
    int cw=(W-dp(32)-dp(8)*(cols-1))/cols; LinearLayout r=null;
    for (int i=0;i<items.size();i++){ if (i%cols==0){ r=row(); r.setPadding(dp(16),dp(8),dp(16),0); into.addView(r); }
      InfoItem it=items.get(i); String sub= it instanceof StreamInfoItem && ((StreamInfoItem)it).getViewCount()>=0? count(((StreamInfoItem)it).getViewCount())+" views": "";
      View t=tile(it, Math.round(cw*ratio), it.getName(), sub, cw); LinearLayout.LayoutParams lp=(LinearLayout.LayoutParams)t.getLayoutParams(); lp.width=cw; lp.setMargins(i%cols==0? 0: dp(8),0,0,0); r.addView(t,lp); } }

  // ------------------------------------------------------------------------------------------------ actions
  void openItem(InfoItem it){ openUrl(it.getUrl()); }
  void openUrl(String u){ if (u==null) return; try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(u)).setPackage(getPackageName())); } catch (Throwable t){ Log.w(TAG,"open",t); } }
  static String channelId(String url){ if (url==null) return null; Matcher m=Pattern.compile("(UC[A-Za-z0-9_-]{22})").matcher(url); return m.find()? m.group(1): null; }
  @Override public void onBackPressed(){ super.onBackPressed(); overridePendingTransition(0, android.R.anim.fade_out); }

  // ------------------------------------------------------------------------------------------------ small views
  LinearLayout row(){ LinearLayout l=new LinearLayout(this); l.setOrientation(LinearLayout.HORIZONTAL); return l; }
  LinearLayout col(){ LinearLayout l=new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); return l; }
  HorizontalScrollView hscroll(){ HorizontalScrollView s=new HorizontalScrollView(this); s.setHorizontalScrollBarEnabled(false); s.setOverScrollMode(View.OVER_SCROLL_NEVER); s.setClipToPadding(false); return s; }
  TextView text(String s, float sp, int color, boolean bold){ TextView t=new TextView(this); t.setText(s==null? "": s); t.setTextSize(sp); t.setTextColor(color);
    t.setTypeface(Typeface.create(bold? "sans-serif-medium": "sans-serif", Typeface.NORMAL)); t.setIncludeFontPadding(false); return t; }
  TextView pill(String s, boolean dark){ TextView t=text(s,13.5f,dark? TEXT: 0xFF000000,true); t.setGravity(Gravity.CENTER); t.setPadding(dp(18),0,dp(18),0);
    GradientDrawable g=new GradientDrawable(); g.setColor(dark? CARD2: 0xFFFFFFFF); g.setCornerRadius(dp(22)); t.setBackground(g); return t; }
  void stat(LinearLayout into, String big, String small, boolean divider){
    LinearLayout c=col(); c.addView(text(big,17,TEXT,true)); TextView s=text(small,11.5f,SUB,false); s.setPadding(0,dp(4),0,0); c.addView(s);
    into.addView(c,new LinearLayout.LayoutParams(0,-2,1));
    if (divider){ View v=new View(this); v.setBackgroundColor(LINE); LinearLayout.LayoutParams l=new LinearLayout.LayoutParams(dp(1),dp(30)); l.setMargins(0,dp(2),dp(16),0); into.addView(v,l); } }
  View circle(String iconRes, int size, int color){ FrameLayout f=new FrameLayout(this); GradientDrawable g=new GradientDrawable(); g.setShape(GradientDrawable.OVAL); g.setColor(color);
    if ((color>>>24)<0xF0) g.setStroke(dp(0.8f),0x33FFFFFF);
    f.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x33FFFFFF), g, null)); f.setClickable(true);
    int is=Math.round(size*0.47f); f.addView(icon(iconRes, TEXT, Math.round(is/d)),new FrameLayout.LayoutParams(is,is,Gravity.CENTER)); return f; }
  ImageView icon(String res, int color, int sizeDp){ ImageView iv=new ImageView(this); Drawable dr=Glass.icon(this,res); if (dr!=null){ dr=dr.mutate(); dr.setTint(color); iv.setImageDrawable(dr); }
    iv.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp),dp(sizeDp))); return iv; }
  void round(View v, final int r){ v.setOutlineProvider(new ViewOutlineProvider(){ public void getOutline(View x, Outline o){ if (r<0) o.setOval(0,0,x.getWidth(),x.getHeight()); else o.setRoundRect(0,0,x.getWidth(),x.getHeight(),r); } }); v.setClipToOutline(true); }
  void press(View v){ v.setStateListAnimator(paradox.dl.Ui.pressAnim(0.97f)); v.setClickable(true); }
  int statusBar(){ int r=getResources().getIdentifier("status_bar_height","dimen","android"); return r>0? getResources().getDimensionPixelSize(r): dp(24); }
  static String shortName(String n){ if (n==null) return ""; String[] p=n.split(" "); return p.length>1 && p[0].length()>=4? p[0]: n; }
  static int links(String desc){ if (desc==null) return 0; Matcher m=Pattern.compile("https?://\\S+").matcher(desc); int n=0; while (m.find()) n++; return n; }
  static String count(long n){ if (n<0) return "—"; if (n<1000) return String.valueOf(n);
    String[] u={"K","M","B"}; double v=n; int i=-1; while (v>=1000 && i<2){ v/=1000; i++; }
    String s= v>=100? String.format(Locale.US,"%.0f",v): String.format(Locale.US,"%.1f",v); if (s.endsWith(".0")) s=s.substring(0,s.length()-2); return s+u[i]; }
  static String dur(long s){ long hh=s/3600, m=(s%3600)/60, ss=s%60; return hh>0? String.format(Locale.US,"%d:%02d:%02d",hh,m,ss): String.format(Locale.US,"%d:%02d",m,ss); }
  static String best(List<Image> l){ if (l==null || l.isEmpty()) return null; Image b=l.get(0); for (Image i: l) if (i.getHeight()>b.getHeight()) b=i; return b.getUrl(); }

  // ------------------------------------------------------------------------------------------------ images
  interface Got { void got(Bitmap b); }
  void image(final String url, final ImageView iv, final int reqW){ iv.setTag(url); if (url==null) return;
    loadBitmap(url, reqW, b -> { if (b!=null && url.equals(iv.getTag())){ iv.setImageBitmap(b); iv.setAlpha(0f); iv.animate().alpha(1f).setDuration(180).start(); } }); }
  void loadBitmap(final String url, final int reqW, final Got g){ if (url==null){ g.got(null); return; } Bitmap c=IMG.get(url); if (c!=null){ g.got(c); return; }
    IO.execute(() -> { Bitmap b=null; try { HttpURLConnection u=(HttpURLConnection)new URL(url.startsWith("//")? "https:"+url: url).openConnection(); u.setConnectTimeout(10000); u.setReadTimeout(15000);
        InputStream in=u.getInputStream(); ByteArrayOutputStream bo=new ByteArrayOutputStream(); byte[] buf=new byte[16384]; int n; while ((n=in.read(buf))>0) bo.write(buf,0,n); in.close(); byte[] data=bo.toByteArray();
        BitmapFactory.Options o=new BitmapFactory.Options(); o.inJustDecodeBounds=true; BitmapFactory.decodeByteArray(data,0,data.length,o);
        int s=1; while (o.outWidth/(s*2)>=Math.max(64,reqW)) s*=2; o=new BitmapFactory.Options(); o.inSampleSize=s; b=BitmapFactory.decodeByteArray(data,0,data.length,o);
        if (b!=null) IMG.put(url,b); } catch (Throwable t){ Log.w(TAG,"img "+url,t); }
      final Bitmap fb=b; h.post(() -> g.got(fb)); }); }
}
