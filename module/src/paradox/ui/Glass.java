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
import java.util.ArrayList;
import java.util.WeakHashMap;

/** v10.23 "Glass" design: AMOLED black, a floating glass pill navigation bar (icons only, dot under the active tab) and soft
 *  rounded glass cards for the videos in every feed (Home, Subscriptions, You/Library, channel pages, search).
 *  Everything is done on views YouTube already made: nothing is re-laid out by us, so YouTube keeps working if a view is
 *  missing. Settings -> YouTube Ultra -> Design turns each part off. Never throws. */
public final class Glass {
  static final String TAG="YTUltraGlass", PREFS="revanced";
  public static final String KEY_ON="ytultra_glass_ui", KEY_CARDS="ytultra_glass_cards", KEY_MIGRATED="ytultra_glass_amoled_v1";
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
      hooked.put(a,true);
      try { w.setNavigationBarColor(Color.BLACK); w.setStatusBarColor(Color.BLACK); } catch (Throwable ignored){}
      tabsDot=true;
      final boolean doCards=flag(a,KEY_CARDS,true);
      final ArrayList<ViewGroup> lists=new ArrayList<>();
      final long[] lastScan={0};
      decor.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener(){ public boolean onPreDraw(){
        try {
          long now=android.os.SystemClock.uptimeMillis();
          if (now-lastScan[0]>400){ lastScan[0]=now;
            View pivot=decor.findViewById(pivotId); if (pivot!=null) nav(a,pivot,barId);
            View pane= paneId!=0? decor.findViewById(paneId): null;
            if (pane!=null){ tabStrips(a,pane); View tb=toolbar(decor,0); if (tb!=null) topButtons(a,tb); }
            if (doCards){ lists.clear(); if (pane!=null) findLists(pane,lists,0); } }
          if (doCards) for (int i=0;i<lists.size();i++) styleList(a,lists.get(i));
        } catch (Throwable t){ Log.w(TAG,"frame",t); }
        return true; } });
    } catch (Throwable t){ Log.w(TAG,"hook",t); }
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
    if (tabs!=null) for (int i=0;i<tabs.getChildCount();i++) tab(a,tabs,tabs.getChildAt(i),i);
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

  /** Thin line icon (24-unit grid) centred in the tab, with the current-tab dot under it. */
  static final class Icon extends Drawable {
    static final int HOME=0, BOLT=1, PLUS=2, SCREEN=3, PERSON=4, BELL=5;
    final ViewGroup row; final View host; int kind; final float dp;
    final Paint line=new Paint(Paint.ANTI_ALIAS_FLAG), dot=new Paint(Paint.ANTI_ALIAS_FLAG); final android.graphics.Path p=new android.graphics.Path();
    Icon(ViewGroup row, View host, int kind, float dp){ this.row=row; this.host=host; this.kind=kind; this.dp=dp;
      line.setStyle(Paint.Style.STROKE); line.setStrokeCap(Paint.Cap.ROUND); line.setStrokeJoin(Paint.Join.ROUND); dot.setColor(ICON_ON); }
    public void draw(Canvas c){
      android.graphics.Rect b=getBounds(); if (b.width()<=0) return; boolean on=active(row,host);
      float size=23*dp, s=size/24f, x0=b.exactCenterX()-size/2, y0=b.exactCenterY()-size/2;
      line.setColor(on? ICON_ON: ICON_OFF); line.setStrokeWidth(1.6f*dp);
      c.save(); c.translate(x0,y0); c.scale(s,s); line.setStrokeWidth(1.45f*dp/s); path(c); c.restore();
      if (on) c.drawCircle(b.exactCenterX(), b.exactCenterY()+size/2+6f*dp, 2.4f*dp, dot);
    }
    void path(Canvas c){ p.reset();
      switch (kind){
        case HOME: p.moveTo(4,10.6f); p.lineTo(12,4); p.lineTo(20,10.6f); p.lineTo(20,19); p.quadTo(20,20,19,20); p.lineTo(14.5f,20); p.lineTo(14.5f,14.5f);
          p.quadTo(14.5f,13.5f,13.5f,13.5f); p.lineTo(10.5f,13.5f); p.quadTo(9.5f,13.5f,9.5f,14.5f); p.lineTo(9.5f,20); p.lineTo(5,20); p.quadTo(4,20,4,19); p.close(); c.drawPath(p,line); break;
        case BOLT: p.moveTo(14.2f,2.6f); p.lineTo(5.6f,13.4f); p.lineTo(11.8f,13.4f); p.lineTo(9.6f,21.4f); p.lineTo(18.6f,10.4f); p.lineTo(12.4f,10.4f); p.close(); c.drawPath(p,line); break;
        case PLUS: c.drawLine(12,4.5f,12,19.5f,line); c.drawLine(4.5f,12,19.5f,12,line); break;
        case SCREEN: c.drawRoundRect(new RectF(3,4.5f,21,16.5f),2.2f,2.2f,line); c.drawLine(9,20,15,20,line);
          p.moveTo(10.3f,7.8f); p.lineTo(14.6f,10.5f); p.lineTo(10.3f,13.2f); p.close(); c.drawPath(p,line); break;
        case BELL: p.moveTo(6,16.5f); p.lineTo(6,11); p.cubicTo(6,7.5f,8.7f,5,12,5); p.cubicTo(15.3f,5,18,7.5f,18,11); p.lineTo(18,16.5f); p.lineTo(19.5f,18); p.lineTo(4.5f,18); p.close();
          c.drawPath(p,line); c.drawLine(12,3.3f,12,5,line); c.drawArc(new RectF(10,19,14,22),0,180,false,line); break;
        default: c.drawCircle(12,8.3f,4.3f,line); p.moveTo(3.4f,20.6f); p.cubicTo(4.8f,16.7f,8.1f,14.6f,12,14.6f); p.cubicTo(15.9f,14.6f,19.2f,16.7f,20.6f,20.6f); c.drawPath(p,line);
      } }
    public void setAlpha(int x){} public void setColorFilter(ColorFilter f){} public int getOpacity(){ return PixelFormat.TRANSLUCENT; }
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
  static void tabStrips(Activity a, View root){
    int sep=id(a,"tabs_bar_bottom_separator");
    ArrayList<View> out=new ArrayList<>(); collect(root,out,0);
    for (View v: out){
      if (v.getId()==sep && sep!=0){ if (v.getVisibility()!=View.INVISIBLE) v.setVisibility(View.INVISIBLE); continue; }
      try { java.lang.reflect.Field f=v.getClass().getDeclaredField("o"); f.setAccessible(true); Object o=f.get(v);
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

  static void styleList(Context c, ViewGroup rv){
    int W=rv.getWidth(); if (W<=0 || !rv.isShown()) return;
    for (int i=0;i<rv.getChildCount();i++){ View ch=rv.getChildAt(i); int w=ch.getWidth(), h=ch.getHeight();
      boolean want= w>=W*0.97f && h>=w*0.72f && h<=w*1.0f; // a full-width video: 16:9 thumbnail on top, title row under it
      boolean has=cards.containsKey(ch);
      if (want && !has) card(c,ch); else if (!want && has) uncard(ch); }
  }

  /** Insets the full-bleed thumbnail by 14 dp and rounds its corners (16 dp) by painting the page black around it. */
  static final class Inset extends Drawable {
    final float ix, r; final Paint black=new Paint(Paint.ANTI_ALIAS_FLAG); final android.graphics.Path p=new android.graphics.Path();
    Inset(float ix, float r){ this.ix=ix; this.r=r; black.setColor(Color.BLACK); }
    public void draw(Canvas c){ android.graphics.Rect b=getBounds(); float w=b.width(), th=w*9f/16f; if (w<=0) return;
      p.reset(); p.setFillType(android.graphics.Path.FillType.EVEN_ODD);
      p.addRect(0,0,w,th,android.graphics.Path.Direction.CW); p.addRoundRect(new RectF(ix,0,w-ix,th),r,r,android.graphics.Path.Direction.CW);
      c.drawPath(p,black); }
    public void setAlpha(int x){} public void setColorFilter(ColorFilter f){} public int getOpacity(){ return PixelFormat.TRANSLUCENT; }
  }
  static void card(Context c, View v){
    cards.put(v,new Object[]{ v.getForeground() });
    v.setForeground(new Inset(dp(c,14),dp(c,16)));
  }
  static void uncard(View v){ Object[] o=cards.remove(v); if (o==null) return; v.setForeground((Drawable)o[0]); }
}
