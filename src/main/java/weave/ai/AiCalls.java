package weave.ai;

import io.github.resilience4j.circuitbreaker.*;
import io.github.resilience4j.timelimiter.*;
import java.time.Duration;
import java.util.concurrent.*;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import jakarta.annotation.PreDestroy;
import reactor.core.publisher.Flux;
import reactor.core.publisher.SignalType;

@Component
public class AiCalls {
    private final ExecutorService workers = new ThreadPoolExecutor(4,4,0,TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(8),new ThreadPoolExecutor.AbortPolicy());
    private final Semaphore streamSlots=new Semaphore(4);
    private final CircuitBreaker chat = breaker("llm");
    private final CircuitBreaker embeddings = breaker("embeddings");
    private final TimeLimiter deadline;
    private final Duration timeout;

    public AiCalls(@Value("${routeweave.ai.timeout-seconds:8}") long timeoutSeconds) {
        timeout=Duration.ofSeconds(timeoutSeconds);
        deadline=TimeLimiter.of(TimeLimiterConfig.custom().timeoutDuration(timeout).cancelRunningFuture(true).build());
    }

    private static CircuitBreaker breaker(String name) {
        return CircuitBreaker.of(name,CircuitBreakerConfig.custom()
                .slidingWindowSize(10).minimumNumberOfCalls(4).failureRateThreshold(50)
                .waitDurationInOpenState(Duration.ofSeconds(30)).permittedNumberOfCallsInHalfOpenState(2).build());
    }

    public <T> T chat(Supplier<T> call) { return execute(chat,call); }
    public <T> T embedding(Supplier<T> call) { return execute(embeddings,call); }

    private <T> T execute(CircuitBreaker breaker, Supplier<T> call) {
        try {
            return breaker.executeCallable(() -> deadline.executeFutureSupplier(() -> workers.submit(call::get)));
        } catch (Exception e) {
            throw new IllegalStateException("AI provider unavailable",e);
        }
    }

    public Flux<String> stream(Supplier<Flux<String>> provider) {
        return Flux.defer(() -> {
            if(!streamSlots.tryAcquire()) return Flux.error(new IllegalStateException("AI streaming capacity exhausted"));
            if (!chat.tryAcquirePermission()) { streamSlots.release(); return Flux.error(new IllegalStateException("AI provider unavailable")); }
            long start=System.nanoTime();
            return Flux.defer(provider).timeout(timeout)
                .doOnComplete(() -> chat.onSuccess(System.nanoTime()-start,TimeUnit.NANOSECONDS))
                .doOnError(e -> chat.onError(System.nanoTime()-start,TimeUnit.NANOSECONDS,e))
                .doFinally(signal -> { streamSlots.release(); if(signal==SignalType.CANCEL) chat.releasePermission(); });
        });
    }

    @PreDestroy void stop() { workers.shutdownNow(); }
}
