package com.scooterdiagnostic;

import android.Manifest;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

public final class MainActivity extends Activity {
    private static final int REQUEST_BLE_PERMISSIONS = 100;
    private static final int SCAN_DURATION_MS = 12_000;
    private static final String NINEBOT_CUSTOM_SERVICE =
            "6e400001-0000-0000-006e-696e65626f74";
    private static final String NORDIC_UART_SERVICE =
            "6e400001-b5a3-f393-e0a9-e50e24dcca9e";

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Map<String, DeviceEntry> devices = new LinkedHashMap<>();
    private BluetoothAdapter bluetoothAdapter;
    private BluetoothLeScanner scanner;
    private LinearLayout root;
    private LinearLayout page;
    private TextView statusView;
    private Button scanButton;
    private boolean scanning;
    private String activeTab = "Devices";

    private final Runnable stopScanTask = new Runnable() {
        @Override
        public void run() {
            stopScan();
            if (statusView != null) {
                statusView.setText("Scan finished. Tap Scan to search again.");
            }
        }
    };

    private final ScanCallback scanCallback = new ScanCallback() {
        @Override
        public void onScanResult(int callbackType, ScanResult result) {
            runOnUiThread(() -> addDevice(result));
        }

        @Override
        public void onBatchScanResults(List<ScanResult> results) {
            runOnUiThread(() -> {
                for (ScanResult result : results) {
                    addDevice(result);
                }
            });
        }

        @Override
        public void onScanFailed(int errorCode) {
            runOnUiThread(() -> {
                stopScan();
                statusView.setText("Bluetooth scan failed (error " + errorCode + ").");
                showToast("Scan failed. Check Bluetooth and permissions.");
            });
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        BluetoothManager manager = (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
        bluetoothAdapter = manager == null ? null : manager.getAdapter();
        showPage("Devices");
    }

    @Override
    protected void onPause() {
        stopScan();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(stopScanTask);
        super.onDestroy();
    }

    private void showPage(String tab) {
        if (scanning) {
            stopScan();
        }
        activeTab = tab;
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFFF5F7FA);
        root.setPadding(dp(20), dp(16), dp(20), dp(12));

        TextView title = text("Scooter Diagnostic", 26, 0xFF102A43, true);
        root.addView(title, matchWrap());
        TextView subtitle = text("BLE discovery and GATT metadata inspection", 14, 0xFF52606D, false);
        root.addView(subtitle, margin(matchWrap(), 0, 4, 0, 12));

        ScrollView scroll = new ScrollView(this);
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(page);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        addBottomNavigation();
        setContentView(root);

        if ("Devices".equals(tab)) {
            renderDevices();
        } else if ("Protocols".equals(tab)) {
            renderProtocols();
        } else {
            renderAbout();
        }
    }

    private void renderDevices() {
        if (bluetoothAdapter == null) {
            addCard("Bluetooth unavailable",
                    "This phone does not expose a Bluetooth adapter. BLE scanning is unavailable.");
            return;
        }

        scanButton = button(scanning ? "Stop scan" : "Scan nearby devices");
        scanButton.setOnClickListener(view -> {
            if (scanning) {
                stopScan();
                statusView.setText("Scan stopped.");
            } else {
                beginScan();
            }
        });
        page.addView(scanButton, margin(matchWrap(), 0, 4, 0, 8));

        statusView = text("Tap Scan to discover nearby BLE advertisements.", 14, 0xFF52606D, false);
        page.addView(statusView, margin(matchWrap(), 0, 0, 0, 12));

        TextView note = text(
                "Scan advertisements or open the GATT inspector for a selected device. "
                        + "The inspector does not pair, authenticate, read/write values, or send commands.",
                14, 0xFF334E68, false);
        page.addView(note, margin(matchWrap(), 0, 0, 0, 12));
        renderDeviceList();
    }

    private void renderDeviceList() {
        if (page == null || !"Devices".equals(activeTab)) {
            return;
        }
        int start = 3;
        while (page.getChildCount() > start) {
            page.removeViewAt(start);
        }
        if (devices.isEmpty()) {
            page.addView(text("No devices found yet.", 16, 0xFF334E68, true),
                    margin(matchWrap(), 0, 4, 0, 10));
            return;
        }
        for (DeviceEntry entry : devices.values()) {
            LinearLayout card = card();
            card.addView(text(entry.name, 17, 0xFF102A43, true), matchWrap());
            card.addView(text(entry.address + "  ·  " + entry.rssi + " dBm",
                    13, 0xFF52606D, false), margin(matchWrap(), 0, 4, 0, 0));
            card.addView(text(entry.profile, 13, 0xFF334E68, false),
                    margin(matchWrap(), 0, 6, 0, 0));
            if (!entry.services.isEmpty()) {
                card.addView(text("Advertised: " + join(entry.services, ", "),
                        12, 0xFF627D98, false), margin(matchWrap(), 0, 4, 0, 0));
            }
            Button inspectButton = button("Connect / inspect GATT");
            inspectButton.setOnClickListener(view -> {
                Intent intent = new Intent(MainActivity.this, GattActivity.class);
                intent.putExtra(GattActivity.EXTRA_ADDRESS, entry.address);
                intent.putExtra(GattActivity.EXTRA_NAME, entry.name);
                startActivity(intent);
            });
            card.addView(inspectButton, margin(matchWrap(), 0, 8, 0, 0));
            page.addView(card, margin(matchWrap(), 0, 4, 0, 8));
        }
    }

    private void renderProtocols() {
        addSection("Why BLE name alone is not enough",
                "A shared Bluetooth service can carry different wire protocols. The apps examined "
                        + "here do not all speak the same protocol; the scanner reports hints only.");
        addSection("Legacy NineHack",
                "The inspected build uses Nordic UART UUIDs and A3 A4 framed, XOR/CRC8 messages. "
                        + "Its Config and Info tabs are placeholders in that APK.");
        addSection("CuteUrent / NyasBot",
                "The inspected apps use Nordic UART UUIDs too, but their A3 A4 framing and "
                        + "command set are not the Codeberg 5A A5 Encryption2 protocol.");
        addSection("Segway-Ninebot reference",
                "The Codeberg documentation describes separate protocol generations, including "
                        + "5A A5 Encryption2. The modern custom Ninebot GATT service is distinct "
                        + "from the Nordic UART service. This app does not implement that protocol.");
        addSection("Äike article",
                "The blog describes a separate BLE profile and a reported shared-key security flaw. "
                        + "It is not evidence that the four supplied APKs target Äike scooters.");
        addSection("Omni Sharing",
                "The inspected APK is protected and contains native code. Its BLE protocol was "
                        + "not confirmed in the static Java extraction.");
    }

    private void renderAbout() {
        addSection("What this app currently does",
                "Scans for BLE advertisements, lists nearby devices, signal strength and any "
                        + "advertised service UUIDs, and opens a GATT inspector for a selected device. "
                        + "The inspector lists service and characteristic UUIDs and properties.");
        addSection("What it does not do",
                "No pairing, authentication, characteristic value reads/writes, cloud access, "
                        + "telemetry commands, vehicle control, configuration writes, firmware updates, or data upload.");
        addSection("Privacy",
                "Scan results and GATT metadata remain in memory and are cleared when the app process ends. "
                        + "No account, analytics, or network permission is included.");
        addSection("Permissions",
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                        ? "Android 12+ requires Nearby devices permissions for BLE scanning and connecting."
                        : "Older Android versions request location permission only to authorize BLE discovery.");
    }

    private void addSection(String heading, String body) {
        LinearLayout card = card();
        card.addView(text(heading, 17, 0xFF102A43, true), matchWrap());
        card.addView(text(body, 14, 0xFF334E68, false), margin(matchWrap(), 0, 6, 0, 0));
        page.addView(card, margin(matchWrap(), 0, 4, 0, 10));
    }

    private void addCard(String heading, String body) {
        addSection(heading, body);
    }

    private void addBottomNavigation() {
        LinearLayout nav = new LinearLayout(this);
        nav.setGravity(Gravity.CENTER);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        String[] tabs = {"Devices", "Protocols", "About"};
        for (String tab : tabs) {
            Button item = button(tab);
            item.setAllCaps(false);
            item.setTextSize(13);
            item.setEnabled(!tab.equals(activeTab));
            item.setOnClickListener(view -> showPage(tab));
            nav.addView(item, new LinearLayout.LayoutParams(0, dp(48), 1));
        }
        root.addView(nav, matchWrap());
    }

    private void beginScan() {
        if (!hasScanPermissions()) {
            requestPermissions(requiredPermissions(), REQUEST_BLE_PERMISSIONS);
            return;
        }
        if (bluetoothAdapter == null) {
            statusView.setText("Bluetooth is not available on this device.");
            return;
        }
        try {
            if (!bluetoothAdapter.isEnabled()) {
                statusView.setText("Turn on Bluetooth, then tap Scan again.");
                startActivity(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE));
                return;
            }
            scanner = bluetoothAdapter.getBluetoothLeScanner();
            if (scanner == null) {
                statusView.setText("BLE scanner unavailable. Check that Bluetooth is enabled.");
                return;
            }
            devices.clear();
            renderDeviceList();
            scanner.startScan(scanCallback);
            scanning = true;
            scanButton.setText("Stop scan");
            statusView.setText("Scanning for 12 seconds…");
            handler.removeCallbacks(stopScanTask);
            handler.postDelayed(stopScanTask, SCAN_DURATION_MS);
        } catch (SecurityException exception) {
            statusView.setText("Bluetooth permission was denied. Grant Nearby devices access and retry.");
        } catch (IllegalStateException exception) {
            statusView.setText("Bluetooth is not ready: " + safeMessage(exception));
        }
    }

    private void stopScan() {
        handler.removeCallbacks(stopScanTask);
        if (scanning && scanner != null) {
            try {
                scanner.stopScan(scanCallback);
            } catch (SecurityException exception) {
                if (statusView != null && "Devices".equals(activeTab)) {
                    statusView.setText("Scan stopped, but Android denied scanner cleanup.");
                }
            } catch (IllegalStateException exception) {
                if (statusView != null && "Devices".equals(activeTab)) {
                    statusView.setText("Scanner stopped unexpectedly: " + safeMessage(exception));
                }
            }
        }
        scanning = false;
        if (scanButton != null) {
            scanButton.setText("Scan nearby devices");
        }
    }

    private void addDevice(ScanResult result) {
        String address;
        String name;
        try {
            address = result.getDevice().getAddress();
            name = result.getScanRecord() == null ? null : result.getScanRecord().getDeviceName();
            if (name == null || name.trim().isEmpty()) {
                name = result.getDevice().getName();
            }
        } catch (SecurityException exception) {
            statusView.setText("Android denied access to BLE device metadata.");
            return;
        }
        if (address == null) {
            return;
        }

        List<String> advertisedServices = new ArrayList<>();
        if (result.getScanRecord() != null && result.getScanRecord().getServiceUuids() != null) {
            for (android.os.ParcelUuid service : result.getScanRecord().getServiceUuids()) {
                advertisedServices.add(service.getUuid().toString());
            }
        }
        String displayName = name == null || name.trim().isEmpty() ? "Unnamed BLE device" : name.trim();
        DeviceEntry entry = new DeviceEntry(
                displayName, address, result.getRssi(), advertisedServices,
                classify(displayName, advertisedServices));
        devices.put(address, entry);
        renderDeviceList();
        statusView.setText("Found " + devices.size() + " device" + (devices.size() == 1 ? "" : "s")
                + (scanning ? " · scanning…" : ""));
    }

    private String classify(String name, List<String> services) {
        for (String service : services) {
            if (NINEBOT_CUSTOM_SERVICE.equalsIgnoreCase(service)) {
                return "Advertises the documented Ninebot custom GATT service; protocol not verified.";
            }
            if (NORDIC_UART_SERVICE.equalsIgnoreCase(service)) {
                return "Advertises Nordic UART; multiple incompatible scooter protocols use this profile.";
            }
        }
        String upperName = name.toUpperCase(Locale.ROOT);
        if (upperName.startsWith("S1D") || upperName.startsWith("NB-")
                || upperName.startsWith("NINEBOT")) {
            return "Name resembles a Segway-Ninebot device; verify service and model manually.";
        }
        if (upperName.startsWith("AIKE")) {
            return "Name resembles an Äike device; separate protocol, not tested here.";
        }
        return "No known scooter profile found in this advertisement.";
    }

    private boolean hasScanPermissions() {
        for (String permission : requiredPermissions()) {
            if (checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) {
                return false;
            }
        }
        return true;
    }

    private String[] requiredPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return new String[] {Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT};
        }
        return new String[] {Manifest.permission.ACCESS_FINE_LOCATION};
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQUEST_BLE_PERMISSIONS) {
            return;
        }
        boolean granted = grantResults.length > 0;
        for (int result : grantResults) {
            granted &= result == PackageManager.PERMISSION_GRANTED;
        }
        if (granted) {
            beginScan();
        } else if (statusView != null) {
            statusView.setText("Permission denied. BLE scanning requires the requested permission.");
        }
    }

    private LinearLayout card() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        card.setBackgroundColor(0xFFFFFFFF);
        return card;
    }

    private TextView text(String value, int sizeSp, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(sizeSp);
        view.setTextColor(color);
        if (bold) {
            view.setTypeface(null, android.graphics.Typeface.BOLD);
        }
        return view;
    }

    private Button button(String label) {
        Button view = new Button(this);
        view.setText(label);
        view.setAllCaps(false);
        return view;
    }

    private LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private LinearLayout.LayoutParams margin(LinearLayout.LayoutParams params,
                                               int left, int top, int right, int bottom) {
        params.setMargins(dp(left), dp(top), dp(right), dp(bottom));
        return params;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void showToast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    private String safeMessage(Exception exception) {
        String message = exception.getMessage();
        return message == null || message.trim().isEmpty() ? exception.getClass().getSimpleName() : message;
    }

    private String join(List<String> values, String separator) {
        StringBuilder result = new StringBuilder();
        for (String value : values) {
            if (result.length() > 0) {
                result.append(separator);
            }
            result.append(value);
        }
        return result.toString();
    }

    private static final class DeviceEntry {
        final String name;
        final String address;
        final int rssi;
        final List<String> services;
        final String profile;

        DeviceEntry(String name, String address, int rssi, List<String> services, String profile) {
            this.name = name;
            this.address = address;
            this.rssi = rssi;
            this.services = services;
            this.profile = profile;
        }
    }
}
