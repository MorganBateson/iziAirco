package nl.iziairco;
import java.io.FileInputStream;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.Base64;

public final class TlsPinSmoke {
    interface Checked { void run() throws Exception; }
    static void reject(Checked check) throws Exception {
        try { check.run(); } catch (CertificateException expected) { return; }
        throw new AssertionError("Unexpected trust");
    }
    static X509Certificate load(String path) throws Exception {
        try (FileInputStream input = new FileInputStream(path)) {
            return (X509Certificate)CertificateFactory.getInstance("X.509").generateCertificate(input);
        }
    }
    public static void main(String[] args) throws Exception {
        String a=Base64.getEncoder().encodeToString(new byte[32]);
        byte[] other=new byte[32]; other[0]=1;
        String b=Base64.getEncoder().encodeToString(other);
        TlsPinPolicy.requirePin(null,a,true);
        TlsPinPolicy.requirePin(a,a,false);
        reject(()->TlsPinPolicy.requirePin(null,a,false));
        reject(()->TlsPinPolicy.requirePin(a,b,true));
        reject(()->TlsPinPolicy.requirePin("",a,true));
        reject(()->TlsPinPolicy.requirePin(null,"bad",true));
        if(args.length!=2) throw new AssertionError("Expected valid and expired test certificates");
        X509Certificate current=load(args[0]), expired=load(args[1]);
        String pin=TlsPinPolicy.verify(current,null,true);
        TlsPinPolicy.verify(current,pin,false);
        reject(()->TlsPinPolicy.verify(current,null,false));
        reject(()->TlsPinPolicy.verify(expired,null,true));
        System.out.println("TLS pin policy smoke passed");
    }
}
