package ir.sabkhone.pedometer;

import android.Manifest;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Bluetooth LE health-gadget support for STANDARD GATT profiles:
 *  Heart Rate (0x180D / 0x2A37), Battery (0x180F / 0x2A19), Device Info.
 *  Honest limit: many bands (Mi Band etc.) use vendor apps / encrypted
 *  protocols and do not stream steps over standard BLE — those will show
 *  in scan but heart-rate/steps may not be readable here. */
public final class BleManager {
    public interface Listener {
        void onDevices(List<String[]> devices); // [name, address, rssi]
        void onStatus(String fa);
        void onHeartRate(int bpm);
        void onBattery(int percent);
    }

    static final UUID HR_SERVICE = UUID.fromString("0000180d-0000-1000-8000-00805f9b34fb");
    static final UUID HR_MEASUREMENT = UUID.fromString("00002a37-0000-1000-8000-00805f9b34fb");
    static final UUID BATTERY_SERVICE = UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb");
    static final UUID BATTERY_LEVEL = UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb");
    static final UUID CCCD = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");

    private final Context ctx;
    private final Listener listener;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Map<String, String[]> found = new LinkedHashMap<>();
    private BluetoothLeScanner scanner;
    private BluetoothGatt gatt;
    private boolean scanning = false;

    public BleManager(Context ctx, Listener listener) {
        this.ctx = ctx.getApplicationContext();
        this.listener = listener;
    }

    public static boolean hasBle(Context ctx) {
        return ctx.getPackageManager().hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE);
    }

    public static String[] neededPermissions() {
        if (Build.VERSION.SDK_INT >= 31)
            return new String[]{Manifest.permission.BLUETOOTH_SCAN,
                    Manifest.permission.BLUETOOTH_CONNECT};
        return new String[0]; // legacy bluetooth perms are install-time
    }

    public boolean hasPermissions() {
        for (String p : neededPermissions())
            if (ctx.checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) return false;
        return true;
    }

    private BluetoothAdapter adapter() {
        BluetoothManager bm = (BluetoothManager) ctx.getSystemService(Context.BLUETOOTH_SERVICE);
        return bm == null ? null : bm.getAdapter();
    }

    public void startScan() {
        BluetoothAdapter a = adapter();
        if (a == null || !hasBle(ctx)) { listener.onStatus("این گوشی بلوتوث کم‌مصرف (BLE) ندارد."); return; }
        if (!a.isEnabled()) { listener.onStatus("بلوتوث گوشی خاموش است؛ اول روشنش کن."); return; }
        if (!hasPermissions()) { listener.onStatus("اجازه بلوتوث داده نشده است."); return; }
        found.clear();
        scanner = a.getBluetoothLeScanner();
        if (scanner == null) { listener.onStatus("اسکن بلوتوث ممکن نشد."); return; }
        try {
            scanner.startScan(scanCallback);
            scanning = true;
            listener.onStatus("در حال جستجوی گجت‌های سلامتی نزدیک… (۱۰ ثانیه)");
            ui.postDelayed(this::stopScan, 10000);
        } catch (SecurityException e) {
            listener.onStatus("اجازه بلوتوث داده نشده است.");
        }
    }

    public void stopScan() {
        if (scanner != null && scanning) {
            try { scanner.stopScan(scanCallback); } catch (Exception ignored) {}
        }
        scanning = false;
    }

    private final ScanCallback scanCallback = new ScanCallback() {
        @Override public void onScanResult(int type, ScanResult result) {
            BluetoothDevice d = result.getDevice();
            String name;
            try { name = d.getName(); } catch (SecurityException e) { name = null; }
            if (name == null || name.isEmpty()) name = "گجت بدون نام";
            found.put(d.getAddress(),
                    new String[]{name, d.getAddress(), String.valueOf(result.getRssi())});
            listener.onDevices(new ArrayList<>(found.values()));
        }
        @Override public void onScanFailed(int errorCode) {
            listener.onStatus("جستجو ناموفق بود (کد " + errorCode + ").");
        }
    };

    public void connect(String address) {
        BluetoothAdapter a = adapter();
        if (a == null) return;
        stopScan();
        disconnect();
        try {
            BluetoothDevice d = a.getRemoteDevice(address);
            listener.onStatus("در حال اتصال…");
            gatt = d.connectGatt(ctx, false, gattCallback);
        } catch (Exception e) {
            listener.onStatus("اتصال ممکن نشد.");
        }
    }

    public void disconnect() {
        if (gatt != null) {
            try { gatt.disconnect(); gatt.close(); } catch (Exception ignored) {}
            gatt = null;
        }
    }

    private final BluetoothGattCallback gattCallback = new BluetoothGattCallback() {
        @Override public void onConnectionStateChange(BluetoothGatt g, int status, int newState) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                ui.post(() -> listener.onStatus("متصل شد؛ در حال خواندن سرویس‌ها…"));
                try { g.discoverServices(); } catch (SecurityException ignored) {}
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                ui.post(() -> listener.onStatus("اتصال گجت قطع شد."));
            }
        }

        @Override public void onServicesDiscovered(BluetoothGatt g, int status) {
            boolean any = false;
            BluetoothGattService hr = g.getService(HR_SERVICE);
            if (hr != null) {
                BluetoothGattCharacteristic ch = hr.getCharacteristic(HR_MEASUREMENT);
                if (ch != null) {
                    try {
                        g.setCharacteristicNotification(ch, true);
                        android.bluetooth.BluetoothGattDescriptor cccd = ch.getDescriptor(CCCD);
                        if (cccd != null) {
                            cccd.setValue(android.bluetooth.BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                            g.writeDescriptor(cccd);
                        }
                        any = true;
                    } catch (SecurityException ignored) {}
                }
            }
            BluetoothGattService bat = g.getService(BATTERY_SERVICE);
            if (bat != null) {
                BluetoothGattCharacteristic ch = bat.getCharacteristic(BATTERY_LEVEL);
                if (ch != null) {
                    try { g.readCharacteristic(ch); any = true; }
                    catch (SecurityException ignored) {}
                }
            }
            final boolean foundAny = any;
            ui.post(() -> listener.onStatus(foundAny
                    ? "گجت متصل است؛ ضربان قلب/باتری اگر گجت بفرستد اینجا می‌آید."
                    : "متصل شد ولی سرویس استاندارد ضربان/باتری ندارد؛ احتمالاً دستبند اختصاصی است و برنامه سازنده‌اش را می‌خواهد."));
        }

        @Override public void onCharacteristicChanged(BluetoothGatt g,
                                                      BluetoothGattCharacteristic ch) {
            handleValue(ch);
        }

        @Override public void onCharacteristicRead(BluetoothGatt g,
                                                   BluetoothGattCharacteristic ch, int status) {
            handleValue(ch);
        }

        private void handleValue(BluetoothGattCharacteristic ch) {
            byte[] v = ch.getValue();
            if (v == null || v.length == 0) return;
            if (HR_MEASUREMENT.equals(ch.getUuid())) {
                int bpm = parseHeartRate(v);
                if (bpm > 0) ui.post(() -> listener.onHeartRate(bpm));
            } else if (BATTERY_LEVEL.equals(ch.getUuid())) {
                int pct = v[0] & 0xFF;
                ui.post(() -> listener.onBattery(pct));
            }
        }
    };

    public static int parseHeartRate(byte[] v) { return Features.parseHeartRate(v); }

    public static String explanationFa() {
        return "گجت‌هایی که سرویس استاندارد بلوتوث دارند (ضربان قلب و باتری) اینجا "
                + "وصل می‌شوند و ضربان و شارژشان نشان داده می‌شود. صادقانه: خیلی از "
                + "دستبندها (مثل Mi Band) پروتکل اختصاصی و رمزگذاری‌شده دارند و قدم و "
                + "ضربان را فقط به برنامه سازنده خودشان می‌دهند؛ آن‌ها در جستجو دیده "
                + "می‌شوند ولی اینجا عددی نمی‌دهند. قدم‌شمار گوشی بدون گجت هم کامل کار می‌کند.";
    }
}
