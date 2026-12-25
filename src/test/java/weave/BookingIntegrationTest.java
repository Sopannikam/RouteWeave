package weave;

import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.annotation.DirtiesContext;
import weave.booking.BookingService;
import weave.Planner.LegRequest;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties={"routeweave.expiry-scan-ms=3600000","routeweave.notifications.enabled=false","spring.flyway.enabled=false","routeweave.documents.enabled=false"})
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_CLASS)
class BookingIntegrationTest {
    // Native PostgreSQL runs without Docker. Apply the actual booking migrations,
    // leaving the vector-dependent policy schema to PolicyIntegrationTest.
    static final EmbeddedPostgres POSTGRES = startDatabase();

    static EmbeddedPostgres startDatabase() {
        try {
            var pg=EmbeddedPostgres.builder().start();
            var migrations=new ResourceDatabasePopulator(
                    new ClassPathResource("db/migration/V1__booking_schema.sql"),
                    new ClassPathResource("db/migration/V3__booking_lifecycle.sql"),
                    new ClassPathResource("db/migration/V4__durable_backend.sql"));
            migrations.execute(pg.getPostgresDatabase());
            return pg;
        } catch (Exception e) { throw new IllegalStateException("Cannot start PostgreSQL booking tests",e); }
    }

    @DynamicPropertySource static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url",() -> POSTGRES.getJdbcUrl("postgres","postgres"));
        properties.add("spring.datasource.username",() -> "postgres");
        properties.add("spring.datasource.password",() -> "");
    }

    @AfterAll static void closeDatabase() throws Exception { POSTGRES.close(); }

    @Autowired BookingService bookings;
    @Autowired JdbcTemplate jdbc;
    @Autowired weave.booking.OutboxWorker outbox;

    private static final List<LegRequest> TRANSFER=List.of(
            new LegRequest("RW101",1,0,1), new LegRequest("RW202",1,0,1));

    @BeforeEach void cleanBookings() {
        String dynamic="select id from booking where owner_email <> 'sample@routeweave.test'";
        jdbc.update("delete from booking_request");
        jdbc.update("delete from booking_outbox");
        jdbc.update("delete from booking_ticket");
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

    @Test void retryAfterConfirmationReturnsCurrentBookingState() {
        var owner = "one@test.invalid";
        var original = bookings.hold(owner, TRANSFER, "checkout");
        bookings.confirm(owner, original.id());

        var retry = bookings.hold(owner, TRANSFER, "checkout");
        assertEquals(original.id(), retry.id());
        assertEquals("CONFIRMED", retry.state());
    }

    @Test void sameKeyCannotReplayAnotherPassengersHold() {
        bookings.hold("one@test.invalid", TRANSFER, "shared-key");
        assertThrows(BookingService.Conflict.class,
                () -> bookings.hold("two@test.invalid", TRANSFER, "shared-key"));
        assertEquals(1, jdbc.queryForObject(
                "select count(*) from booking_request where request_key='shared-key'", Integer.class));
    }

    @Test void holdIdempotencyAndDurableTicketDelivery() {
        var first=bookings.hold("one@test.invalid",TRANSFER,"checkout-1");
        assertEquals(first.id(),bookings.hold("one@test.invalid",TRANSFER,"checkout-1").id());
        assertThrows(BookingService.Conflict.class,()->bookings.hold("one@test.invalid",List.of(TRANSFER.getFirst()),"checkout-1"));
        bookings.confirm("one@test.invalid",first.id());
        bookings.confirm("one@test.invalid",first.id());
        assertEquals(1,jdbc.queryForObject("select count(*) from booking_outbox where booking_id=?",Integer.class,first.id()));
        assertThrows(BookingService.Conflict.class,()->bookings.ticket("one@test.invalid",first.id()));
        assertTrue(outbox.deliverOne());
        assertFalse(outbox.deliverOne());
        assertEquals(first.id(),bookings.ticket("one@test.invalid",first.id()).bookingId());
        assertThrows(NoSuchElementException.class,()->bookings.ticket("other@test.invalid",first.id()));
        assertEquals(1,jdbc.queryForObject("select count(*) from booking_notification where booking_id=?",Integer.class,first.id()));
        assertEquals(1,jdbc.queryForObject("select count(*) from booking_ticket where booking_id=?",Integer.class,first.id()));
    }

    @Test void concurrentRetriesWithSameKeyCreateOneBooking() throws Exception {
        try(var executor=Executors.newVirtualThreadPerTaskExecutor()) {
            var a=executor.submit(()->bookings.hold("one@test.invalid",TRANSFER,"same"));
            var b=executor.submit(()->bookings.hold("one@test.invalid",TRANSFER,"same"));
            assertEquals(a.get(10,TimeUnit.SECONDS).id(),b.get(10,TimeUnit.SECONDS).id());
        }
        assertEquals(1,jdbc.queryForObject("select count(*) from booking_request where request_key='same'",Integer.class));
    }

    @Test void distributedLimiterSharesQuotaAcrossInstances() throws Exception {
        var mapper=new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules();
        var a=new weave.infra.RateLimitFilter(mapper,jdbc);
        var b=new weave.infra.RateLimitFilter(mapper,jdbc);
        for(var f:List.of(a,b)) {
            org.springframework.test.util.ReflectionTestUtils.setField(f,"distributed",true);
            org.springframework.test.util.ReflectionTestUtils.setField(f,"bookingLimit",2L);
        }
        String addr="192.0.2.99";
        jdbc.update("delete from request_rate_window where bucket_key=?","book:"+addr);
        for(int i=0;i<3;i++) {
            var request=new org.springframework.mock.web.MockHttpServletRequest("POST","/api/holds");
            request.setServletPath("/api/holds");request.setRemoteAddr(addr);
            var response=new org.springframework.mock.web.MockHttpServletResponse();
            (i==0?a:b).doFilter(request,response,new org.springframework.mock.web.MockFilterChain());
            assertEquals(i<2?200:429,response.getStatus());
        }
    }

    @Test void confirmationAndExpiryCannotBothWin() throws Exception {
        var booking=bookings.hold("owner@test.invalid",TRANSFER);
        jdbc.update("update booking set expires_at=now()-interval '1 second' where id=?",booking.id());
        try(var executor=Executors.newVirtualThreadPerTaskExecutor()) {
            var confirm=executor.submit(()->{try {bookings.confirm("owner@test.invalid",booking.id());return true;}catch(BookingService.Conflict ex){return false;}});
            var expire=executor.submit(()->bookings.expire(booking.id()));
            assertFalse(confirm.get(10,TimeUnit.SECONDS));
            assertTrue(expire.get(10,TimeUnit.SECONDS));
        }
        assertEquals(0,jdbc.queryForObject("select count(*) from seat_allocation where active and booking_id=?",Integer.class,booking.id()));
        assertEquals(0,jdbc.queryForObject("select count(*) from payment_attempt where booking_id=?",Integer.class,booking.id()));
    }

    @Test void failedOutboxDeliveryRollsBackAndRetries() {
        var b=bookings.hold("one@test.invalid",TRANSFER);
        bookings.confirm("one@test.invalid",b.id());
        // Force the internal effect to fail, then restore the schema before retry.
        jdbc.execute("alter table booking_ticket add constraint test_reject_ticket check (false) not valid");
        try {
            assertTrue(outbox.deliverOne());
            assertEquals(1,jdbc.queryForObject("select attempts from booking_outbox where booking_id=?",Integer.class,b.id()));
            assertEquals(0,jdbc.queryForObject("select count(*) from booking_notification where booking_id=?",Integer.class,b.id()));
            assertEquals(0,jdbc.queryForObject("select count(*) from booking_ticket where booking_id=?",Integer.class,b.id()));
        } finally { jdbc.execute("alter table booking_ticket drop constraint test_reject_ticket"); }
        jdbc.update("update booking_outbox set next_attempt_at=now()-interval '1 second' where booking_id=?",b.id());
        assertTrue(outbox.deliverOne());
        assertEquals(b.id(),bookings.ticket("one@test.invalid",b.id()).bookingId());
        assertFalse(outbox.deliverOne());
    }
}
