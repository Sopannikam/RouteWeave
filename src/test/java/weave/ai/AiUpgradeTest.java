package weave.ai;

import org.junit.jupiter.api.Test;
import weave.Planner;
import weave.booking.BookingService;
import java.util.*;
import java.io.ByteArrayOutputStream;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.font.*;
import org.springframework.web.client.RestClient;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.http.MediaType;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AiUpgradeTest {
    @Test void extractsPdfPageAndRejectsBlankText() throws Exception {
        try(var pdf=new PDDocument();var bytes=new ByteArrayOutputStream()) {
            var page=new PDPage();pdf.addPage(page);
            try(var output=new PDPageContentStream(pdf,page)) {
                output.beginText();output.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA),12);
                output.newLineAtOffset(50,700);output.showText("Sample policy luggage");output.endText();
            }
            pdf.save(bytes);
            var chunks=PolicyDocuments.extract("application/pdf",bytes.toByteArray());
            assertEquals(1,chunks.size());assertEquals(1,chunks.getFirst().page());
            assertTrue(chunks.getFirst().text().contains("Sample policy luggage"));
        }
        assertThrows(IllegalArgumentException.class,()->PolicyDocuments.extract("text/plain","  ".getBytes()));
    }

    @Test void toolsUseServerIdentityAndNeverWrite() {
        var bookings=mock(BookingService.class);var planner=new Planner();
        var policy=mock(PolicyRetriever.class);var weather=mock(WeatherService.class);var id=UUID.randomUUID();
        var anonymous=new TravelTools(bookings,planner,policy,weather,null);
        assertEquals("SIGN_IN_REQUIRED",anonymous.getBookingStatus(id.toString()).get("status"));
        verifyNoInteractions(bookings);
        var tools=new TravelTools(bookings,planner,policy,weather,"owner@test.invalid");
        when(bookings.get("owner@test.invalid",id)).thenThrow(new NoSuchElementException());
        assertEquals("NOT_FOUND",tools.getBookingStatus(id.toString()).get("status"));
        verify(bookings).get("owner@test.invalid",id);
        assertEquals(750,tools.calculateJourneyFare(List.of(new Planner.LegRequest("RW101",1,0,1),new Planner.LegRequest("RW202",1,0,1))));
        verifyNoMoreInteractions(bookings);
    }

    @Test void optionalWeatherUsesFixedProviderAndHandlesError() {
        var builder=RestClient.builder().baseUrl("https://api.open-meteo.com");
        var server=MockRestServiceServer.bindTo(builder).build();
        var weather=new WeatherService(true,builder.build());
        server.expect(requestTo(org.hamcrest.Matchers.startsWith("https://api.open-meteo.com/v1/forecast?")))
              .andRespond(withSuccess("{\"current\":{\"temperature_2m\":23,\"weather_code\":0}}",MediaType.APPLICATION_JSON));
        assertEquals("AVAILABLE",weather.current("Pune").get("status"));
        server.verify();server.reset();
        server.expect(requestTo(org.hamcrest.Matchers.startsWith("https://api.open-meteo.com/v1/forecast?"))).andRespond(withServerError());
        assertEquals("UNAVAILABLE",weather.current("Pune").get("status"));
        server.verify();
        assertThrows(IllegalArgumentException.class,()->weather.current("unknown"));
    }

    @Test void streamFailureAndCancellationRemainBounded() {
        var calls=new AiCalls(1);
        try {
            assertEquals(List.of("a","b"),calls.stream(()->reactor.core.publisher.Flux.just("a","b")).collectList().block());
            assertThrows(RuntimeException.class,()->calls.stream(()->reactor.core.publisher.Flux.never()).blockLast());
            assertEquals("one",calls.stream(()->reactor.core.publisher.Flux.concat(
                reactor.core.publisher.Flux.just("one"),reactor.core.publisher.Flux.never())).take(1).blockFirst());
        } finally { calls.stop(); }
    }
}
