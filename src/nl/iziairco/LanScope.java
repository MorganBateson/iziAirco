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
    private final Network vpnNetwork;
    private final LinkProperties vpnLinks;

    private LanScope(Network network, LinkProperties links) { this(network,links,null,null); }
    private LanScope(Network network, LinkProperties links, Network vpnNetwork, LinkProperties vpnLinks) {
        this.network = network;
        this.links = links;
        this.vpnNetwork=vpnNetwork;
        this.vpnLinks=vpnLinks;
    }

    boolean vpnExcludedRoute() { return vpnNetwork!=null; }
    boolean wifi(Context context) {
        try {
            ConnectivityManager cm=context.getSystemService(ConnectivityManager.class);
            NetworkCapabilities caps=cm==null?null:cm.getNetworkCapabilities(network);
            return vpnNetwork==null&&caps!=null&&caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
        }catch(SecurityException denied){return false;}
    }
    java.util.List<InetAddress> broadcasts() {
        java.util.List<InetAddress> result=new java.util.ArrayList<>();
        if(vpnNetwork!=null)return result;
        for(LinkAddress local:links.getLinkAddresses()){
            if(!(local.getAddress() instanceof Inet4Address)||local.getPrefixLength()<16||local.getPrefixLength()>30)continue;
            int ip=ByteBuffer.wrap(local.getAddress().getAddress()).getInt();
            int mask=-1 << (32-local.getPrefixLength());
            try{result.add(InetAddress.getByAddress(ByteBuffer.allocate(4).putInt(ip|~mask).array()));}
            catch(java.net.UnknownHostException ignored){}
        }
        return result;
    }
    java.net.HttpURLConnection open(java.net.URL url) throws java.io.IOException {
        if (!LocalEndpointPolicy.allowed(url) || !contains(url.getHost()))
            throw new java.net.NoRouteToHostException("Unauthorized local endpoint");
        // For an explicitly excluded VPN destination only, use ordinary OS routing, not a bypass binding.
        return (java.net.HttpURLConnection)(vpnNetwork!=null
            ? url.openConnection(java.net.Proxy.NO_PROXY) : network.openConnection(url,java.net.Proxy.NO_PROXY));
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
            if (defaultCaps == null) return null;
            if (defaultCaps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                if(android.os.Build.VERSION.SDK_INT<33) return null;
                LinkProperties vpn=manager.getLinkProperties(active);
                if(vpn==null || vpn.getRoutes().stream().noneMatch(route->route.getType()==android.net.RouteInfo.RTN_THROW)) return null;
                LanScope local=oneLocalNetwork(manager,active);
                return local==null?null:new LanScope(local.network,local.links,active,vpn);
            }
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
            && java.util.Objects.equals(first.vpnNetwork,second.vpnNetwork)
            && (first.vpnLinks==null || first.vpnLinks.getRoutes().equals(second.vpnLinks.getRoutes()))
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
            if(vpnNetwork!=null && !explicitlyExcluded(address)) return false;
            for (LinkAddress local : links.getLinkAddresses()) {
                if (local.getAddress() instanceof Inet4Address && local.getPrefixLength() >= 16
                        && !local.getAddress().equals(address)
                        && sameSubnet(local, address)) return true;
            }
        } catch (java.net.UnknownHostException ignored) {}
        return false;
    }

    private boolean explicitlyExcluded(InetAddress address) {
        if(android.os.Build.VERSION.SDK_INT<33 || vpnLinks==null) return false;
        VpnRoutePolicy decision=new VpnRoutePolicy();
        for(android.net.RouteInfo route:vpnLinks.getRoutes()) {
            if(route.matches(address)) decision.consider(route.getDestination().getPrefixLength(),
                route.getType()==android.net.RouteInfo.RTN_THROW);
        }
        return decision.excluded();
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
