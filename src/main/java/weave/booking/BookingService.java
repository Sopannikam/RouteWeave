package weave.booking;

import java.sql.Timestamp;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import weave.Planner;
import weave.Planner.*;

@Service
public class BookingService {
    public record Booking(UUID id, String state, Instant expiresAt, Itinerary itinerary) {}
    private record Header(UUID id, String owner, String state, Instant expiresAt) {}
    private final JdbcTemplate jdbc;
    private final TripSeatRepository seats;
    private final Planner planner;
    private final Clock clock;
    private final ApplicationEventPublisher events;
    private final long holdSeconds;

    public BookingService(JdbcTemplate jdbc, TripSeatRepository seats, Planner planner, Clock clock, ApplicationEventPublisher events,
                          @Value("${routeweave.hold-seconds:300}") long holdSeconds) {
        this.jdbc=jdbc; this.seats=seats; this.planner=planner; this.clock=clock; this.events=events; this.holdSeconds=holdSeconds;
        if (holdSeconds <= 0) throw new IllegalArgumentException("Hold duration must be positive");
    }

    @Transactional(readOnly=true)
    public List<Itinerary> search(String from, String to) {
        // One snapshot of occupied segments, rather than a SQL query per possible seat.
        Set<String> occupied = new HashSet<>(jdbc.queryForList("""
            select a.seat_id || ':' || a.segment_no from seat_allocation a
            join booking b on b.id=a.booking_id
            where a.active and (b.state='CONFIRMED' or (b.state='HELD' and b.expires_at > ?))
            """, String.class, Timestamp.from(clock.instant())));
        return planner.search(from,to,l -> {
            for (int i=l.start();i<l.end();i++) if (occupied.contains(seatId(l)+":"+i)) return false;
            return true;
        });
    }

    @Transactional
    public Booking hold(String owner, List<LegRequest> requests) {
        return hold(owner, requests, null);
    }

    @Transactional
    public Booking hold(String owner, List<LegRequest> requests, String key) {
        if (requests == null || requests.isEmpty() || requests.size()>2)
            throw new IllegalArgumentException("Choose one or two legs");
        List<Leg> legs=requests.stream().map(planner::leg).toList();
        Itinerary itinerary=planner.itinerary(legs);
        if (key != null) {
            if (!key.matches("[A-Za-z0-9._:-]{1,128}")) throw new IllegalArgumentException("Invalid Idempotency-Key");
            String hash = fingerprint(requests);
            jdbc.update("insert into booking_request(owner_email,request_key,request_hash) values(?,?,?) on conflict do nothing",
                    owner,key,hash);
            var row = jdbc.queryForMap("select request_hash,booking_id from booking_request where owner_email=? and request_key=? for update",owner,key);
            if (!hash.equals(row.get("request_hash"))) throw new Conflict("Idempotency key was already used with different legs");
            if (row.get("booking_id") != null) return get(owner,(UUID)row.get("booking_id"));
        }
        lockSeats(legs);
        Instant now=clock.instant();
        for (Leg leg : legs) {
            String seat=seatId(leg);
            // Expired holds don't block new bookings. Only release rows for locked seats.
            jdbc.update("""
                update seat_allocation set active=false
                where seat_id=? and active and booking_id in
                (select id from booking where state='HELD' and expires_at <= ?)
                """, seat, Timestamp.from(now));
            Integer count=jdbc.queryForObject("""
                select count(*) from seat_allocation
                where seat_id=? and active and segment_no >= ? and segment_no < ?
                """, Integer.class, seat, leg.start(), leg.end());
            if (count != null && count>0) throw new Conflict("A selected seat is no longer available");
        }
        UUID id=UUID.randomUUID();
        Instant expiry=now.plusSeconds(holdSeconds);
        jdbc.update("insert into booking(id,owner_email,state,expires_at) values(?,?,'HELD',?)",
                id,owner,Timestamp.from(expiry));
        int order=0;
        for (Leg leg : legs) {
            jdbc.update("insert into booking_leg(booking_id,leg_no,bus,seat_no,start_stop,end_stop) values(?,?,?,?,?,?)",
                    id,order++,leg.bus(),leg.seat(),leg.start(),leg.end());
            for (int i=leg.start();i<leg.end();i++)
                jdbc.update("insert into seat_allocation(booking_id,seat_id,segment_no,active) values(?,?,?,true)",
                        id,seatId(leg),i);
        }
        if (key != null) jdbc.update("update booking_request set booking_id=? where owner_email=? and request_key=?",id,owner,key);
        events.publishEvent(new BookingEvent(id, owner, "HELD"));
        return new Booking(id,"HELD",expiry,itinerary);
    }

    @Transactional
    public Booking confirm(String owner, UUID id) {
        Header h=header(owner,id,true);
        var itinerary=loadItinerary(id);
        lockSeats(itinerary.legs());
        if (h.state().equals("CONFIRMED")) return new Booking(id,h.state(),null,itinerary);
        if (!h.state().equals("HELD") || !clock.instant().isBefore(h.expiresAt()))
            throw new Conflict("Hold expired; search again");
        // Simulated payment ledger: one durable idempotency key per booking.
        jdbc.update("insert into payment_attempt(booking_id,idempotency_key,status) values(?,?,\'SUCCEEDED\') on conflict (booking_id) do nothing", id,id);
        jdbc.update("update booking set state='CONFIRMED', expires_at=null where id=?",id);
        enqueue(id,owner,"CONFIRMED");
        events.publishEvent(new BookingEvent(id, owner, "CONFIRMED"));
        return new Booking(id,"CONFIRMED",null,itinerary);
    }

    @Transactional
    public boolean expire(UUID id) {
        var owners = jdbc.queryForList("select owner_email from booking where id=? for update", String.class, id);
        if (owners.isEmpty()) return false;
        Header h = header(owners.getFirst(), id, false);
        if (!h.state().equals("HELD") || clock.instant().isBefore(h.expiresAt())) return false;
        lockSeats(loadItinerary(id).legs());
        jdbc.update("update seat_allocation set active=false where booking_id=? and active", id);
        jdbc.update("update booking set state='EXPIRED' where id=?", id);
        enqueue(id,h.owner(),"EXPIRED");
        events.publishEvent(new BookingEvent(id, h.owner(), "EXPIRED"));
        return true;
    }

    @Transactional(readOnly=true)
    public List<Booking> history(String owner, int page, int size) {
        var ids = jdbc.queryForList("select id from booking where owner_email=? order by created_at desc,id limit ? offset ?",
                UUID.class, owner, size, (long) page * size);
        return ids.stream().map(id -> get(owner, id)).toList();
    }

    @Transactional(readOnly=true)
    public Booking get(String owner, UUID id) {
        Header h=header(owner,id,false);
        String state=h.state().equals("HELD") && !clock.instant().isBefore(h.expiresAt()) ? "EXPIRED" : h.state();
        return new Booking(id,state,h.expiresAt(),loadItinerary(id));
    }

    private Header header(String owner,UUID id,boolean lock) {
        return jdbc.query("select id,owner_email,state,expires_at from booking where id=? and owner_email=?" +
                (lock ? " for update" : ""), (rs,n) -> {
            Timestamp expiry=rs.getTimestamp("expires_at");
            return new Header(rs.getObject("id",UUID.class),rs.getString("owner_email"),
                    rs.getString("state"),expiry==null ? null : expiry.toInstant());
        },id,owner).stream().findFirst().orElseThrow(() -> new NoSuchElementException("Booking not found"));
    }

    private Itinerary loadItinerary(UUID id) {
        List<Leg> legs=jdbc.query("select bus,seat_no,start_stop,end_stop from booking_leg where booking_id=? order by leg_no",
                (rs,n) -> planner.leg(new LegRequest(rs.getString("bus"),rs.getInt("seat_no"),
                        rs.getInt("start_stop"),rs.getInt("end_stop"))),id);
        return planner.itinerary(legs);
    }

    private void lockSeats(List<Leg> legs) {
        // Sorting is essential when multiple seat rows are acquired in one transaction.
        legs.stream().map(BookingService::seatId).distinct().sorted()
                .forEach(id -> seats.lock(id).orElseThrow(() -> new IllegalArgumentException("Unknown seat")));
    }

    private void enqueue(UUID id,String owner,String type) {
        jdbc.update("insert into booking_outbox(booking_id,event_type,owner_email) values(?,?,?) on conflict do nothing",id,type,owner);
    }

    private static String fingerprint(List<LegRequest> requests) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(requests.toString().getBytes(StandardCharsets.UTF_8))); }
        catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    public record Ticket(UUID bookingId, Instant issuedAt, Itinerary itinerary) {}
    @Transactional(readOnly=true)
    public Ticket ticket(String owner, UUID id) {
        Header h=header(owner,id,false);
        if (!h.state().equals("CONFIRMED")) throw new Conflict("Booking is not confirmed");
        var issued=jdbc.query("select issued_at from booking_ticket where booking_id=?",
                (rs,n)->rs.getTimestamp(1).toInstant(),id);
        if (issued.isEmpty()) throw new Conflict("Ticket is being generated; retry shortly");
        return new Ticket(id,issued.getFirst(),loadItinerary(id));
    }

    private static String seatId(Leg leg) { return leg.bus()+":"+leg.seat(); }

    public static class Conflict extends RuntimeException {
        public Conflict(String message) { super(message); }
    }
}
