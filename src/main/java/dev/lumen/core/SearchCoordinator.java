package dev.lumen.core;

import dev.lumen.providers.Provider;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/** One request at a time per overlay. All work except delivery happens off the FX thread. */
public final class SearchCoordinator implements AutoCloseable {
    public record Update(List<Hit> hits, boolean complete, FileIntent intent) {}

    private final SearchEngine engine;
    private final Executor delivery;
    private final ScheduledThreadPoolExecutor timer = new ScheduledThreadPoolExecutor(1,
            Thread.ofPlatform().daemon().name("lumen-search-deadlines").factory());
    private volatile Thread current;
    private boolean closed;

    public SearchCoordinator(SearchEngine engine, Executor delivery) {
        this.engine = engine;
        this.delivery = delivery;
        timer.setRemoveOnCancelPolicy(true);
    }

    /** Submit and cancel from the delivery thread. Already queued deliveries also check ownership. */
    public synchronized void submit(String raw, Consumer<Update> sink) {
        if (closed) return;
        cancel();
        current = Thread.ofVirtual().name("lumen-query").unstarted(() -> search(raw, sink));
        current.start();
    }

    public synchronized void cancel() {
        Thread previous = current;
        current = null;
        if (previous != null) previous.interrupt();
        engine.cancelPending();
    }

    private final class Source extends FutureTask<List<Hit>> {
        final Provider provider;
        final BlockingQueue<Source> finished;
        ScheduledFuture<?> alarm;

        Source(Provider provider, SearchEngine.Plan plan, BlockingQueue<Source> finished) {
            super(() -> engine.run(plan, provider));
            this.provider = provider;
            this.finished = finished;
        }

        @Override protected void done() { finished.add(this); }

        void start() {
            alarm = timer.schedule(() -> cancel(true), provider.timeoutMillis(), TimeUnit.MILLISECONDS);
            Thread.startVirtualThread(this);
        }

        void stop() {
            if (alarm != null) alarm.cancel(false);
            cancel(true);
        }
    }

    private void search(String raw, Consumer<Update> sink) {
        Thread owner = Thread.currentThread();
        var sources = new ArrayList<Source>();
        var finished = new LinkedBlockingQueue<Source>();
        var batches = new HashMap<Provider, List<Hit>>();
        try {
            var plan = engine.plan(raw);
            int local = 0;
            for (Provider p : plan.providers()) {
                if (current != owner) return;
                // Already on a cancellable query thread. Let the in-memory index handle
                // cache hits and misses in one pass, without a second task on a miss.
                if (p instanceof dev.lumen.providers.IndexProvider index) {
                    var hits = index.canRunInline(plan.query()) ? engine.run(plan, p) : index.cached(plan.query());
                    if (current != owner) return;
                    if (hits != null) {
                        if (!hits.isEmpty()) batches.put(p, hits);
                        continue;
                    }
                }
                Source source = new Source(p, plan, finished);
                sources.add(source);
                if (!p.background()) {
                    local++;
                    source.start();
                }
            }
            int remaining = sources.size();
            boolean changed = true;
            List<Hit> ranked = List.of();
            if (remaining > 0 && local == 0 && !batches.isEmpty() && finished.isEmpty()) {
                ranked = engine.merge(plan, batches);
                var first = new Update(ranked, false, plan.query().intent());
                delivery.execute(() -> {
                    if (current == owner) sink.accept(first);
                });
                changed = false;
            }
            // Queue ready index hits before allocating timers and starting disk workers.
            for (Source source : sources) {
                if (current != owner) return;
                if (source.provider.background()) source.start();
            }
            do {
                if (remaining > 0) {
                    Source source = finished.take();
                    do {
                        remaining--;
                        source.alarm.cancel(false);
                        if (!source.provider.background()) local--;
                        try {
                            var results = source.get();
                            if (!results.isEmpty()) {
                                batches.put(source.provider, results);
                                changed = true;
                            }
                        } catch (CancellationException | ExecutionException ignored) {
                            // A timeout or provider failure leaves the other batches intact.
                        }
                    } while ((source = finished.poll()) != null);
                }
                if (current != owner) return;
                // Avoid transient web results becoming the Enter target ahead of local matches.
                if (local > 0) continue;
                if (!changed && remaining > 0) continue;
                if (changed) ranked = engine.merge(plan, batches);
                changed = false;
                Update update = new Update(ranked, remaining == 0, plan.query().intent());
                if (!update.complete() && update.hits().isEmpty()) continue;
                delivery.execute(() -> {
                    if (current == owner) sink.accept(update);
                });
            } while (remaining > 0);
        } catch (InterruptedException ex) {
            owner.interrupt();
        } catch (RejectedExecutionException ex) {
            if (current == owner) throw ex;
        } finally {
            sources.forEach(Source::stop);
        }
    }

    @Override public synchronized void close() {
        closed = true;
        cancel();
        timer.shutdownNow();
    }
}
