package weave;

import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.utility.DockerImageName;
import weave.booking.BookingService;
import weave.Planner.LegRequest;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties={"routeweave.expiry-scan-ms=3600000","routeweave.notifications.enabled=false"})
@Testcontainers(disabledWithoutDocker=true)
class BookingIntegrationTest {
    @Container static final PostgreSQLContainer<?> POSTGRES=new PostgreSQLContainer<>(
        DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));

    @DynamicPropertySource static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url",POSTGRES::getJdbcUrl);
        properties.add("spring.datasource.username",POSTGRES::getUsername);
        properties.add("spring.datasource.password",POSTGRES::getPassword);
    }

    @Autowired BookingService bookings;
    @Autowired JdbcTemplate jdbc;

    private static final List<LegRequest> TRANSFER=List.of(
            new LegRequest("RW101",1,0,1), new LegRequest("RW202",1,0,1));

    @BeforeEach void cleanBookings() {
        String dynamic="select id from booking where owner_email <> 'sample@routeweave.test'";
        jdbc.update("delete from booking_notification where booking_id in ("+dynamic+")");
        jdbc.update("delete from payment_attempt where booking_id in ("+dynamic+")");
        jdbc.update("delete from seat_allocation where booking_id in ("+dynamic+")");
        jdbc.update("delete from booking_leg where booking_id in ("+dynamic+")");
        jdbc.update("delete from booking where owner_email <> 'sample@routeweave.test'");
    }

    @Test void competingTransactionsHaveExactlyOneWinner() throws Exception {
        int n=100;
        CountDownLatch ready=new CountDownLatch(n),go=new CountDownLatch(1);
        try (var executor=Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<Boolean>> results=new ArrayList<>();
            for(int i=0;i<n;i++) {
                final String owner="passenger"+i+"@test.invalid";
                results.add(executor.submit(() -> {
                    ready.countDown();go.await();
                    try { bookings.hold(owner,TRANSFER);return true; }
                    catch(BookingService.Conflict expected) {return false;}
                }));
            }
            assertTrue(ready.await(10,TimeUnit.SECONDS));
            go.countDown();
            int successes=0;
            for(var result:results) if(result.get(30,TimeUnit.SECONDS)) successes++;
            assertEquals(1,successes);
            assertEquals(2,jdbc.queryForObject("""
                select count(*) from seat_allocation a join booking b on b.id=a.booking_id
                where b.state='HELD' and a.active
                """,Integer.class));
        }
    }

    @Test void expiredHoldReleasesBothLegsAndCannotConfirm() {
        var expired=bookings.hold("one@test.invalid",TRANSFER);
        jdbc.update("update booking set expires_at=now()-interval '1 second' where id=?",expired.id());
        assertEquals("EXPIRED",bookings.get("one@test.invalid",expired.id()).state());
        assertTrue(bookings.expire(expired.id()));
        assertFalse(bookings.expire(expired.id()));
        assertEquals("EXPIRED",jdbc.queryForObject("select state from booking where id=?",String.class,expired.id()));
        assertEquals(0,jdbc.queryForObject("select count(*) from seat_allocation where active and booking_id=?",Integer.class,expired.id()));
        assertThrows(BookingService.Conflict.class,() -> bookings.confirm("one@test.invalid",expired.id()));
        var replacement=bookings.hold("two@test.invalid",TRANSFER);
        assertEquals("CONFIRMED",bookings.confirm("two@test.invalid",replacement.id()).state());
        assertEquals("CONFIRMED",bookings.confirm("two@test.invalid",replacement.id()).state());
        assertEquals(1,jdbc.queryForObject("select count(*) from payment_attempt where booking_id=?",Integer.class,replacement.id()));
        assertThrows(NoSuchElementException.class,() -> bookings.get("one@test.invalid",replacement.id()));
    }

    @Test void unavailableSecondLegDoesNotReserveFirstLeg() {
        bookings.hold("one@test.invalid",List.of(TRANSFER.getLast()));
        assertThrows(BookingService.Conflict.class,() -> bookings.hold("two@test.invalid",TRANSFER));
        var single=bookings.hold("three@test.invalid",List.of(TRANSFER.getFirst()));
        assertEquals("HELD",single.state());
    }
}
