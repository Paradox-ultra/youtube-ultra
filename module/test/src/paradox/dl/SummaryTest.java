package paradox.dl;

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
    String prompt = GeminiHandoff.buildPrompt(
        "dQw4w9WgXcQ",
        "Dollar $100 \\ backslash & हिंदी ಕನ್ನಡ",
        "Channel $Name");
    check("contains watch url", prompt.contains("https://www.youtube.com/watch?v=dQw4w9WgXcQ"));
    check("preserves title with $ and unicode", prompt.contains("Title: Dollar $100 \\ backslash & हिंदी ಕನ್ನಡ"));
    check("preserves channel with $", prompt.contains("Channel: Channel $Name"));
    check("asks for short summary only", prompt.contains("Reply with only a short summary"));
    check("menu after summary", prompt.indexOf("short summary") < prompt.indexOf("1. Detailed summary"));
    check("menu has prompts and links", prompt.contains("3. Prompts said in the video") && prompt.contains("4. Links, tools and resources mentioned"));
    check("contains fallback instruction", prompt.contains("If you cannot open the video, say so instead of guessing."));

    String blankMeta = GeminiHandoff.buildPrompt("abc123", "   ", null);
    check("blank title falls back", blankMeta.contains("Title: Unknown"));
    check("null channel falls back", blankMeta.contains("Channel: Unknown"));

    check("route send", GeminiHandoff.chooseRoute(true, true) == GeminiHandoff.Route.SEND_TO_GEMINI);
    check("route copy+launch", GeminiHandoff.chooseRoute(false, true) == GeminiHandoff.Route.COPY_AND_LAUNCH_GEMINI);
    check("route browser when missing", GeminiHandoff.chooseRoute(true, false) == GeminiHandoff.Route.COPY_AND_OPEN_BROWSER);
    check("route browser neither", GeminiHandoff.chooseRoute(false, false) == GeminiHandoff.Route.COPY_AND_OPEN_BROWSER);

    System.out.println("SummaryTest: " + passed + " passed, " + failed + " failed");
    if (failed > 0) System.exit(1);
  }
}
