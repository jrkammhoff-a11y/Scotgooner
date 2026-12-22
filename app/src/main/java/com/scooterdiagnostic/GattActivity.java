package com.scooterdiagnostic;

import android.Manifest;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** Displays the GATT metadata of one user-selected BLE device. */
public final class GattActivity extends Activity {
    public static final String EXTRA_ADDRESS = "com.scooterdiagnostic.extra.ADDRESS";
    public static final String EXTRA_NAME = "com.scooterdiagnostic.extra.NAME";
    private static final int REQUEST_CONNECT_PERMISSION = 200;

    private String deviceAddress;
    private String deviceName;
    private BleGattManager gattManager;
    private TextView statusView;
    private Button disconnectButton;
    private LinearLayout details;
    private String statusText = "Preparing BLE connection…";
    private List<BleGattManager.ServiceInfo> services = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        deviceAddress = getIntent().getStringExtra(EXTRA_ADDRESS);
        deviceName = getIntent().getStringExtra(EXTRA_NAME);
        if (deviceAddress == null || deviceAddress.trim().isEmpty()) {
            showFatalError("No Bluetooth device address was supplied.");
            return;
        }

        buildUi();
        gattManager = new BleGattManager(getApplicationContext(), new BleGattManager.Callback() {
            @Override
            public void onStatusChanged(final String status) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    statusText = status;
                    if (statusView != null) {
                        statusView.setText(status);
                    }
                    updateDisconnectButton();
                });
            }

            @Override
            public void onServicesChanged(final List<BleGattManager.ServiceInfo> newServices) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    services = newServices == null
                            ? new ArrayList<BleGattManager.ServiceInfo>() : newServices;
                    renderServices();
                });
            }
        });

        if (!hasConnectPermission()) {
            requestPermissions(new String[] {Manifest.permission.BLUETOOTH_CONNECT},
                    REQUEST_CONNECT_PERMISSION);
        } else {
            connect();
        }
    }

    @Override
    protected void onDestroy() {
        if (gattManager != null) {
            gattManager.close();
        }
        super.onDestroy();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQUEST_CONNECT_PERMISSION) {
            return;
        }
        boolean granted = grantResults.length > 0;
        for (int result : grantResults) {
            granted &= result == PackageManager.PERMISSION_GRANTED;
        }
        if (granted) {
            connect();
        } else if (statusView != null) {
            statusText = "Bluetooth permission denied. The GATT inspector cannot connect.";
            statusView.setText(statusText);
            updateDisconnectButton();
        }
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFFF5F7FA);
        root.setPadding(dp(20), dp(16), dp(20), dp(12));

        root.addView(text("BLE GATT inspector", 26, 0xFF102A43, true), matchWrap());
        String subtitle = deviceName == null || deviceName.trim().isEmpty()
                ? deviceAddress : deviceName + "\n" + deviceAddress;
        root.addView(text(subtitle, 14, 0xFF52606D, false), margin(matchWrap(), 0, 4, 0, 12));

        statusView = text(statusText, 14, 0xFF334E68, false);
        root.addView(statusView, margin(matchWrap(), 0, 0, 0, 8));

        disconnectButton = button("Disconnect");
        disconnectButton.setOnClickListener(view -> {
            if (gattManager != null) {
                gattManager.disconnect();
            }
        });
        root.addView(disconnectButton, margin(matchWrap(), 0, 0, 0, 8));
        updateDisconnectButton();

        TextView note = text(
                "Connection and service discovery only. No pairing, authentication, "
                        + "characteristic reads/writes, or vehicle commands.",
                13, 0xFF52606D, false);
        root.addView(note, margin(matchWrap(), 0, 0, 0, 12));

        ScrollView scroll = new ScrollView(this);
        details = new LinearLayout(this);
        details.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(details);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        setContentView(root);
        renderServices();
    }

    private void connect() {
        if (gattManager == null) {
            return;
        }
        BluetoothManager manager = (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
        BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
        if (adapter == null) {
            statusText = "Bluetooth is not available on this device.";
            if (statusView != null) {
                statusView.setText(statusText);
            }
            return;
        }
        try {
            if (!adapter.isEnabled()) {
                statusText = "Turn on Bluetooth, then reopen this inspector.";
                if (statusView != null) {
                    statusView.setText(statusText);
                }
                startActivity(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE));
                return;
            }
            BluetoothDevice device = adapter.getRemoteDevice(deviceAddress);
            gattManager.connect(device);
        } catch (SecurityException exception) {
            statusText = "Bluetooth permission was denied.";
            if (statusView != null) {
                statusView.setText(statusText);
            }
        } catch (IllegalArgumentException exception) {
            statusText = "Invalid Bluetooth device: " + safeMessage(exception);
            if (statusView != null) {
                statusView.setText(statusText);
            }
        }
    }

    private boolean hasConnectPermission() {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.S
                || checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                == PackageManager.PERMISSION_GRANTED;
    }

    private void updateDisconnectButton() {
        if (disconnectButton != null) {
            disconnectButton.setEnabled(gattManager != null && gattManager.hasActiveConnection());
        }
    }

    private void renderServices() {
        if (details == null) {
            return;
        }
        details.removeAllViews();
        if (services.isEmpty()) {
            details.addView(text("No GATT services loaded. Connect and wait for discovery.",
                    15, 0xFF334E68, false), margin(matchWrap(), 0, 4, 0, 10));
            return;
        }
        for (BleGattManager.ServiceInfo service : services) {
            LinearLayout card = card();
            card.addView(text(service.uuid, 14, 0xFF102A43, true), matchWrap());
            if (service.characteristics.isEmpty()) {
                card.addView(text("No characteristics reported.", 12, 0xFF627D98, false),
                        margin(matchWrap(), 0, 6, 0, 0));
            } else {
                for (BleGattManager.CharacteristicInfo characteristic : service.characteristics) {
                    card.addView(text(characteristic.uuid + "\n" + characteristic.properties,
                            12, 0xFF334E68, false), margin(matchWrap(), 0, 8, 0, 0));
                }
            }
            details.addView(card, margin(matchWrap(), 0, 4, 0, 8));
        }
    }

    private void showFatalError(String message) {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(16), dp(20), dp(12));
        root.addView(text("BLE GATT inspector", 26, 0xFF102A43, true), matchWrap());
        root.addView(text(message, 15, 0xFF334E68, false), margin(matchWrap(), 0, 12, 0, 0));
        setContentView(root);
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

    private static String safeMessage(Exception exception) {
        String message = exception.getMessage();
        return message == null || message.trim().isEmpty()
                ? exception.getClass().getSimpleName() : message;
    }
}
