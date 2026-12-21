package dev.lukelefox.remoteir;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * One screen, D-pad friendly: brands on the left, the current code on the right.
 *
 * Also scriptable over adb (used for testing):
 *   am start -n dev.lukelefox.remoteir/.MainActivity --es brand LG --ei index 0 --es action test|write|inventory
 */
public class MainActivity extends Activity implements Remote.Listener {

    private static final int BG = 0xFF101418, PANEL = 0xFF1A2027, ACCENT = 0xFFF0A030,
            TEXT = 0xFFE8ECF0, DIM = 0xFF9AA5B1, OK = 0xFF6BD18A, BAD = 0xFFF07A7A;

    private Catalog catalog;
    private Remote remote;
    private Catalog.Brand brand;
    private int index;
    private UUID activeId;
    private boolean remoteKnown;
    private Intent pendingIntent;

    private ListView brandList;
    private TextView status, title, keys, hint, result, active, dbInfo;
    private Button prev, next, testUp, testDown, testPower, write, update;

    // ---------------------------------------------------------------- set up

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        buildUi();
        try {
            catalog = Catalog.load(this);
        } catch (Exception e) {
            Log.e(Remote.TAG, "catalog", e);
            result(getString(R.string.failed, e.getMessage()), BAD);
        }
        showCatalog();
        SharedPreferences sp = getPreferences(MODE_PRIVATE);
        selectBrand(sp.getString("brand", null), sp.getInt("index", 0), false);
        remote = new Remote(this, this);
        pendingIntent = getIntent();
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        pendingIntent = i;
        runIntent();
    }

    @Override
    protected void onStart() {
        super.onStart();
        remote.connect();
    }

    @Override
    protected void onStop() {
        super.onStop();
        remote.close();
        onRemoteState(Remote.STATE_IDLE, "stopped");
    }

    private void runIntent() {
        Intent i = pendingIntent;
        if (i == null || i.getStringExtra("action") == null || !remote.isReady()) return;
        pendingIntent = null;
        if (i.getStringExtra("brand") != null) {
            selectBrand(i.getStringExtra("brand"), i.getIntExtra("index", 0), false);
        }
        String a = i.getStringExtra("action");
        Log.i(Remote.TAG, "adb action " + a + " on " + label());
        if ("test".equals(a)) test(IrTable.Key.VOLUME_UP);
        else if ("write".equals(a)) write();
        else if ("inventory".equals(a)) remote.readInventory();
    }

    // ------------------------------------------------------------- behaviour

    private void showCatalog() {
        List<Catalog.Brand> items = catalog != null ? catalog.brands : new ArrayList<>();
        brandList.setAdapter(new ArrayAdapter<Catalog.Brand>(this, android.R.layout.simple_list_item_1, items) {
            @Override
            public View getView(int pos, View v, ViewGroup parent) {
                TextView t = (TextView) super.getView(pos, v, parent);
                t.setTextColor(TEXT);
                t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
                return t;
            }
        });
        if (catalog != null) {
            dbInfo.setText(getString(R.string.db, catalog.count,
                    getString(catalog.fromUpdate ? R.string.db_updated : R.string.db_builtin),
                    catalog.generated.replace('T', ' '))
                    + "\nFlipper-IRDB (CC0) · thanks to ftv-ir-manager");
        }
    }

    private void selectBrand(String name, int idx, boolean focusTest) {
        brand = null;
        if (catalog != null && name != null) {
            for (int i = 0; i < catalog.brands.size(); i++) {
                Catalog.Brand b = catalog.brands.get(i);
                if (b.name.equalsIgnoreCase(name)) {
                    brand = b;
                    brandList.setSelection(i);
                    brandList.setItemChecked(i, true);
                }
            }
        }
        index = brand == null ? 0 : Math.max(0, Math.min(idx, brand.profiles.size() - 1));
        showProfile();
        if (focusTest && brand != null) (testUp.isEnabled() ? testUp : testPower).requestFocus();
    }

    private Catalog.Profile profile() {
        return brand == null ? null : brand.profiles.get(index);
    }

    private String label() {
        Catalog.Profile p = profile();
        return p == null ? "-" : p.brand + " / " + p.model;
    }

    private void showProfile() {
        Catalog.Profile p = profile();
        if (p == null) {
            title.setText(R.string.pick_brand);
            keys.setText("");
        } else {
            title.setText(p.brand + "  ·  " + p.model);
            StringBuilder k = new StringBuilder();
            for (IrTable.Key key : IrTable.Key.values()) {
                k.append(p.has(key) ? "✓ " : "✗ ").append(key.id).append("   ");
            }
            keys.setText(getString(R.string.profile_n, index + 1, brand.profiles.size())
                    + "   ·   " + p.protocols + "\n" + getString(R.string.keys, k.toString().trim()));
            getPreferences(MODE_PRIVATE).edit().putString("brand", brand.name).putInt("index", index).apply();
        }
        showActive();
        refreshButtons();
    }

    private void showActive() {
        if (!remoteKnown) {
            active.setText("");
            return;
        }
        Catalog.Profile a = catalog != null ? catalog.find(activeId) : null;
        if (activeId == null) active.setText(R.string.active_none);
        else if (a == null) active.setText(R.string.active_other);
        else active.setText(getString(R.string.active, a.brand + " / " + a.model));
    }

    private void refreshButtons() {
        Catalog.Profile p = profile();
        boolean r = remote != null && remote.isReady();
        prev.setEnabled(p != null && index > 0);
        next.setEnabled(p != null && index < brand.profiles.size() - 1);
        testUp.setEnabled(r && p != null && p.has(IrTable.Key.VOLUME_UP));
        testDown.setEnabled(r && p != null && p.has(IrTable.Key.VOLUME_DOWN));
        testPower.setEnabled(r && p != null && p.has(IrTable.Key.POWER));
        write.setEnabled(r && p != null);
        update.setEnabled(true);
    }

    private void test(IrTable.Key k) {
        Catalog.Profile p = profile();
        if (p == null || !p.has(k)) return;
        result("", DIM);
        remote.blast(p.signal(k));
    }

    private void write() {
        Catalog.Profile p = profile();
        if (p == null) return;
        result("", DIM);
        remote.push(p.id(), p.table());
    }

    private void updateDb() {
        update.setEnabled(false);
        result(getString(R.string.updating), DIM);
        new Thread(() -> {
            try {
                Catalog c = Catalog.update(this);
                runOnUiThread(() -> {
                    String keep = brand != null ? brand.name : null;
                    catalog = c;
                    showCatalog();
                    selectBrand(keep, index, false);
                    result(getString(R.string.update_ok, c.count), OK);
                });
            } catch (Exception e) {
                Log.e(Remote.TAG, "update", e);
                String why = e.getClass().getSimpleName() + (e.getMessage() != null ? ": " + e.getMessage() : "");
                runOnUiThread(() -> {
                    result(getString(R.string.update_fail, why), BAD);
                    refreshButtons();
                });
            }
        }, "db-update").start();
    }

    private void result(String s, int color) {
        result.setText(s);
        result.setTextColor(color);
    }

    // ------------------------------------------------------- remote callbacks

    @Override
    public void onRemoteState(int state, String detail) {
        Log.i(Remote.TAG, "state " + state + " " + detail);
        switch (state) {
            case Remote.STATE_CONNECTING: status.setText(R.string.st_connecting); break;
            case Remote.STATE_READY: status.setText(getString(R.string.st_ready, detail)); break;
            case Remote.STATE_BUSY: status.setText(getString(R.string.st_busy, detail)); break;
            case Remote.STATE_NO_REMOTE: status.setText(R.string.st_none); break;
            case Remote.STATE_BT_OFF: status.setText(R.string.st_bt_off); break;
            default: status.setText(R.string.st_idle);
        }
        status.setTextColor(state == Remote.STATE_READY ? OK
                : state == Remote.STATE_NO_REMOTE || state == Remote.STATE_BT_OFF ? BAD : DIM);
        refreshButtons();
        if (state == Remote.STATE_READY) runIntent();
    }

    @Override
    public void onActiveTable(UUID id) {
        activeId = id;
        remoteKnown = true;
        Log.i(Remote.TAG, "active table " + id);
        showActive();
    }

    @Override
    public void onJobDone(boolean ok, String what) {
        Log.i(Remote.TAG, "RESULT " + (ok ? "OK " : "FAIL ") + what + " [" + label() + "]");
        if (what.startsWith("inventory")) return;
        if (!ok) result(getString(R.string.failed, what), BAD);
        else if (what.startsWith("blast")) result(getString(R.string.sent), OK);
        else result(getString(R.string.saved), OK);
    }

    // -------------------------------------------------------------------- UI

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private TextView text(float sp, int color) {
        TextView t = new TextView(this);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setPadding(0, dp(4), 0, dp(4));
        return t;
    }

    private GradientDrawable shape(int fill, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(8));
        g.setColor(fill);
        if (stroke != 0) g.setStroke(dp(3), stroke);
        return g;
    }

    private Button button(int label, View.OnClickListener l, boolean primary) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        b.setTextColor(primary ? 0xFF101418 : TEXT);
        StateListDrawable s = new StateListDrawable();
        int fill = primary ? ACCENT : 0xFF2A323C;
        s.addState(new int[]{android.R.attr.state_focused}, shape(fill, Color.WHITE));
        s.addState(new int[]{-android.R.attr.state_enabled}, shape(0xFF20262D, 0));
        s.addState(new int[]{}, shape(fill, 0));
        b.setBackground(s);
        b.setPadding(dp(16), dp(6), dp(16), dp(6));
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setOnClickListener(l);
        b.setFocusable(true);
        return b;
    }

    private LinearLayout.LayoutParams margins(int w, int h) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.setMargins(0, 0, dp(12), dp(12));
        return p;
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setPadding(dp(48), dp(27), dp(48), dp(27));

        TextView head = text(26, TEXT);
        head.setText(R.string.app_name);
        head.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(head);
        status = text(15, DIM);
        status.setText(R.string.st_idle);
        root.addView(status);

        LinearLayout cols = new LinearLayout(this);
        cols.setOrientation(LinearLayout.HORIZONTAL);
        root.addView(cols, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        left.setBackground(shape(PANEL, 0));
        left.setPadding(dp(12), dp(12), dp(12), dp(12));
        TextView lh = text(14, ACCENT);
        lh.setText(R.string.brands);
        left.addView(lh);
        brandList = new ListView(this);
        brandList.setChoiceMode(ListView.CHOICE_MODE_SINGLE);
        brandList.setSelector(shape(0xFF3A4450, ACCENT));
        brandList.setOnItemClickListener((a, v, pos, id) ->
                selectBrand(catalog.brands.get(pos).name, 0, true));
        left.addView(brandList, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1);
        lp.setMargins(0, dp(12), dp(24), 0);
        cols.addView(left, lp);

        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setPadding(0, dp(12), 0, 0);
        cols.addView(right, new LinearLayout.LayoutParams(0, -1, 2));

        title = text(22, TEXT);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        right.addView(title);
        keys = text(15, DIM);
        right.addView(keys);

        LinearLayout row1 = new LinearLayout(this);
        row1.setPadding(0, dp(12), 0, 0);
        prev = button(R.string.prev, v -> { index--; showProfile(); }, false);
        testUp = button(R.string.test_up, v -> test(IrTable.Key.VOLUME_UP), false);
        testDown = button(R.string.test_down, v -> test(IrTable.Key.VOLUME_DOWN), false);
        testPower = button(R.string.test_power, v -> test(IrTable.Key.POWER), false);
        next = button(R.string.next, v -> { index++; showProfile(); }, false);
        for (Button x : new Button[]{prev, next}) row1.addView(x, margins(-2, -2));
        right.addView(row1);
        LinearLayout row1b = new LinearLayout(this);
        for (Button x : new Button[]{testUp, testDown, testPower}) row1b.addView(x, margins(-2, -2));
        right.addView(row1b);

        write = button(R.string.write, v -> write(), true);
        right.addView(write, margins(-2, -2));

        result = text(17, OK);
        right.addView(result);
        hint = text(14, DIM);
        hint.setText(R.string.hint);
        right.addView(hint);
        active = text(15, TEXT);
        active.setPadding(0, dp(12), 0, 0);
        right.addView(active);

        View spacer = new View(this);
        right.addView(spacer, new LinearLayout.LayoutParams(1, 0, 1));
        LinearLayout row2 = new LinearLayout(this);
        row2.setGravity(Gravity.CENTER_VERTICAL);
        update = button(R.string.update_db, v -> updateDb(), false);
        row2.addView(update, margins(-2, -2));
        dbInfo = text(13, DIM);
        row2.addView(dbInfo);
        right.addView(row2);

        setContentView(root);
        brandList.requestFocus();
    }
}
