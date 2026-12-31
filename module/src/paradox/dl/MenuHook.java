package paradox.dl;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.util.Log;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Adds Transcript and Summary to every per-video ⋮ menu (feed, search, related, subscriptions,
 * Shorts). Called from ajuq.bc() (the bottom-sheet menu builder) right after anddea's own
 * CustomActionsPatch.addFlyoutMenu. Items are built by ajuq.buildParadoxItem, a copy of anddea's
 * buildFlyoutMenu that takes label, icon and action from {@link Item}.
 */
public final class MenuHook {
  private static final String TAG = "ParadoxMenu";

  private MenuHook() {}

  /** What buildParadoxItem asks for: label(), drawable() and action(). */
  public static final class Item {
    final String label;
    final Drawable drawable;
    final Runnable action;

    Item(String label, Drawable drawable, Runnable action) {
      this.label = label;
      this.drawable = drawable;
      this.action = action;
    }
  }

  public static String label(Object o) {
    return o instanceof Item ? ((Item) o).label : "";
  }

  public static Drawable drawable(Object o) {
    return o instanceof Item ? ((Item) o).drawable : null;
  }

  public static Runnable action(Object o) {
    return o instanceof Item ? ((Item) o).action : null;
  }

  public static void onMenu(Object sheet, Object items) {
    try {
      Context ctx = context();
      if (ctx == null || sheet == null || items == null) return;
      boolean showTranscript = Ultra.flag(ctx, ActionBarHook.PREF_SHOW_TRANSCRIPT, true);
      boolean showSummary = Ultra.flag(ctx, ActionBarHook.PREF_SHOW_SUMMARY, true);
      if (!showTranscript && !showSummary) return;

      List<?> entries = menuEntries(field(sheet, "aj"));
      if (entries == null || entries.isEmpty()) return;
      String found = pickVideoId(entries);
      // The Shorts player menu carries no id: it is about the Short on screen.
      if (found == null && Probe.shortsOpen()) found = shortsVideoId();
      if (found == null || found.isEmpty()) return;   // not a video menu (channel, playlist, ...)
      final String vid = found;

      Object template = template(entries);
      Method build = findMethod(sheet.getClass(), "buildParadoxItem");
      Method add = findMethod(items.getClass(), "add", int.class, Object.class);
      if (build == null || add == null) return;

      int color = Ui.dark(ctx) ? 0xFFFFFFFF : 0xFF0F0F0F;
      List<Item> mine = new ArrayList<>();
      if (showTranscript) {
        mine.add(new Item(ActionBarHook.str(ctx, "ytultra_action_transcript", "Transcript"),
            icon(ctx, ActionBarHook.KIND_TRANSCRIPT, color),
            () -> ActionBarHook.openTranscript(activityOr(ctx), vid, "")));
      }
      if (showSummary) {
        mine.add(new Item(ActionBarHook.str(ctx, "ytultra_action_summary", "Summary"),
            icon(ctx, ActionBarHook.KIND_SUMMARY, color),
            () -> SummaryHandoff.openSummary(activityOr(ctx), vid, "", "")));
      }
      synchronized (PENDING) {
        PENDING.clear();
        for (Item it : mine) PENDING.put(it.label, it.action);
      }
      // Insert in reverse at the top so the order is Transcript, Summary.
      for (int i = mine.size() - 1; i >= 0; i--) {
        Object item = present(build.invoke(sheet, template, mine.get(i)));
        if (item != null) add.invoke(items, 0, item);
      }
    } catch (Throwable t) {
      Log.w(TAG, "menu items failed", t);
    }
  }

  /** Labels of the items added to the menu being built, with their actions. */
  private static final Map<String, Runnable> PENDING = new LinkedHashMap<>();

  /**
   * Called at the start of ajuq.aQ (the menu's row click handler). Our rows carry the template's
   * command, so they are caught here: run our action and let aQ close the sheet without running
   * the command. Returns true when the row was ours.
   */
  public static boolean onItemClick(Object row) {
    try {
      if (row == null || !row.getClass().getName().equals("ajul")) return false;
      Runnable action = null;
      synchronized (PENDING) {
        if (PENDING.isEmpty()) return false;
        for (Class<?> c = row.getClass(); c != null && action == null; c = c.getSuperclass()) {
          for (Field f : c.getDeclaredFields()) {
            if (f.getType() != String.class || Modifier.isStatic(f.getModifiers())) continue;
            f.setAccessible(true);
            Object v = f.get(row);
            if (v != null && PENDING.containsKey(v)) {
              action = PENDING.get(v);
              break;
            }
          }
        }
      }
      if (action == null) return false;
      final Runnable run = action;
      new Handler(Looper.getMainLooper()).post(run);
      return true;
    } catch (Throwable t) {
      Log.w(TAG, "menu click failed", t);
      return false;
    }
  }

  /**
   * Called with the menu's RecyclerView (ajwv, next to anddea's onFlyoutMenuCreate). The Shorts
   * player menu is a RecyclerView whose rows are not clicked through ajuq.aQ, so our rows get
   * their own click listener here, matched by label like anddea's Shorts actions.
   */
  public static void onMenuView(View list) {
    try {
      if (!(list instanceof ViewGroup) || list.getTag(TAG_KEY) != null) return;
      list.setTag(TAG_KEY, Boolean.TRUE);
      final ViewGroup rv = (ViewGroup) list;
      rv.getViewTreeObserver().addOnDrawListener(() -> bindRows(rv));
    } catch (Throwable t) {
      Log.w(TAG, "menu view failed", t);
    }
  }

  private static final int TAG_KEY = 0x7f5a0001;

  private static void bindRows(ViewGroup rv) {
    Map<String, Runnable> pending;
    synchronized (PENDING) {
      if (PENDING.isEmpty()) return;
      pending = new LinkedHashMap<>(PENDING);
    }
    for (int i = 0; i < rv.getChildCount(); i++) {
      View row = rv.getChildAt(i);
      String text = firstText(row);
      final Runnable action = text != null ? pending.get(text) : null;
      if (action == null || text.equals(row.getTag(TAG_KEY))) continue;
      row.setTag(TAG_KEY, text);
      row.setOnClickListener(v -> {
        dismiss(rv);
        action.run();
      });
    }
  }

  private static String firstText(View v) {
    if (v instanceof TextView) {
      CharSequence t = ((TextView) v).getText();
      if (t != null && t.length() > 0) return t.toString();
    }
    if (v instanceof ViewGroup) {
      ViewGroup g = (ViewGroup) v;
      for (int i = 0; i < g.getChildCount(); i++) {
        String t = firstText(g.getChildAt(i));
        if (t != null) return t;
      }
    }
    return null;
  }

  /** Closes the sheet the way anddea does: click its touch_outside scrim. */
  private static void dismiss(View rv) {
    try {
      int id = rv.getResources().getIdentifier("touch_outside", "id", rv.getContext().getPackageName());
      View outside = id != 0 ? rv.getRootView().findViewById(id) : null;
      if (outside != null) outside.performClick();
    } catch (Throwable ignored) {}
  }

  /** A plain row to copy the look from: no badge (Play next in queue has a Premium one). */
  private static Object template(List<?> entries) {
    for (String want : new String[] {"Share", "Watch later", "playlist"}) {
      for (Object e : entries) {
        byte[] b = protoBytes(e);
        if (b != null && contains(b, want) && plain(e)) return e;
      }
    }
    // The Shorts menu has none of those: use the row anddea copies for its own Shorts actions.
    try {
      Field f = Class.forName("app.morphe.extension.youtube.patches.shorts.CustomActionsPatch").getDeclaredField("flyoutMenuMap");
      f.setAccessible(true);
      Map<?, ?> m = (Map<?, ?>) f.get(null);
      if (m != null) for (Object v : m.values()) if (v != null && plain(v)) return v;
    } catch (Throwable ignored) {}
    for (Object e : entries) if (plain(e)) return e;
    return entries.get(0);
  }

  /** Rows with flag 0x1000 are drawn from their own Litho element and ignore our label. */
  private static boolean plain(Object avje) {
    Object flags = field(avje, "b");
    return !(flags instanceof Integer) || (((Integer) flags) & 0x1000) == 0;
  }


  // ---------------------------------------------------------------- video id

  /**
   * The menu's commands carry the video id as a length-prefixed 11-char string. The
   * "Listen with YouTube Music" item carries a different (music) id, so items that mention Music
   * are skipped and the id seen most often wins.
   */
  static String pickVideoId(List<?> entries) {
    Map<String, Integer> votes = new LinkedHashMap<>();
    Map<String, Integer> all = new LinkedHashMap<>();
    for (Object e : entries) {
      byte[] b = protoBytes(e);
      if (b == null) continue;
      // Music points at the audio track, Remix at a Shorts sound: both carry other ids.
      boolean music = contains(b, "Music") || contains(b, "music.youtube") || contains(b, "Remix");
      List<String> found = ids(b);
      found.addAll(base64Ids(b));
      for (String id : found) {
        all.merge(id, 1, Integer::sum);
        if (!music) votes.merge(id, 1, Integer::sum);
      }
    }
    String best = top(votes);
    return best != null ? best : top(all);
  }

  private static final java.util.regex.Pattern BASE64_PAT =
      java.util.regex.Pattern.compile("[A-Za-z0-9_\\-+/]{16,}={0,2}");
  private static final Map<String, Bitmap> ICON_CACHE = new LinkedHashMap<>();

  /** Ids inside base64url runs (share and playlist commands carry the id that way). */
  static List<String> base64Ids(byte[] b) {
    List<String> out = new ArrayList<>();
    String text = new String(b, java.nio.charset.StandardCharsets.ISO_8859_1).replace("%3D", "=").replace("%253D", "=");
    java.util.regex.Matcher m = BASE64_PAT.matcher(text);
    while (m.find()) {
      try {
        byte[] d = android.util.Base64.decode(m.group(), android.util.Base64.URL_SAFE | android.util.Base64.NO_WRAP);
        out.addAll(ids(d));
      } catch (Throwable ignored) {}
    }
    return out;
  }

  /** 11-char YouTube ids stored as protobuf strings (length byte 11) in b. */
  static List<String> ids(byte[] b) {
    List<String> out = new ArrayList<>();
    for (int i = 1; i + 12 <= b.length; i++) {
      if (b[i] != 11) continue;
      boolean ok = true;
      boolean mixed = false;   // ids have a digit, capital, - or _; plain words do not
      for (int k = 1; k <= 11; k++) {
        int c = b[i + k];
        if (!isIdChar(c)) { ok = false; break; }
        if ((c >= '0' && c <= '9') || (c >= 'A' && c <= 'Z') || c == '-' || c == '_') mixed = true;
      }
      if (ok && mixed) {
        String s = new String(b, i + 1, 11);
        if (!s.startsWith("SP")) out.add(s);
      }
    }
    return out;
  }

  private static boolean isIdChar(int c) {
    return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '-' || c == '_';
  }

  private static String top(Map<String, Integer> m) {
    String best = null;
    int n = 0;
    for (Map.Entry<String, Integer> e : m.entrySet()) {
      if (e.getValue() > n) { best = e.getKey(); n = e.getValue(); }
    }
    return best;
  }

  private static boolean contains(byte[] b, String s) {
    byte[] p = s.getBytes();
    outer:
    for (int i = 0; i + p.length <= b.length; i++) {
      for (int k = 0; k < p.length; k++) if (b[i + k] != p[k]) continue outer;
      return true;
    }
    return false;
  }

  // ---------------------------------------------------------------- reflection helpers

  /** The menu proto (avjh) holds its items in a repeated field: a List of avje. */
  private static List<?> menuEntries(Object menu) {
    if (menu == null) return null;
    List<?> best = null;
    for (Class<?> c = menu.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
      for (Field f : c.getDeclaredFields()) {
        if (Modifier.isStatic(f.getModifiers()) || !List.class.isAssignableFrom(f.getType())) continue;
        try {
          f.setAccessible(true);
          List<?> l = (List<?>) f.get(menu);
          if (l != null && !l.isEmpty() && l.get(0) != null
              && l.get(0).getClass().getName().equals("avje")
              && (best == null || l.size() > best.size())) best = l;
        } catch (Throwable ignored) {}
      }
    }
    return best;
  }

  static byte[] protoBytes(Object o) {
    if (o == null) return null;
    for (Class<?> c = o.getClass(); c != null; c = c.getSuperclass()) {
      for (Method m : c.getDeclaredMethods()) {
        if (m.getParameterTypes().length == 0 && m.getReturnType() == byte[].class
            && !Modifier.isStatic(m.getModifiers())) {
          try {
            m.setAccessible(true);
            return (byte[]) m.invoke(o);
          } catch (Throwable ignored) {}
        }
      }
    }
    return null;
  }

  /** amty is YouTube's Optional: c() returns the value, or throws when it is empty. */
  private static Object present(Object opt) {
    if (opt == null) return null;
    try {
      return opt.getClass().getMethod("c").invoke(opt);
    } catch (Throwable t) {
      return null;
    }
  }

  private static Object field(Object o, String name) {
    for (Class<?> c = o.getClass(); c != null; c = c.getSuperclass()) {
      try {
        Field f = c.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(o);
      } catch (Throwable ignored) {}
    }
    return null;
  }

  private static Method findMethod(Class<?> cls, String name, Class<?>... params) {
    for (Class<?> c = cls; c != null; c = c.getSuperclass()) {
      for (Method m : c.getDeclaredMethods()) {
        if (!m.getName().equals(name)) continue;
        if (params.length > 0 && !java.util.Arrays.equals(m.getParameterTypes(), params)) continue;
        m.setAccessible(true);
        return m;
      }
    }
    return null;
  }

  /** The Short on screen, as anddea's own Shorts menu actions read it. */
  private static String shortsVideoId() {
    try {
      Object id = Class.forName("app.morphe.extension.youtube.patches.components.ShortsCustomActionsFilter")
          .getMethod("getShortsVideoId").invoke(null);
      if (id instanceof String && !((String) id).isEmpty()) return (String) id;
    } catch (Throwable ignored) {}
    return ActionBarHook.safeVideoId();
  }

  private static Context context() {
    Activity a = activity();
    if (a != null) return a;
    try {
      return (Context) Class.forName("app.morphe.extension.shared.utils.Utils").getMethod("getContext").invoke(null);
    } catch (Throwable t) {
      return null;
    }
  }

  private static Activity activity() {
    try {
      return (Activity) Class.forName("app.morphe.extension.shared.utils.Utils").getMethod("getActivity").invoke(null);
    } catch (Throwable t) {
      return null;
    }
  }

  private static Context activityOr(Context fallback) {
    Activity a = activity();
    return a != null ? a : fallback;
  }

  private static Drawable icon(Context ctx, int kind, int color) {
    int px = Math.round(24 * ctx.getResources().getDisplayMetrics().density);
    String key = kind + ":" + color + ":" + px;
    Bitmap bmp;
    synchronized (ICON_CACHE) {
      bmp = ICON_CACHE.get(key);
      if (bmp == null || bmp.isRecycled()) {
        bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
        Drawable d = new ActionBarHook.ActionIcon(kind, color, false);
        d.setBounds(0, 0, px, px);
        d.draw(new Canvas(bmp));
        if (ICON_CACHE.size() > 16) ICON_CACHE.clear();
        ICON_CACHE.put(key, bmp);
      }
    }
    return new BitmapDrawable(ctx.getResources(), bmp);
  }
}
