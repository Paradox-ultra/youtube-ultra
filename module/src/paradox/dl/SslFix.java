package paradox.dl;

import android.util.Log;
import java.security.Provider;
import java.security.Security;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;

/**
 * Crash fix (v10.24): YouTube's SSL socket factory (uve) asks for a "TLS" context and throws
 * "Unable to find a default SSL provider" when the context it gets back hands out uve itself.
 * That happens on some phones (seen on a Samsung A13, Android 14, with microG) and killed the
 * app from a Firebase background thread. uve.a() now calls {@link #fallback()} first and uses
 * the platform's own TLS implementation when there is one.
 */
public final class SslFix {
  private static final String TAG = "ParadoxSsl";
  private static final String YT_FACTORY = "uve";

  private SslFix() {}

  /** A working platform SSLSocketFactory that is not YouTube's wrapper, or null. */
  public static SSLSocketFactory fallback() {
    for (String name : new String[] {"AndroidOpenSSL", "Conscrypt"}) {
      SSLSocketFactory f = from(Security.getProvider(name));
      if (f != null) return f;
    }
    try {
      for (Provider p : Security.getProviders()) {
        SSLSocketFactory f = from(p);
        if (f != null) return f;
      }
    } catch (Throwable ignored) {}
    return null;
  }

  private static SSLSocketFactory from(Provider p) {
    if (p == null) return null;
    try {
      SSLContext ctx = SSLContext.getInstance("TLS", p);
      ctx.init(null, null, null);
      SSLSocketFactory f = ctx.getSocketFactory();
      if (f != null && !YT_FACTORY.equals(f.getClass().getName())) return f;
    } catch (Throwable t) {
      Log.w(TAG, "no TLS from " + p.getName(), t);
    }
    return null;
  }
}
