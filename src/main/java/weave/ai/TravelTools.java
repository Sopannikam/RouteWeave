package weave.ai;

import java.util.*;
import org.springframework.ai.tool.annotation.Tool;
import weave.Planner;
import weave.booking.BookingService;

/** A fresh instance per assistant request. Identity comes from Spring Security, never the LLM. */
public final class TravelTools {
    private final BookingService bookings;
    private final Planner planner;
    private final PolicyRetriever policies;
    private final WeatherService weather;
    private final String owner;
    private final Map<String,PolicyRetriever.Source> usedSources=new java.util.concurrent.ConcurrentHashMap<>();
    TravelTools(BookingService bookings,Planner planner,PolicyRetriever policies,WeatherService weather,String owner) {
        this.bookings=bookings; this.planner=planner; this.policies=policies; this.weather=weather; this.owner=owner;
    }

    @Tool(description="Look up current available itineraries and fares between supported cities; read-only.")
    public List<Planner.Itinerary> searchAvailableRoutes(String from,String to) { return bookings.search(from,to); }

    @Tool(description="Calculate the authoritative fare for a proposed itinerary of one or two legs; does not reserve seats.")
    public int calculateJourneyFare(List<Planner.LegRequest> legs) {
        if(legs==null || legs.isEmpty() || legs.size()>2) throw new IllegalArgumentException("Choose one or two legs");
        return planner.itinerary(legs.stream().map(planner::leg).toList()).fare();
    }

    @Tool(description="Retrieve current sample policy evidence about cancellation, luggage or transfers.")
    public List<PolicyRetriever.Source> checkPolicy(String question) {
        if(question==null || question.length()>500) throw new IllegalArgumentException("Question too long");
        // Keyword retrieval avoids recursively acquiring an AI worker from the model tool callback.
        var evidence=policies.keywordEvidence(question);
        evidence.forEach(source->usedSources.put(source.id(),source));
        return evidence;
    }

    @Tool(description="Look up a booking state by UUID for the currently authenticated passenger only. Never modifies bookings.")
    public Map<String,Object> getBookingStatus(String bookingId) {
        if(owner==null) return Map.of("status","SIGN_IN_REQUIRED");
        try {
            var b=bookings.get(owner,UUID.fromString(bookingId));
            return Map.of("id",b.id(),"state",b.state(),"itinerary",b.itinerary());
        } catch(IllegalArgumentException|NoSuchElementException e) { return Map.of("status","NOT_FOUND"); }
    }

    List<PolicyRetriever.Source> combinedSources(List<PolicyRetriever.Source> initial) {
        var merged=new LinkedHashMap<String,PolicyRetriever.Source>();
        initial.forEach(s->merged.put(s.id(),s));
        usedSources.values().stream().sorted(java.util.Comparator.comparing(PolicyRetriever.Source::id)).forEach(s->merged.putIfAbsent(s.id(),s));
        return List.copyOf(merged.values());
    }

    @Tool(description="Look up optional current weather for a supported city; not a travel safety or price determination.")
    public Map<String,Object> currentWeather(String city) { return weather.current(city); }
}
