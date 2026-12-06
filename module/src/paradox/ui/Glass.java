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
      if (isDark(a)) { try { w.setNavigationBarColor(Color.BLACK); w.setStatusBarColor(Color.BLACK); } catch (Throwable ignored){} }
      final boolean doCards=flag(a,KEY_CARDS,true);
      final ArrayList<ViewGroup> lists=new ArrayList<>();
      final long[] lastScan={0};
      decor.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener(){ public boolean onPreDraw(){
        try {
          long now=android.os.SystemClock.uptimeMillis();
          if (now-lastScan[0]>400){ lastScan[0]=now;
            View pivot=decor.findViewById(pivotId); if (pivot!=null) nav(a,pivot,barId);
            if (doCards && isDark(a)){ lists.clear(); View pane= paneId!=0? decor.findViewById(paneId): null; if (pane!=null) findLists(pane,lists,0); } }
          if (doCards) for (int i=0;i<lists.size();i++) styleList(a,lists.get(i));
        } catch (Throwable t){ Log.w(TAG,"frame",t); }
        return true; } });
    } catch (Throwable t){ Log.w(TAG,"hook",t); }
  }

  static boolean isDark(Context c){ try { return (c.getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK)==android.content.res.Configuration.UI_MODE_NIGHT_YES; } catch (Throwable t){ return true; } }

  // ---------------------------------------------------------------- floating glass pill navigation bar
  static void nav(Activity a, View pivot, int barId){
    if (!(pivot.getLayoutParams() instanceof ViewGroup.MarginLayoutParams)) return;
    boolean dark=isDark(a);
    ViewGroup tabs=tabRow(pivot);
    if (!navDone.containsKey(pivot)){
      navDone.put(pivot,true);
      int screenW=a.getResources().getDisplayMetrics().widthPixels;
      ViewGroup.MarginLayoutParams lp=(ViewGroup.MarginLayoutParams)pivot.getLayoutParams();
      lp.width=Math.min(screenW-dp(a,56), dp(a,330)); lp.height=dp(a,54);
      lp.bottomMargin=dp(a,12); lp.topMargin=dp(a,6);
      if (lp instanceof FrameLayout.LayoutParams) ((FrameLayout.LayoutParams)lp).gravity=Gravity.CENTER_HORIZONTAL|Gravity.BOTTOM;
      pivot.setLayoutParams(lp);
      pivot.setElevation(dp(a,10));
      pivot.setOutlineProvider(new ViewOutlineProvider(){ public void getOutline(View v, Outline o){ o.setRoundRect(0,0,v.getWidth(),v.getHeight(),v.getHeight()/2f); } });
      pivot.setClipToOutline(true);
      if (pivot instanceof android.widget.HorizontalScrollView){ ((android.widget.HorizontalScrollView)pivot).setFillViewport(true); pivot.setHorizontalScrollBarEnabled(false); pivot.setOverScrollMode(View.OVER_SCROLL_NEVER); }
    }
    Drawable bg=pivot.getBackground(); if (!(bg instanceof GlassPill)) pivot.setBackground(new GlassPill(a,dark)); // YouTube resets it on theme changes
    View bar= barId!=0? ((View)pivot.getParent()): null;
    if (bar!=null && bar.getId()==barId && bar.getBackground()!=null) bar.setBackground(null); // the pill floats: feeds end above it, Shorts play behind it
    if (tabs!=null) for (int i=0;i<tabs.getChildCount();i++) tab(a,tabs,tabs.getChildAt(i),i,dark);
  }

  /** The LinearLayout with one child per tab (PivotBar is a HorizontalScrollView around it). */
  static ViewGroup tabRow(View pivot){
    if (!(pivot instanceof ViewGroup)) return null; ViewGroup g=(ViewGroup)pivot;
    for (int d=0; d<3 && g!=null; d++){ if (g.getChildCount()>=3) return g; if (g.getChildCount()==1 && g.getChildAt(0) instanceof ViewGroup) g=(ViewGroup)g.getChildAt(0); else return null; }
    return null;
  }

  static final WeakHashMap<ViewGroup,Integer> tapped=new WeakHashMap<>();
  static final WeakHashMap<View,Boolean> tabDone=new WeakHashMap<>();

  static void tab(Activity a, final ViewGroup row, View t, final int index, boolean dark){
    int textId=id(a,"text");
    View text= textId!=0? t.findViewById(textId): null;
    if (text!=null && text.getVisibility()!=View.GONE) text.setVisibility(View.GONE); // icons only, as in the design
    if (tabDone.containsKey(t)) return; tabDone.put(t,true);
    t.setOnTouchListener((v,e) -> { if (e.getActionMasked()==MotionEvent.ACTION_UP && !(row.getChildCount()==5 && indexOf(row,v)==2)){ tapped.put(row,indexOf(row,v)); row.invalidate(); for (int i=0;i<row.getChildCount();i++) row.getChildAt(i).invalidate(); } return false; });
    final Dot d=new Dot(row,t,dp(a,2.2f),dp(a,8),dark? Color.WHITE: Color.BLACK);
    t.getOverlay().add(d); d.setBounds(0,0,t.getWidth(),t.getHeight());
    t.addOnLayoutChangeListener((v,l,tp,r,b,ol,ot,or,ob) -> d.setBounds(0,0,r-l,b-tp));
  }
  /** Small dot under the icon of the current tab. */
  static final class Dot extends Drawable {
    final ViewGroup row; final View host; final float r, y; final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    Dot(ViewGroup row, View host, float r, float y, int color){ this.row=row; this.host=host; this.r=r; this.y=y; p.setColor(color); }
    public void draw(Canvas c){ if (!active(row,host)) return; android.graphics.Rect b=getBounds(); c.drawCircle(b.exactCenterX(), b.bottom-y, r, p); }
    public void setAlpha(int x){} public void setColorFilter(ColorFilter f){} public int getOpacity(){ return PixelFormat.TRANSLUCENT; }
  }

  static int indexOf(ViewGroup row, View v){ for (int i=0;i<row.getChildCount();i++) if (row.getChildAt(i)==v) return i; return 0; }
  /** The selected tab: YouTube's own selected state when it sets one, else the last tab tapped (Home at start). */
  static boolean active(ViewGroup row, View t){
    boolean any=false; for (int i=0;i<row.getChildCount();i++){ View c=row.getChildAt(i); if (c.isSelected() || c.isActivated()){ any=true; if (c==t) return true; } }
    if (any) return false;
    Integer i=tapped.get(row); int sel= i==null? 0: i;
    if (row.getChildCount()==5 && sel==2) return false; // the Create (+) tab opens a screen, it is never the current tab
    return indexOf(row,t)==sel;
  }

  /** Soft frosted-glass pill: dark translucent fill, a light top sheen and a hairline border. */
  static final class GlassPill extends Drawable {
    final Paint fill=new Paint(Paint.ANTI_ALIAS_FLAG), sheen=new Paint(Paint.ANTI_ALIAS_FLAG), line=new Paint(Paint.ANTI_ALIAS_FLAG); final boolean dark; final float stroke;
    GlassPill(Context c, boolean dark){ this.dark=dark; stroke=Math.max(1f, c.getResources().getDisplayMetrics().density*0.8f);
      line.setStyle(Paint.Style.STROKE); line.setStrokeWidth(stroke); line.setColor(dark? 0x2EFFFFFF: 0x1F000000); }
    protected void onBoundsChange(android.graphics.Rect b){
      fill.setShader(new LinearGradient(0,b.top,0,b.bottom, dark? 0xF2262629: 0xF7FFFFFF, dark? 0xF2141416: 0xF7F2F2F4, Shader.TileMode.CLAMP));
      sheen.setShader(new LinearGradient(0,b.top,0,b.top+b.height()*0.55f, dark? 0x1AFFFFFF: 0x66FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)); }
    public void draw(Canvas c){ RectF r=new RectF(getBounds()); float rad=r.height()/2f; c.drawRoundRect(r,rad,rad,fill); c.drawRoundRect(r,rad,rad,sheen);
      r.inset(stroke/2,stroke/2); c.drawRoundRect(r,rad,rad,line); }
    public void setAlpha(int x){} public void setColorFilter(ColorFilter f){} public int getOpacity(){ return PixelFormat.TRANSLUCENT; }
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
      boolean want= w>=W*0.92f && h>=w*0.62f && h<=w*1.35f; // a full-width video (16:9 thumbnail + title row) or a Shorts shelf
      boolean has=cards.containsKey(ch);
      if (want && !has) card(c,ch); else if (!want && has) uncard(ch); }
  }

  static void card(Context c, View v){
    final int ix=dp(c,10), iy=dp(c,6); final float r=dp(c,22);
    cards.put(v,new Object[]{ v.getForeground(), v.getBackground(), v.getOutlineProvider(), v.getClipToOutline() });
    v.setOutlineProvider(new ViewOutlineProvider(){ public void getOutline(View x, Outline o){ o.setRoundRect(ix,iy,x.getWidth()-ix,x.getHeight()-iy,r); } });
    v.setClipToOutline(true);
    if (v.getBackground()==null){ GradientDrawable g=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xFF101013,0xFF08080A}); g.setCornerRadius(r);
      v.setBackground(new android.graphics.drawable.InsetDrawable(g,ix,iy,ix,iy)); }
    GradientDrawable s=new GradientDrawable(); s.setCornerRadius(r); s.setColor(Color.TRANSPARENT); s.setStroke(Math.max(1,dp(c,0.8f)),0x24FFFFFF);
    v.setForeground(new android.graphics.drawable.InsetDrawable(s,ix,iy,ix,iy));
  }
  static void uncard(View v){ Object[] o=cards.remove(v); if (o==null) return;
    v.setForeground((Drawable)o[0]); v.setBackground((Drawable)o[1]); v.setOutlineProvider((ViewOutlineProvider)o[2]); v.setClipToOutline((Boolean)o[3]); }
}
