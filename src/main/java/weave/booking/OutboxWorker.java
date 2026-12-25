package weave.booking;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.beans.factory.annotation.Value;
import org.slf4j.LoggerFactory;

/** Durable database queue. Claim and delivery occur in one transaction; a crash rolls back both. */
@Service
public class OutboxWorker {
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final boolean enabled;

    public OutboxWorker(JdbcTemplate jdbc, TransactionTemplate tx,
            @Value("${routeweave.notifications.enabled:true}") boolean enabled) {
        this.jdbc=jdbc; this.tx=tx; this.enabled=enabled;
    }
    record Job(UUID bookingId,String type,String owner,int attempts) {}

    @Scheduled(fixedDelayString="${routeweave.outbox-scan-ms:2000}",initialDelayString="${routeweave.outbox-scan-ms:2000}")
    public void drain() {
        if (!enabled) return;
        for(int i=0;i<25;i++) if (!deliverOne()) break;
    }

    public boolean deliverOne() {
        var claimed=new AtomicReference<Job>();
        try { return Boolean.TRUE.equals(tx.execute(status -> {
            var jobs=jdbc.query("""
                select booking_id,event_type,owner_email,attempts from booking_outbox
                where delivered_at is null and next_attempt_at<=now() and attempts<8
                order by next_attempt_at limit 1 for update skip locked
                """,(rs,n)->new Job(rs.getObject(1,UUID.class),rs.getString(2),rs.getString(3),rs.getInt(4)));
            if(jobs.isEmpty()) return false;
            Job j=jobs.getFirst();
            claimed.set(j);
                jdbc.update("insert into booking_notification(booking_id,event_type,owner_email) values(?,?,?) on conflict do nothing",j.bookingId(),j.type(),j.owner());
                if ("CONFIRMED".equals(j.type()))
                    jdbc.update("insert into booking_ticket(booking_id) values(?) on conflict do nothing",j.bookingId());
                jdbc.update("update booking_outbox set delivered_at=now(),last_error=null where booking_id=? and event_type=?",j.bookingId(),j.type());
            return true;
        })); } catch(RuntimeException ex) {
            Job j=claimed.get();
            if(j==null) throw ex;
            tx.executeWithoutResult(status -> {
                jdbc.update("update booking_outbox set attempts=attempts+1,next_attempt_at=now()+ (? * interval '1 second'),last_error=? where booking_id=? and event_type=? and delivered_at is null and attempts=?",
                        Math.min(300,1 << j.attempts()),"Delivery failed",j.bookingId(),j.type(),j.attempts());
                LoggerFactory.getLogger(getClass()).warn("Outbox delivery failed for booking {}",j.bookingId());
            });
            return true;
        }
    }
}
