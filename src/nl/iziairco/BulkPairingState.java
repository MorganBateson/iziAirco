package nl.iziairco;

/** Sequential bulk-pairing bookkeeping. Only the UI thread mutates it; workers read the token. */
final class BulkPairingState {
    enum Outcome { ADDED, FAILED, SKIPPED }
    private final int total;
    private volatile int index;
    private volatile boolean stopped;
    private int added,failed;

    BulkPairingState(int total) {
        if(total<0)throw new IllegalArgumentException("negative candidate count");
        this.total=total;
    }
    int index(){return index;}
    boolean done(){return index==total;}
    boolean current(int token){return !stopped && token>=0 && token==index && token<total;}
    boolean complete(int token,Outcome outcome){
        if(!current(token))return false;
        if(outcome==null)throw new IllegalArgumentException("missing outcome");
        if(outcome==Outcome.ADDED)added++;
        else if(outcome==Outcome.FAILED)failed++;
        index++;
        return true;
    }
    boolean stop(){
        if(stopped)return false;
        stopped=true;return true;
    }
    int added(){return added;}
    int failed(){return failed;}
    // Explicit skips and all unprocessed items, including an interrupted candidate.
    int skipped(){return total-added-failed;}
}
