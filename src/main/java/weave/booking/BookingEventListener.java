package weave.booking;

import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.*;

@Component
public class BookingEventListener {
    private final MeterRegistry metrics;
    private final SearchCache cache;

    public BookingEventListener(MeterRegistry metrics, SearchCache cache) {
        this.metrics = metrics;
        this.cache = cache;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void inventoryChanged(BookingEvent event) {
        cache.invalidate();
        metrics.counter("routeweave.booking.events", "state", event.type()).increment();
    }

}
