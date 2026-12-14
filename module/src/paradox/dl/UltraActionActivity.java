package paradox.dl;
import android.app.Activity; import android.os.Bundle; import android.widget.Toast;
/** v10.13: one-tap actions from Settings -> YouTube Ultra (no screen of its own). v10.26: "summary_app" shows the Summary app list. */
public class UltraActionActivity extends Activity {
  @Override protected void onCreate(Bundle b){ super.onCreate(b); String d=getIntent().getStringExtra("do");
    if ("summary_app".equals(d)) { SummaryHandoff.pick(this, false, null, this::close); return; }
    if ("clear_seen".equals(d)) { int n=Ultra.seenCount(); Ultra.clearSeen(this); Toast.makeText(this, n==0? "The seen list was already empty": "Cleared "+n+" seen Shorts", Toast.LENGTH_SHORT).show(); }
    close(); }
  void close(){ if (isFinishing()) return; finish(); overridePendingTransition(0,0); }
}
