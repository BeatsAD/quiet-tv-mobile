package home.quiet.mobile.qafixture;

import android.app.Activity;
import android.os.Bundle;
import android.view.KeyEvent;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Isolated emulator target. It has no HOME role, network access or device permissions. */
public class MainActivity extends Activity {
    private TextView keys;
    private int count;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        var saved = getSharedPreferences("qa_state", MODE_PRIVATE);
        String marker = saved.getString("marker", null);
        if (marker == null) {
            marker = java.util.UUID.randomUUID().toString();
            saved.edit().putString("marker", marker).commit();
        }
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(48, 32, 48, 32);
        TextView title = new TextView(this);
        title.setText("QuietTV mobile QA target\nSaved marker: " + marker);
        title.setTextSize(22);
        content.addView(title);
        keys = new TextView(this);
        keys.setText("Keys: 0");
        content.addView(keys);
        EditText input = new EditText(this);
        input.setHint("Remote input");
        input.setSingleLine(true);
        content.addView(input);
        setContentView(content);
        input.requestFocus();
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            keys.setText("Keys: " + (++count) + "  Last: " + event.getKeyCode());
        }
        return super.dispatchKeyEvent(event);
    }
}
