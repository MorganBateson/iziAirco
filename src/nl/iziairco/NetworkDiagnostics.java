package nl.iziairco;

import android.content.Context;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import org.json.JSONObject;
import static nl.iziairco.Diagnostics.put;

final class NetworkDiagnostics {
    private NetworkDiagnostics() {}

    // Diagnostic snapshots describe Android route capabilities, not proof of device reachability.
    static JSONObject capture(Context context, String address) {
        ConnectivityManager manager = context.getSystemService(ConnectivityManager.class);
        WifiManager wifi = context.getApplicationContext().getSystemService(WifiManager.class);
        JSONObject details = new JSONObject();
        boolean wifiState = granted(context, "android.permission.ACCESS_WIFI_STATE");
        boolean networkState = granted(context, "android.permission.ACCESS_NETWORK_STATE");
        put(details, "networkPermission", networkState ? "AVAILABLE" : "DENIED");
        put(details, "wifiStatePermission", wifiState ? "AVAILABLE" : "DENIED");
        put(details, "lanPermission", LanScope.permitted(context) ? "AVAILABLE" : "DENIED");
        put(details, "networkType", "UNKNOWN");
        put(details, "vpnStatus", "UNKNOWN");
        put(details, "wifiStatus", "UNKNOWN");
        put(details, "defaultTransports", "UNKNOWN");
        put(details, "lanRouteStatus", "UNKNOWN");
        put(details, "unitKind", LocalAircon.DEMO.equals(address)?"DEMO":address==null?"GENERAL":"PHYSICAL");
        put(details, "internetStatus", internetStatus(context));
        put(details, "wifiMetricsStatus", "UNAVAILABLE");
        put(details, "wfRacSignalStatus", "UNAVAILABLE");
        if (manager == null || !networkState) return details;
        try {
            Network active = manager.getActiveNetwork();
            LanScope lan = LanScope.current(context);
            NetworkCapabilities activeCaps = active == null ? null : manager.getNetworkCapabilities(active);
            NetworkCapabilities localCaps = lan == null ? null : manager.getNetworkCapabilities(lan.network);
            put(details, "networkType", networkType(activeCaps));
            put(details, "vpnStatus", activeCaps==null?(active==null?"INACTIVE":"UNKNOWN"):
                activeCaps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)?"ACTIVE":"INACTIVE");
            put(details, "wifiStatus", wifiStatus(manager,activeCaps));
            put(details, "defaultTransports", transports(activeCaps));
            boolean route=lan!=null && (address==null || lan.contains(address));
            put(details, "lanRouteStatus",LocalAircon.DEMO.equals(address)?"NOT_APPLICABLE":
                active!=null && activeCaps==null?"UNKNOWN":route?
                (lan.vpnExcludedRoute()?(address==null?"VPN_EXCLUSION_CANDIDATE":"VPN_EXCLUSION"):"AVAILABLE"):"UNAVAILABLE");
            put(details, "localNetworkType", networkType(localCaps));
            put(details, "lanRouteAvailable", route);
            NetworkCapabilities measured = lan == null ? activeCaps : localCaps;
            if (measured == null || !measured.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                    || measured.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return details;
            WifiInfo info = null;
            if (Build.VERSION.SDK_INT >= 31 && measured.getTransportInfo() instanceof WifiInfo) {
                info = (WifiInfo) measured.getTransportInfo();
            } else if (Build.VERSION.SDK_INT < 31 && wifi != null && wifiState) {
                info = legacyInfo(wifi);
            }
            if (info == null) {
                if (!wifiState) put(details, "wifiMetricsStatus", "PERMISSION_DENIED");
                return details;
            }
            addWifi(details, info);
        } catch (SecurityException unavailable) {
            put(details, "wifiMetricsStatus", "PERMISSION_DENIED");
        }
        return details;
    }

    // Internet validation concerns the active default route, not local WF-RAC reachability.
    static String internetStatus(Context context) {
        try {
            if (!granted(context, "android.permission.ACCESS_NETWORK_STATE")) return "UNKNOWN";
            ConnectivityManager manager = context.getSystemService(ConnectivityManager.class);
            if (manager == null) return "UNKNOWN";
            Network active = manager.getActiveNetwork();
            if (active == null) return "UNAVAILABLE";
            NetworkCapabilities caps = manager.getNetworkCapabilities(active);
            if (caps == null) return "UNKNOWN";
            return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                ? "VALIDATED" : "UNAVAILABLE";
        } catch (RuntimeException unavailable) { return "UNKNOWN"; }
    }

    @SuppressWarnings("deprecation")
    private static String wifiStatus(ConnectivityManager manager, NetworkCapabilities active) {
        if(active!=null && active.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return "AVAILABLE";
        boolean unknown=false;
        for(Network network:manager.getAllNetworks()) {
            NetworkCapabilities caps=manager.getNetworkCapabilities(network);
            if(caps==null) unknown=true;
            else if(caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return "AVAILABLE";
        }
        return unknown || (active!=null && active.hasTransport(NetworkCapabilities.TRANSPORT_VPN))?"UNKNOWN":"UNAVAILABLE";
    }

    private static String transports(NetworkCapabilities caps) {
        if(caps==null) return "UNKNOWN";
        java.util.StringJoiner result=new java.util.StringJoiner("+");
        if(caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) result.add("WIFI");
        if(caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) result.add("ETHERNET");
        if(caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) result.add("CELLULAR");
        if(caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) result.add("VPN");
        return result.length()==0?"OTHER":result.toString();
    }

    private static void addWifi(JSONObject details, WifiInfo info) {
        int rssi = info.getRssi();
        if (rssi >= -126 && rssi < 0) {
            put(details, "wifiRssiDbm", rssi);
            put(details, "wifiQuality", quality(rssi));
        }
        int frequency = info.getFrequency();
        if (frequency > 0) {
            put(details, "wifiFrequencyMHz", frequency);
            String band = band(frequency);
            if (band != null) put(details, "wifiBand", band);
        }
        if (info.getLinkSpeed() > 0) put(details, "wifiLinkSpeedMbps", info.getLinkSpeed());
        if (info.getTxLinkSpeedMbps() > 0) put(details, "wifiTxLinkSpeedMbps", info.getTxLinkSpeedMbps());
        if (info.getRxLinkSpeedMbps() > 0) put(details, "wifiRxLinkSpeedMbps", info.getRxLinkSpeedMbps());
        if (details.has("wifiRssiDbm") || details.has("wifiFrequencyMHz") || details.has("wifiLinkSpeedMbps")) {
            put(details, "wifiMetricsStatus", "AVAILABLE");
        }
    }

    @SuppressWarnings("deprecation") // API 29–30 do not expose WifiInfo through NetworkCapabilities.
    private static WifiInfo legacyInfo(WifiManager wifi) { return wifi.getConnectionInfo(); }

    private static boolean granted(Context context, String name) {
        return context.checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED;
    }

    private static String networkType(NetworkCapabilities caps) {
        if (caps == null) return "UNKNOWN";
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return "VPN";
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return "WIFI";
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) return "ETHERNET";
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) return "CELLULAR";
        return "UNKNOWN";
    }

    static String quality(int rssi) {
        if (rssi >= -30) return "EXCELLENT";
        if (rssi >= -50) return "VERY_GOOD";
        if (rssi >= -60) return "GOOD";
        if (rssi >= -67) return "FAIR";
        if (rssi >= -75) return "WEAK";
        return "VERY_WEAK";
    }

    static String band(int mhz) {
        if (mhz >= 2400 && mhz <= 2500) return "2.4_GHZ";
        if (mhz >= 4900 && mhz < 5925) return "5_GHZ";
        if (mhz >= 5925 && mhz <= 7125) return "6_GHZ";
        return null;
    }

}
