package com.infinite.data;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/**
 * Executors for database work. Player loads and saves share ONE ordered thread so a load issued after a
 * save for the same player always observes that save (no stale reads on quick reconnects). Leaderboard
 * reads use a separate thread so they never delay player IO.
 */
public final class DataExecutor implements AutoCloseable {
    private final ExecutorService io;
    private final ExecutorService reads;

    public DataExecutor() {
        AtomicInteger n = new AtomicInteger();
        io = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "INFINITE-DB-IO");
            t.setDaemon(true);
            return t;
        });
        reads = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "INFINITE-DB-Read-" + n.incrementAndGet());
            t.setDaemon(true);
            return t;
        });
    }

    public <T> CompletableFuture<T> io(Supplier<T> task) { return CompletableFuture.supplyAsync(task, io); }

    public CompletableFuture<Void> io(Runnable task) { return CompletableFuture.runAsync(task, io); }

    public <T> CompletableFuture<T> read(Supplier<T> task) { return CompletableFuture.supplyAsync(task, reads); }

    /** Drain queued writes (used on shutdown). */
    @Override
    public void close() {
        reads.shutdownNow();
        io.shutdown();
        try {
            if (!io.awaitTermination(30, TimeUnit.SECONDS)) io.shutdownNow();
        } catch (InterruptedException e) {
            io.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
