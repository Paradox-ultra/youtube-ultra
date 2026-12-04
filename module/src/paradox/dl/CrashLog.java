package paradox.dl;
import android.app.Activity; import android.content.*; import android.os.*; import android.util.Log; import java.io.*;
/** v10.22: if the app crashes, the reason is kept (app files + Download/YouTube Ultra crash.txt). On the next start it is copied to the
 *  clipboard with a toast, so it can be pasted to the developer. Only Java crashes can be caught; nothing is sent anywhere. */
public final class CrashLog {
  static final String TAG="YouTubeUltra", FILE="ytultra_crash.txt"; static boolean installed;
  public static synchronized void install(final Activity a){ try {
      if (installed || a==null) return; installed=true; final Context app=a.getApplicationContext();
      report(a);
      final Thread.UncaughtExceptionHandler prev=Thread.getDefaultUncaughtExceptionHandler();
      Thread.setDefaultUncaughtExceptionHandler((t, e) -> { try { save(app, t, e); } catch (Throwable x){} if (prev!=null) prev.uncaughtException(t, e); });
    } catch (Throwable t){ Log.w(TAG,"crash log",t); } }
  static void save(Context c, Thread t, Throwable e) throws IOException {
    StringWriter sw=new StringWriter(); PrintWriter pw=new PrintWriter(sw);
    pw.println("YouTube Ultra crash, "+new java.util.Date()+" | Android "+Build.VERSION.RELEASE+" (API "+Build.VERSION.SDK_INT+") | "+Build.MANUFACTURER+" "+Build.MODEL+" | thread "+t.getName());
    e.printStackTrace(pw); pw.flush();
    FileOutputStream o=new FileOutputStream(new File(c.getFilesDir(), FILE)); try { o.write(sw.toString().getBytes("UTF-8")); } finally { o.close(); } }
  static void report(final Activity a){ try {
      File f=new File(a.getFilesDir(), FILE); if (!f.exists()) return;
      byte[] b=new byte[(int)Math.min(f.length(), 200_000)]; FileInputStream in=new FileInputStream(f); try { int n=0; while (n<b.length) { int r=in.read(b,n,b.length-n); if (r<0) break; n+=r; } } finally { in.close(); }
      final String text=new String(b,"UTF-8"); f.delete();
      new Handler(Looper.getMainLooper()).postDelayed(() -> { try {
          ((ClipboardManager)a.getSystemService(Context.CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("YouTube Ultra crash", text));
          android.widget.Toast.makeText(a.getApplicationContext(), "YouTube Ultra crashed last time. The details are copied: paste them to the developer.", android.widget.Toast.LENGTH_LONG).show();
        } catch (Throwable t){ Log.w(TAG,"crash report",t); } }, 1500);
      if (Build.VERSION.SDK_INT>=29) { try { ContentValues cv=new ContentValues(); cv.put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, "YouTube Ultra crash.txt"); cv.put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "text/plain");
          cv.put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS+"/YouTube Ultra");
          android.net.Uri u=a.getContentResolver().insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
          if (u!=null) { OutputStream o=a.getContentResolver().openOutputStream(u); try { o.write(b); } finally { o.close(); } } } catch (Throwable t){ Log.w(TAG,"crash file",t); } }
    } catch (Throwable t){ Log.w(TAG,"crash report",t); } }
}
