package weave.booking;

import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.*;

@Component
public class BookingEventListener {
    private final JdbcTemplate jdbc;
    private final MeterRegistry metrics;
    private final SearchCache cache;
    @org.springframework.beans.factory.annotation.Value("${routeweave.notifications.enabled:true}")
    private boolean notificationsEnabled;

    public BookingEventListener(JdbcTemplate jdbc, MeterRegistry metrics, SearchCache cache) {
        this.jdbc = jdbc;
        this.metrics = metrics;
        this.cache = cache;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void inventoryChanged(BookingEvent event) {
        cache.invalidate();
        metrics.counter("routeweave.booking.events", "state", event.type()).increment();
    }

    @Async("notificationExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.REQUIRES_NEW)
    public void notifyPassenger(BookingEvent event) {
        if (!notificationsEnabled || event.type().equals("HELD")) return;
        jdbc.update("""
            insert into booking_notification(booking_id,event_type,owner_email) values(?,?,?)
            on conflict do nothing
            """, event.id(), event.type(), event.owner());
        LoggerFactory.getLogger(getClass()).info("Booking notification: {} {}", event.id(), event.type());
    }
}
