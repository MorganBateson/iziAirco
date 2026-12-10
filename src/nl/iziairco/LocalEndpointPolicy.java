package nl.iziairco;

import java.net.URL;

/** No DNS names, public addresses, userinfo, fragments or unexpected device ports. */
final class LocalEndpointPolicy {
    private LocalEndpointPolicy() {}
    static boolean allowed(URL url) {
        if (url == null || url.getUserInfo() != null || url.getRef() != null) return false;
        String host=url.getHost();
        if (!host.matches("(0|[1-9][0-9]{0,2})(\\.(0|[1-9][0-9]{0,2})){3}")) return false;
        String[] parts=host.split("\\.");
        for(String part:parts) if(Integer.parseInt(part)>255) return false;
        int a=Integer.parseInt(parts[0]),b=Integer.parseInt(parts[1]);
        if (!(a==10 || a==172 && b>=16 && b<=31 || a==192 && b==168)) return false;
        String scheme=url.getProtocol();
        int port=url.getPort();
        return "http".equals(scheme) && (port==-1 || port==80 || port==51443)
            || "https".equals(scheme) && port==51443;
    }
}
