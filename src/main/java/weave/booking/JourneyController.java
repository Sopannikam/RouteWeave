package weave.booking;

import java.util.*;
import java.security.Principal;
import org.springframework.web.bind.annotation.*;
import weave.Planner;
import weave.Planner.*;

@RestController
@RequestMapping("/api")
public class JourneyController {
    private final Planner planner;
    private final BookingService bookings;
    public JourneyController(Planner planner, BookingService bookings) { this.planner=planner; this.bookings=bookings; }

    @GetMapping("/cities")
    public List<String> cities() { return planner.cities(); }

    @GetMapping("/routes")
    public List<Itinerary> routes(@RequestParam String from,@RequestParam String to) {
        return bookings.search(from,to);
    }

    @PostMapping("/holds")
    public BookingService.Booking hold(Principal user,@RequestBody List<LegRequest> legs) {
        return bookings.hold(user.getName(),legs);
    }

    @GetMapping("/bookings/{id}")
    public BookingService.Booking get(Principal user,@PathVariable UUID id) {
        return bookings.get(user.getName(),id);
    }

    @PostMapping("/holds/{id}/confirm")
    public BookingService.Booking confirm(Principal user,@PathVariable UUID id) {
        return bookings.confirm(user.getName(),id);
    }
}
