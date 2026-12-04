package paradox.dl;
import android.app.Activity; import android.app.Application; import android.content.Context; import android.graphics.*; import android.graphics.drawable.*;
import android.os.*; import android.util.Log; import android.view.*; import android.widget.FrameLayout;
/** v10.22: every time YouTube Ultra is opened (cold start, or back from another app) a round refresh button appears at the bottom right,
 *  above the navigation bar, for 8 seconds. Tapping it reloads the app's screen (the feed is fetched again), which clears a stuck
 *  "There was a problem with the server" page. Switch: Settings -> YouTube Ultra key "ytultra_refresh_button" (on by default). Never throws. */
public final class RefreshButton {
  static final String TAG="YouTubeUltra", KEY="ytultra_refresh_button"; static final long SHOW_MS=8000;
  static int started; static boolean registered; static final Handler h=new Handler(Looper.getMainLooper());

  /** Called once per start from Ultra.init with YouTube's main activity. */
  static void install(final Activity main){ try {
      if (registered || main==null) return; registered=true; started=1; show(main);
      main.getApplication().registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks(){
        public void onActivityStarted(Activity a){ if (started++==0 && main.getClass().isInstance(a)) show(a); }   // the app came back to the front
        public void onActivityStopped(Activity a){ if (started>0) started--; }
        public void onActivityCreated(Activity a, Bundle b){} public void onActivityResumed(Activity a){} public void onActivityPaused(Activity a){}
        public void onActivitySaveInstanceState(Activity a, Bundle b){} public void onActivityDestroyed(Activity a){} });
    } catch (Throwable t){ Log.w(TAG,"refresh button",t); } }

  /** Never touches the window during onCreate: calling findViewById there creates the window's views early, and YouTube's own
   *  requestWindowFeature() afterwards then crashes the app ("requestFeature() must be called before adding content"). So wait until
   *  the activity is resumed and its views exist (peekDecorView, which never creates them). */
  static void show(final Activity a){ later(a, 0); }
  static void later(final Activity a, final int tries){ h.postDelayed(() -> { try {
      if (a.isFinishing() || (Build.VERSION.SDK_INT>=17 && a.isDestroyed())) return;
      View decor=a.getWindow()==null? null: a.getWindow().peekDecorView();
      if (decor==null || !decor.isAttachedToWindow()) { if (tries<10) later(a, tries+1); return; }
      showNow(a); } catch (Throwable t){ Log.w(TAG,"refresh button",t); } }, tries==0? 1200: 500); }
  static void showNow(final Activity a){ try {
      if (!Ultra.flag(a, KEY, true) || a.isFinishing()) return;
      final ViewGroup root=a.getWindow().peekDecorView().findViewById(android.R.id.content); if (root==null) return;
      View old=root.findViewWithTag(KEY); if (old!=null) root.removeView(old);
      final Context c=a; Ui.Pal P=Ui.pal(c); int size=Ui.dp(c,48);
      FrameLayout b=new FrameLayout(c); b.setTag(KEY); b.setContentDescription("Refresh"); b.setClickable(true); b.setElevation(Ui.dp(c,6));
      GradientDrawable bg=new GradientDrawable(); bg.setShape(GradientDrawable.OVAL); bg.setColor(P.dark? 0xFF272727: 0xFFFFFFFF); bg.setStroke(Math.max(1,Ui.dp(c,1)/2), P.dark? 0x33FFFFFF: 0x1F000000);
      b.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(P.ripple), bg, null));
      android.widget.ImageView iv=new android.widget.ImageView(c); iv.setImageDrawable(new Arrow(P.text)); b.addView(iv, new FrameLayout.LayoutParams(Ui.dp(c,24), Ui.dp(c,24), Gravity.CENTER));
      FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(size, size, Gravity.BOTTOM|Gravity.END); lp.setMargins(0,0,Ui.dp(c,16),Ui.dp(c,96));   // above YouTube's bottom bar
      b.setAlpha(0f); b.setScaleX(0.8f); b.setScaleY(0.8f); root.addView(b, lp);
      b.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(180).start();
      final View fb=b;
      b.setOnClickListener(v -> { try { v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); root.removeView(fb); Log.i(TAG,"refresh"); a.recreate(); } catch (Throwable t){ Log.w(TAG,"refresh",t); } });
      h.postDelayed(() -> { try { if (fb.getParent()!=null) fb.animate().alpha(0f).setDuration(250).withEndAction(() -> { try { root.removeView(fb); } catch (Throwable t){} }).start(); } catch (Throwable t){} }, SHOW_MS);
    } catch (Throwable t){ Log.w(TAG,"refresh button",t); } }

  /** Material-style circular "refresh" arrow, 24-unit grid, drawn in the theme's text colour. */
  static final class Arrow extends Drawable { final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG); final Path path=new Path();
    Arrow(int color){ p.setColor(color); }
    @Override public void draw(Canvas c){ try { draw0(c); } catch (Throwable t){} }
    void draw0(Canvas c){ Rect b=getBounds(); float s=Math.min(b.width(),b.height())/24f; c.save(); c.translate(b.left, b.top); c.scale(s,s);
      // Material "refresh" glyph (Apache-2.0), as absolute path commands
      p.setStyle(Paint.Style.FILL); path.reset(); path.moveTo(17.65f,6.35f); path.cubicTo(16.2f,4.9f,14.21f,4f,12f,4f); path.cubicTo(7.58f,4f,4.01f,7.58f,4.01f,12f);
      path.cubicTo(4.01f,16.42f,7.58f,20f,12f,20f); path.cubicTo(15.73f,20f,18.84f,17.45f,19.73f,14f); path.lineTo(17.65f,14f); path.cubicTo(16.83f,16.33f,14.61f,18f,12f,18f);
      path.cubicTo(8.69f,18f,6f,15.31f,6f,12f); path.cubicTo(6f,8.69f,8.69f,6f,12f,6f); path.cubicTo(13.66f,6f,15.14f,6.69f,16.22f,7.78f); path.lineTo(13f,11f); path.lineTo(20f,11f); path.lineTo(20f,4f); path.close();
      c.drawPath(path,p); c.restore(); }
    @Override public void setAlpha(int a){ p.setAlpha(a); } @Override public void setColorFilter(ColorFilter f){ p.setColorFilter(f); } @Override public int getOpacity(){ return PixelFormat.TRANSLUCENT; } }
}
