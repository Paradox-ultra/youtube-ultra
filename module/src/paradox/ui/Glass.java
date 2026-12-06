package paradox.ui;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import java.util.ArrayList;
import java.util.WeakHashMap;

/** v10.23 "Glass" design: AMOLED black, a floating glass pill navigation bar (icons only, dot under the active tab) and soft
 *  rounded glass cards for the videos in every feed (Home, Subscriptions, You/Library, channel pages, search).
 *  Everything is done on views YouTube already made: nothing is re-laid out by us, so YouTube keeps working if a view is
 *  missing. Settings -> YouTube Ultra -> Design turns each part off. Never throws. */
public final class Glass {
  static final String TAG="YTUltraGlass", PREFS="revanced";
  public static final String KEY_ON="ytultra_glass_ui", KEY_CARDS="ytultra_glass_cards", KEY_CHANNEL="ytultra_glass_channel", KEY_MIGRATED="ytultra_glass_amoled_v1";
  static boolean callbacks;
  static final WeakHashMap<Activity,Boolean> hooked=new WeakHashMap<>();
  static final WeakHashMap<View,Object[]> cards=new WeakHashMap<>(); // view -> {old foreground, old background, old outline provider, old clip}
  static final WeakHashMap<View,Boolean> navDone=new WeakHashMap<>();

  static boolean flag(Context c, String k, boolean d){ try { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(k,d); } catch (Throwable t){ return d; } }
  static int dp(Context c, float v){ return Math.round(v*c.getResources().getDisplayMetrics().density); }

  /** Called once per start from Microg.missing (MainActivity.onCreate). */
  public static void install(Activity a){
    try {
      if (a==null || !flag(a,KEY_ON,true)) return;
      SharedPreferences p=a.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
      if (!p.getBoolean(KEY_MIGRATED,false)) // once: switch the app's dark theme to AMOLED black (the user can still change it later)
        p.edit().putString("morphe_dark_theme","amoled_black").putBoolean(KEY_MIGRATED,true).apply();
      if (!callbacks){ callbacks=true;
        a.getApplication().registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks(){
          public void onActivityCreated(Activity x, Bundle b){} public void onActivityStarted(Activity x){}
          public void onActivityResumed(Activity x){ hook(x); } public void onActivityPaused(Activity x){} public void onActivityStopped(Activity x){}
          public void onActivitySaveInstanceState(Activity x, Bundle b){} public void onActivityDestroyed(Activity x){ hooked.remove(x); } }); }
      hook(a);
    } catch (Throwable t){ Log.w(TAG,"install",t); }
  }

  static int id(Context c, String name){ try { return c.getResources().getIdentifier(name,"id",c.getPackageName()); } catch (Throwable t){ return 0; } }

  static void hook(final Activity a){
    try {
      if (a==null || hooked.containsKey(a) || a.getClass().getName().startsWith("paradox.")) return;
      final Window w=a.getWindow(); final View decor=w.getDecorView();
      final int pivotId=id(a,"pivot_bar"), paneId=id(a,"pane_fragment_container"), barId=id(a,"bottom_bar_container");
      if (pivotId==0) return;
      hooked.put(a,true); tabsDot=true;
      try { w.setNavigationBarColor(Color.BLACK); w.setStatusBarColor(Color.BLACK); } catch (Throwable ignored){}
      final boolean doCards=flag(a,KEY_CARDS,true);
      final View[] pivotRef=new View[1], barRef=new View[1];
      final android.os.Handler hd=new android.os.Handler(android.os.Looper.getMainLooper());
      final boolean[] pending={false}; final long[] last={0};
      // Structural work: only after YouTube changed the layout, at most every 350 ms, never during a frame.
      final Runnable scan=new Runnable(){ public void run(){ pending[0]=false; last[0]=android.os.SystemClock.uptimeMillis();
        try {
          View pivot=decor.findViewById(pivotId); pivotRef[0]=pivot; if (pivot!=null){ nav(a,pivot,barId); barRef[0]=(View)pivot.getParent(); }
          View pane= paneId!=0? decor.findViewById(paneId): null;
          if (pane!=null){ tabStrips(a,pane); inlinePlayer(a,decor); // (no circles behind YouTube's top-bar buttons: their icons are not centred in the view)
            if (doCards){ ArrayList<ViewGroup> lists=new ArrayList<>(); findLists(pane,lists,0); for (ViewGroup rv: lists) watchList(a,rv); } }
        } catch (Throwable t){ Log.w(TAG,"scan",t); } } };
      decor.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
        if (pending[0]) return; pending[0]=true; long wait=Math.max(0, 350-(android.os.SystemClock.uptimeMillis()-last[0])); hd.postDelayed(scan, wait); });
      // Per frame: two field reads. YouTube repaints the bar's container black (and resets the bar's background) whenever it
      // slides the bar back in; undo it before that frame is drawn, so the strip never shows.
      decor.getViewTreeObserver().addOnPreDrawListener(() -> {
        View bar=barRef[0]; if (bar!=null && bar.getBackground()!=null) bar.setBackground(null);
        View pv=pivotRef[0]; if (pv!=null && !(pv.getBackground() instanceof Bar)) pv.setBackground(new Bar(dp(a,14)));
        return true; });
      hd.post(scan);
    } catch (Throwable t){ Log.w(TAG,"hook",t); }
  }

  /** A feed list: every item is styled once when it is laid out (and again only if its size changes): no per-frame work. */
  static final WeakHashMap<View,Boolean> watched=new WeakHashMap<>();
  static void watchList(final Context c, final ViewGroup rv){
    if (watched.containsKey(rv)) return; watched.put(rv,true);
    final View.OnLayoutChangeListener item=(v,l,t,r,b,ol,ot,or,ob) -> { if (r-l!=or-ol || b-t!=ob-ot) decide(c,rv,v); };
    rv.setOnHierarchyChangeListener(new ViewGroup.OnHierarchyChangeListener(){
      public void onChildViewAdded(View p, View ch){ if (!watched.containsKey(ch)){ watched.put(ch,true); ch.addOnLayoutChangeListener(item); } decide(c,rv,ch); }
      public void onChildViewRemoved(View p, View ch){} });
    for (int i=0;i<rv.getChildCount();i++){ View ch=rv.getChildAt(i); if (!watched.containsKey(ch)){ watched.put(ch,true); ch.addOnLayoutChangeListener(item); } decide(c,rv,ch); }
  }
  static void decide(Context c, ViewGroup rv, View ch){
    int W=rv.getWidth(), w=ch.getWidth(), h=ch.getHeight(); if (W<=0 || w<=0) return;
    boolean want= w>=W*0.97f && h>=w*0.72f && h<=w*1.05f; // a full-width video: 16:9 thumbnail on top, title row under it
    boolean has=cards.containsKey(ch);
    if (want && !has) card(c,ch); else if (!want && has) uncard(ch);
  }

  static boolean isDark(Context c){ try { return (c.getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK)==android.content.res.Configuration.UI_MODE_NIGHT_YES; } catch (Throwable t){ return true; } }

  // ---------------------------------------------------------------- floating navigation bar (spec measured from the concept video)
  // Dark #201F20 rounded bar, 65 % of the screen wide, ~0.148 x screen width tall, ~14 dp corners, no border; five thin
  // line icons (home, bolt, plus, screen-with-play, person), white when current, grey otherwise, small white dot under the current one.
  static final int BAR=0xFF201F20, ICON_ON=0xFFFFFFFF, ICON_OFF=0xFF9E9E9E;
  static final class Bar extends GradientDrawable { Bar(float r){ setColor(BAR); setCornerRadius(r); } }

  static void nav(Activity a, View pivot, int barId){
    if (!(pivot.getLayoutParams() instanceof ViewGroup.MarginLayoutParams)) return;
    int screenW=Math.min(a.getResources().getDisplayMetrics().widthPixels, a.getResources().getDisplayMetrics().heightPixels);
    int w=Math.round(screenW*0.65f), h=Math.round(screenW*0.148f), side=(a.getResources().getDisplayMetrics().widthPixels-w)/2;
    ViewGroup.MarginLayoutParams lp=(ViewGroup.MarginLayoutParams)pivot.getLayoutParams();
    if (lp.width!=ViewGroup.LayoutParams.MATCH_PARENT || lp.height!=h || lp.leftMargin!=side || lp.rightMargin!=side){
      lp.width=ViewGroup.LayoutParams.MATCH_PARENT; lp.height=h; lp.leftMargin=side; lp.rightMargin=side; lp.setMarginStart(side); lp.setMarginEnd(side);
      lp.bottomMargin=dp(a,10); lp.topMargin=dp(a,8); pivot.setLayoutParams(lp); }
    if (!navDone.containsKey(pivot)){ navDone.put(pivot,true);
      pivot.setOutlineProvider(ViewOutlineProvider.BACKGROUND); pivot.setClipToOutline(true); pivot.setElevation(dp(a,6));
      if (pivot instanceof android.widget.HorizontalScrollView){ ((android.widget.HorizontalScrollView)pivot).setFillViewport(true); pivot.setHorizontalScrollBarEnabled(false); pivot.setOverScrollMode(View.OVER_SCROLL_NEVER); } }
    if (!(pivot.getBackground() instanceof Bar)) pivot.setBackground(new Bar(dp(a,14))); // YouTube resets it on theme / Shorts changes
    if (pivot.getPaddingTop()!=0 || pivot.getPaddingBottom()!=0) pivot.setPadding(pivot.getPaddingLeft(),0,pivot.getPaddingRight(),0);
    View bar=(View)pivot.getParent();
    if (bar!=null && bar.getId()==barId && bar.getBackground()!=null) bar.setBackground(null); // the bar floats: content shows around it
    ViewGroup tabs=tabRow(pivot);
    if (tabs!=null){ lastRow=new java.lang.ref.WeakReference<>(tabs); for (int i=0;i<tabs.getChildCount();i++) tab(a,tabs,tabs.getChildAt(i),i); }
  }

  /** The LinearLayout with one child per tab (PivotBar is a HorizontalScrollView around it). */
  static ViewGroup tabRow(View pivot){
    if (!(pivot instanceof ViewGroup)) return null; ViewGroup g=(ViewGroup)pivot;
    for (int d=0; d<3 && g!=null; d++){ if (g.getChildCount()>=3) return g; if (g.getChildCount()==1 && g.getChildAt(0) instanceof ViewGroup) g=(ViewGroup)g.getChildAt(0); else return null; }
    return null;
  }

  static final WeakHashMap<ViewGroup,Integer> tapped=new WeakHashMap<>();
  static final WeakHashMap<View,Icon> tabIcons=new WeakHashMap<>();

  static void tab(Activity a, final ViewGroup row, final View t, int index){
    for (String n: new String[]{"text"}) { int i=id(a,n); View v= i!=0? t.findViewById(i): null; if (v!=null && v.getVisibility()!=View.GONE) v.setVisibility(View.GONE); }
    for (String n: new String[]{"image","thumbnail_layout"}) { int i=id(a,n); View v= i!=0? t.findViewById(i): null; if (v!=null && v.getVisibility()!=View.INVISIBLE) v.setVisibility(View.INVISIBLE); }
    Icon ic=tabIcons.get(t); int kind=kind(t,index,row.getChildCount());
    if (ic==null){
      ic=new Icon(row,t,kind,a.getResources().getDisplayMetrics().density); tabIcons.put(t,ic);
      t.getOverlay().add(ic); ic.setBounds(0,0,t.getWidth(),t.getHeight()); final Icon f=ic;
      t.addOnLayoutChangeListener((v,l,tp,r,b,ol,ot,or,ob) -> f.setBounds(0,0,r-l,b-tp));
      t.setOnTouchListener((v,e) -> { if (e.getActionMasked()==MotionEvent.ACTION_UP && f.kind!=Icon.PLUS){ tapped.put(row,indexOf(row,v)); for (int i=0;i<row.getChildCount();i++) row.getChildAt(i).invalidate(); } return false; });
    } else if (ic.kind!=kind){ ic.kind=kind; t.invalidate(); }
  }

  /** Which icon a tab gets: from its accessibility label, else from its position in YouTube's standard five. */
  static int kind(View t, int index, int count){
    String d=""; try { CharSequence c=t.getContentDescription(); if (c==null && t instanceof ViewGroup) for (int i=0;i<((ViewGroup)t).getChildCount() && c==null;i++) c=((ViewGroup)t).getChildAt(i).getContentDescription(); if (c!=null) d=c.toString().toLowerCase(java.util.Locale.ROOT); } catch (Throwable ignored){}
    if (d.contains("home")) return Icon.HOME; if (d.contains("short")) return Icon.BOLT; if (d.contains("subscri")) return Icon.SCREEN;
    if (d.contains("notif")) return Icon.BELL; if (d.contains("create") || d.contains("upload") || d.contains("add")) return Icon.PLUS;
    if (d.contains("you") || d.contains("library") || d.contains("account") || d.contains("profile")) return Icon.PERSON;
    int[] five={Icon.HOME,Icon.BOLT,Icon.PLUS,Icon.SCREEN,Icon.PERSON};
    return count==5 && index<5? five[index]: (index==count-1? Icon.PERSON: Icon.HOME);
  }

  static int indexOf(ViewGroup row, View v){ for (int i=0;i<row.getChildCount();i++) if (row.getChildAt(i)==v) return i; return 0; }
  /** The current tab: YouTube's own selected state when it sets one, else the last tab tapped (Home at start). */
  static boolean active(ViewGroup row, View t){
    boolean any=false; for (int i=0;i<row.getChildCount();i++){ View c=row.getChildAt(i); if (c.isSelected() || c.isActivated()){ any=true; if (c==t) return true; } }
    if (any) return false;
    Integer i=tapped.get(row); return indexOf(row,t)==(i==null? 0: i);
  }

  /** Lucide line icon (vector resource ytultra_nav_*) centred in the tab, with the current-tab dot under it. */
  static final class Icon extends Drawable {
    static final int HOME=0, BOLT=1, PLUS=2, SCREEN=3, PERSON=4, BELL=5;
    static final String[] RES={"ytultra_nav_home","ytultra_nav_shorts","ytultra_nav_create","ytultra_nav_subscriptions","ytultra_nav_you","ytultra_nav_notifications"};
    final ViewGroup row; final View host; int kind; final float dp; final Drawable[] icons=new Drawable[RES.length]; final Paint dot=new Paint(Paint.ANTI_ALIAS_FLAG); int forced=-2;
    Icon(ViewGroup row, View host, int kind, float dp){ this.row=row; this.host=host; this.kind=kind; this.dp=dp; dot.setColor(ICON_ON);
      for (int i=0;i<RES.length;i++){ Drawable d=icon(host.getContext(),RES[i]); icons[i]= d==null? null: d.mutate(); } }
    public void draw(Canvas c){
      android.graphics.Rect b=getBounds(); if (b.width()<=0) return; boolean on= forced>=-1? forced==1: active(row,host);
      Drawable d=icons[kind]; int size=Math.round(24*dp), x=Math.round(b.exactCenterX()-size/2f), y=Math.round(b.exactCenterY()-size/2f);
      if (d!=null){ d.setTint(on? ICON_ON: ICON_OFF); d.setBounds(x,y,x+size,y+size); d.draw(c); }
      if (on) c.drawCircle(b.exactCenterX(), y+size+6.5f*dp, 2.4f*dp, dot);
    }
    public void setAlpha(int x){} public void setColorFilter(ColorFilter f){} public int getOpacity(){ return PixelFormat.TRANSLUCENT; }
  }
  public static Drawable icon(Context c, String name){ try { int r=c.getResources().getIdentifier(name,"drawable",c.getPackageName()); return r==0? null: c.getDrawable(r); } catch (Throwable t){ return null; } }

  // ---------------------------------------------------------------- the same floating bar for our own screens (channel page)
  static java.lang.ref.WeakReference<ViewGroup> lastRow;
  public static View floatingBar(final Activity a, int active){
    final int screenW=Math.min(a.getResources().getDisplayMetrics().widthPixels, a.getResources().getDisplayMetrics().heightPixels);
    final LinearLayout bar=new LinearLayout(a); bar.setOrientation(LinearLayout.HORIZONTAL); bar.setBackground(new Bar(dp(a,14))); bar.setElevation(dp(a,6));
    bar.setOutlineProvider(ViewOutlineProvider.BACKGROUND); bar.setClipToOutline(true);
    ViewGroup yt= lastRow==null? null: lastRow.get(); int n= yt!=null? yt.getChildCount(): 5;
    for (int i=0;i<n;i++){ final int k=i; FrameLayout t=new FrameLayout(a);
      int kind= yt!=null && i<yt.getChildCount()? kind(yt.getChildAt(i),i,n): new int[]{Icon.HOME,Icon.BOLT,Icon.PLUS,Icon.SCREEN,Icon.PERSON}[Math.min(i,4)];
      Icon ic=new Icon(bar,t,kind,a.getResources().getDisplayMetrics().density); ic.forced= i==active? 1: 0; t.getOverlay().add(ic); final Icon f=ic;
      t.addOnLayoutChangeListener((v,l,tp,r,b,ol,ot,or,ob) -> f.setBounds(0,0,r-l,b-tp));
      t.setOnClickListener(v -> { a.finish(); a.overridePendingTransition(0,0); ViewGroup row= lastRow==null? null: lastRow.get();
        if (row!=null && k<row.getChildCount()){ final View tab=row.getChildAt(k); tab.postDelayed(tab::performClick, 60); } });
      bar.addView(t,new LinearLayout.LayoutParams(0,-1,1)); }
    return bar; }
  public static FrameLayout.LayoutParams floatingBarParams(Activity a){
    int screenW=Math.min(a.getResources().getDisplayMetrics().widthPixels, a.getResources().getDisplayMetrics().heightPixels);
    FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(Math.round(screenW*0.65f), Math.round(screenW*0.148f), Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);
    int nav=0; try { int r=a.getResources().getIdentifier("navigation_bar_height","dimen","android"); if (r>0) nav=a.getResources().getDimensionPixelSize(r); } catch (Throwable ignored){}
    lp.bottomMargin=dp(a,10)+nav; return lp; }

  // ---------------------------------------------------------------- channel pages open our own Glass channel screen
  public static volatile String skipChannel; static long lastChannel;
  /** From Hooks.onBrowse (PaneDescriptor.j): a channel browse id (UC...) opens paradox.ui.ChannelActivity. */
  public static void onBrowse(String browseId){
    try {
      if (browseId==null || !browseId.startsWith("UC") || browseId.length()!=24) return;
      if (browseId.equals(skipChannel)){ skipChannel=null; return; }
      final Activity act=(Activity)Class.forName("app.morphe.extension.shared.utils.Utils").getMethod("getActivity").invoke(null);
      if (act==null || !flag(act,KEY_CHANNEL,true)) return;
      long now=android.os.SystemClock.uptimeMillis(); if (now-lastChannel<1200) return; lastChannel=now;
      final String id=browseId;
      new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
        try { if (!act.isFinishing()) act.onBackPressed(); } catch (Throwable t){ Log.w(TAG,"back",t); }
        ChannelActivity.open(act, id); }, 350);
    } catch (Throwable t){ Log.w(TAG,"onBrowse",t); }
  }

  // ---------------------------------------------------------------- channel / library tab strips: small dot instead of the underline
  static volatile boolean tabsDot;
  /** Called from DefaultTabsBar.drawChild (smali hook) instead of drawing the underline. true = handled. */
  public static boolean tabDot(Canvas c, RectF r, Paint p){
    if (!tabsDot || c==null || r==null || p==null) return false;
    try { float d=Resources.getSystem().getDisplayMetrics().density; c.drawCircle(r.centerX(), r.bottom-3.5f*d, 2.4f*d, p); } catch (Throwable t){ return false; }
    return true;
  }
  /** Removes the grey line under YouTube's tab strips (DefaultTabsBar's divider paint "o", and the separator view). */
  static java.lang.reflect.Field divField;
  static void tabStrips(Activity a, View root){
    int sep=id(a,"tabs_bar_bottom_separator");
    ArrayList<View> out=new ArrayList<>(); collect(root,out,0);
    for (View v: out){
      if (v.getId()==sep && sep!=0){ if (v.getVisibility()!=View.INVISIBLE) v.setVisibility(View.INVISIBLE); continue; }
      try { if (divField==null){ divField=v.getClass().getDeclaredField("o"); divField.setAccessible(true); } Object o=divField.get(v);
        if (o instanceof Paint && ((Paint)o).getAlpha()!=0){ ((Paint)o).setAlpha(0); v.invalidate(); } } catch (Throwable ignored){}
    }
  }
  static void collect(View v, ArrayList<View> out, int depth){
    if (depth>45 || v.getVisibility()==View.GONE) return;
    String n=v.getClass().getName(); if (n.endsWith(".DefaultTabsBar") || (v.getId()>0 && v.getId()==id(v.getContext(),"tabs_bar_bottom_separator"))) out.add(v);
    if (v instanceof ViewGroup){ ViewGroup g=(ViewGroup)v; for (int i=0;i<g.getChildCount();i++) collect(g.getChildAt(i),out,depth+1); }
  }

  // ---------------------------------------------------------------- top bar: round dark buttons (back, search, cast, bell, more)
  static final WeakHashMap<View,Boolean> roundDone=new WeakHashMap<>();
  static void topButtons(Activity a, View root){
    int max=dp(a,60), top=dp(a,140); ArrayList<View> out=new ArrayList<>(); buttons(root,out,0,max);
    int[] loc=new int[2];
    for (View v: out){ if (roundDone.containsKey(v)) continue; v.getLocationOnScreen(loc); if (loc[1]>top) continue;
      roundDone.put(v,true);
      GradientDrawable o=new GradientDrawable(); o.setShape(GradientDrawable.OVAL); o.setColor(BAR);
      int in=Math.max(0,(Math.min(v.getWidth(),v.getHeight())-dp(a,38))/2);
      Drawable old=v.getBackground();
      Drawable circle=new android.graphics.drawable.InsetDrawable(o,in);
      v.setBackground(old==null? circle: new android.graphics.drawable.LayerDrawable(new Drawable[]{circle,old}));
    }
  }
  static void buttons(View v, ArrayList<View> out, int depth, int max){
    if (depth>30 || v.getVisibility()!=View.VISIBLE) return;
    if ((v instanceof android.widget.ImageView) && v.isClickable() && v.getWidth()>0 && Math.abs(v.getWidth()-v.getHeight())<=v.getHeight()/5 && v.getWidth()<=max) out.add(v);
    if (v instanceof ViewGroup){ ViewGroup g=(ViewGroup)v; for (int i=0;i<g.getChildCount();i++) buttons(g.getChildAt(i),out,depth+1,max); }
  }
  static View toolbar(View v, int depth){
    if (depth>20 || v.getVisibility()!=View.VISIBLE) return null;
    if (v.getClass().getName().endsWith("Toolbar")) return v;
    if (v instanceof ViewGroup){ ViewGroup g=(ViewGroup)v; for (int i=0;i<g.getChildCount();i++){ View r=toolbar(g.getChildAt(i),depth+1); if (r!=null) return r; } }
    return null;
  }

  // ---------------------------------------------------------------- rounded glass cards in the feeds
  static boolean isList(View v){ for (Class<?> k=v.getClass(); k!=null && k!=View.class; k=k.getSuperclass()) if (k.getName().endsWith("RecyclerView")) return true; return false; }
  static boolean skip(View v){ int i=v.getId(); if (i==View.NO_ID || i<=0) return false;
    try { String n=v.getResources().getResourceEntryName(i); return n.contains("engagement") || n.contains("player") || n.contains("reel") || n.contains("comment") || n.contains("chip"); } catch (Resources.NotFoundException e){ return false; } }
  static void findLists(View v, ArrayList<ViewGroup> out, int depth){
    if (depth>40 || v.getVisibility()!=View.VISIBLE || skip(v)) return;
    if (isList(v)) { out.add((ViewGroup)v); }
    if (v instanceof ViewGroup){ ViewGroup g=(ViewGroup)v; for (int i=0;i<g.getChildCount();i++) findLists(g.getChildAt(i),out,depth+1); }
  }

  /** Insets the full-bleed thumbnail by 14 dp and rounds it (18 dp) by painting the page black around it; the title row
   *  under it is untouched. Drawn as the item's foreground: no layout change, nothing re-measured. */
  static final class Inset extends Drawable {
    final float ix, r; final Paint black=new Paint(Paint.ANTI_ALIAS_FLAG); final android.graphics.Path p=new android.graphics.Path(); final RectF in=new RectF(); float lw=-1;
    Inset(float ix, float r){ this.ix=ix; this.r=r; black.setColor(Color.BLACK); }
    public void draw(Canvas c){ android.graphics.Rect b=getBounds(); float w=b.width(), th=w*9f/16f; if (w<=0) return;
      if (w!=lw){ lw=w; p.reset(); p.setFillType(android.graphics.Path.FillType.EVEN_ODD); p.addRect(0,0,w,th,android.graphics.Path.Direction.CW);
        in.set(ix,0,w-ix,th); p.addRoundRect(in,r,r,android.graphics.Path.Direction.CW); }
      c.drawPath(p,black); }
    public void setAlpha(int x){} public void setColorFilter(ColorFilter f){} public int getOpacity(){ return PixelFormat.TRANSLUCENT; }
  }
  static void card(Context c, View v){ cards.put(v,new Object[]{ v.getForeground() }); v.setForeground(new Inset(dp(c,14),dp(c,18))); }
  static void uncard(View v){ Object[] o=cards.remove(v); if (o==null) return; v.setForeground((Drawable)o[0]); }

  /** The inline (autoplay) player in feeds gets the same rounded corners as the thumbnails. */
  static void inlinePlayer(Activity a, View root){
    int id=id(a,"inline_player_container"); final View ip= id!=0? root.findViewById(id): null; if (!(ip instanceof ViewGroup) || roundDone.containsKey(ip)) return;
    roundDone.put(ip,true); final float r=dp(a,18);
    ip.setOutlineProvider(new ViewOutlineProvider(){ public void getOutline(View x, Outline o){ ViewGroup g=(ViewGroup)x; View k=null;
      for (int i=0;i<g.getChildCount();i++){ View ch=g.getChildAt(i); if (ch.getVisibility()==View.VISIBLE && ch.getWidth()>0 && ch.getWidth()<x.getWidth()+2){ k=ch; break; } }
      if (k==null){ o.setRect(0,0,x.getWidth(),x.getHeight()); return; }
      int l=(int)(k.getLeft()+k.getTranslationX()), t=(int)(k.getTop()+k.getTranslationY()), in=Math.round(14*x.getResources().getDisplayMetrics().density);
      if (k.getWidth()>=x.getWidth()*0.9f) o.setRoundRect(l+in,t,l+k.getWidth()-in,t+k.getHeight(),r); else o.setRoundRect(l,t,l+k.getWidth(),t+k.getHeight(),r); } });
    ip.setClipToOutline(true);
  }


}
