package com.ralprong.mmtportal;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import java.net.Inet4Address;
import java.net.InetAddress;

/**
 * Tracks the WiFi network and (optionally) binds this app process to it, so WebView / API traffic
 * always goes over the home WiFi even when the WiFi has no internet (Android would otherwise prefer
 * cellular data).
 */
public class WifiHelper {
    public interface Listener {
        void onWifiChanged();
    }

    private final Context ctx;
    private final ConnectivityManager cm;
    private final WifiManager wm;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Listener listener;
    private boolean bindEnabled;
    private Network wifiNetwork;
    private boolean bound = false;
    private boolean registered = false;
    private boolean connected = false;
    private String ip = "";
    private String ssid = "";
    private int rssi = Integer.MIN_VALUE;

    private final ConnectivityManager.NetworkCallback callback = new ConnectivityManager.NetworkCallback() {
        @Override
        public void onAvailable(Network network) {
            wifiNetwork = network;
            if (bindEnabled) {
                try {
                    cm.bindProcessToNetwork(network);
                    bound = true;
                } catch (Exception ignored) {
                }
            }
            refresh();
            notifyChanged();
        }

        @Override
        public void onLost(Network network) {
            if (wifiNetwork != null && wifiNetwork.equals(network)) {
                wifiNetwork = null;
                if (bound) {
                    try {
                        cm.bindProcessToNetwork(null);
                    } catch (Exception ignored) {
                    }
                    bound = false;
                }
            }
            refresh();
            notifyChanged();
        }

        @Override
        public void onCapabilitiesChanged(Network network, NetworkCapabilities caps) {
            if (wifiNetwork == null) {
                wifiNetwork = network;
            }
            refresh();
            notifyChanged();
        }
    };

    public WifiHelper(Context ctx, boolean bindEnabled, Listener listener) {
        this.ctx = ctx.getApplicationContext();
        this.cm = (ConnectivityManager) this.ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
        this.wm = (WifiManager) this.ctx.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        this.bindEnabled = bindEnabled;
        this.listener = listener;
    }

    public void start() {
        if (registered) {
            return;
        }
        try {
            NetworkRequest req = new NetworkRequest.Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                    .build();
            cm.registerNetworkCallback(req, callback);
            registered = true;
        } catch (Exception ignored) {
        }
        try {
            Network active = cm.getActiveNetwork();
            if (active != null) {
                NetworkCapabilities caps = cm.getNetworkCapabilities(active);
                if (caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                    wifiNetwork = active;
                    if (bindEnabled) {
                        cm.bindProcessToNetwork(active);
                        bound = true;
                    }
                }
            }
        } catch (Exception ignored) {
        }
        refresh();
    }

    public void stop() {
        if (registered) {
            try {
                cm.unregisterNetworkCallback(callback);
            } catch (Exception ignored) {
            }
            registered = false;
        }
        try {
            cm.bindProcessToNetwork(null);
        } catch (Exception ignored) {
        }
        bound = false;
    }

    public void setBindEnabled(boolean enabled) {
        bindEnabled = enabled;
        if (!enabled) {
            try {
                cm.bindProcessToNetwork(null);
            } catch (Exception ignored) {
            }
            bound = false;
        } else if (wifiNetwork != null) {
            try {
                cm.bindProcessToNetwork(wifiNetwork);
                bound = true;
            } catch (Exception ignored) {
            }
        }
        refresh();
        notifyChanged();
    }

    public void refresh() {
        try {
            if (wifiNetwork == null) {
                Network active = cm.getActiveNetwork();
                if (active != null) {
                    NetworkCapabilities caps = cm.getNetworkCapabilities(active);
                    if (caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                        wifiNetwork = active;
                    }
                }
            }
            connected = wifiNetwork != null;
            ip = "";
            if (wifiNetwork != null) {
                LinkProperties lp = cm.getLinkProperties(wifiNetwork);
                if (lp != null) {
                    for (LinkAddress la : lp.getLinkAddresses()) {
                        InetAddress a = la.getAddress();
                        if (a instanceof Inet4Address && !a.isLoopbackAddress()) {
                            ip = a.getHostAddress();
                            break;
                        }
                    }
                }
            }
            ssid = "";
            rssi = Integer.MIN_VALUE;
            if (connected && wm != null) {
                WifiInfo info = wm.getConnectionInfo();
                if (info != null) {
                    rssi = info.getRssi();
                    if (hasSsidPermission()) {
                        String s = info.getSSID();
                        if (s != null) {
                            s = s.trim();
                            if (s.startsWith("\"") && s.endsWith("\"") && s.length() > 2) {
                                s = s.substring(1, s.length() - 1);
                            }
                            if (!s.isEmpty() && !s.equals("<unknown ssid>") && !s.startsWith("0x")) {
                                ssid = s;
                            }
                        }
                    }
                }
            }
        } catch (Exception ignored) {
        }
    }

    public boolean hasSsidPermission() {
        if (Build.VERSION.SDK_INT >= 33) {
            return ctx.checkSelfPermission("android.permission.NEARBY_WIFI_DEVICES")
                    == PackageManager.PERMISSION_GRANTED;
        }
        return ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || ctx.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    private void notifyChanged() {
        main.post(new Runnable() {
            @Override
            public void run() {
                if (listener != null) {
                    listener.onWifiChanged();
                }
            }
        });
    }

    public boolean isWifiConnected() {
        return connected;
    }

    public boolean isBound() {
        return bound;
    }

    public String getIp() {
        return ip == null ? "" : ip;
    }

    public String getSsid() {
        return ssid == null ? "" : ssid;
    }

    public int getRssi() {
        return rssi;
    }

    public String shortLabel() {
        if (!connected) {
            return "未连接 WiFi";
        }
        if (!ssid.isEmpty()) {
            return "WiFi " + ssid;
        }
        return "WiFi 已连接";
    }

    public String describe() {
        if (!connected) {
            return "未连接 WiFi";
        }
        StringBuilder sb = new StringBuilder("WiFi 已连接");
        if (!ssid.isEmpty()) {
            sb.append("（").append(ssid).append("）");
        }
        if (!ip.isEmpty()) {
            sb.append("，IP ").append(ip);
        }
        return sb.toString();
    }
}
