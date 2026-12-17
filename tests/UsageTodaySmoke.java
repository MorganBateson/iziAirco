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
        check(night.sessionMillis(midnight+30000,true)==60000 && night.runtimeMillis==30000
            && night.hasRuntime, "midnight session and observed new-day portion survive");
        check(!night.hasEnergy && !night.hasCompressor, "no inferred midnight energy/compressor");
        midnightCases(midnight);
        gapCases(t);
        replacementAndMigration(t);
        UsageToday legacy=new UsageToday(); legacy.restore("2026-12-10@Europe/Amsterdam|120000|0|true|false");
        check(legacy.runtimeMillis==120000 && !legacy.hasSession(), "legacy migration");
        UsageToday separate=new UsageToday();
        check(!separate.hasSession(), "per-unit isolation");
        restored.resetSession(); check(!restored.hasSession(), "replacement reset");
        System.out.println("UsageTodaySmoke PASS: restart/migration, multi-unit, off/on, bounded gaps, midnight/DST, cooldown/unverified/pause and replacement");
    }

    private static void midnightCases(long midnight) {
        UsageToday dialog=new UsageToday();
        dialog.observe(midnight-30000,1000,ZONE,true,10,true);
        dialog.ensureDay(midnight,ZONE);
        check(!dialog.hasRuntime && dialog.runtimeMillis==0, "empty new day until verified interval");
        dialog.ensureDay(midnight+5000,ZONE);
        dialog.observe(midnight+10000,41000,ZONE,true,11,true);
        check(dialog.runtimeMillis==10000 && dialog.hasRuntime, "dialog rollover preserves bounded post-midnight portion");
        check(!dialog.hasEnergy && !dialog.hasCompressor, "no energy/compressor attribution across midnight");
        dialog.observe(midnight+25000,56000,ZONE,true,12,true);
        check(dialog.runtimeMillis==25000 && dialog.energyQuarters==1 && dialog.compressorMillis==15000,
            "subsequent sample counted once, original telemetry gate retained");
        UsageToday exact=new UsageToday();
        exact.observe(midnight-15000,1000,ZONE,true,null,null);
        exact.observe(midnight,16000,ZONE,true,null,null);
        check(!exact.hasRuntime && exact.runtimeMillis==0, "exact midnight contributes no new-day duration");
        exact.observe(midnight+10000,26000,ZONE,true,null,null);
        check(exact.hasRuntime && exact.runtimeMillis==10000, "next interval counted");
        UsageToday off=new UsageToday();
        off.observe(midnight-10000,1000,ZONE,true,null,null);
        off.observe(midnight+10000,21000,ZONE,false,null,null);
        check(off.hasRuntime && off.runtimeMillis==0, "on/off spanning midnight not guessed");
        for (String date : new String[]{"2026-03-29T22:00:00Z","2026-10-25T23:00:00Z"}) {
            long dstMidnight=Instant.parse(date).toEpochMilli();
            UsageToday dst=new UsageToday();
            dst.observe(dstMidnight-20000,1000,ZONE,true,null,null);
            dst.observe(dstMidnight+15000,36000,ZONE,true,null,null);
            check(dst.runtimeMillis==15000, "DST local midnight "+date);
        }
        UsageToday gap=new UsageToday();
        gap.observe(midnight-40000,1000,ZONE,true,1,true);
        gap.ensureDay(midnight,ZONE);
        gap.observe(midnight+40000,81000,ZONE,true,2,true);
        check(!gap.hasRuntime && gap.runtimeMillis==0, "long midnight gap not bridged");
        UsageToday restart=new UsageToday();
        restart.observe(midnight-15000,1000,ZONE,true,null,null);
        UsageToday loaded=new UsageToday();
        loaded.restore(restart.save());
        loaded.observe(midnight+15000,1000,ZONE,true,null,null);
        check(!loaded.hasRuntime && loaded.runtimeMillis==0, "restart at midnight not bridged");
    }

    private static void gapCases(long t) {
        UsageToday u=new UsageToday();
        u.observe(t,1000,ZONE,true,0,true);
        u.observe(t+75000,76000,ZONE,true,2,true);
        check(u.runtimeMillis==75000 && !u.hasEnergy && !u.hasCompressor, "75-second bound inclusive");
        u.observe(t+150001,151001,ZONE,true,3,true);
        check(u.runtimeMillis==75000, "over-bound gap excluded");
        for (int i=0;i<3;i++) {
            // Same explicit interruption API used for timeout, unverified frame and pause/cooldown.
            long sample=t+151000+i*20000;
            u.breakObservation();
            u.observe(sample,152000+i*20000,ZONE,true,null,null);
            check(u.runtimeMillis==75000, "interrupted observations never joined");
        }
        u.observe(t+201000,202000,ZONE,false,null,null);
        u.observe(t+211000,212000,ZONE,true,null,null);
        check(u.runtimeMillis==75000, "on/off and off/on intervals not guessed");
        u.observe(t+221000,222000,ZONE,true,null,null);
        check(u.runtimeMillis==85000, "fresh continuous on interval");
        u.observe(t+240000,232000,ZONE,true,null,null);
        check(u.runtimeMillis==85000, "wall clock jump not counted");
        u.observe(t+250000,242000,ZoneId.of("UTC"),true,null,null);
        check(!u.hasRuntime && u.runtimeMillis==0, "new timezone does not bridge observations");
        u.observe(t+260000,252000,ZoneId.of("UTC"),true,null,null);
        check(u.runtimeMillis==10000, "same-zone observation resumes");
        u.observe(t+270000,250000,ZoneId.of("UTC"),true,null,null);
        check(u.runtimeMillis==10000, "elapsed clock reversal cannot add time");
    }

    private static void replacementAndMigration(long t) {
        UsageToday first=new UsageToday(), second=new UsageToday();
        first.observe(t,1000,ZONE,true,0,true);
        second.observe(t,1000,ZONE,false,0,false);
        first.observe(t+30000,31000,ZONE,true,2,true);
        second.observe(t+30000,31000,ZONE,false,0,false);
        check(first.runtimeMillis==30000 && second.hasRuntime && second.runtimeMillis==0, "multiple units independent");
        UsageToday migrated=new UsageToday();
        migrated.restore("2026-12-10@Europe/Amsterdam|120000|3|true|true|60000|true");
        check(migrated.runtimeMillis==120000 && migrated.compressorMillis==60000 && !migrated.hasSession(),
            "seven-field migration preserves observed totals");
        migrated.observe(t+30000,31000,ZONE,true,2,true);
        check(migrated.runtimeMillis==120000, "migration never invents elapsed time");
        first.resetForReplacement();
        UsageToday loaded=new UsageToday(); loaded.restore(first.save());
        check(!loaded.hasRuntime && !loaded.hasEnergy && !loaded.hasCompressor && !loaded.hasSession()
            && loaded.runtimeMillis==0 && loaded.energyQuarters==0 && loaded.compressorMillis==0,
            "replacement and persisted record do not inherit usage");
        check(second.hasRuntime && second.runtimeMillis==0, "replacement leaves other modules untouched");
        loaded.observe(t+60000,61000,ZONE,true,5,true);
        check(!loaded.hasRuntime, "replacement first sample is only anchor");
        loaded.observe(t+75000,76000,ZONE,true,6,true);
        check(loaded.runtimeMillis==15000, "replacement accrues own observed interval");
    }
}
