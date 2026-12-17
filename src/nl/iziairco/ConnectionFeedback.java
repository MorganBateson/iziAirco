package nl.iziairco;

/** Presentation only: an attempted write is not evidence that the module applied it. */
final class ConnectionFeedback {
    enum State { CURRENT, CONNECTING, RECONNECTING, RATE_LIMITED, STALE, OFFLINE }
    enum Outcome { NONE, NOT_SENT, UNCONFIRMED }

    static State state(boolean route, boolean limited, boolean reconnecting,
                       boolean current, boolean hasFrame, boolean connecting, boolean failed) {
        if (!route) return State.OFFLINE;
        if (limited) return State.RATE_LIMITED;
        if (reconnecting) return State.RECONNECTING;
        if (current) return State.CURRENT;
        if (connecting) return hasFrame ? State.RECONNECTING : State.CONNECTING;
        if (hasFrame) return State.STALE;
        return failed ? State.OFFLINE : State.CONNECTING;
    }

    static boolean current(State state) { return state == State.CURRENT; }
    static boolean lastKnown(State state, boolean hasFrame) { return hasFrame && !current(state); }

    static final class Command {
        private volatile boolean attempted;
        private AirconFrame rejectedObservation;
        void writeAttempted() {
            attempted = true;
            rejectedObservation = null;
        }
        boolean attempted() { return attempted; }

        // Worker-only evidence from an explicit deterministic pre-write guard.
        // Never set for a transport error, invalid status or failed readback.
        void rejectedWithObservation(AirconFrame frame) {
            rejectedObservation = !attempted && frame != null && frame.verifiedStatus ? frame : null;
        }
        AirconFrame rejectedObservation() { return attempted ? null : rejectedObservation; }
        Outcome outcome(boolean failed) {
            return !failed ? Outcome.NONE : attempted ? Outcome.UNCONFIRMED : Outcome.NOT_SENT;
        }
    }

    private ConnectionFeedback() {}
}
