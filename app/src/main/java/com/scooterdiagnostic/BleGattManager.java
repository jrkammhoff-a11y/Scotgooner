package com.scooterdiagnostic;

import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothProfile;
import android.content.Context;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Owns one GATT connection and exposes metadata only. It never reads or writes
 * characteristic values and never implements a scooter command protocol.
 */
final class BleGattManager {
    interface Callback {
        void onStatusChanged(String status);

        void onServicesChanged(List<ServiceInfo> services);
    }

    static final class ServiceInfo {
        final String uuid;
        final List<CharacteristicInfo> characteristics;

        ServiceInfo(String uuid, List<CharacteristicInfo> characteristics) {
            this.uuid = uuid;
            this.characteristics = characteristics;
        }
    }

    static final class CharacteristicInfo {
        final String uuid;
        final String properties;

        CharacteristicInfo(String uuid, String properties) {
            this.uuid = uuid;
            this.properties = properties;
        }
    }

    private final Context context;
    private final Callback callback;
    private BluetoothGatt gatt;
    private String address;
    private String name;
    private boolean connected;
    private boolean connecting;

    BleGattManager(Context context, Callback callback) {
        this.context = context.getApplicationContext();
        this.callback = callback;
    }

    void connect(BluetoothDevice device) {
        closeCurrent(false);
        try {
            address = device.getAddress();
            name = device.getName();
        } catch (SecurityException exception) {
            callback.onStatusChanged("Bluetooth permission is required to connect.");
            return;
        }

        connecting = true;
        connected = false;
        callback.onStatusChanged("Connecting to " + displayName() + "…");
        callback.onServicesChanged(Collections.<ServiceInfo>emptyList());
        try {
            gatt = device.connectGatt(context, false, new GattCallback(), BluetoothDevice.TRANSPORT_LE);
            if (gatt == null) {
                connecting = false;
                callback.onStatusChanged("Android could not create a GATT connection.");
            }
        } catch (SecurityException exception) {
            connecting = false;
            callback.onStatusChanged("Bluetooth permission was denied.");
        } catch (IllegalArgumentException exception) {
            connecting = false;
            callback.onStatusChanged("Invalid Bluetooth device: " + safeMessage(exception));
        }
    }

    void disconnect() {
        closeCurrent(true);
    }

    void close() {
        closeCurrent(false);
    }

    boolean hasActiveConnection() {
        return gatt != null || connecting || connected;
    }

    private void closeCurrent(boolean notifyStatus) {
        BluetoothGatt oldGatt = gatt;
        gatt = null;
        connected = false;
        connecting = false;
        if (oldGatt != null) {
            try {
                oldGatt.disconnect();
            } catch (SecurityException ignored) {
                // Closing below still releases the native GATT client.
            } catch (IllegalStateException ignored) {
                // The stack may already have torn the connection down.
            }
            try {
                oldGatt.close();
            } catch (SecurityException ignored) {
                // Permission may have been revoked while the activity was open.
            } catch (IllegalStateException ignored) {
                // The GATT client is already closed.
            }
        }
        callback.onServicesChanged(Collections.<ServiceInfo>emptyList());
        if (notifyStatus) {
            callback.onStatusChanged("Disconnected.");
        }
    }

    private void fail(String message) {
        closeCurrent(false);
        callback.onStatusChanged(message);
    }

    private String displayName() {
        if (name == null || name.trim().isEmpty()) {
            return address;
        }
        return name + " (" + address + ")";
    }

    private static String safeMessage(Exception exception) {
        String message = exception.getMessage();
        return message == null || message.trim().isEmpty()
                ? exception.getClass().getSimpleName() : message;
    }

    private final class GattCallback extends BluetoothGattCallback {
        @Override
        public void onConnectionStateChange(BluetoothGatt callbackGatt, int status, int newState) {
            if (gatt != callbackGatt) {
                return;
            }
            if (status != BluetoothGatt.GATT_SUCCESS) {
                fail("Connection failed (GATT status " + status + ").");
                return;
            }
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                connected = true;
                connecting = false;
                callback.onStatusChanged("Connected to " + displayName()
                        + ". Discovering services…");
                try {
                    if (!callbackGatt.discoverServices()) {
                        fail("Service discovery could not start.");
                    }
                } catch (SecurityException exception) {
                    fail("Bluetooth permission was denied during discovery.");
                } catch (IllegalStateException exception) {
                    fail("Service discovery is unavailable: " + safeMessage(exception));
                }
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                connected = false;
                connecting = false;
                callback.onServicesChanged(Collections.<ServiceInfo>emptyList());
                callback.onStatusChanged("Disconnected.");
                try {
                    callbackGatt.close();
                } catch (SecurityException ignored) {
                    // Permission may have been revoked during the connection.
                } catch (IllegalStateException ignored) {
                    // The GATT client is already closed.
                }
                gatt = null;
            }
        }

        @Override
        public void onServicesDiscovered(BluetoothGatt callbackGatt, int status) {
            if (gatt != callbackGatt) {
                return;
            }
            if (status != BluetoothGatt.GATT_SUCCESS) {
                fail("Service discovery failed (GATT status " + status + ").");
                return;
            }

            List<ServiceInfo> services = new ArrayList<>();
            for (BluetoothGattService service : callbackGatt.getServices()) {
                List<CharacteristicInfo> characteristics = new ArrayList<>();
                for (BluetoothGattCharacteristic characteristic : service.getCharacteristics()) {
                    characteristics.add(new CharacteristicInfo(
                            characteristic.getUuid().toString(),
                            propertiesLabel(characteristic.getProperties())));
                }
                services.add(new ServiceInfo(service.getUuid().toString(), characteristics));
            }
            callback.onServicesChanged(services);
            callback.onStatusChanged("Connected to " + displayName() + " · "
                    + services.size() + " services discovered.");
        }
    }

    private static String propertiesLabel(int properties) {
        List<String> labels = new ArrayList<>();
        if ((properties & BluetoothGattCharacteristic.PROPERTY_BROADCAST) != 0) {
            labels.add("broadcast");
        }
        if ((properties & BluetoothGattCharacteristic.PROPERTY_READ) != 0) {
            labels.add("read");
        }
        if ((properties & BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0) {
            labels.add("write without response");
        }
        if ((properties & BluetoothGattCharacteristic.PROPERTY_WRITE) != 0) {
            labels.add("write");
        }
        if ((properties & BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0) {
            labels.add("notify");
        }
        if ((properties & BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0) {
            labels.add("indicate");
        }
        if ((properties & BluetoothGattCharacteristic.PROPERTY_SIGNED_WRITE) != 0) {
            labels.add("signed write");
        }
        if (labels.isEmpty()) {
            return "no standard properties";
        }
        StringBuilder result = new StringBuilder();
        for (String label : labels) {
            if (result.length() > 0) {
                result.append(", ");
            }
            result.append(label);
        }
        return result.toString();
    }
}
