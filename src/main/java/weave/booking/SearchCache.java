package weave.booking;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import weave.Planner.Itinerary;

@Service
public class SearchCache {
    private static final String GENERATION = "routeweave:inventory:version";
    private final BookingService booking;
    private final StringRedisTemplate redis;
    private final ObjectMapper json;
    private final boolean enabled;

    public SearchCache(BookingService booking, StringRedisTemplate redis, ObjectMapper json,
                       @Value("${routeweave.cache.enabled:false}") boolean enabled) {
        this.booking = booking;
        this.redis = redis;
        this.json = json;
        this.enabled = enabled;
    }

    public List<Itinerary> search(String from, String to) {
        if (!enabled || from.length()>60 || to.length()>60) return booking.search(from, to);
        String key = null;
        try {
            String version = redis.opsForValue().get(GENERATION);
            key = "routeweave:search:" + (version == null ? "0" : version) + ":" + from + ":" + to;
            String cached = redis.opsForValue().get(key);
            if (cached != null) return json.readValue(cached, new TypeReference<List<Itinerary>>() {});
        } catch (Exception ignored) { /* cache is optional */ }
        var results = booking.search(from, to);
        if (key != null) try {
            redis.opsForValue().set(key, json.writeValueAsString(results), Duration.ofSeconds(45));
        } catch (Exception ignored) { /* database result stays usable */ }
        return results;
    }

    public void invalidate() {
        if (enabled) try {
            redis.opsForValue().increment(GENERATION);
        } catch (RuntimeException ignored) { /* stale browsing entries expire; writes always lock PostgreSQL */ }
    }
}
