package nl.iziairco;
public final class DaikinDiscoverySmoke {
    static void require(boolean value,String label){if(!value)throw new AssertionError(label);}
    public static void main(String[] args){
        DaikinDiscoveryStats s=new DaikinDiscoveryStats();
        String good="ret=OK,type=aircon,mac=001122334455,ssid=private,password=secret";
        s.accept("192.168.1.2",true,false,good);
        s.accept("192.168.1.2",true,false,good);
        s.accept("192.168.1.3",false,false,good);
        s.accept("192.168.1.2",true,true,good);
        s.accept("192.168.1.2",true,false,"invalid");
        s.accept("192.168.1.2",true,false,"ret=OK,type=other,mac=001122334455");
        require(s.eligible()==1&&s.duplicates==1&&s.outside==1&&s.truncated==1&&s.malformed==1&&s.unsupported==1,"reply categories");
        s.accept("192.168.1.4",true,false,good);
        require(s.eligible()==0&&s.conflicts==1,"conflicting identity must not pair");
        s.accept("192.168.1.2",true,false,good);
        require(s.eligible()==0&&s.conflicts==2,"conflict remains rejected");
        s.attempted=2;s.sent=1;s.sendErrors=1;
        String log=s.summary("receive_window_complete",3500);
        require(log.contains("sent=1")&&log.contains("received=8")&&log.contains("eligible=0"),"counts");
        require(!log.contains("192.168")&&!log.contains("001122334455")&&!log.contains("private")&&!log.contains("secret"),"privacy");
        require(new DaikinDiscoveryStats().summary("cancelled_or_route_changed",200).contains("received=0"),"empty/cancel summary");
        System.out.println("Daikin discovery diagnostics smoke passed");
    }
}
