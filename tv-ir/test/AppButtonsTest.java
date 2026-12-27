package dev.lukelefox.remoteir;

/**
 * Only keys unknown to Android can open apps.
 *   javac -cp android.jar -d build/test $(find app/src build/gen -name "*.java") test/AppButtonsTest.java
 *   java -cp build/test:android.jar dev.lukelefox.remoteir.AppButtonsTest
 */
public class AppButtonsTest {
    static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }

    public static void main(String[] a) {
        for (int scan = 744; scan <= 747; scan++) check(AppButtons.isAppButton(0, scan), "button " + scan);
        // home, back, d-pad, OK, volume, power, mute, play/pause, enter
        for (int key : new int[]{3, 4, 19, 20, 21, 22, 23, 24, 25, 26, 164, 85, 66}) {
            check(!AppButtons.isAppButton(key, 100), "system key " + key);
        }
        check(!AppButtons.isAppButton(0, 0), "injected key without scan code");
        check("Prime Video".equals(AppButtons.printedName(0x0171, 0x0421, 745)), "745");
        check("Netflix".equals(AppButtons.printedName(0x0171, 0x0421, 744)), "744");
        check(AppButtons.printedName(0x0171, 0x0412, 744) == null, "other model");
        System.out.println("AppButtonsTest OK");
    }
}
