package dev.lukelefox.remoteir;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;

/** In-memory log shown on request in the app; also goes to logcat (tag RemoteIR). */
public final class AppLog {

    public interface Sink { void onLine(String line); }

    private static final int MAX = 400;
    private static final ArrayDeque<String> lines = new ArrayDeque<>();
    private static final SimpleDateFormat TIME = new SimpleDateFormat("HH:mm:ss.SSS", Locale.US);
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static Sink sink;

    private AppLog() {}

    public static void i(String msg) { add('I', msg); }
    public static void w(String msg) { add('W', msg); }
    public static void e(String msg) { add('E', msg); }

    private static void add(char level, String msg) {
        if (level == 'E') Log.e(Remote.TAG, msg);
        else if (level == 'W') Log.w(Remote.TAG, msg);
        else Log.i(Remote.TAG, msg);
        String line;
        synchronized (TIME) {
            line = TIME.format(new Date()) + " " + level + " " + msg;
        }
        main.post(() -> {
            lines.addLast(line);
            while (lines.size() > MAX) lines.removeFirst();
            if (sink != null) sink.onLine(line);
        });
    }

    /** Main thread only. */
    public static String all() {
        StringBuilder b = new StringBuilder();
        for (String l : lines) b.append(l).append('\n');
        return b.toString();
    }

    /** Main thread only; null to stop. */
    public static void setSink(Sink s) { sink = s; }

    public static String hex(byte[] b, int max) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < b.length && i < max; i++) s.append(String.format("%02x", b[i]));
        if (b.length > max) s.append("…");
        return s.toString();
    }
}
