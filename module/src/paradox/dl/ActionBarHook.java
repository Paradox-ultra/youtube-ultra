package paradox.dl;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableString;
import android.text.Spanned;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Hooks Litho's portrait watch-page action bar list and mounts Transcript, Summary, and moved Dislike pills.
 */
public final class ActionBarHook {
  private static final String TAG = "ParadoxActionBar";

  public static final int KIND_TRANSCRIPT = 0;
  public static final int KIND_SUMMARY = 1;
  public static final int KIND_DISLIKE = 2;

  static final String PREF_SHOW_TRANSCRIPT = "ytultra_show_transcript_button";
  static final String PREF_SHOW_SUMMARY = "ytultra_show_summary_button";

  private static final Handler MAIN = new Handler(Looper.getMainLooper());
  private static final ExecutorService BG = Executors.newSingleThreadExecutor();
  private static final AtomicInteger REVISION = new AtomicInteger(1);

  private static volatile WeakReference<View> sSegmentedDislikeView = new WeakReference<>(null);
  private static volatile WeakReference<View> sSegmentedDislikeDivider = new WeakReference<>(null);
  private static volatile String sActiveVideoId = "";
  private static volatile boolean sDislikeMovedFromSegmented = false;
  private static final WeakHashMap<View, ButtonState> sButtonStates = new WeakHashMap<>();
  private static final WeakHashMap<View, Boolean> sHookedRecyclers = new WeakHashMap<>();
  private static final WeakHashMap<View, Boolean> sBoundDislikePills = new WeakHashMap<>();

  private static Method sMakeComponent;
  private static Field sCurrentVideoDataField;
  private static Method sGetFetchDataMethod;
  private static Method sGetDislikeSpanMethod;

  private ActionBarHook() {}

  // ---------------------------------------------------------------- Litho entry point (called from LazilyConvertedElementPatch.hookElementList)

  public static void onElementList(List<Object> list, String identifier) {
    try {
      if (list == null || list.isEmpty() || !isVideoActionBar(identifier)) return;
      if (readBoolSetting("HIDE_ACTION_BAR", false)) return;
      if (!isPortraitWatchMode()) return;

      Context ctx = Ultra.app != null ? Ultra.app : Ultra.activity();
      if (ctx == null) return;

      boolean showTranscript = Ultra.flag(ctx, PREF_SHOW_TRANSCRIPT, true);
      boolean showSummary = Ultra.flag(ctx, PREF_SHOW_SUMMARY, true);
      boolean hideDislike = readBoolSetting("HIDE_DISLIKE_BUTTON", false);
      boolean hideLikeDislike = readBoolSetting("HIDE_LIKE_DISLIKE_BUTTON", false);

      String vid = safeVideoId();
      if (vid == null) vid = "";
      if (!vid.equals(sActiveVideoId)) {
        sActiveVideoId = vid;
        sSegmentedDislikeView = new WeakReference<>(null);
        sSegmentedDislikeDivider = new WeakReference<>(null);
      }

      // Final order: Like, Transcript, Summary, Download, then the rest (Share, Save, ...), Dislike last.
      // slots mirrors list with the button names, so indices stay in step while buttons are moved.
      List<String> names = survivingButtonNames(list, vid);
      List<String> slots = names != null ? new ArrayList<>(names) : null;
      Object standaloneDislike = null;
      int dislikeIndex = slots != null ? slots.indexOf("DISLIKE") : -1;
      if (dislikeIndex >= 0) {
        standaloneDislike = list.remove(dislikeIndex);
        slots.remove(dislikeIndex);
      }
      int likeIndex = 0;   // Like is the first button of the row when the names are unknown
      if (slots != null) {
        for (int i = 0; i < slots.size(); i++) {
          if ("LIKE".equals(slots.get(i)) || "LIKE_DISLIKE".equals(slots.get(i))) { likeIndex = i; break; }
        }
      }
      int insertAt = Math.min(likeIndex + 1, list.size());
      int downloadIndex = slots != null ? slots.indexOf("DOWNLOAD") : -1;
      if (downloadIndex >= 0 && downloadIndex != insertAt) {
        Object download = list.remove(downloadIndex);
        slots.remove(downloadIndex);
        if (downloadIndex < insertAt) insertAt--;
        list.add(insertAt, download);
        slots.add(insertAt, "DOWNLOAD");
      }

      boolean appendMovedDislike = (standaloneDislike == null) && !hideDislike && !hideLikeDislike;
      sDislikeMovedFromSegmented = appendMovedDislike;

      int rev = Ui.dark(ctx) ? 1 : 2;
      if (showTranscript) {
        Object c = makeComponent(KIND_TRANSCRIPT, vid, rev);
        if (c != null) list.add(insertAt++, c);
      }
      if (showSummary) {
        Object c = makeComponent(KIND_SUMMARY, vid, rev);
        if (c != null) list.add(insertAt, c);
      }
      if (standaloneDislike != null && !hideDislike) {
        list.add(standaloneDislike);
      } else if (appendMovedDislike) {
        Object c = makeComponent(KIND_DISLIKE, vid, rev + REVISION.get());
        if (c != null) list.add(c);
      }

      if (appendMovedDislike || hideDislike) {
        scheduleSegmentedDislikeHide(vid, hideDislike);
      }
    } catch (Throwable t) {
      Log.w(TAG, "onElementList failed", t);
    }
  }

  /** Called by ReturnYouTubeDislikePatch when deciding whether segmented Like keeps the appended dislike span. */
  public static boolean shouldMoveSegmentedDislike() {
    try {
      if (!isPortraitWatchMode()) return false;
      if (readBoolSetting("HIDE_ACTION_BAR", false)) return false;
      if (readBoolSetting("HIDE_DISLIKE_BUTTON", false)) return false;
      if (readBoolSetting("HIDE_LIKE_DISLIKE_BUTTON", false)) return false;
      return sDislikeMovedFromSegmented;
    } catch (Throwable t) {
      return false;
    }
  }

  private static boolean isVideoActionBar(String id) {
    return id != null && (id.startsWith("video_action_bar.") || id.startsWith("compactify_video_action_bar."));
  }

  private static boolean isPortraitWatchMode() {
    if (Probe.shortsOpen()) return false;
    String playerType = currentPlayerTypeName();
    if (playerType != null) {
      if (playerType.contains("FULLSCREEN")
          || "VIRTUAL_REALITY_FULLSCREEN".equals(playerType)
          || "WATCH_WHILE_PICTURE_IN_PICTURE".equals(playerType)
          || "WATCH_WHILE_MINIMIZED".equals(playerType)
          || "NONE".equals(playerType)
          || "HIDDEN".equals(playerType)) {
        return false;
      }
    }
    Activity a = Ultra.activity();
    if (a != null) {
      Configuration cfg = a.getResources().getConfiguration();
      if (cfg != null && cfg.orientation == Configuration.ORIENTATION_LANDSCAPE) {
        return false;
      }
    }
    return true;
  }

  // ---------------------------------------------------------------- Litho Component view lifecycle (called from ActionButtonComponent.smali)

  public static View createButtonView(Context context) {
    FrameLayout wrapper = new FrameLayout(context);
    wrapper.setClipToPadding(false);
    wrapper.setClipChildren(false);

    LinearLayout pill = new LinearLayout(context);
    pill.setOrientation(LinearLayout.HORIZONTAL);
    pill.setGravity(Gravity.CENTER_VERTICAL);
    pill.setClickable(true);
    pill.setFocusable(true);

    ImageView icon = new ImageView(context);
    icon.setScaleType(ImageView.ScaleType.FIT_CENTER);

    TextView label = new TextView(context);
    label.setSingleLine(true);
    label.setMaxLines(1);
    label.setIncludeFontPadding(false);
    label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);

    pill.addView(icon);
    pill.addView(label);
    wrapper.addView(pill, new FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL));

    ButtonState state = new ButtonState(wrapper, pill, icon, label);
    synchronized (sButtonStates) {
      sButtonStates.put(wrapper, state);
    }
    return wrapper;
  }

  private static final Paint sMeasurePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private static final Typeface sMediumTypeface = Typeface.create("sans-serif-medium", Typeface.NORMAL);

  public static void measureButtonView(Context context, int kind, String videoId, int widthSpec, int heightSpec, int[] outSize) {
    if (context == null) {
      outSize[0] = 0;
      outSize[1] = 0;
      return;
    }
    String text = resolveLabel(context, kind, videoId, false);
    int iconDp = 18;
    int gapDp = 6;
    int padH = dp(context, 12);
    int padEnd = dp(context, 8);
    int padV = dp(context, 6);

    int textW, textH;
    synchronized (sMeasurePaint) {
      sMeasurePaint.setTypeface(sMediumTypeface);
      sMeasurePaint.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 12f, context.getResources().getDisplayMetrics()));
      textW = (int) Math.ceil(sMeasurePaint.measureText(text));
      Paint.FontMetrics fm = sMeasurePaint.getFontMetrics();
      textH = (int) Math.ceil(fm.descent - fm.ascent);
    }
    int iconPx = dp(context, iconDp);
    int contentW = padH + iconPx + dp(context, gapDp) + textW + padH;
    int pillH = Math.max(dp(context, 32), Math.max(iconPx, textH) + padV * 2);
    int totalW = contentW + padEnd;
    int totalH = Math.max(dp(context, 48), pillH);

    int hMode = View.MeasureSpec.getMode(heightSpec);
    int hVal = View.MeasureSpec.getSize(heightSpec);
    if (hMode == View.MeasureSpec.EXACTLY && hVal > 0) totalH = hVal;

    outSize[0] = View.resolveSize(totalW, widthSpec);
    outSize[1] = View.resolveSize(totalH, heightSpec);
  }

  public static void bindButtonView(View view, int kind, String videoId) {
    ButtonState st;
    synchronized (sButtonStates) {
      st = sButtonStates.get(view);
    }
    if (st == null) return;
    Context ctx = view.getContext();
    boolean dark = Ui.dark(ctx);

    int padEnd = dp(ctx, kind == KIND_DISLIKE ? 12 : 8);
    st.wrapper.setPaddingRelative(0, 0, padEnd, 0);

    int iconPx = dp(ctx, 18);
    int gapPx = dp(ctx, 6);
    int padH = dp(ctx, 12);
    int padV = dp(ctx, 6);

    st.pill.setMinimumHeight(dp(ctx, 32));
    st.pill.setPaddingRelative(padH, padV, padH, padV);

    LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(iconPx, iconPx);
    iconLp.setMarginEnd(gapPx);
    st.icon.setLayoutParams(iconLp);

    int textColor = dark ? 0xFFF1F1F1 : 0xFF0F0F0F;
    int pillColor = dark ? 0xFF272727 : 0xFFF2F2F2;
    int rippleColor = dark ? 0x33FFFFFF : 0x1F000000;

    GradientDrawable bg = new GradientDrawable();
    bg.setShape(GradientDrawable.RECTANGLE);
    bg.setColor(pillColor);
    bg.setCornerRadius(dp(ctx, 999));
    GradientDrawable mask = new GradientDrawable();
    mask.setShape(GradientDrawable.RECTANGLE);
    mask.setColor(0xFFFFFFFF);
    mask.setCornerRadius(dp(ctx, 999));
    st.pill.setBackground(new RippleDrawable(ColorStateList.valueOf(rippleColor), bg, mask));

    st.label.setTextColor(textColor);
    st.kind = kind;
    st.videoId = videoId != null ? videoId : "";

    if (kind == KIND_DISLIKE) {
      synchronized (sBoundDislikePills) {
        sBoundDislikePills.put(view, Boolean.TRUE);
      }
      boolean selected = isDislikeSelected();
      st.icon.setImageDrawable(new ActionIcon(kind, textColor, selected));
      st.label.setText(resolveLabel(ctx, kind, st.videoId, true));
      st.pill.setContentDescription(str(ctx, "ytultra_action_dislike", "Dislike"));
      st.pill.setOnClickListener(v -> onDislikeClick(v.getContext(), st));
    } else if (kind == KIND_TRANSCRIPT) {
      st.icon.setImageDrawable(new ActionIcon(kind, textColor, false));
      String title = str(ctx, "ytultra_action_transcript", "Transcript");
      st.label.setText(title);
      st.pill.setContentDescription(title);
      st.pill.setOnClickListener(v -> onTranscriptClick(v.getContext(), st.videoId));
    } else {
      st.icon.setImageDrawable(new ActionIcon(kind, textColor, false));
      String title = str(ctx, "ytultra_action_summary", "Summary");
      st.label.setText(title);
      st.pill.setContentDescription(title);
      st.pill.setOnClickListener(v -> onSummaryClick(v.getContext(), st.videoId));
    }
  }

  public static void unbindButtonView(View view) {
    ButtonState st;
    synchronized (sButtonStates) {
      st = sButtonStates.get(view);
    }
    if (st != null) {
      st.pill.setOnClickListener(null);
    }
    synchronized (sBoundDislikePills) {
      sBoundDislikePills.remove(view);
    }
  }

  // ---------------------------------------------------------------- Click handlers

  private static void onTranscriptClick(Context ctx, String fallbackVideoId) {
    if (ctx == null) return;
    String vid = safeVideoId();
    if (vid == null || vid.isEmpty()) vid = fallbackVideoId != null ? fallbackVideoId : "";
    openTranscript(ctx, vid, safeVideoTitle());
  }

  /** Opens the transcript screen for any video (also used by the ⋮ menus). */
  static void openTranscript(Context ctx, String vid, String title) {
    if (ctx == null) return;
    if (vid == null) vid = "";
    if (vid.isEmpty()) {
      Toast.makeText(ctx, str(ctx, "ytultra_no_video_id", "No active video found"), Toast.LENGTH_SHORT).show();
      return;
    }
    Intent i = new Intent(ctx, TranscriptActivity.class);
    i.putExtra(TranscriptActivity.EXTRA_VIDEO_ID, vid);
    i.putExtra(TranscriptActivity.EXTRA_VIDEO_TITLE, title);
    if (!(ctx instanceof Activity)) {
      i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }
    ctx.startActivity(i);
    if (ctx instanceof Activity) {
      ((Activity) ctx).overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
    }
  }

  private static void onSummaryClick(Context ctx, String videoId) {
    SummaryHandoff.openFromCurrentVideo(ctx, videoId);
  }

  private static void onDislikeClick(Context ctx, ButtonState st) {
    View real = sSegmentedDislikeView.get();
    if (real == null) {
      hideSegmentedDislikeNow(st.videoId, false);
      real = sSegmentedDislikeView.get();
    }
    if (real != null) {
      try {
        real.performClick();
      } catch (Throwable t) {
        Log.w(TAG, "real dislike click failed", t);
      }
      Runnable refresh = () -> refreshDislikePill(st, ctx);
      MAIN.postDelayed(refresh, 60L);
      MAIN.postDelayed(refresh, 240L);
      MAIN.postDelayed(refresh, 700L);
    }
  }

  private static void refreshDislikePill(ButtonState st, Context ctx) {
    if (st == null || st.kind != KIND_DISLIKE) return;
    boolean dark = Ui.dark(ctx);
    int textColor = dark ? 0xFFF1F1F1 : 0xFF0F0F0F;
    boolean selected = isDislikeSelected();
    st.icon.setImageDrawable(new ActionIcon(KIND_DISLIKE, textColor, selected));
    String text = resolveLabel(ctx, KIND_DISLIKE, st.videoId, true);
    if (!text.equals(String.valueOf(st.label.getText()))) {
      st.label.setText(text);
      st.wrapper.requestLayout();
    }
  }

  private static boolean isDislikeSelected() {
    View real = sSegmentedDislikeView.get();
    return real != null && real.isSelected();
  }

  // ---------------------------------------------------------------- RYD count resolution for Dislike pill

  private static String resolveLabel(Context ctx, int kind, String videoId, boolean allowAsyncFetch) {
    if (kind == KIND_TRANSCRIPT) return str(ctx, "ytultra_action_transcript", "Transcript");
    if (kind == KIND_SUMMARY) return str(ctx, "ytultra_action_summary", "Summary");

    String fallback = str(ctx, "ytultra_action_dislike", "Dislike");
    if (!readBoolSetting("RYD_ENABLED", true)) return fallback;

    String ryd = tryReadRydCountNonBlocking(videoId);
    if (ryd != null && !ryd.isEmpty()) return ryd;

    if (allowAsyncFetch && videoId != null && !videoId.isEmpty()) {
      BG.execute(() -> {
        try {
          String fetched = fetchRydCountBlocking(videoId);
          if (fetched != null && !fetched.isEmpty()) {
            MAIN.post(() -> updateAllBoundDislikePills(videoId));
          }
        } catch (Throwable ignored) {}
      });
    }
    return fallback;
  }

  private static void updateAllBoundDislikePills(String videoId) {
    List<View> views;
    synchronized (sBoundDislikePills) {
      views = new ArrayList<>(sBoundDislikePills.keySet());
    }
    for (View v : views) {
      if (v == null || !v.isAttachedToWindow()) continue;
      ButtonState st;
      synchronized (sButtonStates) {
        st = sButtonStates.get(v);
      }
      if (st == null) continue;
      if (videoId.equals(st.videoId)) {
        refreshDislikePill(st, v.getContext());
      }
    }
  }

  private static Object getCurrentRydData(String expectedVideoId) {
    try {
      if (sCurrentVideoDataField == null) {
        Class<?> patchCls = Class.forName("app.morphe.extension.youtube.patches.utils.ReturnYouTubeDislikePatch");
        sCurrentVideoDataField = patchCls.getDeclaredField("currentVideoData");
        sCurrentVideoDataField.setAccessible(true);
      }
      Object ryd = sCurrentVideoDataField.get(null);
      if (ryd == null) return null;
      if (expectedVideoId != null && !expectedVideoId.isEmpty()) {
        Method getVid = ryd.getClass().getMethod("getVideoId");
        Object rydVid = getVid.invoke(ryd);
        if (!expectedVideoId.equals(rydVid)) return null;
      }
      return ryd;
    } catch (Throwable t) {
      return null;
    }
  }

  private static String tryReadRydCountNonBlocking(String videoId) {
    try {
      Object ryd = getCurrentRydData(videoId);
      if (ryd == null) return null;
      if (sGetFetchDataMethod == null) {
        sGetFetchDataMethod = ryd.getClass().getMethod("getFetchData", long.class);
      }
      Object voteData = sGetFetchDataMethod.invoke(ryd, 0L);
      if (voteData == null) return null;
      return formatRydFromData(ryd, "Dislike");
    } catch (Throwable t) {
      return null;
    }
  }

  private static String fetchRydCountBlocking(String videoId) {
    try {
      Object ryd = getCurrentRydData(videoId);
      if (ryd == null) return null;
      if (sGetFetchDataMethod == null) {
        sGetFetchDataMethod = ryd.getClass().getMethod("getFetchData", long.class);
      }
      Object voteData = sGetFetchDataMethod.invoke(ryd, 4000L);
      if (voteData == null) return null;
      return formatRydFromData(ryd, "Dislike");
    } catch (Throwable t) {
      return null;
    }
  }

  private static String formatRydFromData(Object ryd, String orig) {
    try {
      if (sGetDislikeSpanMethod == null) {
        sGetDislikeSpanMethod = ryd.getClass().getMethod("getDislikeSpanForRegularVideoActionButton", Spanned.class);
      }
      Object res = sGetDislikeSpanMethod.invoke(ryd, new SpannableString(orig));
      if (res != null) {
        String s = res.toString().trim();
        if (!s.isEmpty() && !s.equals(orig)) return s;
      }
    } catch (Throwable ignored) {}
    return null;
  }

  // ---------------------------------------------------------------- Segmented pill hiding / mirroring

  private static void scheduleSegmentedDislikeHide(final String videoId, final boolean hideDislike) {
    long[] delays = {0L, 40L, 120L, 280L, 600L};
    for (long d : delays) {
      MAIN.postDelayed(() -> hideSegmentedDislikeNow(videoId, hideDislike), d);
    }
  }

  private static int sTagIdCache = -1;
  private static void hideSegmentedDislikeNow(String videoId, boolean hideDislike) {
    try {
      Activity a = Ultra.activity();
      if (a == null || a.getWindow() == null) return;
      if (!isPortraitWatchMode()) return;
      if (sTagIdCache < 0) {
        sTagIdCache = a.getResources().getIdentifier("elements_accessibility_view_tag_id", "id", a.getPackageName());
      }
      int tagId = sTagIdCache;
      if (tagId == 0) return;

      View root = a.getWindow().getDecorView();
      if (!(root instanceof ViewGroup)) return;

      List<View> taggedDislikes = new ArrayList<>();
      collectTaggedViews((ViewGroup) root, tagId, "id.video.dislike", taggedDislikes);

      for (View dislikeView : taggedDislikes) {
        ViewGroup pillParent = findSegmentedContainer(dislikeView, tagId);
        if (pillParent == null) continue;
        ViewGroup rv = findAncestorRecyclerView(pillParent);
        if (rv == null) continue;

        if (dislikeView.getVisibility() != View.GONE) {
          dislikeView.setVisibility(View.GONE);
          View divider = findPrecedingDivider(pillParent, dislikeView);
          if (divider != null) {
            divider.setVisibility(View.GONE);
            sSegmentedDislikeDivider = new WeakReference<>(divider);
          }
          pillParent.requestLayout();
        }
        sSegmentedDislikeView = new WeakReference<>(dislikeView);

        attachRecyclerHookIfNeeded(rv, videoId, hideDislike);
        if (!hideDislike) {
          updateAllBoundDislikePills(videoId);
        }
      }
    } catch (Throwable t) {
      Log.w(TAG, "hideSegmentedDislikeNow failed", t);
    }
  }

  private static void attachRecyclerHookIfNeeded(final ViewGroup rv, final String videoId, final boolean hideDislike) {
    synchronized (sHookedRecyclers) {
      if (Boolean.TRUE.equals(sHookedRecyclers.get(rv))) return;
      sHookedRecyclers.put(rv, Boolean.TRUE);
    }
    rv.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
      if (sDislikeMovedFromSegmented || readBoolSetting("HIDE_DISLIKE_BUTTON", false)) {
        MAIN.post(() -> hideSegmentedDislikeNow(sActiveVideoId, readBoolSetting("HIDE_DISLIKE_BUTTON", false)));
      }
    });
  }

  private static void collectTaggedViews(ViewGroup g, int tagId, String needle, List<View> out) {
    int count = g.getChildCount();
    for (int i = 0; i < count; i++) {
      View c = g.getChildAt(i);
      if (c == null) continue;
      Object t = c.getTag(tagId);
      if (t != null && t.toString().contains(needle)) {
        out.add(c);
      }
      if (c instanceof ViewGroup) {
        collectTaggedViews((ViewGroup) c, tagId, needle, out);
      }
    }
  }

  private static boolean hasTaggedView(ViewGroup g, int tagId, String needle) {
    int count = g.getChildCount();
    for (int i = 0; i < count; i++) {
      View c = g.getChildAt(i);
      if (c == null) continue;
      Object t = c.getTag(tagId);
      if (t != null && t.toString().contains(needle)) return true;
      if (c instanceof ViewGroup && hasTaggedView((ViewGroup) c, tagId, needle)) return true;
    }
    return false;
  }

  private static ViewGroup findSegmentedContainer(View dislikeView, int tagId) {
    ViewParent p = dislikeView.getParent();
    for (int depth = 0; p instanceof ViewGroup && depth < 4; depth++) {
      ViewGroup vg = (ViewGroup) p;
      if (hasTaggedView(vg, tagId, "id.video.like")) {
        return vg;
      }
      p = vg.getParent();
    }
    return null;
  }

  private static View findPrecedingDivider(ViewGroup container, View dislikeView) {
    int idx = container.indexOfChild(dislikeView);
    if (idx <= 0) return null;
    View prev = container.getChildAt(idx - 1);
    if (prev == null || prev.isClickable()) return null;
    int maxDividerW = dp(container.getContext(), 6);
    if (prev.getWidth() > 0 && prev.getWidth() <= maxDividerW) return prev;
    return null;
  }

  private static ViewGroup findAncestorRecyclerView(View v) {
    ViewParent p = v.getParent();
    while (p instanceof ViewGroup) {
      ViewGroup vg = (ViewGroup) p;
      if (vg.getClass().getSimpleName().contains("RecyclerView")) {
        return vg;
      }
      p = vg.getParent();
    }
    return null;
  }

  // ---------------------------------------------------------------- Reflection helpers for ActionButtonsFilter / Settings / VideoInformation

  /** Names of the action bar buttons left after the hide-action-button settings, in list order; null when they can't be matched to the list. */
  private static List<String> survivingButtonNames(List<Object> list, String vid) {
    try {
      if (vid == null || vid.isEmpty()) return null;
      Class<?> filterCls = Class.forName("app.morphe.extension.youtube.patches.components.ActionButtonsFilter");
      Field fMap = filterCls.getDeclaredField("actionButtonLookup");
      fMap.setAccessible(true);
      Object mapObj = fMap.get(null);
      if (!(mapObj instanceof Map)) return null;

      List<?> rawButtons;
      synchronized (mapObj) {
        rawButtons = (List<?>) ((Map<?, ?>) mapObj).get(vid);
        if (rawButtons == null) return null;
        rawButtons = new ArrayList<>(rawButtons);
      }

      boolean hideAny = readStaticBool(filterCls, "HIDE_ACTION_BUTTON", false);
      List<String> survivingNames = new ArrayList<>(rawButtons.size());
      for (Object btn : rawButtons) {
        if (btn == null) continue;
        boolean hidden = false;
        if (hideAny) {
          Field fHide = btn.getClass().getField("shouldHide");
          hidden = fHide.getBoolean(btn);
        }
        if (!hidden) {
          survivingNames.add(((Enum<?>) btn).name());
        }
      }
      return survivingNames.size() == list.size() ? survivingNames : null;
    } catch (Throwable ignored) {}
    return null;
  }

  private static Object makeComponent(int kind, String videoId, int rev) {
    try {
      if (sMakeComponent == null) {
        Class<?> cls = Class.forName("paradox.dl.ActionButtonComponent");
        sMakeComponent = cls.getMethod("make", int.class, String.class, int.class);
      }
      return sMakeComponent.invoke(null, kind, videoId, rev);
    } catch (Throwable t) {
      Log.e(TAG, "makeComponent failed", t);
      return null;
    }
  }

  private static boolean readBoolSetting(String fieldName, boolean def) {
    try {
      Class<?> sCls = Class.forName("app.morphe.extension.youtube.settings.Settings");
      Field f = sCls.getField(fieldName);
      Object setting = f.get(null);
      if (setting == null) return def;
      Method get = setting.getClass().getMethod("get");
      Object val = get.invoke(setting);
      return val instanceof Boolean ? (Boolean) val : def;
    } catch (Throwable t) {
      return def;
    }
  }

  private static boolean readStaticBool(Class<?> cls, String fieldName, boolean def) {
    try {
      Field f = cls.getDeclaredField(fieldName);
      f.setAccessible(true);
      return f.getBoolean(null);
    } catch (Throwable t) {
      return def;
    }
  }

  static String safeVideoId() {
    try {
      Object r = Class.forName("app.morphe.extension.youtube.shared.VideoInformation")
          .getMethod("getVideoId").invoke(null);
      return r != null ? r.toString() : "";
    } catch (Throwable t) {
      return "";
    }
  }

  static String safeVideoTitle() {
    try {
      Object r = Class.forName("app.morphe.extension.youtube.shared.VideoInformation")
          .getMethod("getVideoTitle").invoke(null);
      return r != null ? r.toString() : "";
    } catch (Throwable t) {
      return "";
    }
  }

  static String safeChannelName() {
    try {
      Object r = Class.forName("app.morphe.extension.youtube.shared.VideoInformation")
          .getMethod("getChannelName").invoke(null);
      return r != null ? r.toString() : "";
    } catch (Throwable t) {
      return "";
    }
  }

  private static String currentPlayerTypeName() {
    try {
      Object cur = Class.forName("app.morphe.extension.youtube.shared.PlayerType")
          .getMethod("getCurrent").invoke(null);
      return cur instanceof Enum ? ((Enum<?>) cur).name() : null;
    } catch (Throwable t) {
      return null;
    }
  }

  private static int dp(Context c, float v) {
    return Math.round(v * c.getResources().getDisplayMetrics().density);
  }

  static String str(Context c, String name, String fallback) {
    try {
      int id = c.getResources().getIdentifier(name, "string", c.getPackageName());
      if (id != 0) return c.getString(id);
    } catch (Throwable ignored) {}
    return fallback;
  }

  // ---------------------------------------------------------------- UI state + crisp 24-unit outline vector icons

  private static final class ButtonState {
    final FrameLayout wrapper;
    final LinearLayout pill;
    final ImageView icon;
    final TextView label;
    int kind;
    String videoId = "";

    ButtonState(FrameLayout w, LinearLayout p, ImageView i, TextView l) {
      wrapper = w;
      pill = p;
      icon = i;
      label = l;
    }
  }

  static final class ActionIcon extends Drawable {
    private final int kind;
    private final boolean filled;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF rect = new RectF();

    ActionIcon(int kind, int color, boolean filled) {
      this.kind = kind;
      this.filled = filled;
      paint.setColor(color);
      paint.setStrokeCap(Paint.Cap.ROUND);
      paint.setStrokeJoin(Paint.Join.ROUND);
    }

    @Override
    public void draw(Canvas c) {
      Rect b = getBounds();
      float s = Math.min(b.width(), b.height()) / 24f;
      c.save();
      c.translate(b.left + (b.width() - 24f * s) / 2f, b.top + (b.height() - 24f * s) / 2f);
      c.scale(s, s);
      path.reset();

      if (kind == KIND_TRANSCRIPT) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.75f);
        rect.set(4.5f, 3.5f, 19.5f, 20.5f);
        c.drawRoundRect(rect, 2.2f, 2.2f, paint);
        path.moveTo(8f, 8.5f);
        path.lineTo(16f, 8.5f);
        path.moveTo(8f, 12f);
        path.lineTo(16f, 12f);
        path.moveTo(8f, 15.5f);
        path.lineTo(13.2f, 15.5f);
        c.drawPath(path, paint);
      } else if (kind == KIND_SUMMARY) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.75f);
        addSparkle(path, 10.5f, 12.5f, 6.8f, 1.9f);
        addSparkle(path, 18.2f, 6.2f, 2.8f, 0.85f);
        c.drawPath(path, paint);
      } else {
        // Thumbs down matching YouTube's action bar stroke weight; filled when active
        paint.setStyle(filled ? Paint.Style.FILL_AND_STROKE : Paint.Style.STROKE);
        paint.setStrokeWidth(1.75f);
        path.moveTo(15f, 4.5f);
        path.lineTo(7.2f, 4.5f);
        path.quadTo(5.6f, 4.5f, 5.1f, 5.9f);
        path.lineTo(3.2f, 11.4f);
        path.quadTo(2.7f, 13.3f, 4.7f, 13.5f);
        path.lineTo(10.1f, 13.5f);
        path.lineTo(9.3f, 17.8f);
        path.quadTo(9.1f, 19.0f, 10.2f, 19.8f);
        path.lineTo(11.1f, 20.3f);
        path.lineTo(15.5f, 14.2f);
        path.lineTo(15.5f, 4.5f);
        path.close();
        c.drawPath(path, paint);

        rect.set(17.5f, 4.5f, 20.5f, 14.0f);
        c.drawRoundRect(rect, 0.8f, 0.8f, paint);
      }
      c.restore();
    }

    private static void addSparkle(Path p, float cx, float cy, float r, float inner) {
      p.moveTo(cx, cy - r);
      p.quadTo(cx + inner, cy - inner, cx + r, cy);
      p.quadTo(cx + inner, cy + inner, cx, cy + r);
      p.quadTo(cx - inner, cy + inner, cx - r, cy);
      p.quadTo(cx - inner, cy - inner, cx, cy - r);
      p.close();
    }

    @Override public void setAlpha(int a) { paint.setAlpha(a); }
    @Override public void setColorFilter(ColorFilter cf) { paint.setColorFilter(cf); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
  }
}
