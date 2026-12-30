package dev.lukelefox.remoteir;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/**
 * Talks to the IR keymap service of an already paired Amazon BLE remote.
 * All GATT operations run one at a time on the main thread.
 */
@SuppressWarnings({"deprecation", "MissingPermission"})
public final class Remote {

    static final String TAG = "RemoteIR";
    static final UUID KEYMAP = UUID.fromString("fe151500-5e8d-11e6-8b77-86f30ca893d3");
    static final UUID MAPPING = UUID.fromString("fe151501-5e8d-11e6-8b77-86f30ca893d3");
    static final UUID CONTROL = UUID.fromString("fe151502-5e8d-11e6-8b77-86f30ca893d3");
    static final UUID BLAST = UUID.fromString("fe151503-5e8d-11e6-8b77-86f30ca893d3");
    static final UUID VENDOR_SVC = UUID.fromString("cfbfa000-762c-4912-a043-20e3ecde0a2d");
    /** Id of the empty table written by clear(): no IR keys. */
    public static final UUID EMPTY_TABLE = IrTable.tableId("", "empty");
    static final UUID VENDOR_CMD = UUID.fromString("cfbfa004-762c-4912-a043-20e3ecde0a2d");

    public interface Listener {
        /** state: one of the STATE_* constants; detail is free text for the log. */
        void onRemoteState(int state, String detail);
        /** Active table id read from the remote, or null when none. */
        void onActiveTable(UUID id);
        void onJobDone(boolean ok, String what);
    }

    public static final int STATE_IDLE = 0, STATE_CONNECTING = 1, STATE_READY = 2,
            STATE_BUSY = 3, STATE_NO_REMOTE = 4, STATE_BT_OFF = 5;

    private interface Step { void run(); }

    private final Context ctx;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ArrayDeque<Step> steps = new ArrayDeque<>();
    private final List<BluetoothDevice> candidates = new ArrayList<>();

    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic cMapping, cControl, cBlast, cVendor;
    private int chunk = 18;
    private boolean ready, busy, discovering, mtuKnown, mtuAsked;
    private Step current;
    private int retries;
    private String name = "";
    private String jobName;
    private ReadHandler pendingRead;
    private boolean optionalWrite;
    private int polls;
    /** A GATT callback that never comes (the stack can drop a request) is retried twice. */
    private final Runnable timeout = () -> {
        if (current != null && retries++ < 2) {
            AppLog.w(jobName + ": no answer, retry " + retries);
            current.run();
        } else {
            fail("timeout");
        }
    };

    private interface ReadHandler { void onRead(byte[] v); }

    public Remote(Context ctx, Listener l) {
        this.ctx = ctx.getApplicationContext();
        this.listener = l;
    }

    public boolean isReady() { return ready && !busy; }

    // ------------------------------------------------------------ connection

    private boolean closed;
    private int attempts;

    /** Retries when the stack never finishes connecting or discovering (seen after standby). */
    private final Runnable connectWatchdog = () -> {
        if (ready || closed) return;
        AppLog.w("connection stuck, retry " + (attempts + 1));
        if (gatt != null) {
            gatt.disconnect();
            gatt.close();
            gatt = null;
        }
        if (++attempts <= 3) {
            main.postDelayed(this::connect, 1500);
        } else {
            attempts = 0;
            Remote.this.listener.onRemoteState(STATE_IDLE, "connection failed");
        }
    };

    public void connect() {
        closed = false;
        if (gatt != null) return;
        BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
        if (a == null || !a.isEnabled()) {
            listener.onRemoteState(STATE_BT_OFF, "bluetooth off");
            return;
        }
        candidates.clear();
        for (BluetoothDevice d : a.getBondedDevices()) {
            int t = d.getType();
            if (t == BluetoothDevice.DEVICE_TYPE_LE || t == BluetoothDevice.DEVICE_TYPE_DUAL) {
                // Amazon remotes are named "AR"; try them first
                if ("AR".equals(d.getName())) candidates.add(0, d); else candidates.add(d);
            }
        }
        tryNext();
    }

    private void tryNext() {
        if (candidates.isEmpty()) {
            listener.onRemoteState(STATE_NO_REMOTE, "no paired remote with IR service");
            return;
        }
        BluetoothDevice d = candidates.remove(0);
        listener.onRemoteState(STATE_CONNECTING, "connecting to " + d.getName());
        discovering = mtuKnown = mtuAsked = false;
        gatt = d.connectGatt(ctx, false, cb, BluetoothDevice.TRANSPORT_LE);
        main.removeCallbacks(connectWatchdog);
        main.postDelayed(connectWatchdog, 12000);
    }

    public void close() {
        closed = true;
        main.removeCallbacksAndMessages(null);
        steps.clear();
        if (gatt != null) {
            gatt.disconnect();
            gatt.close();
            gatt = null;
        }
        ready = busy = false;
    }

    private void dropAndTryNext(String why) {
        AppLog.w(why);
        if (gatt != null) { gatt.close(); gatt = null; }
        ready = false;
        tryNext();
    }

    private final BluetoothGattCallback cb = new BluetoothGattCallback() {
        @Override
        public void onConnectionStateChange(BluetoothGatt g, int status, int state) {
            main.post(() -> {
                if (g != gatt) return;
                if (state == BluetoothProfile.STATE_CONNECTED) {
                    discovering = mtuAsked = false;
                    // The stack usually reports the current MTU by itself right after
                    // connecting; asking again while it is pending makes it drop requests.
                    main.postDelayed(() -> {
                        if (g != gatt || discovering) return;
                        if (mtuKnown) {
                            discover(g);
                        } else {
                            mtuAsked = true;
                            if (!g.requestMtu(247)) discover(g);
                        }
                    }, 700);
                } else if (state == BluetoothProfile.STATE_DISCONNECTED) {
                    boolean wasBusy = busy;
                    g.close();
                    gatt = null;
                    ready = busy = false;
                    steps.clear();
                    if (wasBusy) listener.onJobDone(false, jobName + ": disconnected");
                    listener.onRemoteState(STATE_IDLE, "disconnected (" + status + ")");
                    if (!closed) main.postDelayed(Remote.this::connect, 2000);
                }
            });
        }

        @Override
        public void onMtuChanged(BluetoothGatt g, int mtu, int status) {
            main.post(() -> {
                if (g != gatt) return;
                if (status == BluetoothGatt.GATT_SUCCESS && mtu > 23) chunk = Math.min(200, mtu - 3);
                AppLog.i("mtu=" + mtu + " chunk=" + chunk);
                mtuKnown = true;
                if (mtuAsked) discover(g);
            });
        }

        @Override
        public void onServicesDiscovered(BluetoothGatt g, int status) {
            main.post(() -> {
                if (g != gatt || ready) return;
                BluetoothGattService s = g.getService(KEYMAP);
                if (status != BluetoothGatt.GATT_SUCCESS || s == null) {
                    dropAndTryNext("no IR keymap service on " + g.getDevice().getName());
                    return;
                }
                cMapping = s.getCharacteristic(MAPPING);
                cControl = s.getCharacteristic(CONTROL);
                cBlast = s.getCharacteristic(BLAST);
                BluetoothGattService v = g.getService(VENDOR_SVC);
                cVendor = v != null ? v.getCharacteristic(VENDOR_CMD) : null;
                if (cMapping == null || cControl == null || cBlast == null) {
                    dropAndTryNext("incomplete IR keymap service");
                    return;
                }
                ready = true;
                attempts = 0;
                main.removeCallbacks(connectWatchdog);
                name = g.getDevice().getName();
                readInventory(); // reports STATE_READY when done
            });
        }

        @Override
        public void onCharacteristicWrite(BluetoothGatt g, BluetoothGattCharacteristic c, int status) {
            main.post(() -> {
                if (!busy) return;
                main.removeCallbacks(timeout);
                if (status != BluetoothGatt.GATT_SUCCESS && !optionalWrite) {
                    fail("write " + c.getUuid().toString().substring(4, 8) + " status " + status);
                } else {
                    next();
                }
            });
        }

        @Override
        public void onCharacteristicRead(BluetoothGatt g, BluetoothGattCharacteristic c, int status) {
            byte[] v = c.getValue() != null ? c.getValue().clone() : new byte[0];
            main.post(() -> {
                if (!busy) return;
                main.removeCallbacks(timeout);
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    fail("read status " + status);
                    return;
                }
                AppLog.i("← " + label(c) + " = " + AppLog.hex(v, 80));
                ReadHandler h = pendingRead;
                pendingRead = null;
                if (h != null) h.onRead(v);
                else next();
            });
        }
    };

    private void discover(BluetoothGatt g) {
        if (discovering) return; // onMtuChanged can arrive twice
        discovering = true;
        g.discoverServices();
    }

    // ------------------------------------------------------------- step queue

    private void start(String name) {
        AppLog.i("▶ " + name);
        busy = true;
        jobName = name;
        polls = 0;
        listener.onRemoteState(STATE_BUSY, name);
    }

    private void next() {
        current = steps.poll();
        retries = 0;
        if (current != null) current.run();
    }

    private static String label(BluetoothGattCharacteristic c) {
        UUID u = c.getUuid();
        if (MAPPING.equals(u)) return "MAPPING";
        if (CONTROL.equals(u)) return "CONTROL";
        if (BLAST.equals(u)) return "BLAST";
        if (VENDOR_CMD.equals(u)) return "VENDOR";
        return u.toString().substring(4, 8);
    }

    private void armTimeout() {
        main.removeCallbacks(timeout);
        main.postDelayed(timeout, 3000);
    }

    private void finish(boolean ok, String msg) {
        AppLog.i((ok ? "✔ " : "✘ ") + msg);
        main.removeCallbacks(timeout);
        current = null;
        steps.clear();
        busy = false;
        listener.onJobDone(ok, msg);
        if (ready && !busy) listener.onRemoteState(STATE_READY, name); // a new job may have started
    }

    private void fail(String why) {
        AppLog.e(jobName + " failed: " + why);
        finish(false, jobName + ": " + why);
    }

    private void write(BluetoothGattCharacteristic c, byte[] data, boolean optional) {
        steps.add(() -> {
            optionalWrite = optional;
            c.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
            c.setValue(data);
            AppLog.i("→ write " + label(c) + " " + data.length + " B: " + AppLog.hex(data, 24));
            armTimeout();
            if (!gatt.writeCharacteristic(c)) {
                main.removeCallbacks(timeout);
                if (optional) next(); else fail("write refused");
            }
        });
    }

    private void writeChunks(BluetoothGattCharacteristic c, byte[] data) {
        for (int off = 0; off < data.length; off += chunk) {
            write(c, Arrays.copyOfRange(data, off, Math.min(data.length, off + chunk)), false);
        }
    }

    private void read(BluetoothGattCharacteristic c, ReadHandler h) {
        steps.add(() -> {
            pendingRead = h;
            AppLog.i("→ read " + label(c));
            armTimeout();
            if (!gatt.readCharacteristic(c)) {
                main.removeCallbacks(timeout);
                pendingRead = null;
                fail("read refused");
            }
        });
    }

    // ------------------------------------------------------------------ jobs

    public void readInventory() {
        if (!ready || busy) return;
        start("inventory");
        read(cControl, v -> {
            UUID id = null;
            if (v.length >= 17 && (v[0] & 0x80) != 0) {
                java.nio.ByteBuffer b = java.nio.ByteBuffer.wrap(v, 1, 16);
                id = new UUID(b.getLong(), b.getLong());
            }
            listener.onActiveTable(id);
            finish(true, "inventory");
        });
        next();
    }

    /** Sends one IR signal now; nothing is stored on the remote. */
    public void blast(IrTable.Signal s) {
        if (!ready || busy) return;
        byte[] row = IrTable.row(s);
        start("blast " + s.key.id);
        write(cControl, IrTable.announce(UUID.randomUUID(), row.length), false);
        writeChunks(cBlast, row);
        write(cControl, new byte[]{0x05}, false);
        steps.add(this::pollBlast);
        next();
    }

    private void pollBlast() {
        pendingRead = v -> {
            switch (IrTable.blastResult(v, ++polls >= 25)) {
                case IrTable.BLAST_WAIT:
                    main.postDelayed(this::pollBlast, 120);
                    break;
                case IrTable.BLAST_CONFIRMED:
                    finish(true, jobName);
                    break;
                case IrTable.BLAST_UNCONFIRMED:
                    // the user is asked whether the TV reacted, so this is not an error
                    finish(true, jobName + ": sent, not confirmed by the remote");
                    break;
                default:
                    fail("no answer (" + v[0] + ")");
            }
        };
        armTimeout();
        if (!gatt.readCharacteristic(cBlast)) {
            main.removeCallbacks(timeout);
            pendingRead = null;
            fail("read refused");
        }
    }

    /**
     * Replaces the TV table with a neutral one: Power, volume and mute go back to the Fire TV.
     * (The remote rejects a table with no rows, status 3.)
     */
    public void clear() {
        push(EMPTY_TABLE, IrTable.neutralTable(), "clear profile");
    }

    /** Stores the table on the remote and makes it the active one. */
    public void push(UUID id, byte[] table) {
        push(id, table, "write table");
    }

    private void push(UUID id, byte[] table, String job) {
        if (!ready || busy) return;
        start(job);
        write(cControl, IrTable.announce(id, table.length), false);
        writeChunks(cMapping, table);
        read(cMapping, v -> {
            if (v.length == 0 || v[0] != 0x02) {
                fail("table rejected (" + (v.length > 0 ? v[0] : -1) + ")");
                return;
            }
            next();
        });
        write(cControl, IrTable.activate(id), false);
        if (cVendor != null) write(cVendor, new byte[]{0x0D, 0x01}, true); // IR on, best effort
        steps.add(() -> {
            listener.onActiveTable(id);
            finish(true, job);
        });
        next();
    }
}
