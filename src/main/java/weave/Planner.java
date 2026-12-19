package weave;

import java.time.Duration;
import java.time.LocalTime;
import java.util.*;
import java.util.function.Predicate;
import org.springframework.stereotype.Component;

/** Pure timetable and seat selection. No database writes or model calls. */
@Component
public class Planner {
    public record Trip(String bus, List<String> stops, List<LocalTime> times, int seats, int segmentFare) {}
    public record Leg(String bus, int seat, int start, int end, String from, String to,
                      LocalTime departure, LocalTime arrival, int fare) {
        public boolean overlaps(Leg other) {
            return bus.equals(other.bus) && seat == other.seat && start < other.end && other.start < end;
        }
    }
    public record LegRequest(String bus, int seat, int start, int end) {}
    public record Itinerary(String type, List<Leg> legs, int fare, LocalTime arrival) {}

    private final List<Trip> trips = List.of(
        new Trip("RW101", List.of("Sambhajinagar", "Ahilyanagar", "Pune"),
                List.of(LocalTime.of(7,0), LocalTime.of(9,0), LocalTime.of(12,0)), 2, 350),
        new Trip("RW202", List.of("Ahilyanagar", "Pune"),
                List.of(LocalTime.of(9,30), LocalTime.of(12,30)), 2, 400),
        new Trip("RW303", List.of("Pune", "Sambhajinagar", "Nagpur"),
                List.of(LocalTime.of(6,0), LocalTime.of(10,0), LocalTime.of(15,0)), 2, 500)
    );

    public List<String> cities() {
        return trips.stream().flatMap(t -> t.stops().stream()).distinct().toList();
    }

    public Leg leg(LegRequest req) {
        if (req == null) throw new IllegalArgumentException("Missing leg");
        Trip t = trips.stream().filter(x -> x.bus().equals(req.bus())).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown bus"));
        if (req.seat() < 1 || req.seat() > t.seats() || req.start() < 0
                || req.end() <= req.start() || req.end() >= t.stops().size())
            throw new IllegalArgumentException("Invalid seat or stop range");
        return new Leg(t.bus(), req.seat(), req.start(), req.end(), t.stops().get(req.start()),
                t.stops().get(req.end()), t.times().get(req.start()), t.times().get(req.end()),
                (req.end() - req.start()) * t.segmentFare());
    }

    private Optional<Leg> firstFree(Trip trip, int start, int end, Predicate<Leg> free) {
        if (start < 0 || end <= start) return Optional.empty();
        for (int seat=1; seat<=trip.seats(); seat++) {
            Leg leg = leg(new LegRequest(trip.bus(), seat, start, end));
            if (free.test(leg)) return Optional.of(leg);
        }
        return Optional.empty();
    }

    public Itinerary itinerary(List<Leg> legs) {
        if (legs.isEmpty() || legs.size() > 2) throw new IllegalArgumentException("One or two legs required");
        String type = "DIRECT";
        if (legs.size() == 2) {
            Leg a = legs.getFirst(), b = legs.getLast();
            if (!a.to().equals(b.from()) || a.from().equals(b.to()))
                throw new IllegalArgumentException("Legs do not connect");
            if (a.bus().equals(b.bus())) {
                if (a.end() != b.start() || a.seat() == b.seat())
                    throw new IllegalArgumentException("Invalid same-bus seat change");
                type = "SEAT_CHANGE";
            } else {
                if (Duration.between(a.arrival(), b.departure()).toMinutes() < 15)
                    throw new IllegalArgumentException("Transfer needs at least 15 minutes");
                type = "TRANSFER";
            }
        }
        return new Itinerary(type, List.copyOf(legs), legs.stream().mapToInt(Leg::fare).sum(),
                legs.getLast().arrival());
    }

    public List<Itinerary> search(String from, String to, Predicate<Leg> free) {
        if (!cities().contains(from) || !cities().contains(to) || from.equals(to))
            throw new IllegalArgumentException("Choose two different supported cities");
        List<Itinerary> options = new ArrayList<>();
        for (Trip t : trips) {
            int start = t.stops().indexOf(from), end = t.stops().indexOf(to);
            var direct = firstFree(t,start,end,free);
            direct.ifPresent(l -> options.add(itinerary(List.of(l))));
            if (direct.isEmpty() && start >= 0 && end > start) {
                for (int via=start+1; via<end; via++) {
                    var a = firstFree(t,start,via,free);
                    var b = firstFree(t,via,end,free);
                    if (a.isPresent() && b.isPresent() && a.get().seat()!=b.get().seat())
                        options.add(itinerary(List.of(a.get(),b.get())));
                }
            }
            if (start < 0) continue;
            for (int via=start+1; via<t.stops().size(); via++) {
                var a = firstFree(t,start,via,free);
                if (a.isEmpty() || a.get().to().equals(to)) continue;
                for (Trip next : trips) {
                    if (next.bus().equals(t.bus())) continue;
                    int s = next.stops().indexOf(a.get().to()), e = next.stops().indexOf(to);
                    firstFree(next,s,e,free).filter(b -> Duration.between(a.get().arrival(),b.departure()).toMinutes()>=15)
                            .ifPresent(b -> options.add(itinerary(List.of(a.get(),b))));
                }
            }
        }
        options.sort(Comparator.comparing(Itinerary::arrival).thenComparingInt(Itinerary::fare)
                .thenComparingInt(i -> i.legs().size()));
        return List.copyOf(options);
    }
}
