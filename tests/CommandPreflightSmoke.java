package nl.iziairco;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.SocketTimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

final class CommandPreflightSmoke {
    private static void require(boolean value, String label) {
        if (!value) throw new AssertionError(label);
    }
    private static boolean eligible(Exception e) { return e instanceof SocketTimeoutException; }
    private static SocketTimeoutException timeout() { return new SocketTimeoutException("test"); }
    private static CommandBuffer.Batch power(CommandBuffer b) {
        require(b.request(AirconFrame.Field.POWER, 1, 0, 0), "power queued");
        CommandBuffer.Batch batch = b.begin(500, true, f -> 0);
        require(batch != null && batch.retryCurrent(), "fresh batch");
        return batch;
    }

    public static void main(String[] args) throws Exception {
        AtomicBoolean allowed = new AtomicBoolean(true);
        AtomicInteger reads = new AtomicInteger(), retries = new AtomicInteger();
        CommandPreflight normal = new CommandPreflight(() -> false);
        require(normal.read(() -> { reads.incrementAndGet(); return 1; },
            CommandPreflightSmoke::eligible, retries::incrementAndGet) == 1, "normal path unchanged");
        require(reads.get() == 1 && retries.get() == 0 && !normal.recovered(), "normal no retry");

        reads.set(0);
        CommandPreflight recovered = new CommandPreflight(allowed::get);
        require(recovered.read(() -> {
            if (reads.incrementAndGet() == 1) throw timeout();
            return 2;
        }, CommandPreflightSmoke::eligible, retries::incrementAndGet) == 2, "one read recovered");
        require(reads.get() == 2 && retries.get() == 1 && recovered.recovered(), "one retry max");
        allowed.set(false);
        try { recovered.checkCurrent(); throw new AssertionError("stale send allowed"); }
        catch (InterruptedIOException expected) {}
        recovered.writeSent();
        recovered.checkCurrent(); // response verification must not attempt a new write

        reads.set(0); retries.set(0); allowed.set(true);
        CommandPreflight fails = new CommandPreflight(allowed::get);
        try {
            fails.read(() -> { reads.incrementAndGet(); throw timeout(); },
                CommandPreflightSmoke::eligible, retries::incrementAndGet);
            throw new AssertionError("timeout swallowed");
        } catch (SocketTimeoutException expected) {}
        require(reads.get() == 2 && retries.get() == 1, "second timeout no third attempt");

        reads.set(0); retries.set(0);
        CommandPreflight nonRetry = new CommandPreflight(allowed::get);
        try {
            nonRetry.read(() -> { reads.incrementAndGet(); throw new IOException("other failure"); },
                CommandPreflightSmoke::eligible, retries::incrementAndGet);
            throw new AssertionError("other failure swallowed");
        } catch (IOException expected) {}
        require(reads.get() == 1 && retries.get() == 0, "non-connection failure not retried");

        reads.set(0); retries.set(0); allowed.set(false);
        CommandPreflight cancelled = new CommandPreflight(allowed::get);
        try {
            cancelled.read(() -> { reads.incrementAndGet(); throw timeout(); },
                CommandPreflightSmoke::eligible, retries::incrementAndGet);
            throw new AssertionError("cancelled retry");
        } catch (SocketTimeoutException expected) {}
        require(reads.get() == 1 && retries.get() == 0, "route/intent invalid before retry");

        reads.set(0); allowed.set(true);
        CommandPreflight changed = new CommandPreflight(allowed::get);
        try {
            changed.read(() -> {
                if (reads.incrementAndGet() == 1) throw timeout();
                allowed.set(false);
                return 3;
            }, CommandPreflightSmoke::eligible, () -> {});
            throw new AssertionError("stale successful retry returned");
        } catch (InterruptedIOException expected) {}
        require(reads.get() == 2, "invalid during retry aborts before write");

        CommandBuffer buffer = new CommandBuffer();
        CommandBuffer.Batch old = power(buffer);
        buffer.request(AirconFrame.Field.POWER, 0, 0, 600);
        require(!old.retryCurrent(), "new intent invalidates active retry");
        buffer.clear();
        CommandBuffer.Batch cleared = power(buffer);
        buffer.clear();
        require(!cleared.retryCurrent(), "clear invalidates active retry");
        CommandBuffer.Batch done = power(buffer);
        require(buffer.complete(done) && !done.retryCurrent(), "complete invalidates stale batch");
        System.out.println("CommandPreflightSmoke PASS");
    }
}
