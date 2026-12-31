package paradox.dl;
import android.app.Activity; import android.app.Application; import android.os.*; import android.util.Log;
/** v10.22: the feed is fresh every time YouTube Ultra is opened. A cold start loads it fresh anyway; when the app comes back to the
 *  front after at least {@link #AWAY_MS} in the background, the main screen is reloaded (the feed is fetched again) - but only when nothing
 *  is playing (no video, no miniplayer, not in Shorts), so background play and a paused video are never interrupted.
 *  Switch: key "ytultra_auto_refresh" (on by default). Never throws. */
public final class AutoRefresh {
  static final String TAG="YouTubeUltra", KEY="ytultra_auto_refresh"; static final long AWAY_MS=60000;
  static int started; static long leftAt; static boolean registered; static final Handler h=new Handler(Looper.getMainLooper());
  static void install(final Activity main){ try {
      if (registered || main==null) return; registered=true; started=1;
      final Class<?> mainClass=main.getClass();
      main.getApplication().registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks(){
        public void onActivityStarted(Activity a){ boolean back= started++==0; if (back && mainClass.isInstance(a) && leftAt>0 && SystemClock.elapsedRealtime()-leftAt>=AWAY_MS) later(a); }
        public void onActivityStopped(Activity a){ if (started>0 && --started==0) leftAt=SystemClock.elapsedRealtime(); }
        public void onActivityCreated(Activity a, Bundle b){} public void onActivityResumed(Activity a){} public void onActivityPaused(Activity a){}
        public void onActivitySaveInstanceState(Activity a, Bundle b){} public void onActivityDestroyed(Activity a){} });
    } catch (Throwable t){ Log.w(TAG,"auto refresh",t); } }
  /** After the screen is back (never during the window's setup), and only if still in front and idle. */
  static void later(final Activity a){ h.postDelayed(() -> { try {
      if (a.isFinishing() || a.isDestroyed() || started==0 || !Ultra.flag(a, KEY, true)) return;
      if (a.getWindow()==null || a.getWindow().peekDecorView()==null) return;
      if (Probe.shortsOpen() || !playerIdle()) { Log.i(TAG,"auto refresh skipped: something is playing"); return; }
      Log.i(TAG,"auto refresh"); a.recreate();
    } catch (Throwable t){ Log.w(TAG,"auto refresh",t); } }, 400); }
  /** PlayerType NONE / HIDDEN = no video and no miniplayer. Unknown = not idle (no refresh). */
  static boolean playerIdle(){ try { Class<?> k=Class.forName("app.morphe.extension.youtube.shared.PlayerType"); Object cur=null;
      try { cur=k.getMethod("getCurrent").invoke(null); } catch (NoSuchMethodException e){ Object comp=k.getField("Companion").get(null); cur=comp.getClass().getMethod("getCurrent").invoke(comp); }
      if (cur==null) return false; String n=((Enum<?>)cur).name(); return n.equals("NONE") || n.equals("HIDDEN");
    } catch (Throwable t){ return false; } }
}
