package weave.booking;

import java.util.*;
import java.security.Principal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import weave.Planner;
import weave.Planner.*;

@RestController
@RequestMapping("/api")
public class JourneyController {
    public record HoldLeg(@NotBlank String bus, @NotNull @Positive Integer seat,
                          @NotNull @PositiveOrZero Integer start, @NotNull @Positive Integer end) {}
    private final Planner planner;
    private final SearchCache searchCache;
    private final JdbcTemplate jdbc;
    private final BookingService bookings;
    public JourneyController(Planner planner, BookingService bookings, SearchCache searchCache, JdbcTemplate jdbc) {
        this.planner=planner; this.bookings=bookings; this.searchCache=searchCache; this.jdbc=jdbc;
    }

    @GetMapping("/cities")
    public List<String> cities() { return planner.cities(); }

    @GetMapping("/routes")
    public List<Itinerary> routes(@RequestParam @NotBlank String from,@RequestParam @NotBlank String to,
                                  @PageableDefault(size=20) Pageable page) {
        return searchCache.search(from,to).stream().skip(page.getOffset()).limit(Math.min(page.getPageSize(),100)).toList();
    }

    @PostMapping("/holds")
    public BookingService.Booking hold(Principal user,@RequestHeader(value="Idempotency-Key",required=false) String key,@RequestBody @Size(min=1,max=2) List<@NotNull @Valid HoldLeg> legs) {
        return bookings.hold(user.getName(), legs.stream().map(l -> new LegRequest(l.bus(),l.seat(),l.start(),l.end())).toList(),key);
    }

    @GetMapping("/bookings")
    public List<BookingService.Booking> history(Principal user, @PageableDefault(size=20) Pageable page) {
        return bookings.history(user.getName(), page.getPageNumber(), Math.min(page.getPageSize(),100));
    }

    @GetMapping("/notifications")
    public List<Map<String,Object>> notifications(Principal user, @PageableDefault(size=20) Pageable page) {
        return jdbc.queryForList("select booking_id,event_type,created_at from booking_notification where owner_email=? order by created_at desc limit ? offset ?",
                user.getName(), Math.min(page.getPageSize(),100), page.getOffset());
    }

    @GetMapping("/admin/booking-counts")
    @PreAuthorize("hasRole('ADMIN')")
    public List<Map<String,Object>> counts() {
        return jdbc.queryForList("select state,count(*) as total from booking group by state order by state");
    }

    @GetMapping("/bookings/{id}")
    public BookingService.Booking get(Principal user,@PathVariable UUID id) {
        return bookings.get(user.getName(),id);
    }

    @GetMapping("/bookings/{id}/ticket")
    public BookingService.Ticket ticket(Principal user,@PathVariable UUID id) { return bookings.ticket(user.getName(),id); }

    @PostMapping("/holds/{id}/confirm")
    public BookingService.Booking confirm(Principal user,@PathVariable UUID id) {
        return bookings.confirm(user.getName(),id);
    }
}
