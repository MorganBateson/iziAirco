package nl.iziairco;

final class RateLimitSmoke {
    private static void check(boolean ok,String message) {
        if(!ok) throw new AssertionError(message);
    }
    public static void main(String[] args) {
        long now=100000, delay=PollPolicy.rateLimitDelay(0,0,"phone","module"),
            deadline=PollPolicy.deadline(now,delay);
        check(delay>=16000 && delay<=21000,"first cooldown with bounded spread");
        check(PollPolicy.rateLimitDelay(0,1,"phone","module")==delay+15000,"second refusal doubles base");
        check(PollPolicy.rateLimitDelay(0,9,"phone","module")>=301000
            && PollPolicy.rateLimitDelay(0,9,"phone","module")<=306000,"bounded local backoff");
        check(PollPolicy.rateLimitDelay(600000,0,"phone","module")>=601000,"server minimum survives local cap");
        check(PollPolicy.rateLimitDelay(Long.MAX_VALUE,5,"phone","module")==Long.MAX_VALUE,"saturating Retry-After");
        check(PollPolicy.rateLimitDelay(0,0,"phone","module")!=PollPolicy.rateLimitDelay(0,0,"tablet","module"),"independent client spread");
        check(!PollPolicy.refreshAllowed(now+15000,0,PollPolicy.remaining(now+15000,deadline)),
            "navigation and explicit refresh share transport gate during jitter");
        check(!PollPolicy.refreshAllowed(deadline-1,deadline,0),"recovery scheduler retains deadline");
        check(PollPolicy.refreshAllowed(deadline,deadline,0),"recovery allowed exactly at deadline");
        check(PollPolicy.refreshAllowed(now,0,0),"other unit not delayed");
        check(!PollPolicy.statusDue(now,now-1000,30000,false),"recent verified status avoids redundant ordinary poll");
        check(PollPolicy.statusDue(now,now-1000,30000,true),"429 recovery needs fresh read even with recent unconfirmed frame");
        check(PollPolicy.secondsRemaining(1001)==2 && PollPolicy.secondsRemaining(1000)==1
            && PollPolicy.secondsRemaining(0)==0 && PollPolicy.secondsRemaining(Long.MAX_VALUE)>0,"countdown safe at all deadlines");
        check(LocalAircon.retryAfterMillis("75",now)==75000,"Retry-After seconds");
        check(LocalAircon.retryAfterMillis("9999999999999999999999",now)==Long.MAX_VALUE,"Retry-After overflow");
        check(LocalAircon.retryAfterMillis("Thu, 01 Jan 1970 00:02:00 GMT",now)==20000,"Retry-After HTTP date");
        check(LocalAircon.retryAfterMillis("Thu, 01 Jan 1970 00:00:00 GMT",now)==0,"past date");
        check(LocalAircon.retryAfterMillis("invalid",now)==0,"malformed header");
        LocalAircon.Unconfirmed uncertain=new LocalAircon.Unconfirmed(null,new LocalAircon.RateLimited(delay));
        check(uncertain.getCause() instanceof LocalAircon.RateLimited,"uncertain write retains rate-limit cause");
        // A fresh complete frame that already contains the desired ordinary state needs no write.
        AirconFrame frame=AirconFrame.demo(null,java.util.Collections.emptyMap());
        check(frame.alreadyMatchesOrdinary(java.util.Collections.singletonMap(AirconFrame.Field.POWER,1)),"already on");
        check(!frame.alreadyMatchesOrdinary(java.util.Collections.singletonMap(AirconFrame.Field.POWER,0)),"different power still needs write");
        java.util.Map<AirconFrame.Field,Integer> batch=new java.util.EnumMap<>(AirconFrame.Field.class);
        batch.put(AirconFrame.Field.FAN,frame.fan); batch.put(AirconFrame.Field.TEMPERATURE,(int)frame.setpoint);
        check(frame.alreadyMatchesOrdinary(batch),"all basic settings match");
        batch.put(AirconFrame.Field.TEMPERATURE,(int)frame.setpoint+1);
        check(!frame.alreadyMatchesOrdinary(batch),"one different field retains full write");
        check(!frame.alreadyMatchesOrdinary(java.util.Collections.singletonMap(AirconFrame.Field.VERTICAL,frame.vertical)),"direction side effects preserved");
        check(!frame.alreadyMatchesOrdinary(java.util.Collections.singletonMap(AirconFrame.Field.SILENT,0)),"service commands unchanged");
        check(!frame.alreadyMatchesOrdinary(java.util.Collections.emptyMap()),"empty command is not confirmation");
        AirconFrame reduced=new AirconFrame(FrameSmoke.frame(true,0));
        check(reduced.reducedStatus && !reduced.alreadyMatchesOrdinary(java.util.Collections.singletonMap(AirconFrame.Field.POWER,reduced.on?1:0)),"reduced frame cannot suppress write");
        byte[] corrupt=FrameSmoke.frame(false,3); corrupt[corrupt.length-1]^=1;
        AirconFrame invalid=new AirconFrame(corrupt);
        check(!invalid.verifiedStatus && !invalid.alreadyMatchesOrdinary(java.util.Collections.singletonMap(AirconFrame.Field.POWER,invalid.on?1:0)),"invalid CRC cannot suppress write");
        System.out.println("RateLimitSmoke PASS: bounded shared cooldown policy, Retry-After, client spread, refresh gates, recovery freshness, countdown, redundant ordinary write guard");
    }
}
