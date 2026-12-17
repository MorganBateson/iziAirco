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
        System.out.println("PASS: connection precedence, stale marker, preflight interruption and uncertain write");
    }
}
