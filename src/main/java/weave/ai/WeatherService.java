package weave.ai;

import java.util.Map;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.stereotype.Service;
import org.springframework.core.ParameterizedTypeReference;

/** Optional current weather context, never used to determine booking availability or price. */
@Service
public class WeatherService {
    private static final Map<String,double[]> LOCATIONS=Map.of(
        "Sambhajinagar",new double[]{19.88,75.34},"Ahilyanagar",new double[]{19.09,74.74},
        "Pune",new double[]{18.52,73.86},"Nagpur",new double[]{21.15,79.09});
    private final boolean enabled;
    private final RestClient client;
    @org.springframework.beans.factory.annotation.Autowired
    public WeatherService(@Value("${routeweave.weather.enabled:false}") boolean enabled) {
        this.enabled=enabled;
        var factory=new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(2)); factory.setReadTimeout(Duration.ofSeconds(3));
        this.client=RestClient.builder().baseUrl("https://api.open-meteo.com").requestFactory(factory).build();
    }
    WeatherService(boolean enabled,RestClient client) { this.enabled=enabled; this.client=client; }
    public Map<String,Object> current(String city) {
        if(!LOCATIONS.containsKey(city)) throw new IllegalArgumentException("Unsupported city");
        if(!enabled) return Map.of("status","UNAVAILABLE","reason","Weather integration disabled");
        var point=LOCATIONS.get(city);
        try {
            var result=client.get().uri(b->b.path("/v1/forecast").queryParam("latitude",point[0])
                .queryParam("longitude",point[1]).queryParam("current","temperature_2m,weather_code")
                .queryParam("timezone","Asia/Kolkata").build())
                .retrieve().body(new ParameterizedTypeReference<Map<String,Object>>(){});
            if(result==null || !(result.get("current") instanceof Map<?,?>)) return Map.of("status","UNAVAILABLE");
            return Map.of("status","AVAILABLE","city",city,"provider","Open-Meteo","current",result.get("current"));
        } catch(RuntimeException e) { return Map.of("status","UNAVAILABLE","reason","Weather provider unavailable"); }
    }
}
