package nl.iziairco;

/** Host regression: sequential accounting, cancellation and stale callback rejection. */
public final class BulkPairingSmoke {
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    private static void counts(BulkPairingState state,int added,int failed,int skipped){
        check(state.added()==added&&state.failed()==failed&&state.skipped()==skipped,"summary counts");
    }
    public static void main(String[] args)throws Exception{
        BulkPairingState empty=new BulkPairingState(0);
        check(empty.done()&&!empty.current(0),"empty");
        check(empty.stop()&&!empty.stop(),"empty summary once");
        BulkPairingState mixed=new BulkPairingState(5);
        check(mixed.complete(0,BulkPairingState.Outcome.ADDED),"first saved");
        check(!mixed.complete(0,BulkPairingState.Outcome.ADDED),"stale verification");
        check(!mixed.complete(3,BulkPairingState.Outcome.ADDED),"out-of-order response");
        check(mixed.complete(1,BulkPairingState.Outcome.SKIPPED),"duplicate IP/identity or refused certificate");
        check(mixed.complete(2,BulkPairingState.Outcome.FAILED),"actual verification failure");
        check(mixed.complete(3,BulkPairingState.Outcome.ADDED),"continue after failure");
        check(mixed.complete(4,BulkPairingState.Outcome.SKIPPED),"last refused certificate");
        check(mixed.done()&&!mixed.current(5),"completed");
        counts(mixed,2,1,2);
        check(mixed.stop()&&!mixed.stop(),"normal summary once");
        for(int cancelAt=0;cancelAt<6;cancelAt++){
            BulkPairingState interrupted=new BulkPairingState(6);
            for(int i=0;i<cancelAt;i++)check(interrupted.complete(i,BulkPairingState.Outcome.ADDED),"already saved");
            int token=interrupted.index();
            check(interrupted.current(token),"pending verification/TLS");
            check(interrupted.stop(),"cancel/route change/pause");
            check(!interrupted.current(token),"revoked worker permission");
            check(!interrupted.complete(token,BulkPairingState.Outcome.ADDED),"late trust or verification cannot save");
            check(!interrupted.complete(token,BulkPairingState.Outcome.FAILED),"late failure ignored");
            check(!interrupted.stop(),"single summary despite dismiss and cancel");
            counts(interrupted,cancelAt,0,6-cancelAt);
            boolean[] rejected={false};
            Thread worker=new Thread(()->rejected[0]=!interrupted.current(token));
            worker.start();worker.join();
            check(rejected[0],"worker observes stop");
        }
        BulkPairingState large=new BulkPairingState(10000);
        for(int i=0;i<10000;i++)check(large.complete(i,BulkPairingState.Outcome.SKIPPED),"iterative skipped");
        counts(large,0,0,10000);
        check(large.done(),"large batch done");
        // IZ-053 onboarding: honest determinate progress and unique Airco 1/2/3 names.
        check(BulkPairingState.percent(0,3)==0&&BulkPairingState.percent(1,3)==33&&BulkPairingState.percent(2,3)==66
            &&BulkPairingState.percent(3,3)==100,"percent counts completed candidates only");
        check(BulkPairingState.percent(5,3)==100&&BulkPairingState.percent(-1,3)==0&&BulkPairingState.percent(0,0)==100,"percent bounded");
        check(BulkPairingState.percent(Integer.MAX_VALUE-1,Integer.MAX_VALUE)==99,"percent without overflow");
        java.util.List<String> names=new java.util.ArrayList<>();
        check(DemoNames.nextNumber("Airco",1L,names)==1L,"first Airco 1");
        names.add("Airco 1");check(DemoNames.nextNumber("Airco",1L,names)==2L,"next Airco 2");
        names.add("airco 2");names.add("Demo-airco 3");names.add("Airco 192.168.1.20");
        check(DemoNames.nextNumber("Airco",1L,names)==3L,"case-insensitive, demos/IP names do not block");
        names.add("Airco 3");names.add("Airco 5");
        check(DemoNames.nextNumber("Airco",1L,names)==4L,"fills first free number");
        System.out.println("BulkPairingSmoke PASS: mixed outcomes, duplicates/refused trust as skips, cancellation/route/lifecycle token, stale callbacks, summary once and large batch accounting");
    }
}
