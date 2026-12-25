package weave.booking;

import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.jdbc.core.JdbcTemplate;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.UUID;

@Component
public class BookingLifecycle {
    private final BookingService bookings;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    public BookingLifecycle(BookingService bookings, JdbcTemplate jdbc, Clock clock) {
        this.bookings = bookings;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${routeweave.expiry-scan-ms:60000}", initialDelayString = "${routeweave.expiry-scan-ms:60000}")
    @SchedulerLock(name = "expireSeatHolds", lockAtMostFor = "PT2M")
    public void expire() {
        var ids = jdbc.query("select id from booking where state='HELD' and expires_at <= ? order by expires_at limit 100",
                (rs, n) -> rs.getObject(1, UUID.class), Timestamp.from(clock.instant()));
        for (UUID id : ids) bookings.expire(id);
        jdbc.update("delete from refresh_token where expires_at <= ?", Timestamp.from(clock.instant()));
        jdbc.update("delete from request_rate_window where window_start < now() - interval '1 hour'");
    }
}
