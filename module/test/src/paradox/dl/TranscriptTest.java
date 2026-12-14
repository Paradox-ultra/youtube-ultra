package paradox.dl;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class TranscriptTest {
  static int passed = 0, failed = 0;

  static void check(String name, boolean cond) {
    if (cond) passed++;
    else {
      failed++;
      System.err.println("FAIL: " + name);
    }
  }

  public static void main(String[] args) {
    // 1. Timestamp formatting (< 1h and >= 1h)
    check("ts 0", "0:00".equals(TranscriptRepo.formatTimestamp(0L)));
    check("ts 5s", "0:05".equals(TranscriptRepo.formatTimestamp(5200L)));
    check("ts 12m34", "12:34".equals(TranscriptRepo.formatTimestamp(754000L)));
    check("ts 1h02m09", "1:02:09".equals(TranscriptRepo.formatTimestamp(3729000L)));

    // 2. JSON3 parsing
    String json3 =
        "{\"events\":["
            + "{\"tStartMs\":1000,\"dDurationMs\":2500,\"segs\":[{\"utf8\":\"Hello \"},{\"utf8\":\"&amp; welcome!\"}]},"
            + "{\"tStartMs\":3600,\"dDurationMs\":1500,\"segs\":[{\"utf8\":\"\\n  \"}]},"
            + "{\"tStartMs\":5000,\"dDurationMs\":2000,\"segs\":[{\"utf8\":\"Line&#39;s end.\"}]}"
            + "]}";
    List<TranscriptRepo.Segment> j3 = TranscriptRepo.parseTranscriptBody(json3);
    check("json3 count", j3.size() == 2);
    check("json3 text 0", "Hello & welcome!".equals(j3.get(0).text));
    check("json3 start 1", j3.get(1).startMs == 5000L);
    check("json3 text 1", "Line's end.".equals(j3.get(1).text));

    // 3. XML timedtext (<text> and <p t= d=><s>)
    String xmlText =
        "<transcript><text start=\"1.5\" dur=\"2.25\">First &quot;line&quot;\nhere</text>"
            + "<text start=\"10.0\" dur=\"1.0\">नमस्ते ಕನ್ನಡ</text></transcript>";
    List<TranscriptRepo.Segment> xt = TranscriptRepo.parseTranscriptBody(xmlText);
    check("xml text count", xt.size() == 2);
    check("xml start 0", xt.get(0).startMs == 1500L);
    check("xml end 0", xt.get(0).endMs == 3750L);
    check("xml cleaned 0", "First \"line\" here".equals(xt.get(0).text));
    check("xml unicode 1", "नमस्ते ಕನ್ನಡ".equals(xt.get(1).text));

    String xmlP =
        "<timedtext format=\"3\"><body>"
            + "<p t=\"2400\" d=\"1600\"><s>One </s><s><c>two</c></s></p>"
            + "</body></timedtext>";
    List<TranscriptRepo.Segment> xp = TranscriptRepo.parseTranscriptBody(xmlP);
    check("xml p count", xp.size() == 1);
    check("xml p start", xp.get(0).startMs == 2400L);
    check("xml p text", "One two".equals(xp.get(0).text));

    // 4. WebVTT parsing
    String vtt =
        "WEBVTT\n\n"
            + "00:00:01.200 --> 00:00:03.500 align:start position:0%\n"
            + "<c.colorE5E5E5>First cue</c> &amp; more\n\n"
            + "01:02:03.400 --> 01:02:05.000\n"
            + "Second cue\n";
    List<TranscriptRepo.Segment> vt = TranscriptRepo.parseTranscriptBody(vtt);
    check("vtt count", vt.size() == 2);
    check("vtt start 0", vt.get(0).startMs == 1200L);
    check("vtt text 0", "First cue & more".equals(vt.get(0).text));
    check("vtt start 1 (>=1h)", vt.get(1).startMs == 3723400L);

    // 5. Track selection priority: original manual -> original auto -> English -> first available
    TranscriptRepo.Track hiAuto = new TranscriptRepo.Track("u1", "hi", "Hindi (auto)", true, "");
    TranscriptRepo.Track hiMan = new TranscriptRepo.Track("u2", "hi-IN", "Hindi", false, "");
    TranscriptRepo.Track enMan = new TranscriptRepo.Track("u3", "en", "English", false, "");
    TranscriptRepo.Track frMan = new TranscriptRepo.Track("u4", "fr", "French", false, "");
    TranscriptRepo.Track esAuto = new TranscriptRepo.Track("u5", "es", "Spanish (auto)", true, "");

    check("orig manual beats auto & en",
        TranscriptRepo.pickBestTrack(Arrays.asList(enMan, hiAuto, hiMan), "hi") == hiMan);
    check("orig auto beats other manual when orig is Hindi",
        TranscriptRepo.pickBestTrack(Arrays.asList(enMan, hiAuto, frMan), "hi") == hiAuto);
    check("english fallback when orig missing",
        TranscriptRepo.pickBestTrack(Arrays.asList(esAuto, frMan, enMan), "kn") == enMan);
    check("first manual fallback when no orig/en",
        TranscriptRepo.pickBestTrack(Arrays.asList(esAuto, frMan), "kn") == frMan);
    check("empty tracks -> null",
        TranscriptRepo.pickBestTrack(Collections.<TranscriptRepo.Track>emptyList(), "en") == null);

    // 6. Innertube JSON captionTracks parsing
    String innertubeJson =
        "{\"playabilityStatus\":{\"status\":\"OK\"},"
            + "\"videoDetails\":{\"videoId\":\"xyz\",\"defaultAudioLanguage\":\"kn\"},"
            + "\"captions\":{\"playerCaptionsTracklistRenderer\":{\"captionTracks\":["
            + "{\"baseUrl\":\"https://www.youtube.com/api/timedtext?v=xyz&lang=en\",\"languageCode\":\"en\",\"name\":{\"simpleText\":\"English\"}},"
            + "{\"baseUrl\":\"https://www.youtube.com/api/timedtext?v=xyz&lang=kn&kind=asr\",\"languageCode\":\"kn\",\"kind\":\"asr\",\"name\":{\"runs\":[{\"text\":\"Kannada (auto-generated)\"}]}}"
            + "]}}}";
    TranscriptRepo.TrackListBundle bundle = TranscriptRepo.parseInnertubeCaptionTracks(innertubeJson);
    check("bundle present", bundle != null && bundle.tracks.size() == 2);
    check("bundle origLang", "kn".equals(bundle.originalLang));
    check("bundle picks orig auto kn",
        "kn".equals(TranscriptRepo.pickBestTrack(bundle.tracks, bundle.originalLang).langCode));

    // 7. Paragraph merging breaks on long pause
    List<TranscriptRepo.Segment> segs = Arrays.asList(
        new TranscriptRepo.Segment(0L, 1500L, "Hello world."),
        new TranscriptRepo.Segment(1600L, 3000L, "How are you?"),
        new TranscriptRepo.Segment(6500L, 8000L, "After a long pause."));
    List<String> paras = TranscriptRepo.buildParagraphs(segs);
    check("paragraph break count == 2", paras.size() == 2);
    check("para 0 joined", "Hello world. How are you?".equals(paras.get(0)));
    check("para 1 after pause", "After a long pause.".equals(paras.get(1)));

    // 8. Copy formatting modes
    String copiedTs = TranscriptRepo.formatWithTimestamps(segs);
    check("copy with timestamps",
        copiedTs.contains("0:00  Hello world.") && copiedTs.contains("0:06  After a long pause."));
    String copiedPlain = TranscriptRepo.formatWithoutTimestamps(segs);
    check("copy without timestamps",
        "Hello world. How are you?\n\nAfter a long pause.".equals(copiedPlain));

    System.out.println("TranscriptTest: " + passed + " passed, " + failed + " failed");
    if (failed > 0) System.exit(1);
  }
}
