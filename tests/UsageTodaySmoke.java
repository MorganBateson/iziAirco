package nl.iziairco;

import java.time.ZoneId;
import java.time.Instant;

final class UsageTodaySmoke {
    private static final ZoneId ZONE=ZoneId.of("Europe/Amsterdam");
    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
    public static void main(String[] args) {
        long t=Instant.parse("2026-12-10T10:00:00Z").toEpochMilli();
        UsageToday u=new UsageToday();
        check(!u.hasSession(), "initial unknown");
        u.observe(t,1000,ZONE,true,0,true);
        u.observe(t+55000,56000,ZONE,true,1,true);
        check(u.runtimeMillis==55000 && u.hasRuntime, "slow poll counts daily runtime");
        check(!u.hasEnergy && !u.hasCompressor, "other metrics unchanged");
        check(u.sessionMillis(t+120000,true)==120000, "live session");
        u.breakObservation();
        check(u.sessionMillis(t+120000,false)==55000, "offline frozen");
        UsageToday restored=new UsageToday(); restored.restore(u.save());
        restored.observe(t+180000,100,ZONE,true,1,true);
        check(restored.sessionMillis(t+180000,true)==180000, "restart retains estimate");
        check(restored.runtimeMillis==55000, "no daily bridge");
        restored.observe(t+190000,10100,ZONE,false,1,false);
        check(restored.sessionMillis(t+190000,true)==0, "confirmed off");
        restored.observe(t+200000,20100,ZONE,true,1,true);
        check(restored.sessionMillis(t+260000,true)==60000, "new session");
        long midnight=Instant.parse("2026-12-10T23:00:00Z").toEpochMilli();
        UsageToday night=new UsageToday();
        night.observe(midnight-30000,1000,ZONE,true,null,null);
        night.observe(midnight+30000,61000,ZONE,true,null,null);
        check(night.sessionMillis(midnight+30000,true)==60000 && night.runtimeMillis==0, "midnight session survives");
        UsageToday legacy=new UsageToday(); legacy.restore("2026-12-10@Europe/Amsterdam|120000|0|true|false");
        check(legacy.runtimeMillis==120000 && !legacy.hasSession(), "legacy migration");
        UsageToday separate=new UsageToday();
        check(!separate.hasSession(), "per-unit isolation");
        restored.resetSession(); check(!restored.hasSession(), "replacement reset");
        System.out.println("UsageTodaySmoke passed");
    }
}
