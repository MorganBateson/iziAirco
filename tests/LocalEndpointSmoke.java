package nl.iziairco;
import java.net.URL;
public final class LocalEndpointSmoke {
    public static void main(String[] args) throws Exception {
        for(String s:new String[]{"http://192.168.1.2/","http://10.1.2.3:51443/beaver/","https://172.16.0.2:51443/beaver/","http://192.168.1.2:80/app/"})
            if(!LocalEndpointPolicy.allowed(new URL(s)))throw new AssertionError(s);
        for(String s:new String[]{"http://example.com/","http://8.8.8.8/","http://127.0.0.1/","http://169.254.1.2/","http://192.168.1.2:8080/","http://user@192.168.1.2/","http://192.168.1.2/#fragment","http://192.168.001.2/","https://192.168.1.2/","http://172.32.0.1/"})
            if(LocalEndpointPolicy.allowed(new URL(s)))throw new AssertionError(s);
        System.out.println("Local endpoint policy passed");
    }
}
