package nl.iziairco;

import java.util.*;

public final class DaikinSmoke {
    static void require(boolean value,String label){if(!value)throw new AssertionError(label);}
    static void rejected(String body)throws Exception{
        try{DaikinProtocol.parse(body);throw new AssertionError("Invalid response accepted");}
        catch(java.io.IOException expected){}
    }
    public static void main(String[] args)throws Exception{
        Map<String,String> basic=DaikinProtocol.parse("ret=OK,type=aircon,mac=001122334455,ver=1_2_54,ssid1=private,pw=secret,name=private,id=private");
        require(DaikinProtocol.identity(basic).equals("001122334455"),"identity");
        String sanitized=DaikinProtocol.safeInventory(basic);
        require(sanitized.contains("ver=1_2_54")&&!sanitized.contains("private")&&!sanitized.contains("secret")&&!sanitized.contains("001122334455"),"privacy");
        rejected("ret=NG");rejected("pow=1");rejected("ret=OK,pow=1,pow=0");
        Map<String,String> c=DaikinProtocol.parse("ret=OK,pow=1,mode=3,stemp=23.5,shum=0,f_rate=7,f_dir=0,dt4=21.0,dh4=0,dfr4=A");
        Map<String,String> sensor=DaikinProtocol.parse("ret=OK,htemp=22.5,otemp=5.0,cmpfreq=40");
        AirconFrame f=DaikinProtocol.status(c,sensor);
        require(f.daikin&&f.on&&f.mode==AirconFrame.COOL&&f.fan==5&&f.setpoint==23.5&&f.indoorC==22.5,"status");
        require(DaikinProtocol.fan("A")==0&&DaikinProtocol.fan("B")==DaikinProtocol.QUIET,"fan distinction");
        Map<String,String> set=DaikinProtocol.command(c,Collections.singletonMap(AirconFrame.Field.FAN,DaikinProtocol.QUIET));
        require("B".equals(set.get("f_rate"))&&"23.5".equals(set.get("stemp"))&&"0".equals(set.get("f_dir")),"preserve settings");
        set=DaikinProtocol.command(c,Collections.singletonMap(AirconFrame.Field.MODE,AirconFrame.HEAT));
        require("4".equals(set.get("mode"))&&"21.0".equals(set.get("stemp")),"mode presets");
        try{DaikinProtocol.command(c,Collections.singletonMap(AirconFrame.Field.SILENT,1));throw new AssertionError("unsupported write");}catch(java.io.IOException expected){}
        require(DaikinProtocol.INVENTORY.length==6,"six probes");
        System.out.println("Daikin protocol smoke passed");
    }
}
