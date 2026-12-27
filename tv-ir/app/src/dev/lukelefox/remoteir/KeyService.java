package dev.lukelefox.remoteir;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;
import android.widget.Toast;

/**
 * Opens the chosen app when one of the app buttons of the remote is pressed.
 * It only looks at those buttons: every other key goes on untouched, it asks for
 * no accessibility events and it cannot read the screen.
 */
public class KeyService extends AccessibilityService {

    /** True while the app buttons screen is open: buttons go to that screen instead. */
    static volatile boolean learning;

    @Override
    protected boolean onKeyEvent(KeyEvent e) {
        if (learning || !AppButtons.isAppButton(e)) return false;
        String pkg = AppButtons.target(this, e.getScanCode());
        if (pkg == null) return false;
        if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) open(pkg);
        return true;
    }

    private void open(String pkg) {
        Intent i = AppButtons.launchIntent(this, pkg);
        try {
            if (i != null) {
                startActivity(i);
                return;
            }
        } catch (RuntimeException ex) {
            AppLog.e("app button: " + ex);
        }
        Toast.makeText(this, getString(R.string.ab_missing, pkg), Toast.LENGTH_LONG).show();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) { }

    @Override
    public void onInterrupt() { }
}
