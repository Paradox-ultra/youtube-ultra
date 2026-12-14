package paradox.dl;

import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * v10.26: the AI apps the Summary button can hand the prompt to. Pure data and logic (no Android), so it is tested
 * on the JVM. Which app is used is remembered in the extension's preference file under {@link #PREF}.
 */
public final class SummaryApps {
  /** Preference key (in Ultra.PREFS) holding the chosen app's id; missing means "ask on the next Summary tap". */
  public static final String PREF = "ytultra_summary_app";

  public static final class App {
    public final String id, label, pkg, web;
    /** True when {@link #web} takes the prompt as a URL parameter (the page opens with the prompt filled in). */
    public final boolean webPrefill;

    App(String id, String label, String pkg, String web, boolean webPrefill) {
      this.id = id; this.label = label; this.pkg = pkg; this.web = web; this.webPrefill = webPrefill;
    }
  }

  /** In the order the picker lists them (installed apps are moved to the top, keeping this order). */
  public static final App[] ALL = {
    new App("gemini", "Gemini", "com.google.android.apps.bard", "https://gemini.google.com/app", false),
    new App("chatgpt", "ChatGPT", "com.openai.chatgpt", "https://chatgpt.com/?q=", true),
    new App("claude", "Claude", "com.anthropic.claude", "https://claude.ai/new?q=", true),
    new App("perplexity", "Perplexity", "ai.perplexity.app.android", "https://www.perplexity.ai/search?q=", true),
    new App("copilot", "Copilot", "com.microsoft.copilot", "https://copilot.microsoft.com/?q=", true),
    new App("grok", "Grok", "ai.x.grok", "https://grok.com/?q=", true),
    new App("deepseek", "DeepSeek", "com.deepseek.chat", "https://chat.deepseek.com/", false),
    new App("meta", "Meta AI", "com.facebook.stella", "https://www.meta.ai/", false),
  };

  public static final App DEFAULT = ALL[0];

  private SummaryApps() {}

  /** The app with this id, or null (unknown or not chosen yet). */
  public static App byId(String id) {
    if (id == null) return null;
    for (App a : ALL) if (a.id.equals(id.trim())) return a;
    return null;
  }

  /** Installed apps first, then the rest, each group in {@link #ALL} order. */
  public static List<App> ordered(Collection<String> installedPackages) {
    List<App> in = new ArrayList<>(), out = new ArrayList<>();
    for (App a : ALL) (installedPackages != null && installedPackages.contains(a.pkg) ? in : out).add(a);
    in.addAll(out);
    return in;
  }

  /** The web address to open when the app is not installed; with the prompt filled in where the site supports it. */
  public static String webUrl(App a, String prompt) {
    if (!a.webPrefill) return a.web;
    try {
      return a.web + URLEncoder.encode(prompt == null ? "" : prompt, "UTF-8").replace("+", "%20");
    } catch (Exception e) {
      return a.web;
    }
  }
}
