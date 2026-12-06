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
        try {
            Network active = manager.getActiveNetwork();
            if (active == null) return null;
            NetworkCapabilities defaultCaps = manager.getNetworkCapabilities(active);
            if (defaultCaps == null || defaultCaps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return null;
            LanScope preferred = local(manager, active, defaultCaps);
            if (preferred != null || !defaultCaps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR))
                return preferred;
            return oneLocalNetwork(manager, active);
        } catch (SecurityException unavailable) {
            return null;
        }
    }

    @SuppressWarnings("deprecation") // One synchronous snapshot when the default is cellular.
    private static LanScope oneLocalNetwork(ConnectivityManager manager, Network active) {
        LanScope found = null;
        for (Network network : manager.getAllNetworks()) {
            if (network.equals(active)) continue;
            LanScope candidate = local(manager, network, manager.getNetworkCapabilities(network));
            if (candidate == null) continue;
            if (found != null) return null; // No unambiguous alternative local network.
            found = candidate;
        }
        return found;
    }

    private static LanScope local(ConnectivityManager manager, Network network, NetworkCapabilities caps) {
        if (caps == null || caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                || (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                    && !caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))) return null;
        LinkProperties links = manager.getLinkProperties(network);
        if (links == null) return null;
        boolean localIpv4 = links.getLinkAddresses().stream().anyMatch(link ->
            link.getAddress() instanceof Inet4Address && link.getPrefixLength() >= 16
                && LocalAircon.isPrivateAddress(link.getAddress().getHostAddress()));
        return localIpv4 ? new LanScope(network, links) : null;
    }

    static boolean same(LanScope first, LanScope second) {
        return first == second || first != null && second != null
            && first.network.equals(second.network)
            && first.links.getLinkAddresses().equals(second.links.getLinkAddresses())
            && first.links.getRoutes().equals(second.links.getRoutes());
    }

    static boolean mobileOnly(Context context) {
        ConnectivityManager manager = context.getSystemService(ConnectivityManager.class);
        try {
            Network active = manager == null ? null : manager.getActiveNetwork();
            NetworkCapabilities caps = active == null ? null : manager.getNetworkCapabilities(active);
            return caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
                && !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                && !caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
                && !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN);
        } catch (SecurityException unavailable) {
            return false;
        }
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
