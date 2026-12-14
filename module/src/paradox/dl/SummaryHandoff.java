package paradox.dl;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.util.Log;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.List;

/**
 * Builds the summary prompt and hands it to the person's AI app (v10.26: Gemini, ChatGPT, Claude, Perplexity, Copilot,
 * Grok, DeepSeek or Meta AI). The first Summary tap asks which app; the choice is remembered and can be changed in
 * Settings -> YouTube Ultra -> Player. The prompt is always copied too, so it can be pasted if the app opens empty.
 */
public final class SummaryHandoff {
  private static final String TAG = "ParadoxSummary";

  public static final String PROMPT_TEMPLATE =
      "Summarize this YouTube video: {url}\n\n"
          + "Title: {title}\n"
          + "Channel: {channel}\n\n"
          + "Reply with only the summary, under the heading \"Summary\", as 5 to 8 short bullet points: "
          + "one line each, the main points in the order the video makes them. No paragraphs, no introduction.\n\n"
          + "Then end with this menu, exactly as written, and wait for me to reply with a number:\n"
          + "What else do you want from this video?\n"
          + "1. Detailed summary\n"
          + "2. Key points with timestamps\n"
          + "3. Prompts said in the video\n"
          + "4. Links, tools and resources mentioned\n"
          + "5. Steps, numbers and instructions\n"
          + "6. Quotes worth saving\n"
          + "7. Who this video is for\n\n"
          + "When I reply with a number, give me that part as short bullet points (numbered steps for instructions), "
          + "using only what is in the video (say so if there is none), then show the same menu again.\n\n"
          + "If you cannot open the video, say so instead of guessing.";

  public enum Route {
    SEND_TO_APP,
    COPY_AND_LAUNCH_APP,
    COPY_AND_OPEN_BROWSER
  }

  private SummaryHandoff() {}

  public static String videoUrl(String videoId) {
    return "https://www.youtube.com/watch?v=" + (videoId == null ? "" : videoId.trim());
  }

  public static String buildPrompt(String videoId, String title, String channel) {
    String url = videoUrl(videoId);
    String safeTitle = safeMeta(title, "Unknown");
    String safeChannel = safeMeta(channel, "Unknown");
    return PROMPT_TEMPLATE
        .replace("{url}", url)
        .replace("{title}", safeTitle)
        .replace("{channel}", safeChannel);
  }

  static Route chooseRoute(boolean canResolveSend, boolean installed) {
    if (installed && canResolveSend) return Route.SEND_TO_APP;
    if (installed) return Route.COPY_AND_LAUNCH_APP;
    return Route.COPY_AND_OPEN_BROWSER;
  }

  public static void openFromCurrentVideo(Context ctx, String fallbackVideoId) {
    if (ctx == null) return;
    String vid = firstNonEmpty(ActionBarHook.safeVideoId(), fallbackVideoId);
    if (vid.isEmpty()) {
      Toast.makeText(
              ctx,
              ActionBarHook.str(ctx, "ytultra_no_video_id", "No active video found"),
              Toast.LENGTH_SHORT)
          .show();
      return;
    }
    String title = ActionBarHook.safeVideoTitle();
    String channel = ActionBarHook.safeChannelName();
    openSummary(ctx, vid, title, channel);
  }

  /** Summary for a video: with the remembered app, or after asking which app (first use). */
  public static void openSummary(Context ctx, String videoId, String title, String channel) {
    if (ctx == null) return;
    final String prompt = buildPrompt(videoId, title, channel);
    SummaryApps.App app = chosen(ctx);
    if (app != null) {
      send(ctx, app, prompt);
      return;
    }
    final Activity a = ctx instanceof Activity ? (Activity) ctx : Ultra.activity();
    if (a == null || a.isFinishing()) {
      send(ctx, SummaryApps.DEFAULT, prompt);   // nowhere to show the picker: Gemini, as before v10.26
      return;
    }
    pick(a, true, picked -> send(a, picked, prompt));
  }

  /** The remembered app, or null when none was chosen yet. */
  static SummaryApps.App chosen(Context ctx) {
    try {
      return SummaryApps.byId(ctx.getSharedPreferences(Ultra.PREFS, Context.MODE_PRIVATE).getString(SummaryApps.PREF, null));
    } catch (Throwable t) {
      return null;
    }
  }

  interface Picked { void on(SummaryApps.App app); }

  /**
   * "Summarize with" list: installed apps first, each marked as installed or opening in the browser. The choice is
   * saved. Used on the first Summary tap and from Settings -> YouTube Ultra -> Player -> Summary app.
   */
  static void pick(final Activity a, final boolean firstUse, final Picked then) {
    pick(a, firstUse, then, null);
  }

  static void pick(final Activity a, final boolean firstUse, final Picked then, final Runnable onClose) {
    try {
      PackageManager pm = a.getPackageManager();
      List<String> installed = new ArrayList<>();
      for (SummaryApps.App x : SummaryApps.ALL) if (isPackageInstalled(pm, x.pkg)) installed.add(x.pkg);
      final List<SummaryApps.App> apps = SummaryApps.ordered(installed);
      SummaryApps.App cur = chosen(a);
      String[] rows = new String[apps.size()];
      int checked = -1;
      for (int i = 0; i < apps.size(); i++) {
        SummaryApps.App x = apps.get(i);
        rows[i] = x.label + (installed.contains(x.pkg) ? "" : "  ·  opens in browser");
        if (cur != null && cur.id.equals(x.id)) checked = i;
      }
      boolean dark = Ui.dark(a);
      AlertDialog.Builder b = new AlertDialog.Builder(a, dark
          ? android.R.style.Theme_DeviceDefault_Dialog_Alert
          : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert);
      b.setTitle(firstUse ? "Summarize with" : "Summary app");
      b.setSingleChoiceItems(rows, checked, (d, which) -> {
        SummaryApps.App x = apps.get(which);
        a.getSharedPreferences(Ultra.PREFS, Context.MODE_PRIVATE).edit().putString(SummaryApps.PREF, x.id).apply();
        d.dismiss();
        if (firstUse) {
          Toast.makeText(a, "Summary will use " + x.label + ". Change it in Settings \u2192 YouTube Ultra \u2192 Player",
              Toast.LENGTH_LONG).show();
        } else {
          Toast.makeText(a, "Summary will use " + x.label, Toast.LENGTH_SHORT).show();
        }
        if (then != null) then.on(x);
      });
      b.setNegativeButton(android.R.string.cancel, null);
      AlertDialog dlg = b.create();
      if (onClose != null) dlg.setOnDismissListener(d -> onClose.run());
      dlg.show();
    } catch (Throwable t) {
      Log.w(TAG, "app picker failed", t);
      if (onClose != null) onClose.run();
      else if (then != null) then.on(SummaryApps.DEFAULT);
    }
  }

  /** Hands the prompt to the app; if it is not installed, opens its website. The prompt is on the clipboard either way. */
  static void send(Context ctx, SummaryApps.App app, String prompt) {
    if (ctx == null || app == null) return;
    PackageManager pm = ctx.getPackageManager();
    boolean installed = isPackageInstalled(pm, app.pkg);
    Intent sendIntent = createSendIntent(app.pkg, prompt);
    boolean canResolveSend =
        installed && pm != null && pm.resolveActivity(sendIntent, PackageManager.MATCH_DEFAULT_ONLY) != null;
    // An app that is already open can ignore the shared text, so the prompt is on the clipboard too.
    copyPrompt(ctx, prompt);

    Route route = chooseRoute(canResolveSend, installed);
    if (route == Route.SEND_TO_APP) {
      try {
        ctx.startActivity(sendIntent);
        Toast.makeText(ctx, "Prompt copied too, paste it if " + app.label + " opens empty", Toast.LENGTH_SHORT).show();
        return;
      } catch (Throwable t) {
        Log.w(TAG, "ACTION_SEND to " + app.pkg + " failed; falling back to launcher", t);
      }
    }

    if (installed && pm != null) {
      Intent launch = pm.getLaunchIntentForPackage(app.pkg);
      if (launch != null) {
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
          ctx.startActivity(launch);
          Toast.makeText(ctx, "Prompt copied, paste it into " + app.label, Toast.LENGTH_SHORT).show();
          return;
        } catch (Throwable t) {
          Log.w(TAG, app.label + " launcher intent failed; falling back to browser", t);
        }
      }
    }

    Toast.makeText(ctx, app.webPrefill
        ? app.label + " opens in your browser (prompt copied too)"
        : "Prompt copied, paste it into " + app.label, Toast.LENGTH_SHORT).show();
    Intent webIntent = new Intent(Intent.ACTION_VIEW, Uri.parse(SummaryApps.webUrl(app, prompt)));
    webIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    try {
      ctx.startActivity(webIntent);
    } catch (Throwable t) {
      Log.w(TAG, "Browser open failed for " + app.label, t);
    }
  }

  private static Intent createSendIntent(String pkg, String prompt) {
    Intent i = new Intent(Intent.ACTION_SEND);
    i.setType("text/plain");
    i.putExtra(Intent.EXTRA_TEXT, prompt);
    i.setPackage(pkg);
    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    return i;
  }

  private static boolean isPackageInstalled(PackageManager pm, String pkg) {
    if (pm == null || pkg == null) return false;
    try {
      pm.getPackageInfo(pkg, 0);
      return true;
    } catch (Throwable t) {
      return false;
    }
  }

  private static void copyPrompt(Context ctx, String prompt) {
    try {
      ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
      if (cm != null) {
        cm.setPrimaryClip(ClipData.newPlainText("YouTube Summary Prompt", prompt));
      }
    } catch (Throwable t) {
      Log.w(TAG, "Clipboard copy failed", t);
    }
  }

  private static String safeMeta(String s, String fallback) {
    if (s == null) return fallback;
    String t = s.trim();
    return t.isEmpty() ? fallback : t;
  }

  private static String firstNonEmpty(String a, String b) {
    if (a != null && !a.trim().isEmpty()) return a.trim();
    if (b != null && !b.trim().isEmpty()) return b.trim();
    return "";
  }
}
