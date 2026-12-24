package paradox.dl;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.util.Log;
import android.widget.Toast;

/**
 * Builds a content-grounded summary prompt and hands it directly to the installed Google Gemini app.
 * The prompt is also copied to the clipboard when launching Gemini, since an already-open Gemini
 * instance can ignore shared EXTRA_TEXT.
 */
public final class SummaryHandoff {
  private static final String TAG = "ParadoxSummary";

  public static final String GEMINI_PACKAGE = "com.google.android.apps.bard";

  public static final String PROMPT_TEMPLATE =
      "Analyze this YouTube video based on its actual content (not just the title or description):\n"
          + "{url}\n\n"
          + "Title: {title}\n"
          + "Channel: {channel}\n\n"
          + "Rules:\n"
          + "- Explain what actually happens, is demonstrated, or is argued in the video. No generic filler.\n"
          + "- Never fabricate details, quotes, code, or statistics.\n"
          + "- If you cannot access or understand the video, say so right away instead of guessing.\n\n"
          + "Format your reply like this:\n\n"
          + "**Summary**\n"
          + "4 to 6 short, crisp bullet points (1 to 2 lines each, no long paragraphs) covering what the video actually shows, explains, and concludes.\n\n"
          + "**Follow-up questions (reply with a number)**\n"
          + "4 to 5 numbered options (1. to 5.), one short line each, specific to this video's actual concepts, steps, tools, claims, or examples. Never use generic options like \"Detailed summary\" or \"Can you explain more?\".\n\n"
          + "Wait for me to reply with a number. When I do, explain that topic in depth using only what is in the video (technical details, steps, facts, or examples; say so if not covered), then show the numbered options again.";

  public enum Route {
    SEND_TO_GEMINI,
    COPY_AND_LAUNCH_GEMINI,
    GEMINI_UNAVAILABLE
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

  static Route chooseRoute(boolean canResolveSend, boolean geminiInstalled) {
    if (geminiInstalled && canResolveSend) return Route.SEND_TO_GEMINI;
    if (geminiInstalled) return Route.COPY_AND_LAUNCH_GEMINI;
    return Route.GEMINI_UNAVAILABLE;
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

  /** Hands the summary prompt directly to the installed Google Gemini app. */
  public static void openSummary(Context ctx, String videoId, String title, String channel) {
    if (ctx == null) return;
    final String prompt = buildPrompt(videoId, title, channel);
    PackageManager pm = ctx.getPackageManager();
    boolean installed = isPackageInstalled(pm, GEMINI_PACKAGE);
    Intent sendIntent = createSendIntent(prompt);
    boolean canResolveSend =
        installed && pm != null && pm.resolveActivity(sendIntent, PackageManager.MATCH_DEFAULT_ONLY) != null;

    Route route = chooseRoute(canResolveSend, installed);
    if (route == Route.SEND_TO_GEMINI) {
      // An already-open Gemini instance can ignore shared text, so keep the prompt on the clipboard too.
      copyPrompt(ctx, prompt);
      try {
        ctx.startActivity(sendIntent);
        Toast.makeText(
                ctx,
                ActionBarHook.str(ctx, "ytultra_prompt_copied_also",
                    "Prompt copied too, paste it if Gemini opens empty"),
                Toast.LENGTH_SHORT)
            .show();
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
        try {
          ctx.startActivity(launch);
          Toast.makeText(
                  ctx,
                  ActionBarHook.str(ctx, "ytultra_prompt_copied_gemini",
                      "Prompt copied, paste it into Gemini"),
                  Toast.LENGTH_SHORT)
              .show();
          return;
        } catch (Throwable t) {
          Log.w(TAG, "Gemini launcher intent failed", t);
        }
      }
    }

    Toast.makeText(
            ctx,
            ActionBarHook.str(ctx, "ytultra_gemini_required",
                "Google Gemini app is required for summaries. Please install or enable Gemini and try again."),
            Toast.LENGTH_LONG)
        .show();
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
