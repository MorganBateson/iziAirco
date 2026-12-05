package nl.iziairco;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.nio.ByteBuffer;

final class LanScope {
    final Network network;
    private final LinkProperties links;

    private LanScope(Network network, LinkProperties links) {
        this.network = network;
        this.links = links;
    }

    static boolean permitted(Context context) {
        return android.os.Build.VERSION.SDK_INT < 37 || context.getApplicationInfo().targetSdkVersion < 37
            || context.checkSelfPermission("android.permission.ACCESS_LOCAL_NETWORK")
                == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    static LanScope current(Context context) {
        ConnectivityManager manager = context.getSystemService(ConnectivityManager.class);
        if (manager == null || !permitted(context)) return null;
        Network network = manager.getActiveNetwork();
        if (network == null) return null;
        NetworkCapabilities caps = manager.getNetworkCapabilities(network);
        LinkProperties links = manager.getLinkProperties(network);
        if (caps == null || links == null || caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                || (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                    && !caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))) return null;
        return new LanScope(network, links);
    }

    boolean contains(String host) {
        if (!LocalAircon.isPrivateAddress(host)) return false;
        try {
            InetAddress address = InetAddress.getByName(host);
            for (LinkAddress local : links.getLinkAddresses()) {
                if (local.getAddress() instanceof Inet4Address && local.getPrefixLength() >= 16
                        && !local.getAddress().equals(address)
                        && sameSubnet(local, address)) return true;
            }
        } catch (java.net.UnknownHostException ignored) {}
        return false;
    }

    private static boolean sameSubnet(LinkAddress local, InetAddress address) {
        int mask = -1 << (32 - local.getPrefixLength());
        int localAddress = ByteBuffer.wrap(local.getAddress().getAddress()).getInt();
        int peer = ByteBuffer.wrap(address.getAddress()).getInt();
        return (localAddress & mask) == (peer & mask);
    }

    static String describe(Context context) {
        ConnectivityManager manager = context.getSystemService(ConnectivityManager.class);
        Network active = manager == null ? null : manager.getActiveNetwork();
        NetworkCapabilities caps = active == null ? null : manager.getNetworkCapabilities(active);
        String[] names = {"wifi", "cellular", "ethernet", "vpn"};
        int[] transports = {NetworkCapabilities.TRANSPORT_WIFI, NetworkCapabilities.TRANSPORT_CELLULAR,
            NetworkCapabilities.TRANSPORT_ETHERNET, NetworkCapabilities.TRANSPORT_VPN};
        java.util.StringJoiner label = new java.util.StringJoiner("+");
        if (caps != null) {
            for (int i = 0; i < transports.length; i++) if (caps.hasTransport(transports[i])) label.add(names[i]);
        }
        String network = label.length() > 0 ? label.toString() : active == null ? "none" : "other";
        return network + " · LAN permission " + (permitted(context) ? "available" : "denied");
    }
}
