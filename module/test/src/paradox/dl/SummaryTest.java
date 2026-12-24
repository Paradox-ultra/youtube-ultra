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
    String prompt = SummaryHandoff.buildPrompt(
        "dQw4w9WgXcQ",
        "Dollar $100 \\ backslash & हिंदी ಕನ್ನಡ",
        "Channel $Name");
    check("contains watch url", prompt.contains("https://www.youtube.com/watch?v=dQw4w9WgXcQ"));
    check("preserves title with $ and unicode", prompt.contains("Title: Dollar $100 \\ backslash & हिंदी ಕನ್ನಡ"));
    check("preserves channel with $", prompt.contains("Channel: Channel $Name"));

    // Short summary first + content-grounded rules
    check("asks for concise summary first", prompt.contains("**Summary**") && prompt.contains("4 to 6 short, crisp bullet points"));
    check("requires actual video content", prompt.contains("actual content"));
    check("forbids fabrication", prompt.contains("Never fabricate"));
    check("discloses when video unavailable", prompt.contains("If you cannot access or understand the video, say so"));

    // Video-specific numbered follow-ups + interactive number selection
    check("requests numbered video-specific follow-ups", prompt.contains("4 to 5 numbered options (1. to 5.)"));
    check("supports continuing by number", prompt.contains("Wait for me to reply with a number") && prompt.contains("When I do, explain that topic in depth"));
    check("no static 1-7 menu", !prompt.contains("What else do you want from this video?") && !prompt.contains("1. Detailed summary"));

    String blankMeta = SummaryHandoff.buildPrompt("abc123", "   ", null);
    check("blank title falls back", blankMeta.contains("Title: Unknown"));
    check("null channel falls back", blankMeta.contains("Channel: Unknown"));

    // Gemini-only routing
    check("gemini package", SummaryHandoff.GEMINI_PACKAGE.equals("com.google.android.apps.bard"));
    check("route send to gemini", SummaryHandoff.chooseRoute(true, true) == SummaryHandoff.Route.SEND_TO_GEMINI);
    check("route copy+launch gemini", SummaryHandoff.chooseRoute(false, true) == SummaryHandoff.Route.COPY_AND_LAUNCH_GEMINI);
    check("route unavailable when missing", SummaryHandoff.chooseRoute(true, false) == SummaryHandoff.Route.GEMINI_UNAVAILABLE);
    check("route unavailable neither", SummaryHandoff.chooseRoute(false, false) == SummaryHandoff.Route.GEMINI_UNAVAILABLE);

    System.out.println("SummaryTest: " + passed + " passed, " + failed + " failed");
    if (failed > 0) System.exit(1);
  }
}
