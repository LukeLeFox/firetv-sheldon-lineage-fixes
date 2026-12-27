package dev.lukelefox.remoteir;

import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.provider.Settings;
import android.view.InputDevice;
import android.view.KeyEvent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.TreeSet;

/** The app buttons of the remote (Netflix, Prime Video...) and the app each one opens. */
final class AppButtons {

    static final class App {
        final String pkg, label;
        App(String pkg, String label) { this.pkg = pkg; this.label = label; }
        @Override public String toString() { return label; }
    }

    private AppButtons() { }

    /**
     * Android has no key code for these buttons, so they arrive as KEYCODE_UNKNOWN with
     * their scan code. Keys that Android knows (OK, Back, volume...) can never be mapped.
     */
    static boolean isAppButton(KeyEvent e) {
        return isAppButton(e.getKeyCode(), e.getScanCode());
    }

    static boolean isAppButton(int keyCode, int scanCode) {
        return scanCode > 0 && (keyCode == KeyEvent.KEYCODE_UNKNOWN
                || (keyCode >= KeyEvent.KEYCODE_BUTTON_1 && keyCode <= KeyEvent.KEYCODE_BUTTON_16));
    }

    /** What is printed on the button, or null. Checked on a real 0171:0421 remote only. */
    static String printedName(int vendor, int product, int scanCode) {
        if (vendor != 0x0171 || product != 0x0421) return null;
        switch (scanCode) {
            case 0x2e8: return "Netflix";
            case 0x2e9: return "Prime Video";
            case 0x2ea: return "Disney+";
            case 0x2eb: return "Amazon Music";
            default: return null;
        }
    }

    static String printedName(KeyEvent e) {
        InputDevice d = e.getDevice();
        return d == null ? null : printedName(d.getVendorId(), d.getProductId(), e.getScanCode());
    }

    private static SharedPreferences prefs(Context c) {
        // the service reads them from another process: MULTI_PROCESS reloads a changed file
        return c.getSharedPreferences("appbuttons", Context.MODE_MULTI_PROCESS);
    }

    static void setLearning(Context c, boolean on) {
        if (prefs(c).getBoolean("learning", false) != on) prefs(c).edit().putBoolean("learning", on).commit();
    }

    /**
     * True while the app buttons screen is open: buttons go to that screen instead.
     * The UI process must really be in the foreground, in case it died with the flag on.
     */
    static boolean learning(Context c) {
        if (!prefs(c).getBoolean("learning", false)) return false;
        ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        List<ActivityManager.RunningAppProcessInfo> l = am.getRunningAppProcesses();
        if (l != null) for (ActivityManager.RunningAppProcessInfo p : l) {
            if (p.processName.equals(c.getPackageName())) {
                return p.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND;
            }
        }
        return false;
    }

    static String target(Context c, int scanCode) {
        return prefs(c).getString("app_" + scanCode, null);
    }

    static String name(Context c, int scanCode) {
        return prefs(c).getString("name_" + scanCode, null);
    }

    /** A null package removes the button. */
    static void set(Context c, int scanCode, String name, String pkg) {
        SharedPreferences.Editor e = prefs(c).edit();
        if (pkg == null) {
            e.remove("app_" + scanCode).remove("name_" + scanCode);
        } else {
            e.putString("app_" + scanCode, pkg);
            if (name != null) e.putString("name_" + scanCode, name);
        }
        e.apply();
    }

    static List<Integer> saved(Context c) {
        TreeSet<Integer> s = new TreeSet<>();
        for (String k : prefs(c).getAll().keySet()) {
            if (k.startsWith("app_")) s.add(Integer.parseInt(k.substring(4)));
        }
        return new ArrayList<>(s);
    }

    static Intent launchIntent(Context c, String pkg) {
        PackageManager pm = c.getPackageManager();
        Intent i = pm.getLeanbackLaunchIntentForPackage(pkg);
        if (i == null) i = pm.getLaunchIntentForPackage(pkg);
        return i == null ? null : i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    static String appLabel(Context c, String pkg) {
        PackageManager pm = c.getPackageManager();
        try {
            return pm.getApplicationInfo(pkg, 0).loadLabel(pm).toString();
        } catch (PackageManager.NameNotFoundException e) {
            return pkg;
        }
    }

    static List<App> installed(Context c) {
        PackageManager pm = c.getPackageManager();
        TreeSet<String> seen = new TreeSet<>();
        List<App> out = new ArrayList<>();
        for (String cat : new String[]{Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
            for (ResolveInfo r : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(cat), 0)) {
                String p = r.activityInfo.packageName;
                if (seen.add(p)) out.add(new App(p, appLabel(c, p)));
            }
        }
        Collections.sort(out, (a, b) -> a.label.compareToIgnoreCase(b.label));
        return out;
    }

    static boolean serviceEnabled(Context c) {
        String on = Settings.Secure.getString(c.getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (on == null) return false;
        ComponentName me = new ComponentName(c, KeyService.class);
        for (String s : on.split(":")) if (me.equals(ComponentName.unflattenFromString(s))) return true;
        return false;
    }
}
