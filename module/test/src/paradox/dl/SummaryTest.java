package paradox.dl;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class SummaryTest {
  static int passed = 0, failed = 0;

  static void check(String name, boolean cond) {
    if (cond) passed++;
    else {
      failed++;
      System.err.println("FAIL: " + name);
    }
  }

  public static void main(String[] args) {
    String prompt = SummaryHandoff.buildPrompt(
        "dQw4w9WgXcQ",
        "Dollar $100 \\ backslash & हिंदी ಕನ್ನಡ",
        "Channel $Name");
    check("contains watch url", prompt.contains("https://www.youtube.com/watch?v=dQw4w9WgXcQ"));
    check("preserves title with $ and unicode", prompt.contains("Title: Dollar $100 \\ backslash & हिंदी ಕನ್ನಡ"));
    check("preserves channel with $", prompt.contains("Channel: Channel $Name"));
    check("v10.26: summary as short bullet points", prompt.contains("as 5 to 8 short bullet points") && prompt.contains("No paragraphs"));
    check("v10.26: menu answers in bullets too", prompt.contains("give me that part as short bullet points"));
    check("menu after summary", prompt.indexOf("bullet points") < prompt.indexOf("1. Detailed summary"));
    check("menu has prompts and links", prompt.contains("3. Prompts said in the video") && prompt.contains("4. Links, tools and resources mentioned"));
    check("contains fallback instruction", prompt.contains("If you cannot open the video, say so instead of guessing."));

    String blankMeta = SummaryHandoff.buildPrompt("abc123", "   ", null);
    check("blank title falls back", blankMeta.contains("Title: Unknown"));
    check("null channel falls back", blankMeta.contains("Channel: Unknown"));

    check("route send", SummaryHandoff.chooseRoute(true, true) == SummaryHandoff.Route.SEND_TO_APP);
    check("route copy+launch", SummaryHandoff.chooseRoute(false, true) == SummaryHandoff.Route.COPY_AND_LAUNCH_APP);
    check("route browser when missing", SummaryHandoff.chooseRoute(true, false) == SummaryHandoff.Route.COPY_AND_OPEN_BROWSER);
    check("route browser neither", SummaryHandoff.chooseRoute(false, false) == SummaryHandoff.Route.COPY_AND_OPEN_BROWSER);

    // v10.26: AI app list
    check("8 apps", SummaryApps.ALL.length == 8);
    Set<String> ids = new HashSet<>(), pkgs = new HashSet<>();
    for (SummaryApps.App a : SummaryApps.ALL) { ids.add(a.id); pkgs.add(a.pkg); }
    check("unique ids and packages", ids.size() == 8 && pkgs.size() == 8);
    check("all eight named apps", ids.containsAll(Arrays.asList("gemini", "chatgpt", "claude", "perplexity", "copilot", "grok", "deepseek", "meta")));
    check("default is Gemini", SummaryApps.DEFAULT.id.equals("gemini"));
    check("byId", SummaryApps.byId("claude").label.equals("Claude") && SummaryApps.byId(" chatgpt ") != null);
    check("byId unknown/null", SummaryApps.byId("nope") == null && SummaryApps.byId(null) == null);
    List<SummaryApps.App> o = SummaryApps.ordered(Arrays.asList("com.anthropic.claude", "ai.x.grok"));
    check("installed first, list order kept", o.get(0).id.equals("claude") && o.get(1).id.equals("grok") && o.get(2).id.equals("gemini") && o.size() == 8);
    check("nothing installed keeps order", SummaryApps.ordered(Collections.<String>emptyList()).get(0).id.equals("gemini") && SummaryApps.ordered(null).size() == 8);
    String web = SummaryApps.webUrl(SummaryApps.byId("chatgpt"), "a b&c\nd");
    check("prefill url encoded", web.equals("https://chatgpt.com/?q=a%20b%26c%0Ad"));
    check("no prefill keeps site", SummaryApps.webUrl(SummaryApps.byId("gemini"), "x").equals("https://gemini.google.com/app"));
    try {
      String enc = SummaryApps.webUrl(SummaryApps.byId("claude"), prompt).substring("https://claude.ai/new?q=".length());
      check("full prompt prefill decodes back", java.net.URLDecoder.decode(enc, "UTF-8").equals(prompt));
    } catch (Exception e) { check("decode " + e, false); }

    System.out.println("SummaryTest: " + passed + " passed, " + failed + " failed");
    if (failed > 0) System.exit(1);
  }
}
