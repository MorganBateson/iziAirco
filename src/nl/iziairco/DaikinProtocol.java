package nl.iziairco;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/** BRP069 A/B local API mapping, independently implemented from protocol examples.
 * Reference: fredrike/pydaikin @ 3c88d3fe1ccd64e94c7d54ce52643f2c44cf6058.
 */
final class DaikinProtocol {
    static final String BASIC="common/basic_info", CONTROL="aircon/get_control_info", MODEL="aircon/get_model_info",
        SENSOR="aircon/get_sensor_info", DAY="aircon/get_day_power_ex", WEEK="aircon/get_week_power";
    static final String[] INVENTORY={BASIC,CONTROL,MODEL,SENSOR,DAY,WEEK};
    static final int QUIET=6;
    static Map<String,String> parse(String body) throws IOException {
        if(body==null || body.length()>16384) throw new IOException("Invalid response size");
        Map<String,String> fields=new LinkedHashMap<>();
        for(String part:body.trim().split(",",-1)){
            int eq=part.indexOf('=');
            if(eq<1) continue;
            String k=part.substring(0,eq), v=part.substring(eq+1);
            if(!k.matches("[A-Za-z0-9_]{1,40}") || v.length()>4096 || fields.containsKey(k))
                throw new IOException("Invalid response field");
            fields.put(k,v);
        }
        if(!"OK".equals(fields.get("ret"))) throw new IOException("Daikin response not OK");
        return fields;
    }
    static String identity(Map<String,String> f) throws IOException {
        String mac=f.get("mac");
        if(!"aircon".equals(f.get("type")) || "DGC".equals(f.get("protocol")) ||
                mac==null || !mac.replace(":","").matches("(?i)[0-9a-f]{12}")) throw new IOException("Unknown local Daikin adapter");
        return mac.replace(":","").toUpperCase(java.util.Locale.ROOT);
    }
    static String safeInventory(Map<String,String> f) {
        // Only documented technical fields and numeric capability flags. Never raw text, name, IDs, MAC, SSID, credentials.
        StringBuilder out=new StringBuilder();
        for(Map.Entry<String,String> e:f.entrySet()){
            String k=e.getKey(),v=e.getValue();
            boolean technical=k.matches("ret|type|reg|ver|rev|pv|cpv|cpv_minor|model|adp_kind|pow|mode|adv|stemp|shum|htemp|otemp|hhum|err|cmpfreq|f_rate|f_dir|f_dir_ud|f_dir_lr|elec|temp|temp_rng|humd|s_humd|s_fdir|disp_dry|dmnd|acled|land|m_dtct|hmlmt_l|today_runtime|datas|curr_day_(heat|cool)|prev_1day_(heat|cool)|d[tfh][a-z0-9_]*|en_[a-z0-9_]+");
            boolean sensitive=k.matches("(?i).*(pass|pw|token|key|ssid|bssid|mac|name|user|account|auth|secret|serial|id).*");
            if(technical && !sensitive && v.matches("[A-Za-z0-9_. /-]{0,512}") &&
                    (!k.startsWith("en_") || v.matches("[0-9]{1,8}"))){
                if(out.length()>4500) break;
                if(out.length()>0) out.append(',');
                out.append(k).append('=').append(v);
            }
        }
        return out.toString();
    }
    static double number(String value) {
        try { double n=Double.parseDouble(value); return Double.isFinite(n)&&n>=-60&&n<=100?n:Double.NaN; }
        catch(RuntimeException e){return Double.NaN;}
    }
    static int mode(String value){
        if("3".equals(value))return AirconFrame.COOL;
        if("4".equals(value))return AirconFrame.HEAT;
        if("2".equals(value))return AirconFrame.DRY;
        if("6".equals(value))return 12;
        if("0".equals(value)||"1".equals(value)||"7".equals(value))return 0;
        return -1;
    }
    static int fan(String value){
        if("A".equals(value))return 0;
        if("B".equals(value))return QUIET;
        if(value!=null && value.matches("[3-7]"))return Integer.parseInt(value)-2;
        return -1;
    }
    static AirconFrame status(Map<String,String> c,Map<String,String> s) throws IOException {
        String p=c.get("pow");int m=mode(c.get("mode"));
        if(!"0".equals(p)&&!"1".equals(p) || m<0)throw new IOException("Incomplete control status");
        double temp=number(c.get("stemp")),hz=number(s.get("cmpfreq"));
        int f=fan(c.get("f_rate"));
        return new AirconFrame("1".equals(p),m,temp,f,number(s.get("htemp")),number(s.get("otemp")),
            Double.isFinite(hz)&&hz>=0?hz:null,f>=0,Double.isFinite(temp)&&(m==AirconFrame.COOL||m==AirconFrame.HEAT));
    }
    static Map<String,String> command(Map<String,String> current,Map<AirconFrame.Field,Integer> changes) throws IOException {
        Map<String,String> next=new LinkedHashMap<>();
        for(String k:new String[]{"pow","mode","stemp","shum"}){
            String v=current.get(k); if(v==null || !v.matches("[A-Za-z0-9.-]{1,16}"))throw new IOException("Incomplete control settings");
            next.put(k,v);
        }
        if(current.containsKey("f_rate")){
            String v=current.get("f_rate");if(fan(v)<0)throw new IOException("Unknown fan setting");next.put("f_rate",v);
        }
        if(current.containsKey("f_dir_ud")||current.containsKey("f_dir_lr")){
            for(String k:new String[]{"f_dir_ud","f_dir_lr"}){
                String v=current.get(k);if(!"S".equals(v)&&!"0".equals(v))throw new IOException("Unknown swing setting");next.put(k,v);
            }
        }else if(current.containsKey("f_dir")){
            String v=current.get("f_dir");if(!v.matches("[0-3]"))throw new IOException("Unknown swing setting");next.put("f_dir",v);
        }
        for(Map.Entry<AirconFrame.Field,Integer> e:changes.entrySet()){
            int v=e.getValue();
            switch(e.getKey()){
                case POWER: if(v<0||v>1)throw new IOException("Invalid power");next.put("pow",Integer.toString(v));break;
                case MODE:
                    String m=v==AirconFrame.COOL?"3":v==AirconFrame.HEAT?"4":v==AirconFrame.DRY?"2":v==12?"6":null;
                    if(m==null)throw new IOException("Unknown mode");
                    for(String[] pair:new String[][]{{"stemp","dt"},{"shum","dh"},{"f_rate","dfr"}}){
                        if(!next.containsKey(pair[0]))continue;
                        String value=current.get(pair[1]+m);
                        if(value==null||!value.matches("[A-Za-z0-9.-]{1,16}"))throw new IOException("Missing mode preset");
                        next.put(pair[0],value);
                    }
                    next.put("mode",m);break;
                case TEMPERATURE:
                    if(v<18||v>30||!status(current,java.util.Collections.emptyMap()).temperatureSupported)throw new IOException("Unsupported temperature");
                    next.put("stemp",Integer.toString(v));break;
                case FAN:
                    if(!next.containsKey("f_rate")||v<0||v>QUIET||"2".equals(current.get("mode")))throw new IOException("Unsupported fan");
                    next.put("f_rate",v==0?"A":v==QUIET?"B":Integer.toString(v+2));break;
                default:throw new IOException("Unsupported control");
            }
        }
        return next;
    }
}
