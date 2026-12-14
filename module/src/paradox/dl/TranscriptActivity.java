package paradox.dl;

import android.app.Activity;
import android.app.Dialog;
import android.view.Window;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import java.util.Collections;
import java.util.List;

/**
 * Pure-black full-screen transcript viewer with With/Without timestamps pill toggle.
 */
public class TranscriptActivity extends Activity {
  public static final String EXTRA_VIDEO_ID = "video_id";
  public static final String EXTRA_VIDEO_TITLE = "video_title";
  public static final String PREF_SHOW_TIMESTAMPS = "transcript_show_timestamps";

  private static final int BG_BLACK = 0xFF000000;
  private static final int TEXT_PRIMARY = 0xFFF5F5F5;
  private static final int TEXT_SECONDARY = 0xFFA0A0A0;
  private static final int TEXT_MUTED = 0xFF7A7A7A;
  private static final int LINE_DIVIDER = 0x1FFFFFFF;
  private static final int PILL_BORDER = 0x2BFFFFFF;
  private static final int PILL_ACTIVE_FILL = 0x24FFFFFF;
  private static final int PILL_ACTIVE_BORDER = 0x3DFFFFFF;
  private static final int RIPPLE_WHITE = 0x26FFFFFF;

  private final Handler main = new Handler(Looper.getMainLooper());
  private String videoId = "";
  private String videoTitle = "";
  private boolean showTimestamps = true;

  private LinearLayout rootLayout;
  private LinearLayout headerLayout;
  private LinearLayout bodyHolder;
  private TextView titleView;
  private TextView pillWithView;
  private TextView pillWithoutView;
  private LinearLayout metaRow;
  private TextView autoGenBadge;
  private TextView langChip;
  private ImageButton copyBtn;

  private ListView listView;
  private TranscriptAdapter adapter;
  private LinearLayout stateBox;
  private ProgressBar spinner;
  private TextView stateTitle;
  private TextView stateSub;
  private TextView retryBtn;

  private TranscriptRepo.Result currentResult;
  private TranscriptRepo.Track selectedTrackOverride;
  private int loadSeq = 0;
  private Object backCallbackObj;

  private int dp(float v) {
    return Ui.dp(this, v);
  }

  private String str(String name, String fallback) {
    return ActionBarHook.str(this, name, fallback);
  }

  @Override
  protected void onCreate(Bundle savedInstanceState) {
    super.onCreate(savedInstanceState);
    getWindow().setBackgroundDrawable(new ColorDrawable(BG_BLACK));
    Ui.edgeToEdge(this, false, false);

    SharedPreferences prefs = getSharedPreferences(Ultra.PREFS, Context.MODE_PRIVATE);
    showTimestamps = prefs.getBoolean(PREF_SHOW_TIMESTAMPS, true);
    if (savedInstanceState != null) {
      if (savedInstanceState.containsKey(PREF_SHOW_TIMESTAMPS)) {
        showTimestamps = savedInstanceState.getBoolean(PREF_SHOW_TIMESTAMPS, showTimestamps);
      }
      String savedVid = savedInstanceState.getString(EXTRA_VIDEO_ID);
      if (savedVid != null && !savedVid.isEmpty()) videoId = savedVid;
      String savedTitle = savedInstanceState.getString(EXTRA_VIDEO_TITLE);
      if (savedTitle != null) videoTitle = savedTitle;
    }

    if (videoId.isEmpty() && getIntent() != null) {
      String id = getIntent().getStringExtra(EXTRA_VIDEO_ID);
      String t = getIntent().getStringExtra(EXTRA_VIDEO_TITLE);
      if (id != null) videoId = id.trim();
      if (t != null) videoTitle = t.trim();
    }

    buildUi();
    registerBackCallback();
    updatePillAppearance();
    loadTranscript(false);
  }

  @Override
  protected void onDestroy() {
    unregisterBackCallback();
    super.onDestroy();
  }

  private void registerBackCallback() {
    if (Build.VERSION.SDK_INT < 33) return;
    try {
      Class<?> cbCls = Class.forName("android.window.OnBackInvokedCallback");
      Object proxy =
          java.lang.reflect.Proxy.newProxyInstance(
              cbCls.getClassLoader(),
              new Class<?>[] {cbCls},
              (p, m, args) -> {
                if ("onBackInvoked".equals(m.getName())) closeViewer();
                return null;
              });
      Object disp = getClass().getMethod("getOnBackInvokedDispatcher").invoke(this);
      disp.getClass().getMethod("registerOnBackInvokedCallback", int.class, cbCls).invoke(disp, 0, proxy);
      backCallbackObj = proxy;
    } catch (Throwable ignored) {}
  }

  private void unregisterBackCallback() {
    if (Build.VERSION.SDK_INT < 33 || backCallbackObj == null) return;
    try {
      Class<?> cbCls = Class.forName("android.window.OnBackInvokedCallback");
      Object disp = getClass().getMethod("getOnBackInvokedDispatcher").invoke(this);
      disp.getClass().getMethod("unregisterOnBackInvokedCallback", cbCls).invoke(disp, backCallbackObj);
    } catch (Throwable ignored) {}
    backCallbackObj = null;
  }

  @Override
  protected void onSaveInstanceState(Bundle outState) {
    super.onSaveInstanceState(outState);
    outState.putBoolean(PREF_SHOW_TIMESTAMPS, showTimestamps);
    outState.putString(EXTRA_VIDEO_ID, videoId);
    outState.putString(EXTRA_VIDEO_TITLE, videoTitle);
  }

  @Override
  public void onBackPressed() {
    closeViewer();
  }

  private void closeViewer() {
    finish();
    overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
  }

  private void buildUi() {
    rootLayout = new LinearLayout(this);
    rootLayout.setOrientation(LinearLayout.VERTICAL);
    rootLayout.setBackgroundColor(BG_BLACK);

    // 1. Top bar: Back arrow + single-line ellipsised title + Copy icon
    headerLayout = new LinearLayout(this);
    headerLayout.setOrientation(LinearLayout.VERTICAL);
    headerLayout.setBackgroundColor(BG_BLACK);

    LinearLayout topRow = new LinearLayout(this);
    topRow.setOrientation(LinearLayout.HORIZONTAL);
    topRow.setGravity(Gravity.CENTER_VERTICAL);
    topRow.setPadding(dp(8), dp(6), dp(8), dp(6));

    ImageButton backBtn = new ImageButton(this);
    backBtn.setImageDrawable(new Ui.Icon(Ui.I_BACK, TEXT_PRIMARY));
    backBtn.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
    backBtn.setContentDescription(str("ytultra_transcript_back", "Back"));
    backBtn.setBackground(circleRipple());
    backBtn.setPadding(dp(11), dp(11), dp(11), dp(11));
    backBtn.setOnClickListener(v -> closeViewer());
    topRow.addView(backBtn, new LinearLayout.LayoutParams(dp(44), dp(44)));

    titleView = new TextView(this);
    titleView.setText(videoTitle.isEmpty() ? str("ytultra_action_transcript", "Transcript") : videoTitle);
    titleView.setTextColor(TEXT_PRIMARY);
    titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
    titleView.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    titleView.setSingleLine(true);
    titleView.setMaxLines(1);
    titleView.setEllipsize(TextUtils.TruncateAt.END);
    titleView.setPadding(dp(8), 0, dp(8), 0);
    LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
    topRow.addView(titleView, titleLp);

    copyBtn = new ImageButton(this);
    copyBtn.setImageDrawable(new CopyIcon(TEXT_PRIMARY));
    copyBtn.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
    copyBtn.setContentDescription(str("ytultra_transcript_copy", "Copy transcript"));
    copyBtn.setBackground(circleRipple());
    copyBtn.setPadding(dp(11), dp(11), dp(11), dp(11));
    copyBtn.setVisibility(View.INVISIBLE);
    copyBtn.setOnClickListener(v -> copyCurrentTranscript());
    topRow.addView(copyBtn, new LinearLayout.LayoutParams(dp(44), dp(44)));

    headerLayout.addView(topRow, new LinearLayout.LayoutParams(-1, -2));

    // 2. Pill toggle directly under top bar
    LinearLayout controlsWrap = new LinearLayout(this);
    controlsWrap.setOrientation(LinearLayout.VERTICAL);
    controlsWrap.setPadding(dp(16), dp(4), dp(16), dp(12));

    LinearLayout pillGroup = new LinearLayout(this);
    pillGroup.setOrientation(LinearLayout.HORIZONTAL);
    pillGroup.setPadding(dp(3), dp(3), dp(3), dp(3));
    GradientDrawable pillShell = new GradientDrawable();
    pillShell.setShape(GradientDrawable.RECTANGLE);
    pillShell.setColor(BG_BLACK);
    pillShell.setCornerRadius(dp(999));
    pillShell.setStroke(Math.max(1, dp(1)), PILL_BORDER);
    pillGroup.setBackground(pillShell);

    pillWithView = makePillOption(str("ytultra_transcript_with_timestamps", "With timestamps"));
    pillWithoutView = makePillOption(str("ytultra_transcript_without_timestamps", "Without timestamps"));
    pillWithView.setOnClickListener(v -> setMode(true));
    pillWithoutView.setOnClickListener(v -> setMode(false));

    LinearLayout.LayoutParams segLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
    pillGroup.addView(pillWithView, segLp);
    pillGroup.addView(pillWithoutView, segLp);
    controlsWrap.addView(pillGroup, new LinearLayout.LayoutParams(-1, -2));

    metaRow = new LinearLayout(this);
    metaRow.setOrientation(LinearLayout.HORIZONTAL);
    metaRow.setGravity(Gravity.CENTER_VERTICAL);
    metaRow.setPadding(dp(4), dp(8), dp(4), 0);
    metaRow.setVisibility(View.GONE);

    autoGenBadge = new TextView(this);
    autoGenBadge.setText(str("ytultra_transcript_auto_generated", "Auto-generated"));
    autoGenBadge.setTextColor(TEXT_MUTED);
    autoGenBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
    autoGenBadge.setVisibility(View.GONE);
    metaRow.addView(autoGenBadge, new LinearLayout.LayoutParams(0, -2, 1f));

    langChip = new TextView(this);
    langChip.setTextColor(TEXT_SECONDARY);
    langChip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
    langChip.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    langChip.setPadding(dp(10), dp(4), dp(10), dp(4));
    langChip.setBackground(outlinePillRipple(0x24FFFFFF));
    langChip.setVisibility(View.GONE);
    langChip.setOnClickListener(v -> showLanguagePicker());
    metaRow.addView(langChip, new LinearLayout.LayoutParams(-2, -2));

    controlsWrap.addView(metaRow, new LinearLayout.LayoutParams(-1, -2));
    headerLayout.addView(controlsWrap, new LinearLayout.LayoutParams(-1, -2));

    View topDivider = new View(this);
    topDivider.setBackgroundColor(LINE_DIVIDER);
    headerLayout.addView(topDivider, new LinearLayout.LayoutParams(-1, Math.max(1, dp(0.6f))));

    rootLayout.addView(headerLayout, new LinearLayout.LayoutParams(-1, -2));

    // 3. Body frame: scrollable list OR centered loading/empty/error states
    bodyHolder = new LinearLayout(this);
    bodyHolder.setOrientation(LinearLayout.VERTICAL);
    bodyHolder.setBackgroundColor(BG_BLACK);
    FrameLayout stack = new FrameLayout(this);

    listView = new ListView(this);
    listView.setBackgroundColor(BG_BLACK);
    listView.setDivider(null);
    listView.setDividerHeight(0);
    listView.setSelector(new ColorDrawable(0x00000000));
    listView.setCacheColorHint(BG_BLACK);
    listView.setClipToPadding(false);
    listView.setPadding(0, dp(6), 0, dp(16));
    listView.setVisibility(View.GONE);
    adapter = new TranscriptAdapter();
    listView.setAdapter(adapter);
    stack.addView(listView, new FrameLayout.LayoutParams(-1, -1));

    stateBox = new LinearLayout(this);
    stateBox.setOrientation(LinearLayout.VERTICAL);
    stateBox.setGravity(Gravity.CENTER);
    stateBox.setPadding(dp(32), dp(32), dp(32), dp(32));

    spinner = new ProgressBar(this);
    spinner.setIndeterminate(true);
    if (Build.VERSION.SDK_INT >= 21) {
      spinner.setIndeterminateTintList(ColorStateList.valueOf(TEXT_PRIMARY));
    }
    stateBox.addView(spinner, new LinearLayout.LayoutParams(dp(36), dp(36)));

    stateTitle = new TextView(this);
    stateTitle.setTextColor(TEXT_PRIMARY);
    stateTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
    stateTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    stateTitle.setGravity(Gravity.CENTER);
    LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(-2, -2);
    stLp.topMargin = dp(14);
    stateBox.addView(stateTitle, stLp);

    stateSub = new TextView(this);
    stateSub.setTextColor(TEXT_SECONDARY);
    stateSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
    stateSub.setGravity(Gravity.CENTER);
    LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(-2, -2);
    subLp.topMargin = dp(6);
    stateBox.addView(stateSub, subLp);

    retryBtn = new TextView(this);
    retryBtn.setText(str("ytultra_transcript_retry", "Retry"));
    retryBtn.setTextColor(TEXT_PRIMARY);
    retryBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
    retryBtn.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    retryBtn.setPadding(dp(22), dp(10), dp(22), dp(10));
    retryBtn.setBackground(outlinePillRipple(0x40FFFFFF));
    retryBtn.setOnClickListener(v -> loadTranscript(true));
    LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(-2, -2);
    rLp.topMargin = dp(18);
    stateBox.addView(retryBtn, rLp);

    stack.addView(stateBox, new FrameLayout.LayoutParams(-1, -1));
    bodyHolder.addView(stack, new LinearLayout.LayoutParams(-1, -1));
    rootLayout.addView(bodyHolder, new LinearLayout.LayoutParams(-1, 0, 1f));

    setContentView(rootLayout);

    Ui.onInsets(
        rootLayout,
        (top, bottom, left, right) -> {
          headerLayout.setPadding(left, top, right, 0);
          listView.setPadding(left, dp(6), right, bottom + dp(18));
          stateBox.setPadding(left + dp(32), dp(32), right + dp(32), bottom + dp(32));
        });
  }

  private TextView makePillOption(String text) {
    TextView tv = new TextView(this);
    tv.setText(text);
    tv.setGravity(Gravity.CENTER);
    tv.setMaxLines(2);
    tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
    tv.setMinHeight(dp(36));
    tv.setPadding(dp(12), dp(8), dp(12), dp(8));
    tv.setClickable(true);
    tv.setFocusable(true);
    return tv;
  }

  private void setMode(boolean withTimestamps) {
    if (showTimestamps == withTimestamps) return;
    showTimestamps = withTimestamps;
    getSharedPreferences(Ultra.PREFS, Context.MODE_PRIVATE)
        .edit()
        .putBoolean(PREF_SHOW_TIMESTAMPS, withTimestamps)
        .apply();
    updatePillAppearance();
    renderData();
  }

  private void updatePillAppearance() {
    styleSegment(pillWithView, showTimestamps);
    styleSegment(pillWithoutView, !showTimestamps);
  }

  private void styleSegment(TextView tv, boolean active) {
    tv.setTextColor(active ? TEXT_PRIMARY : TEXT_SECONDARY);
    tv.setTypeface(
        active
            ? Typeface.create("sans-serif-medium", Typeface.NORMAL)
            : Typeface.create("sans-serif", Typeface.NORMAL));
    GradientDrawable bg = new GradientDrawable();
    bg.setShape(GradientDrawable.RECTANGLE);
    bg.setCornerRadius(dp(999));
    if (active) {
      bg.setColor(PILL_ACTIVE_FILL);
      bg.setStroke(Math.max(1, dp(0.75f)), PILL_ACTIVE_BORDER);
    } else {
      bg.setColor(0x00000000);
    }
    GradientDrawable mask = new GradientDrawable();
    mask.setShape(GradientDrawable.RECTANGLE);
    mask.setCornerRadius(dp(999));
    mask.setColor(0xFFFFFFFF);
    tv.setBackground(new RippleDrawable(ColorStateList.valueOf(RIPPLE_WHITE), bg, mask));
  }

  private void loadTranscript(boolean forceReload) {
    final int seq = ++loadSeq;
    showLoading();
    TranscriptRepo.loadAsync(
        videoId,
        selectedTrackOverride,
        forceReload,
        res ->
            main.post(
                () -> {
                  if (seq != loadSeq || isFinishing() || isDestroyed()) return;
                  currentResult = res;
                  if (res.status == TranscriptRepo.Status.OK) {
                    renderData();
                    listView.setSelection(0);
                  } else if (res.status == TranscriptRepo.Status.EMPTY) {
                    showEmpty();
                  } else {
                    showError(res.errorMessage);
                  }
                }));
  }

  private void showLoading() {
    listView.setVisibility(View.GONE);
    copyBtn.setVisibility(View.INVISIBLE);
    metaRow.setVisibility(View.GONE);
    stateBox.setVisibility(View.VISIBLE);
    spinner.setVisibility(View.VISIBLE);
    stateTitle.setText(str("ytultra_transcript_loading", "Loading transcript\u2026"));
    stateSub.setVisibility(View.GONE);
    retryBtn.setVisibility(View.GONE);
  }

  private void showEmpty() {
    listView.setVisibility(View.GONE);
    copyBtn.setVisibility(View.INVISIBLE);
    metaRow.setVisibility(View.GONE);
    stateBox.setVisibility(View.VISIBLE);
    spinner.setVisibility(View.GONE);
    stateTitle.setText(str("ytultra_transcript_empty", "No transcript available for this video"));
    stateSub.setVisibility(View.GONE);
    retryBtn.setVisibility(View.GONE);
  }

  private void showError(String msg) {
    listView.setVisibility(View.GONE);
    copyBtn.setVisibility(View.INVISIBLE);
    metaRow.setVisibility(View.GONE);
    stateBox.setVisibility(View.VISIBLE);
    spinner.setVisibility(View.GONE);
    stateTitle.setText(str("ytultra_transcript_error", "Couldn't load transcript"));
    if (msg != null && !msg.trim().isEmpty()) {
      stateSub.setText(msg.trim());
      stateSub.setVisibility(View.VISIBLE);
    } else {
      stateSub.setVisibility(View.GONE);
    }
    retryBtn.setVisibility(View.VISIBLE);
  }

  private void renderData() {
    if (currentResult == null || currentResult.status != TranscriptRepo.Status.OK) return;
    stateBox.setVisibility(View.GONE);
    listView.setVisibility(View.VISIBLE);
    copyBtn.setVisibility(View.VISIBLE);

    boolean isAuto = currentResult.selectedTrack != null && currentResult.selectedTrack.autoGenerated;
    boolean multiTracks = currentResult.tracks.size() > 1;
    if (isAuto || multiTracks) {
      metaRow.setVisibility(View.VISIBLE);
      autoGenBadge.setVisibility(isAuto ? View.VISIBLE : View.INVISIBLE);
      if (multiTracks && currentResult.selectedTrack != null) {
        langChip.setText(currentResult.selectedTrack.displayName + " \u25BE");
        langChip.setVisibility(View.VISIBLE);
      } else {
        langChip.setVisibility(View.GONE);
      }
    } else {
      metaRow.setVisibility(View.GONE);
    }

    if (showTimestamps) {
      listView.setDivider(new ColorDrawable(0x14FFFFFF));
      listView.setDividerHeight(1);
      adapter.setSegments(currentResult.segments);
    } else {
      listView.setDivider(null);
      listView.setDividerHeight(0);
      adapter.setParagraphs(TranscriptRepo.buildParagraphs(currentResult.segments));
    }
  }

  private void copyCurrentTranscript() {
    if (currentResult == null || currentResult.status != TranscriptRepo.Status.OK) return;
    String text =
        showTimestamps
            ? TranscriptRepo.formatWithTimestamps(currentResult.segments)
            : TranscriptRepo.formatWithoutTimestamps(currentResult.segments);
    if (text.isEmpty()) return;
    try {
      ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
      if (cm != null) {
        cm.setPrimaryClip(ClipData.newPlainText("Transcript", text));
      }
      Toast.makeText(this, str("ytultra_transcript_copied", "Transcript copied"), Toast.LENGTH_SHORT).show();
    } catch (Throwable ignored) {}
  }

  private void showLanguagePicker() {
    if (currentResult == null || currentResult.tracks.size() <= 1) return;
    final List<TranscriptRepo.Track> tracks = currentResult.tracks;
    final Dialog dlg = new Dialog(this);
    dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
    if (dlg.getWindow() != null) {
      dlg.getWindow().setBackgroundDrawable(new ColorDrawable(0x00000000));
    }

    LinearLayout sheet = new LinearLayout(this);
    sheet.setOrientation(LinearLayout.VERTICAL);
    sheet.setPadding(0, dp(16), 0, dp(12));
    GradientDrawable bg = new GradientDrawable();
    bg.setShape(GradientDrawable.RECTANGLE);
    bg.setColor(BG_BLACK);
    bg.setCornerRadius(dp(18));
    bg.setStroke(Math.max(1, dp(1)), PILL_BORDER);
    sheet.setBackground(bg);

    TextView heading = new TextView(this);
    heading.setText(str("ytultra_transcript_languages", "Select language"));
    heading.setTextColor(TEXT_PRIMARY);
    heading.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
    heading.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    heading.setPadding(dp(20), dp(4), dp(20), dp(12));
    sheet.addView(heading);

    android.widget.ScrollView sv = new android.widget.ScrollView(this);
    LinearLayout list = new LinearLayout(this);
    list.setOrientation(LinearLayout.VERTICAL);
    String activeUrl = currentResult.selectedTrack != null ? currentResult.selectedTrack.url : "";
    for (int i = 0; i < tracks.size(); i++) {
      final TranscriptRepo.Track t = tracks.get(i);
      boolean active = t.url.equals(activeUrl);
      LinearLayout row = new LinearLayout(this);
      row.setOrientation(LinearLayout.HORIZONTAL);
      row.setGravity(Gravity.CENTER_VERTICAL);
      row.setMinimumHeight(dp(48));
      row.setPadding(dp(20), dp(10), dp(20), dp(10));
      row.setBackground(rowRipple());

      TextView label = new TextView(this);
      String txt = t.displayName + (t.autoGenerated ? " \u00B7 " + str("ytultra_transcript_auto_generated", "Auto-generated") : "");
      label.setText(txt);
      label.setTextColor(active ? TEXT_PRIMARY : TEXT_SECONDARY);
      label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
      label.setTypeface(active ? Typeface.create("sans-serif-medium", Typeface.NORMAL) : Typeface.DEFAULT);
      row.addView(label, new LinearLayout.LayoutParams(0, -2, 1f));

      if (active) {
        ImageView check = new ImageView(this);
        check.setImageDrawable(new Ui.Icon(Ui.I_CHECK, TEXT_PRIMARY));
        row.addView(check, new LinearLayout.LayoutParams(dp(18), dp(18)));
      }
      row.setOnClickListener(v -> {
        dlg.dismiss();
        selectedTrackOverride = t;
        loadTranscript(true);
      });
      list.addView(row);
    }
    sv.addView(list);
    sheet.addView(sv, new LinearLayout.LayoutParams(dp(300), -2));
    dlg.setContentView(sheet);
    dlg.show();
  }

  private void seekToSegment(TranscriptRepo.Segment seg) {
    if (seg == null) return;
    try {
      Class.forName("app.morphe.extension.youtube.shared.VideoInformation")
          .getMethod("seekTo", long.class)
          .invoke(null, seg.startMs);
      String ts = TranscriptRepo.formatTimestamp(seg.startMs);
      String fmt = str("ytultra_transcript_seeked", "Jumped to %s");
      Toast.makeText(this, fmt.contains("%s") ? String.format(fmt, ts) : (fmt + " " + ts), Toast.LENGTH_SHORT).show();
    } catch (Throwable ignored) {}
  }

  private Drawable circleRipple() {
    GradientDrawable mask = new GradientDrawable();
    mask.setShape(GradientDrawable.OVAL);
    mask.setColor(0xFFFFFFFF);
    return new RippleDrawable(ColorStateList.valueOf(RIPPLE_WHITE), null, mask);
  }

  private Drawable outlinePillRipple(int strokeColor) {
    GradientDrawable bg = new GradientDrawable();
    bg.setShape(GradientDrawable.RECTANGLE);
    bg.setColor(BG_BLACK);
    bg.setCornerRadius(dp(999));
    bg.setStroke(Math.max(1, dp(0.75f)), strokeColor);
    GradientDrawable mask = new GradientDrawable();
    mask.setShape(GradientDrawable.RECTANGLE);
    mask.setCornerRadius(dp(999));
    mask.setColor(0xFFFFFFFF);
    return new RippleDrawable(ColorStateList.valueOf(RIPPLE_WHITE), bg, mask);
  }

  private Drawable rowRipple() {
    GradientDrawable mask = new GradientDrawable();
    mask.setShape(GradientDrawable.RECTANGLE);
    mask.setColor(0xFFFFFFFF);
    return new RippleDrawable(ColorStateList.valueOf(0x18FFFFFF), null, mask);
  }

  // ---------------------------------------------------------------- ListView adapter

  private final class TranscriptAdapter extends BaseAdapter {
    private boolean timestamped = true;
    private List<TranscriptRepo.Segment> segments = Collections.emptyList();
    private List<String> paragraphs = Collections.emptyList();

    void setSegments(List<TranscriptRepo.Segment> segs) {
      timestamped = true;
      segments = segs == null ? Collections.<TranscriptRepo.Segment>emptyList() : segs;
      paragraphs = Collections.emptyList();
      notifyDataSetChanged();
    }

    void setParagraphs(List<String> paras) {
      timestamped = false;
      paragraphs = paras == null ? Collections.<String>emptyList() : paras;
      segments = Collections.emptyList();
      notifyDataSetChanged();
    }

    @Override
    public int getViewTypeCount() {
      return 2;
    }

    @Override
    public int getItemViewType(int position) {
      return timestamped ? 0 : 1;
    }

    @Override
    public int getCount() {
      return timestamped ? segments.size() : paragraphs.size();
    }

    @Override
    public Object getItem(int position) {
      return timestamped ? segments.get(position) : paragraphs.get(position);
    }

    @Override
    public long getItemId(int position) {
      return position;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
      if (timestamped) {
        RowHolder h;
        if (convertView == null || !(convertView.getTag() instanceof RowHolder)) {
          LinearLayout row = new LinearLayout(TranscriptActivity.this);
          row.setOrientation(LinearLayout.HORIZONTAL);
          row.setGravity(Gravity.TOP);
          row.setPadding(dp(16), dp(11), dp(16), dp(11));
          row.setMinimumHeight(dp(44));
          row.setBackground(rowRipple());

          TextView ts = new TextView(TranscriptActivity.this);
          ts.setTextColor(TEXT_SECONDARY);
          ts.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
          ts.setTypeface(Typeface.MONOSPACE);
          ts.setMinWidth(dp(56));
          ts.setPadding(0, dp(2), dp(14), 0);

          TextView body = new TextView(TranscriptActivity.this);
          body.setTextColor(TEXT_PRIMARY);
          body.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
          body.setLineSpacing(0f, 1.32f);

          row.addView(ts, new LinearLayout.LayoutParams(-2, -2));
          row.addView(body, new LinearLayout.LayoutParams(0, -2, 1f));
          h = new RowHolder(row, ts, body);
          row.setTag(h);
          convertView = row;
        } else {
          h = (RowHolder) convertView.getTag();
        }
        final TranscriptRepo.Segment seg = segments.get(position);
        h.ts.setText(TranscriptRepo.formatTimestamp(seg.startMs));
        h.body.setText(seg.text);
        h.row.setOnClickListener(v -> seekToSegment(seg));
        return convertView;
      } else {
        TextView para;
        if (convertView == null || !(convertView instanceof TextView)) {
          para = new TextView(TranscriptActivity.this);
          para.setTextColor(TEXT_PRIMARY);
          para.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
          para.setLineSpacing(0f, 1.48f);
          para.setPadding(dp(18), dp(10), dp(18), dp(10));
          para.setTextIsSelectable(true);
          convertView = para;
        } else {
          para = (TextView) convertView;
        }
        para.setText(paragraphs.get(position));
        return convertView;
      }
    }
  }

  private static final class RowHolder {
    final LinearLayout row;
    final TextView ts;
    final TextView body;

    RowHolder(LinearLayout row, TextView ts, TextView body) {
      this.row = row;
      this.ts = ts;
      this.body = body;
    }
  }

  private static final class CopyIcon extends Drawable {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();

    CopyIcon(int color) {
      paint.setColor(color);
      paint.setStyle(Paint.Style.STROKE);
      paint.setStrokeWidth(1.75f);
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
      c.drawRoundRect(new android.graphics.RectF(8.5f, 8.5f, 19.5f, 20.5f), 2f, 2f, paint);
      path.moveTo(15.5f, 8.5f);
      path.lineTo(15.5f, 5.5f);
      path.quadTo(15.5f, 3.5f, 13.5f, 3.5f);
      path.lineTo(6.5f, 3.5f);
      path.quadTo(4.5f, 3.5f, 4.5f, 5.5f);
      path.lineTo(4.5f, 14.5f);
      path.quadTo(4.5f, 16.5f, 6.5f, 16.5f);
      path.lineTo(8.5f, 16.5f);
      c.drawPath(path, paint);
      c.restore();
    }

    @Override public void setAlpha(int a) { paint.setAlpha(a); }
    @Override public void setColorFilter(ColorFilter cf) { paint.setColorFilter(cf); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
  }
}
