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
 * It stays in memory all the time, so it has its own small process (:keys) without the UI.
 */
public class KeyService extends AccessibilityService {

    @Override
    protected boolean onKeyEvent(KeyEvent e) {
        if (!AppButtons.isAppButton(e)) return false;
        String pkg = AppButtons.target(this, e.getScanCode());
        if (pkg == null || AppButtons.learning(this)) return false;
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
