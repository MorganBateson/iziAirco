package nl.iziairco;

/** Explicit checks on a candidate endpoint. Only reads are sent. */
final class ConnectionCheck {
    private final String address, operator;
    private final AirconStore.Connection expected;
    private final Diagnostics diagnostics;
    private final LocalAircon.ConnectionFactory network;
    private final boolean recovery;
    private final java.util.function.BooleanSupplier permitted;
    private volatile LocalAircon active;
    private volatile boolean cancelled;

    ConnectionCheck(String address, String operator, AirconStore.Connection expected, Diagnostics diagnostics) {
        this(address, operator, expected, diagnostics, null);
    }

    ConnectionCheck(String address, String operator, AirconStore.Connection expected, Diagnostics diagnostics,
                    LocalAircon.ConnectionFactory network) {
        this(address, operator, expected, diagnostics, network, true);
    }

    ConnectionCheck(String address, String operator, AirconStore.Connection expected, Diagnostics diagnostics,
                    LocalAircon.ConnectionFactory network, boolean recovery) {
        this(address,operator,expected,diagnostics,network,recovery,()->true);
    }

    ConnectionCheck(String address,String operator,AirconStore.Connection expected,Diagnostics diagnostics,
                    LocalAircon.ConnectionFactory network,boolean recovery,java.util.function.BooleanSupplier permitted) {
        this.recovery = recovery;
        this.permitted=permitted;
        this.address = address;
        this.operator = operator;
        this.expected = expected;
        this.diagnostics = diagnostics;
        this.network = network;
    }

    static final class Verified {
        final LocalAircon client;
        final AirconFrame frame;
        Verified(LocalAircon client, AirconFrame frame) {
            this.client = client;
            this.frame = frame;
        }
    }

    static final class Sample {
        long initial, followUp;
        int count;
        Exception error;

        void add(long millis) {
            if (count++ == 0) initial = millis;
            else followUp += millis;
        }

        long followUpMean() { return count > 1 ? followUp / (count - 1) : 0; }
    }

    static final class Benchmark {
        final Sample https = new Sample(), http = new Sample();
        boolean httpSkipped;
    }

    private Verified verify(AirconStore.Connection reference) throws Exception {
        LocalAircon client = new LocalAircon(address, operator, reference, diagnostics);
        client.requestOrigin(recovery?"RECOVERY":"PAIRING");
        if (recovery) {
            client.recoveryNetwork(network);
            client.lanNetwork(null,()->!cancelled && permitted.getAsBoolean());
        } else client.lanNetwork(network, () -> !cancelled && permitted.getAsBoolean());
        active = client;
        if (cancelled) client.cancel();
        return new Verified(client, client.verify());
    }

    void cancel() {
        cancelled = true;
        LocalAircon client = active;
        if (client != null) client.cancel();
    }

    Verified connectPairing(String brand, boolean preferHttp, boolean collect) throws Exception {
        if("DAIKIN".equals(brand))return connectDaikin(preferHttp,collect);
        try{return connect(preferHttp);}
        catch(Exception failure){
            // A known MHI pairing never crosses manufacturer boundaries. Nor may a failed
            // TLS trust/identity check trigger plaintext probing.
            if(!"NONE".equals(brand)||expected.identified()||expected.pin!=null||cancelled
                ||!permitted.getAsBoolean()||(active!=null&&active.sawSecureEndpoint()))throw failure;
            boolean absent=failure instanceof java.net.ConnectException || failure instanceof java.net.SocketTimeoutException
                || LocalAircon.plaintextResponse(failure);
            if(!absent)throw failure;
            if(active!=null)active.cancel();
            return connectDaikin(preferHttp,collect);
        }
    }

    private Verified connectDaikin(boolean preferHttp,boolean collect)throws Exception{
        AirconStore.Connection ref=expected.daikin()?expected.transport("http",preferHttp)
            :new AirconStore.Connection(null,null,null,"http",preferHttp,"DAIKIN");
        LocalAircon client=new LocalAircon(address,operator,ref,diagnostics);
        active=client;
        client.lanNetwork(network,()->!cancelled&&permitted.getAsBoolean());
        if(cancelled)client.cancel();
        return new Verified(client,client.pairDaikin(collect));
    }

    Verified connect(boolean preferHttp) throws Exception {
        AirconStore.Connection reference = expected;
        if (preferHttp) {
            try {
                reference = verify(expected.transport("https", false)).client.connection();
            } catch (Exception failure) {
                if (!legacyPlaintext(failure)) throw failure;
            }
            reference = reference.transport("http", true);
        } else if (expected.preferHttp) {
            reference = expected.transport(null, false);
        }
        Verified verified = verify(reference);
        diagnostics.record("WF-RAC · Transport preference · " + (preferHttp ? "HTTP" : "HTTPS")
            + " · active " + verified.client.connection().scheme.toUpperCase(java.util.Locale.ROOT));
        return verified;
    }

    Benchmark benchmark(boolean preferHttp) {
        Benchmark result = new Benchmark();
        AirconStore.Connection reference = expected;
        diagnostics.record("WF-RAC · Connection benchmark started · preference " + (preferHttp ? "HTTP" : "HTTPS"));
        Verified https = sample(expected.transport("https", false), result.https);
        if (https != null) reference = https.client.connection();
        Exception error = result.https.error;
        boolean previousHttpOnly = https == null && error instanceof LocalAircon.LinkFailure
            && "transport.unsupported".equals(((LocalAircon.LinkFailure) error).key);
        boolean denied = error instanceof LocalAircon.RateLimited || error instanceof LocalAircon.LinkFailure;
        if (cancelled || (!previousHttpOnly && (https == null || denied))) {
            result.httpSkipped = true;
            diagnostics.record("WF-RAC · Benchmark HTTP skipped · prior check or cooldown");
        } else {
            sample(reference.transport("http", true), result.http);
        }
        return result;
    }

    private boolean legacyPlaintext(Exception failure) {
        LocalAircon client = active;
        return client != null && !client.sawSecureEndpoint() && LocalAircon.plaintextResponse(failure);
    }

    private Verified sample(AirconStore.Connection reference, Sample sample) {
        Verified verified = null;
        try {
            verified = verify(reference);
            sample.add(verified.client.lastStatusMillis());
            for (int attempt = 1; attempt < 3; attempt++) {
                verified.client.read();
                sample.add(verified.client.lastStatusMillis());
            }
        } catch (Exception failure) {
            sample.error = "https".equals(reference.scheme) && legacyPlaintext(failure)
                ? new LocalAircon.LinkFailure("transport.unsupported", failure) : failure;
        }
        String report = sample.count == 0 ? "no verified timing" : sample.count + " reads · first "
            + sample.initial + " ms" + (sample.count > 1 ? " · follow-up mean " + sample.followUpMean() + " ms" : "");
        diagnostics.record("WF-RAC · Benchmark " + reference.scheme.toUpperCase(java.util.Locale.ROOT) + " · " + report
            + (sample.error == null ? "" : " · " + sample.error.getClass().getSimpleName()));
        return verified;
    }
}
