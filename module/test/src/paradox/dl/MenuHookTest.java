package paradox.dl;

import java.util.*;

/** Regression tests for video overflow menu ordering, Download restoration, and Report removal. */
public class MenuHookTest {
  static int pass, fail;

  static void check(boolean ok, String what) {
    if (ok) pass++;
    else {
      fail++;
      System.out.println("FAIL: " + what);
    }
  }

  /** Mimics Lusb -> Lajul inheritance where display title lives in field c. */
  static class BaseRow {
    final String c;
    BaseRow(String label) { this.c = label; }
    @Override public String toString() { return c; }
  }

  static class FakeRow extends BaseRow {
    final Object n;
    FakeRow(String label) { this(label, null); }
    FakeRow(String label, Object proto) { super(label); this.n = proto; }
  }

  public static void main(String[] args) {
    // 1. Exact v10.30 required menu order when Download was missing and Report was present.
    List<Object> menu = new ArrayList<>(Arrays.asList(
        new FakeRow("Transcript"),
        new FakeRow("Summary"),
        new FakeRow("Play next in queue"),
        new FakeRow("Save to Watch Later"),
        new FakeRow("Save to playlist"),
        new FakeRow("Share"),
        new FakeRow("Not interested"),
        new FakeRow("Don't recommend channel"),
        new FakeRow("Report")));
    Object downloadRow = new FakeRow("Download");
    MenuHook.applyVideoMenuLayout(menu, downloadRow);

    List<String> expected = Arrays.asList(
        "Transcript",
        "Summary",
        "Play next in queue",
        "Save to Watch Later",
        "Download",
        "Save to playlist",
        "Share",
        "Not interested",
        "Don't recommend channel");
    List<String> actual = new ArrayList<>();
    for (Object r : menu) actual.add(MenuHook.rowLabel(r));
    check(actual.equals(expected), "exact v10.30 menu order: " + actual);
    check(!actual.contains("Report"), "Report removed from video overflow menu");
    check(actual.indexOf("Download") == actual.indexOf("Save to Watch Later") + 1,
        "Download is immediately below Save to Watch Later");

    // 2. Deduplication: stock Download + stuck 'Loading downloads state…' replaced by single functional Download.
    List<Object> dupMenu = new ArrayList<>(Arrays.asList(
        new FakeRow("Transcript"),
        new FakeRow("Summary"),
        new FakeRow("Play next in queue"),
        new FakeRow("Save to Watch Later"),
        new FakeRow("Save to playlist"),
        new FakeRow("Loading downloads state…"),
        new FakeRow("Download"),
        new FakeRow("Share"),
        new FakeRow("Not interested"),
        new FakeRow("Don't recommend channel"),
        new FakeRow("Report")));
    FakeRow restoredDl = new FakeRow("Download");
    MenuHook.applyVideoMenuLayout(dupMenu, restoredDl);
    int dlCount = 0;
    for (Object r : dupMenu) if ("Download".equals(MenuHook.rowLabel(r))) dlCount++;
    check(dlCount == 1, "no duplicate Download rows (count=" + dlCount + ")");
    check(dupMenu.get(4) == restoredDl, "functional Download row inserted at index 4 below Watch Later");
    check(!dupMenu.toString().contains("Loading downloads state"), "placeholder row removed");
    check(!dupMenu.toString().contains("Report"), "Report removed with duplicates");

    // 3. Fallback placement when Save to Watch Later is absent.
    List<Object> noWatchLater = new ArrayList<>(Arrays.asList(
        new FakeRow("Transcript"),
        new FakeRow("Summary"),
        new FakeRow("Play next in queue"),
        new FakeRow("Save to playlist"),
        new FakeRow("Share"),
        new FakeRow("Report")));
    MenuHook.applyVideoMenuLayout(noWatchLater, new FakeRow("Download"));
    List<String> noWlLabels = new ArrayList<>();
    for (Object r : noWatchLater) noWlLabels.add(MenuHook.rowLabel(r));
    check(noWlLabels.equals(Arrays.asList(
        "Transcript", "Summary", "Play next in queue", "Download", "Save to playlist", "Share")),
        "fallback puts Download before Save to playlist: " + noWlLabels);

    // 4. Label matchers must not falsely match unrelated items.
    check(MenuHook.isReportLabel("Report"), "matches Report");
    check(MenuHook.isReportLabel("  report  "), "matches trimmed lowercase report");
    check(MenuHook.isReportLabel("Report video"), "matches Report video");
    check(!MenuHook.isReportLabel("Not interested"), "does not match Not interested");
    check(!MenuHook.isReportLabel("Don't recommend channel"), "does not match Don't recommend channel");
    check(!MenuHook.isReportLabel("Report history"), "does not match Report history");

    check(MenuHook.isWatchLaterLabel("Save to Watch Later"), "matches Save to Watch Later");
    check(MenuHook.isWatchLaterLabel("Save to Watch later"), "matches Save to Watch later");
    check(!MenuHook.isWatchLaterLabel("Save to playlist"), "does not match Save to playlist");

    check(MenuHook.isDownloadLabel("Download"), "matches Download");
    check(MenuHook.isDownloadLabel("Download video"), "matches Download video");
    check(MenuHook.isDownloadLabel("Downloaded"), "matches Downloaded");
    check(MenuHook.isDownloadLabel("Downloading…"), "matches Downloading…");
    check(MenuHook.isDownloadLabel("Loading downloads state…"), "matches Loading downloads state…");
    check(!MenuHook.isDownloadLabel("Downloads"), "does not match Downloads");
    check(!MenuHook.isDownloadLabel("Share"), "does not match Share");

    // 5. MenuHook.onItemClick dispatches registered Download action cleanly.
    check(MenuHook.action(new MenuHook.Item("Download", null, () -> {})) != null,
        "Item exposes non-null action runnable");
    check("Download".equals(MenuHook.label(new MenuHook.Item("Download", null, null))),
        "Item exposes exact Download label");

    // 6. Transcript/Summary hidden still preserves Watch Later -> Download -> playlist order without Report.
    List<Object> noTop = new ArrayList<>(Arrays.asList(
        new FakeRow("Play next in queue"),
        new FakeRow("Save to Watch Later"),
        new FakeRow("Save to playlist"),
        new FakeRow("Share"),
        new FakeRow("Not interested"),
        new FakeRow("Don't recommend channel"),
        new FakeRow("Report")));
    MenuHook.applyVideoMenuLayout(noTop, new FakeRow("Download"));
    List<String> noTopLabels = new ArrayList<>();
    for (Object r : noTop) noTopLabels.add(MenuHook.rowLabel(r));
    check(noTopLabels.equals(Arrays.asList(
        "Play next in queue",
        "Save to Watch Later",
        "Download",
        "Save to playlist",
        "Share",
        "Not interested",
        "Don't recommend channel")),
        "works when Transcript and Summary are disabled: " + noTopLabels);

    System.out.println("MenuHookTest: " + pass + " passed, " + fail + " failed");
    if (fail > 0) System.exit(1);
  }
}
