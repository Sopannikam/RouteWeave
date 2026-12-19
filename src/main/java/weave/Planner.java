package weave;

import java.time.*;
import java.util.*;

public class Planner {
    public record Trip(String bus, List<String> stops, List<LocalTime> times, int seats) {}
    public record Leg(String bus, int seat, int start, int end, String from, String to,
                      LocalTime departure, LocalTime arrival) {
        boolean conflicts(Leg other) {
            return bus.equals(other.bus) && seat == other.seat
                && start < other.end && other.start < end;
        }
    }
    public record Booking(UUID id, List<Leg> legs, Instant expires, boolean confirmed) {}
    private final Clock clock;
    private final List<Trip> trips;
    private final Map<UUID,Booking> bookings = new HashMap<>();

    public Planner(Clock clock, List<Trip> trips) {
        this.clock = clock;
        this.trips = List.copyOf(trips);
    }

    public static Planner demo() {
        var cities = List.of("Sambhajinagar","Ahilyanagar","Pune");
        var p = new Planner(Clock.systemUTC(), List.of(
            new Trip("RW101",cities,List.of(LocalTime.of(7,0),LocalTime.of(9,0),LocalTime.of(12,0)),2),
            new Trip("RW202",cities.subList(1,3),List.of(LocalTime.of(9,30),LocalTime.of(12,30)),2)));
        for (int i=0;i<2;i++) {
            var b = p.hold(p.search("Ahilyanagar","Pune").getFirst());
            p.confirm(b.id());
        }
        return p;
    }

    private void expire() {
        var now = clock.instant();
        bookings.values().removeIf(b -> !b.confirmed && !now.isBefore(b.expires));
    }

    private Optional<Leg> available(Trip t, String from, String to) {
        int a = t.stops.indexOf(from), b = t.stops.indexOf(to);
        if (a < 0 || b <= a) return Optional.empty();
        for (int seat=1;seat<=t.seats;seat++) {
            var leg = new Leg(t.bus,seat,a,b,from,to,t.times.get(a),t.times.get(b));
            if (bookings.values().stream().flatMap(x -> x.legs.stream()).noneMatch(leg::conflicts))
                return Optional.of(leg);
        }
        return Optional.empty();
    }

    public synchronized List<List<Leg>> search(String from, String to) {
        expire();
        List<List<Leg>> options = new ArrayList<>();
        if (Objects.equals(from,to)) return options;
        for (Trip first : trips) {
            available(first,from,to).ifPresent(l -> options.add(List.of(l)));
            for (String via : first.stops) {
                var a = available(first,from,via);
                if (a.isEmpty()) continue;
                for (Trip second : trips) {
                    if (first.bus.equals(second.bus)) continue;
                    available(second,via,to)
                        .filter(b -> Duration.between(a.get().arrival,b.departure).toMinutes() >= 15)
                        .ifPresent(b -> options.add(List.of(a.get(),b)));
                }
            }
        }
        options.sort(Comparator.comparing(o -> o.getLast().arrival));
        return options;
    }

    public synchronized Booking hold(List<Leg> request) {
        if (request == null || request.isEmpty() || request.size()>2 || request.stream().anyMatch(Objects::isNull))
            throw new IllegalArgumentException();
        if (!search(request.getFirst().from,request.getLast().to).contains(request))
            throw new IllegalStateException();
        var booking = new Booking(UUID.randomUUID(),List.copyOf(request),clock.instant().plusSeconds(300),false);
        bookings.put(booking.id,booking);
        return booking;
    }

    public synchronized Booking confirm(UUID id) {
        expire();
        var b = bookings.get(id);
        if (b == null) throw new IllegalStateException();
        var confirmed = new Booking(id,b.legs,null,true);
        bookings.put(id,confirmed);
        return confirmed;
    }
}
