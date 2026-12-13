package paradox.dl;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.util.Log;
import android.widget.Toast;

/** Builds a Gemini summary prompt and hands off to Gemini app or web with clipboard fallbacks. */
public final class GeminiHandoff {
  private static final String TAG = "ParadoxSummary";

  public static final String GEMINI_PACKAGE = "com.google.android.apps.bard";
  public static final String GEMINI_WEB_URL = "https://gemini.google.com/app";

  public static final String PROMPT_TEMPLATE =
      "Summarize this YouTube video: {url}\n\n"
          + "Title: {title}\n"
          + "Channel: {channel}\n\n"
          + "Start your answer with a short summary of the whole video (3 to 4 sentences), "
          + "under the heading \"Summary\". Then give me:\n"
          + "1. The key points as short bullets, each with a timestamp.\n"
          + "2. Any steps, numbers, tools or links mentioned.\n"
          + "3. One line on who this video is for.\n\n"
          + "If you cannot open the video, say so instead of guessing.";

  public enum Route {
    SEND_TO_GEMINI,
    COPY_AND_LAUNCH_GEMINI,
    COPY_AND_OPEN_BROWSER
  }

  private GeminiHandoff() {}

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

  static Route chooseRoute(boolean canResolveSend, boolean geminiInstalled) {
    if (geminiInstalled && canResolveSend) return Route.SEND_TO_GEMINI;
    if (geminiInstalled) return Route.COPY_AND_LAUNCH_GEMINI;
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

  public static void openSummary(Context ctx, String videoId, String title, String channel) {
    if (ctx == null) return;
    String prompt = buildPrompt(videoId, title, channel);
    PackageManager pm = ctx.getPackageManager();

    boolean installed = isPackageInstalled(pm, GEMINI_PACKAGE);
    Intent sendIntent = createSendIntent(prompt);
    boolean canResolveSend =
        installed && pm != null && pm.resolveActivity(sendIntent, PackageManager.MATCH_DEFAULT_ONLY) != null;

    Route route = chooseRoute(canResolveSend, installed);
    if (route == Route.SEND_TO_GEMINI) {
      try {
        ctx.startActivity(sendIntent);
        return;
      } catch (Throwable t) {
        Log.w(TAG, "ACTION_SEND to Gemini failed; falling back to launcher", t);
      }
    }

    if (installed && pm != null) {
      Intent launch = pm.getLaunchIntentForPackage(GEMINI_PACKAGE);
      if (launch != null) {
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        copyPrompt(ctx, prompt);
        showCopiedToast(ctx);
        try {
          ctx.startActivity(launch);
          return;
        } catch (Throwable t) {
          Log.w(TAG, "Gemini launcher intent failed; falling back to browser", t);
        }
      }
    }

    copyPrompt(ctx, prompt);
    showCopiedToast(ctx);
    Intent webIntent = new Intent(Intent.ACTION_VIEW, Uri.parse(GEMINI_WEB_URL));
    webIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    try {
      ctx.startActivity(webIntent);
    } catch (Throwable t) {
      Log.w(TAG, "Browser open failed for Gemini web fallback", t);
    }
  }

  private static Intent createSendIntent(String prompt) {
    Intent i = new Intent(Intent.ACTION_SEND);
    i.setType("text/plain");
    i.putExtra(Intent.EXTRA_TEXT, prompt);
    i.setPackage(GEMINI_PACKAGE);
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

  private static void showCopiedToast(Context ctx) {
    Toast.makeText(
            ctx,
            ActionBarHook.str(ctx, "ytultra_prompt_copied_gemini", "Prompt copied, paste it into Gemini"),
            Toast.LENGTH_SHORT)
        .show();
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
