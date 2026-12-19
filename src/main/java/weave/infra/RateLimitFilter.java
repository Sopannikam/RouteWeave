package weave.infra;

import io.github.bucket4j.Bucket;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import com.fasterxml.jackson.databind.ObjectMapper;
import weave.ApiErrors.ErrorBody;

@Component
@Order(-101)
public class RateLimitFilter extends OncePerRequestFilter {
    private final ObjectMapper json;
    @org.springframework.beans.factory.annotation.Value("${routeweave.rate-limit.booking-per-minute:30}")
    private long bookingLimit;
    private final Map<String,Bucket> buckets = new LinkedHashMap<>(128,0.75f,true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String,Bucket> eldest) {
            return size() > 10_000;
        }
    };

    public RateLimitFilter(ObjectMapper json) { this.json = json; }

    private synchronized Bucket bucket(String key, long limit) {
        return buckets.computeIfAbsent(key, k -> Bucket.builder()
                .addLimit(l -> l.capacity(limit).refillGreedy(limit,Duration.ofMinutes(1))).build());
    }

    @Override protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain)
            throws ServletException,IOException {
        String path = request.getServletPath();
        if ("POST".equals(request.getMethod())) {
            String group = path.startsWith("/api/auth/") ? "auth" : path.startsWith("/api/holds") ? "book"
                    : path.startsWith("/api/assistant") ? "ai" : "";
            if (!group.isEmpty() && !bucket(group+":"+request.getRemoteAddr(),group.equals("auth")?10:group.equals("book")?bookingLimit:30).tryConsume(1)) {
                response.setStatus(429);
                response.setContentType("application/json");
                response.setHeader("Retry-After","60");
                json.writeValue(response.getOutputStream(),new ErrorBody("RATE_LIMITED","Too many requests; retry later",
                        java.time.Instant.now(),response.getHeader("X-Correlation-ID")));
                return;
            }
        }
        chain.doFilter(request,response);
    }
}
