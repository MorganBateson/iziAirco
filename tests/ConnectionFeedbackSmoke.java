package nl.iziairco;

import static nl.iziairco.ConnectionFeedback.State.*;
import static nl.iziairco.ConnectionFeedback.Outcome.*;

public final class ConnectionFeedbackSmoke {
    private static void equal(Object expected,Object actual) {
        if(!expected.equals(actual))throw new AssertionError(expected+" != "+actual);
    }
    public static void main(String[] args) {
        equal(CURRENT,ConnectionFeedback.state(true,false,false,true,true,false,false));
        equal(OFFLINE,ConnectionFeedback.state(false,false,false,true,true,false,false));
        equal(RATE_LIMITED,ConnectionFeedback.state(true,true,true,true,true,true,true));
        equal(RECONNECTING,ConnectionFeedback.state(true,false,true,false,true,false,true));
        equal(RECONNECTING,ConnectionFeedback.state(true,false,false,false,true,true,false));
        equal(STALE,ConnectionFeedback.state(true,false,false,false,true,false,true));
        equal(CONNECTING,ConnectionFeedback.state(true,false,false,false,false,true,false));
        equal(OFFLINE,ConnectionFeedback.state(true,false,false,false,false,false,true));
        equal(RECONNECTING,ConnectionFeedback.state(true,false,true,false,false,false,true));
        for(ConnectionFeedback.State state:ConnectionFeedback.State.values()) {
            equal(state==CURRENT,ConnectionFeedback.current(state));
            equal(state!=CURRENT,ConnectionFeedback.lastKnown(state,true));
            equal(false,ConnectionFeedback.lastKnown(state,false));
        }
        ConnectionFeedback.Command preflight=new ConnectionFeedback.Command();
        equal(false,preflight.attempted());
        equal(NOT_SENT,preflight.outcome(true));
        equal(NONE,preflight.outcome(false)); // redundant desired setting already confirmed by fresh read
        preflight.writeAttempted();
        equal(true,preflight.attempted());
        equal(UNCONFIRMED,preflight.outcome(true)); // partial send, loss after write, failed readback
        equal(NONE,preflight.outcome(false));
        equal(NOT_SENT,new ConnectionFeedback.Command().outcome(true)); // next batch independent
        // A validated preflight can reject a command without making the status stale.
        AirconFrame on=AirconFrame.demo(null,java.util.Collections.emptyMap());
        AirconFrame off=AirconFrame.demo(on,java.util.Collections.singletonMap(AirconFrame.Field.POWER,0));
        AirconFrame dry=AirconFrame.demo(on,java.util.Collections.singletonMap(AirconFrame.Field.MODE,AirconFrame.DRY));
        ConnectionFeedback.Command rejectedOff=new ConnectionFeedback.Command();
        rejectedOff.rejectedWithObservation(off);
        equal(off,rejectedOff.rejectedObservation());
        equal(false,rejectedOff.rejectedObservation().on);
        equal(NOT_SENT,rejectedOff.outcome(true));
        equal(CURRENT,ConnectionFeedback.state(true,false,false,true,true,false,false));
        equal(RATE_LIMITED,ConnectionFeedback.state(true,true,false,true,true,false,false));
        equal(OFFLINE,ConnectionFeedback.state(false,false,false,true,true,false,false));
        ConnectionFeedback.Command rejectedDry=new ConnectionFeedback.Command();
        rejectedDry.rejectedWithObservation(dry);
        equal(AirconFrame.DRY,rejectedDry.rejectedObservation().mode);
        equal(NOT_SENT,rejectedDry.outcome(true));
        equal(off,rejectedOff.rejectedObservation()); // different per-command evidence
        byte[] broken=new byte[46]; broken[39]=1;
        AirconFrame invalid=new AirconFrame(broken);
        equal(false,invalid.verifiedStatus);
        rejectedDry.rejectedWithObservation(invalid);
        equal(true,rejectedDry.rejectedObservation()==null);
        rejectedDry.rejectedWithObservation(null);
        equal(true,rejectedDry.rejectedObservation()==null);
        rejectedOff.writeAttempted();
        equal(true,rejectedOff.rejectedObservation()==null);
        rejectedOff.rejectedWithObservation(on);
        equal(true,rejectedOff.rejectedObservation()==null);
        equal(UNCONFIRMED,rejectedOff.outcome(true));
        equal(true,new ConnectionFeedback.Command().rejectedObservation()==null);
        System.out.println("PASS: connection precedence, stale marker, verified rejected-preflight status independent of NOT_SENT, uncertain write and invalid evidence");
    }
}
