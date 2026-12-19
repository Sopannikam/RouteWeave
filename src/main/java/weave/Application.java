package weave;

import java.util.*;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.HttpStatus;

@SpringBootApplication
@RestController
public class Application {
    private final Planner planner = Planner.demo();

    public static void main(String[] args) {
        SpringApplication.run(Application.class,args);
    }

    @GetMapping("/api/routes")
    public List<List<Planner.Leg>> routes(@RequestParam String from, @RequestParam String to) {
        return planner.search(from,to);
    }

    @PostMapping("/api/holds")
    public Planner.Booking hold(@RequestBody List<Planner.Leg> legs) {
        return planner.hold(legs);
    }

    @PostMapping("/api/holds/{id}/confirm")
    public Planner.Booking confirm(@PathVariable UUID id) {
        return planner.confirm(id);
    }

    @ExceptionHandler(IllegalStateException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public String unavailable() { return "Availability changed or hold expired. Search again."; }

    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public String invalid() { return "Invalid itinerary."; }
}
