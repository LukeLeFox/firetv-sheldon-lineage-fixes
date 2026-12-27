package dev.lukelefox.remoteir;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.provider.Settings;
import android.text.SpannableString;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Screens: home, guided setup (brand, then key-by-key test), manual setup.
 * The live log opens on request from the header.
 *
 * Scriptable over adb only (the .Script alias needs a permission that apps cannot get):
 *   am start -n dev.lukelefox.remoteir/.Script --es action ACTION [--es brand LG --ei index 0]
 *   ACTION = test | write | inventory | clear | guided | yes | no | manual | home | buttons | log
 */
public class MainActivity extends Activity implements Remote.Listener {

    private static final int BG = 0xFF101418, PANEL = 0xFF1A2027, ACCENT = 0xFFF0A030,
            TEXT = 0xFFE8ECF0, DIM = 0xFF9AA5B1, OK = 0xFF6BD18A, BAD = 0xFFF07A7A;

    private static final int HOME = 0, MANUAL = 1, G_BRAND = 2, G_TEST = 3, G_END = 4, BUTTONS = 5;
    private static final IrTable.Key[] GUIDED_ORDER = {
            IrTable.Key.VOLUME_UP, IrTable.Key.VOLUME_DOWN, IrTable.Key.MUTE};

    private Catalog catalog;
    private Remote remote;
    private SharedPreferences prefs;
    private int screen = HOME;
    private Catalog.Brand brand;
    private int index;
    private UUID activeId;
    private boolean remoteKnown;
    private Intent pendingIntent;
    private Runnable afterJob;

    // guided state
    private final List<IrTable.Key> gKeys = new ArrayList<>();
    private int gStep;
    /**
     * Power is not blasted by the app: switching the TV off sends the Fire TV to standby
     * and stops the app. The code is saved first, then the user tries the real Power key.
     */
    private boolean gWaiting, gSaving, gPendingSend, gPendingSave, gSaveFailed, gPowerStep;

    // views shared by all screens
    private FrameLayout body;
    private TextView status, logText;
    private ScrollView logScroll;
    private View logPanel;
    private Button logButton;

    // views of the current screen (null when not shown)
    private TextView activeName, result, title, keys, dbInfo, question;
    private ListView brandList;
    private Button prev, next, testUp, testDown, testPower, write, update, clear, yes, no, again;

    // ---------------------------------------------------------------- set up

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("remoteir", MODE_PRIVATE);
        try {
            catalog = Catalog.load(this);
            AppLog.i("catalog: " + catalog.count + " codes, " + catalog.generated
                    + (catalog.fromUpdate ? " (updated)" : " (built in)"));
        } catch (Exception e) {
            AppLog.e("catalog: " + e);
        }
        remote = new Remote(this, this);
        buildFrame();
        showHome();
        pendingIntent = b == null ? script(getIntent()) : null;
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        pendingIntent = script(i);
        runIntent();
    }

    /** Actions can write to the remote: only accept them through the protected alias. */
    private Intent script(Intent i) {
        ComponentName c = i == null ? null : i.getComponent();
        return c != null && c.getClassName().equals(getPackageName() + ".Script") ? i : null;
    }

    @Override
    protected void onResume() {
        super.onResume();
        AppButtons.setLearning(this, screen == BUTTONS);
        if (screen == BUTTONS) showButtons(); // back from the settings
    }

    @Override
    protected void onPause() {
        super.onPause();
        AppButtons.setLearning(this, false);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (screen == BUTTONS && AppButtons.isAppButton(e)) {
            if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) {
                pickApp(e.getScanCode(), AppButtons.printedName(e));
            }
            return true;
        }
        return super.dispatchKeyEvent(e);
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

    @Override
    protected void onDestroy() {
        AppLog.setSink(null);
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (logPanel.getVisibility() == View.VISIBLE) toggleLog();
        else if (screen == G_TEST) showGuidedBrands();
        else if (screen != HOME) showHome();
        else super.onBackPressed();
    }

    private void runIntent() {
        Intent i = pendingIntent;
        if (i == null || i.getStringExtra("action") == null) return;
        String a = i.getStringExtra("action");
        boolean uiOnly = "manual".equals(a) || "home".equals(a) || "log".equals(a)
                || "buttons".equals(a)
                || ("guided".equals(a) && i.getStringExtra("brand") == null);
        if (!uiOnly && !remote.isReady()) return;
        pendingIntent = null;
        if (i.getStringExtra("brand") != null) {
            selectBrand(i.getStringExtra("brand"), i.getIntExtra("index", 0));
        }
        AppLog.i("adb action " + a);
        switch (a) {
            case "test": test(IrTable.Key.VOLUME_UP); break;
            case "write": writeProfile(); break;
            case "inventory": remote.readInventory(); break;
            case "clear": remote.clear(); break;
            case "guided": if (brand != null) startGuided(brand, index); else showGuidedBrands(); break;
            case "yes": answer(true); break;
            case "no": answer(false); break;
            case "manual": showManual(); break;
            case "home": showHome(); break;
            case "buttons": showButtons(); break;
            case "log": toggleLog(); break;
            default: break;
        }
    }

    // ------------------------------------------------------------------ home

    private void showHome() {
        newScreen(HOME);
        LinearLayout col = column();

        TextView lab = text(14, ACCENT);
        lab.setText(R.string.on_remote);
        col.addView(lab);
        activeName = text(24, TEXT);
        activeName.setTypeface(Typeface.DEFAULT_BOLD);
        col.addView(activeName);

        LinearLayout row = new LinearLayout(this);
        row.setPadding(0, dp(20), 0, 0);
        Button g = bigButton(R.string.guided, R.string.guided_sub, v -> showGuidedBrands(), true);
        Button m = bigButton(R.string.manual, R.string.manual_sub, v -> showManual(), false);
        clear = bigButton(R.string.clear, R.string.clear_sub, v -> confirmClear(), false);
        Button a = bigButton(R.string.ab, R.string.ab_sub, v -> showButtons(), false);
        for (Button x : new Button[]{g, m, a, clear}) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -1, 1);
            p.setMargins(0, 0, dp(12), 0);
            row.addView(x, p);
        }
        col.addView(row);

        result = text(17, OK);
        result.setPadding(0, dp(16), 0, 0);
        col.addView(result);

        col.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1));
        LinearLayout row2 = new LinearLayout(this);
        row2.setGravity(Gravity.CENTER_VERTICAL);
        update = button(R.string.update_db, v -> updateDb(), false);
        LinearLayout.LayoutParams up = margins();
        up.bottomMargin = 0; // centered: a bottom margin would cut the button at the top
        row2.addView(update, up);
        dbInfo = text(13, DIM);
        row2.addView(dbInfo);
        col.addView(row2);

        setBody(col);
        showActive();
        showDbInfo();
        g.requestFocus();
    }

    private void confirmClear() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.clear_q)
                .setMessage(R.string.clear_msg)
                .setPositiveButton(R.string.clear_yes, (d, w) -> {
                    result("", DIM);
                    remote.clear();
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void showActive() {
        if (activeName == null) return;
        if (!remoteKnown) {
            activeName.setText(R.string.prof_unknown_yet);
            activeName.setTextColor(DIM);
            return;
        }
        activeName.setTextColor(TEXT);
        String saved = activeId != null ? prefs.getString("name_" + activeId, null) : null;
        Catalog.Profile a = catalog != null ? catalog.find(activeId) : null;
        if (activeId == null || Remote.EMPTY_TABLE.equals(activeId)) {
            activeName.setText(R.string.prof_none);
            activeName.setTextColor(DIM);
        } else if (a != null) {
            activeName.setText(label(a));
        } else if (saved != null) {
            activeName.setText(saved);
        } else {
            activeName.setText(R.string.prof_other);
        }
    }

    private static String label(Catalog.Profile p) {
        return p.brand + " · " + p.model + "   (" + p.protocols + ")";
    }

    private void showDbInfo() {
        if (dbInfo == null || catalog == null) return;
        dbInfo.setText(getString(R.string.db, catalog.count,
                getString(catalog.fromUpdate ? R.string.db_updated : R.string.db_builtin),
                catalog.generated.replace('T', ' '))
                + "\nFlipper-IRDB (CC0) · thanks to ftv-ir-manager");
    }

    // ---------------------------------------------------------- guided setup

    private void showGuidedBrands() {
        newScreen(G_BRAND);
        LinearLayout col = column();
        TextView h = text(17, TEXT);
        h.setText(R.string.g_pick);
        col.addView(h);
        LinearLayout panel = brandPanel(pos -> startGuided(catalog.brands.get(pos), 0));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(420), 0, 1);
        lp.setMargins(0, dp(12), 0, dp(12));
        col.addView(panel, lp);
        col.addView(button(R.string.back, v -> showHome(), false), margins());
        setBody(col);
        markBrand();
        brandList.requestFocus();
    }

    private void startGuided(Catalog.Brand b, int idx) {
        brand = b;
        index = Math.max(0, Math.min(idx, b.profiles.size() - 1));
        newScreen(G_TEST);
        LinearLayout col = column();
        title = text(22, TEXT);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        col.addView(title);
        keys = text(15, DIM);
        col.addView(keys);
        question = text(26, TEXT);
        question.setPadding(0, dp(24), 0, dp(16));
        col.addView(question);
        LinearLayout row = new LinearLayout(this);
        yes = button(R.string.yes, v -> answer(true), true);
        no = button(R.string.no, v -> answer(false), false);
        again = button(R.string.again, v -> {
            if (gSaveFailed) saveGuided(); else sendStep();
        }, false);
        for (Button x : new Button[]{yes, no, again}) row.addView(x, margins());
        col.addView(row);
        result = text(16, OK);
        col.addView(result);
        col.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1));
        col.addView(button(R.string.back, v -> showGuidedBrands(), false), margins());
        setBody(col);
        startCode();
    }

    private void startCode() {
        Catalog.Profile p = profile();
        gKeys.clear();
        for (IrTable.Key k : GUIDED_ORDER) if (p.has(k)) gKeys.add(k);
        gStep = 0;
        gSaving = gSaveFailed = gPowerStep = false;
        again.setVisibility(View.VISIBLE);
        title.setText(label(p));
        AppLog.i("guided: " + p.brand + " / " + p.model + " keys " + gKeys);
        if (gKeys.isEmpty()) saveGuided(); else sendStep();
    }

    private void sendStep() {
        if (screen != G_TEST || gSaving) return;
        gPendingSend = !remote.isReady();
        if (gPendingSend) return; // sent when the remote is ready
        IrTable.Key k = gKeys.get(gStep);
        keys.setText(getString(R.string.g_step, index + 1, brand.profiles.size(), gStep + 1, gKeys.size()));
        question.setText(R.string.g_sending);
        result("", DIM);
        setWaiting(false);
        afterJob = () -> {
            question.setText(questionFor(k));
            setWaiting(true);
            yes.requestFocus();
        };
        remote.blast(profile().signal(k));
    }

    private static int questionFor(IrTable.Key k) {
        switch (k) {
            case VOLUME_UP: return R.string.q_up;
            case VOLUME_DOWN: return R.string.q_down;
            case MUTE: return R.string.q_mute;
            default: return R.string.q_power;
        }
    }

    /** true while the app waits for the user's yes/no. */
    private void setWaiting(boolean w) {
        gWaiting = w;
        if (yes == null) return;
        yes.setEnabled(w);
        no.setEnabled(w);
        again.setEnabled(w);
    }

    private void saveGuided() {
        if (screen != G_TEST) return;
        gSaving = true;
        gSaveFailed = false;
        setWaiting(false);
        question.setText(R.string.g_saving);
        keys.setText("");
        gPendingSave = !remote.isReady();
        if (gPendingSave) {
            AppLog.i("guided: save waits for the remote");
            return;
        }
        afterJob = this::showPowerStep;
        writeProfile();
    }

    private void showPowerStep() {
        gSaving = false;
        if (!profile().has(IrTable.Key.POWER)) {
            showGuidedEnd(true);
            return;
        }
        gPowerStep = true;
        keys.setText(R.string.g_saved_power);
        question.setText(R.string.q_power);
        again.setVisibility(View.GONE);
        setWaiting(true);
        yes.requestFocus();
    }

    private void nextCode() {
        if (index + 1 < brand.profiles.size()) {
            index++;
            startCode();
        } else {
            showGuidedEnd(false);
        }
    }

    private void answer(boolean worked) {
        if (screen != G_TEST || !gWaiting) return;
        setWaiting(false);
        if (gPowerStep) {
            AppLog.i("guided: real Power key -> " + (worked ? "yes" : "no"));
            if (worked) showGuidedEnd(true); else nextCode();
            return;
        }
        IrTable.Key k = gKeys.get(gStep);
        AppLog.i("guided: " + k.id + " -> " + (worked ? "yes" : "no"));
        if (!worked) {
            nextCode();
            return;
        }
        Runnable nextStep = () -> {
            gStep++;
            if (gStep < gKeys.size()) sendStep(); else saveGuided();
        };
        if (k == IrTable.Key.MUTE) {
            // the sound is now off: send Mute again to turn it back on
            afterJob = nextStep;
            remote.blast(profile().signal(IrTable.Key.MUTE));
        } else {
            nextStep.run();
        }
    }

    private void showGuidedEnd(boolean ok) {
        Catalog.Profile p = profile();
        newScreen(G_END);
        LinearLayout col = column();
        TextView t = text(24, ok ? OK : TEXT);
        t.setPadding(0, dp(24), 0, dp(24));
        t.setText(ok ? getString(R.string.g_done, p.brand + " · " + p.model)
                : getString(R.string.g_none, brand.name));
        col.addView(t);
        LinearLayout row = new LinearLayout(this);
        Button h = button(R.string.home, v -> showHome(), true);
        row.addView(h, margins());
        if (!ok) {
            row.addView(button(R.string.other_brand, v -> showGuidedBrands(), false), margins());
            row.addView(button(R.string.manual, v -> showManual(), false), margins());
        }
        col.addView(row);
        setBody(col);
        h.requestFocus();
    }

    // ---------------------------------------------------------- manual setup

    private void showManual() {
        newScreen(MANUAL);
        LinearLayout cols = new LinearLayout(this);
        cols.setOrientation(LinearLayout.HORIZONTAL);

        LinearLayout left = brandPanel(pos -> {
            selectBrand(catalog.brands.get(pos).name, 0);
            (testUp.isEnabled() ? testUp : testPower).requestFocus();
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1);
        lp.setMargins(0, 0, dp(24), 0);
        cols.addView(left, lp);

        LinearLayout right = column();
        cols.addView(right, new LinearLayout.LayoutParams(0, -1, 2));
        title = text(22, TEXT);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        right.addView(title);
        keys = text(15, DIM);
        right.addView(keys);

        LinearLayout row1 = new LinearLayout(this);
        row1.setPadding(0, dp(12), 0, 0);
        prev = button(R.string.prev, v -> { index--; showProfile(); }, false);
        next = button(R.string.next, v -> { index++; showProfile(); }, false);
        row1.addView(prev, margins());
        row1.addView(next, margins());
        right.addView(row1);
        LinearLayout row2 = new LinearLayout(this);
        testUp = button(R.string.test_up, v -> test(IrTable.Key.VOLUME_UP), false);
        testDown = button(R.string.test_down, v -> test(IrTable.Key.VOLUME_DOWN), false);
        testPower = button(R.string.test_power, v -> test(IrTable.Key.POWER), false);
        for (Button x : new Button[]{testUp, testDown, testPower}) row2.addView(x, margins());
        right.addView(row2);
        write = button(R.string.write, v -> writeProfile(), true);
        right.addView(write, margins());
        result = text(17, OK);
        right.addView(result);
        TextView hint = text(14, DIM);
        hint.setText(R.string.hint);
        right.addView(hint);
        right.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1));
        right.addView(button(R.string.back, v -> showHome(), false), margins());

        setBody(cols);
        markBrand();
        showProfile();
        brandList.requestFocus();
    }

    private void showProfile() {
        if (screen != MANUAL) return;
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
        }
        refreshButtons();
    }

    // ----------------------------------------------------------- app buttons

    private void showButtons() {
        newScreen(BUTTONS);
        AppButtons.setLearning(this, true);
        LinearLayout col = column();
        TextView h = text(20, TEXT);
        h.setText(R.string.ab_press);
        col.addView(h);

        boolean on = AppButtons.serviceEnabled(this);
        TextView st = text(15, on ? OK : BAD);
        st.setText(on ? R.string.ab_on : R.string.ab_off);
        col.addView(st);
        Button enable = button(on ? R.string.ab_settings : R.string.ab_enable, v -> openAccessibility(), !on);
        col.addView(enable, margins());

        ScrollView sc = new ScrollView(this);
        LinearLayout list = column();
        for (int scan : AppButtons.saved(this)) {
            Button b = button(R.string.ab, v -> pickApp(scan, AppButtons.name(this, scan)), false);
            b.setText(getString(R.string.ab_row, buttonName(scan, AppButtons.name(this, scan)),
                    AppButtons.appLabel(this, AppButtons.target(this, scan))));
            list.addView(b, margins());
        }
        sc.addView(list);
        col.addView(sc, new LinearLayout.LayoutParams(-1, 0, 1));
        result = text(15, DIM);
        col.addView(result);
        col.addView(button(R.string.back, v -> showHome(), false), margins());
        setBody(col);
        enable.requestFocus();
    }

    private String buttonName(int scan, String name) {
        return name != null ? name : getString(R.string.ab_n, scan);
    }

    private void pickApp(int scan, String name) {
        List<AppButtons.App> apps = AppButtons.installed(this);
        CharSequence[] items = new CharSequence[apps.size() + 1];
        items[0] = getString(R.string.ab_none);
        String now = AppButtons.target(this, scan);
        int sel = 0;
        for (int i = 0; i < apps.size(); i++) {
            items[i + 1] = apps.get(i).label;
            if (apps.get(i).pkg.equals(now)) sel = i + 1;
        }
        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.ab_pick, buttonName(scan, name)))
                .setSingleChoiceItems(items, sel, (d, i) -> {
                    AppButtons.set(this, scan, name, i == 0 ? null : apps.get(i - 1).pkg);
                    d.dismiss();
                    if (screen == BUTTONS) showButtons();
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void openAccessibility() {
        try {
            // own task, or reopening this app later would show the settings
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (ActivityNotFoundException e) {
            result(getString(R.string.failed, e.getMessage()), BAD);
        }
    }

    // ----------------------------------------------------------- shared logic

    private void selectBrand(String name, int idx) {
        brand = null;
        if (catalog != null && name != null) {
            for (Catalog.Brand b : catalog.brands) if (b.name.equalsIgnoreCase(name)) brand = b;
        }
        index = brand == null ? 0 : Math.max(0, Math.min(idx, brand.profiles.size() - 1));
        markBrand();
        showProfile();
    }

    private void markBrand() {
        if (brandList == null || catalog == null || brand == null) return;
        int i = catalog.brands.indexOf(brand);
        if (i >= 0) {
            brandList.setSelection(i);
            brandList.setItemChecked(i, true);
        }
    }

    private Catalog.Profile profile() {
        return brand == null ? null : brand.profiles.get(index);
    }

    private void refreshButtons() {
        boolean r = remote.isReady();
        if (clear != null) clear.setEnabled(r);
        if (screen == MANUAL && prev != null) {
            Catalog.Profile p = profile();
            prev.setEnabled(p != null && index > 0);
            next.setEnabled(p != null && index < brand.profiles.size() - 1);
            testUp.setEnabled(r && p != null && p.has(IrTable.Key.VOLUME_UP));
            testDown.setEnabled(r && p != null && p.has(IrTable.Key.VOLUME_DOWN));
            testPower.setEnabled(r && p != null && p.has(IrTable.Key.POWER));
            write.setEnabled(r && p != null);
        }
    }

    private void test(IrTable.Key k) {
        Catalog.Profile p = profile();
        if (p == null || !p.has(k)) return;
        result("", DIM);
        remote.blast(p.signal(k));
    }

    private void writeProfile() {
        Catalog.Profile p = profile();
        if (p == null) return;
        result("", DIM);
        prefs.edit().putString("name_" + p.id(), label(p)).apply();
        remote.push(p.id(), p.table());
    }

    private void updateDb() {
        update.setEnabled(false);
        result(getString(R.string.updating), DIM);
        AppLog.i("update: " + Catalog.UPDATE_URL);
        new Thread(() -> {
            try {
                Catalog c = Catalog.update(this);
                AppLog.i("update: " + c.count + " codes, " + c.generated + ", Flipper-IRDB " + c.commit);
                runOnUiThread(() -> {
                    String keep = brand != null ? brand.name : null;
                    catalog = c;
                    selectBrand(keep, index);
                    showDbInfo();
                    showActive();
                    if (update != null) update.setEnabled(true);
                    result(getString(R.string.update_ok, c.count), OK);
                });
            } catch (Exception e) {
                AppLog.e("update: " + e);
                String why = e.getClass().getSimpleName() + (e.getMessage() != null ? ": " + e.getMessage() : "");
                runOnUiThread(() -> {
                    if (update != null) update.setEnabled(true);
                    result(getString(R.string.update_fail, why), BAD);
                });
            }
        }, "db-update").start();
    }

    private void result(String s, int color) {
        if (result == null) return;
        result.setText(s);
        result.setTextColor(color);
    }

    // ------------------------------------------------------- remote callbacks

    @Override
    public void onRemoteState(int state, String detail) {
        AppLog.i("remote state " + state + ": " + detail);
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
        if (state == Remote.STATE_READY) {
            runIntent();
            // guided test waiting for the connection (e.g. after a reconnect)
            if (screen == G_TEST && gPendingSave) saveGuided();
            else if (screen == G_TEST && gPendingSend) sendStep();
        }
    }

    @Override
    public void onActiveTable(UUID id) {
        activeId = id;
        remoteKnown = true;
        Catalog.Profile p = catalog != null ? catalog.find(id) : null;
        AppLog.i("active table " + id + (p != null ? " = " + p.brand + " / " + p.model
                : Remote.EMPTY_TABLE.equals(id) ? " = empty" : ""));
        showActive();
    }

    @Override
    public void onJobDone(boolean ok, String what) {
        Runnable after = afterJob;
        afterJob = null;
        if (what.startsWith("inventory")) return;
        if (!ok) {
            result(getString(R.string.failed, what), BAD);
            if (screen == G_TEST) {
                gSaveFailed = gSaving;
                gSaving = false;
                question.setText("");
                again.setVisibility(View.VISIBLE);
                again.setEnabled(true);
                again.requestFocus();
            }
            return;
        }
        if (after != null) {
            after.run();
        } else if (what.startsWith("blast")) {
            result(getString(R.string.sent), OK);
        } else if (what.startsWith("clear")) {
            result(getString(R.string.cleared), OK);
        } else {
            result(getString(R.string.saved), OK);
        }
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
        b.setTextColor(primary ? BG : TEXT);
        int fill = primary ? ACCENT : 0xFF2A323C;
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_focused}, shape(fill, Color.WHITE));
        s.addState(new int[]{-android.R.attr.state_enabled}, shape(0xFF20262D, 0));
        s.addState(new int[]{}, shape(fill, 0));
        b.setBackground(s);
        b.setPadding(dp(16), dp(6), dp(16), dp(6));
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setOnClickListener(l);
        return b;
    }

    /** Tall button with a title and a description line. */
    private Button bigButton(int label, int sub, View.OnClickListener l, boolean primary) {
        Button b = button(label, l, primary);
        String t = getString(label), s = getString(sub);
        SpannableString sp = new SpannableString(t + "\n\n" + s);
        sp.setSpan(new StyleSpan(Typeface.BOLD), 0, t.length(), 0);
        sp.setSpan(new RelativeSizeSpan(1.3f), 0, t.length(), 0);
        sp.setSpan(new RelativeSizeSpan(0.85f), t.length(), sp.length(), 0);
        b.setText(sp);
        b.setGravity(Gravity.START | Gravity.TOP);
        b.setPadding(dp(20), dp(16), dp(20), dp(16));
        b.setMinHeight(dp(150));
        return b;
    }

    private LinearLayout.LayoutParams margins() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
        p.setMargins(0, 0, dp(12), dp(12));
        return p;
    }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private interface OnPick { void pick(int pos); }

    private LinearLayout brandPanel(OnPick pick) {
        LinearLayout left = column();
        left.setBackground(shape(PANEL, 0));
        left.setPadding(dp(12), dp(12), dp(12), dp(12));
        TextView lh = text(14, ACCENT);
        lh.setText(R.string.brands);
        left.addView(lh);
        brandList = new ListView(this);
        brandList.setChoiceMode(ListView.CHOICE_MODE_SINGLE);
        brandList.setSelector(shape(0xFF3A4450, ACCENT));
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
        brandList.setOnItemClickListener((a, v, pos, id) -> pick.pick(pos));
        left.addView(brandList, new LinearLayout.LayoutParams(-1, 0, 1));
        return left;
    }

    /** Called first by every screen builder: forgets the views of the old screen. */
    private void newScreen(int s) {
        screen = s;
        AppButtons.setLearning(this, false);
        afterJob = null;
        gWaiting = gSaving = gPendingSend = gPendingSave = gSaveFailed = gPowerStep = false;
        activeName = result = title = keys = dbInfo = question = null;
        brandList = null;
        prev = next = testUp = testDown = testPower = write = update = clear = yes = no = again = null;
    }

    private void setBody(View v) {
        body.removeAllViews();
        body.addView(v, new FrameLayout.LayoutParams(-1, -1));
        refreshButtons();
    }

    private void buildFrame() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(BG);

        LinearLayout main = column();
        main.setPadding(dp(48), dp(27), dp(48), dp(27));
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout ht = column();
        TextView head = text(26, TEXT);
        head.setText(R.string.app_name);
        head.setTypeface(Typeface.DEFAULT_BOLD);
        ht.addView(head);
        status = text(15, DIM);
        status.setText(R.string.st_idle);
        ht.addView(status);
        header.addView(ht, new LinearLayout.LayoutParams(0, -2, 1));
        logButton = button(R.string.log, v -> toggleLog(), false);
        header.addView(logButton);
        main.addView(header);
        body = new FrameLayout(this);
        body.setPadding(0, dp(12), 0, 0);
        main.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(main, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout lp = column();
        lp.setBackground(shape(0xF0080A0C, ACCENT));
        lp.setPadding(dp(16), dp(12), dp(16), dp(12));
        TextView lt = text(14, ACCENT);
        lt.setText(R.string.log_title);
        lp.addView(lt);
        logScroll = new ScrollView(this);
        logText = text(11, 0xFFC8D0D8);
        logText.setTypeface(Typeface.MONOSPACE);
        logScroll.addView(logText);
        lp.addView(logScroll, new LinearLayout.LayoutParams(-1, 0, 1));
        FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(dp(560), -1, Gravity.END);
        flp.setMargins(0, dp(100), dp(24), dp(24));
        root.addView(lp, flp);
        lp.setVisibility(View.GONE);
        logPanel = lp;

        setContentView(root);
    }

    private void toggleLog() {
        boolean show = logPanel.getVisibility() != View.VISIBLE;
        logPanel.setVisibility(show ? View.VISIBLE : View.GONE);
        logButton.setText(show ? R.string.log_hide : R.string.log);
        if (show) {
            logText.setText(AppLog.all());
            logScroll.post(() -> logScroll.fullScroll(View.FOCUS_DOWN));
            AppLog.setSink(line -> {
                logText.append(line + "\n");
                logScroll.post(() -> logScroll.fullScroll(View.FOCUS_DOWN));
            });
        } else {
            AppLog.setSink(null);
        }
    }
}
