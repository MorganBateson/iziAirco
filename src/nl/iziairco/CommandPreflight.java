package nl.iziairco;

import java.io.InterruptedIOException;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

/** At most one extra read-only preflight attempt. No command write is part of this helper. */
final class CommandPreflight {
    interface Read<T> { T get() throws Exception; }
    private final BooleanSupplier allowed;
    private boolean recovering;

    CommandPreflight(BooleanSupplier allowed) { this.allowed = allowed; }

    <T> T read(Read<T> status, Predicate<Exception> retryable, Runnable onRetry) throws Exception {
        try {
            return status.get();
        } catch (Exception first) {
            if (!retryable.test(first) || !allowed.getAsBoolean()) throw first;
            recovering = true;
            checkCurrent();
            onRetry.run();
            T fresh = status.get();
            checkCurrent();
            return fresh;
        }
    }

    boolean recovered() { return recovering; }

    // Called at the existing request gates, including after pacing and before writing bytes.
    void checkCurrent() throws InterruptedIOException {
        if (recovering && !allowed.getAsBoolean()) {
            throw new InterruptedIOException("Recovered command preflight no longer current");
        }
    }

    // Response/readback must continue normally after the actual command was sent.
    void writeSent() { recovering = false; }
}
