package weave;

import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;

class PlannerTest {
    static void check(boolean ok) { if (!ok) throw new AssertionError(); }

    @Test void transferAndReuse() {
        var p = Planner.demo();
        var route = p.search("Sambhajinagar","Pune").getFirst();
        check(route.size()==2 && route.getLast().bus().equals("RW202"));
        check(!route.getFirst().conflicts(new Planner.Leg("RW101",1,1,2,"A","B",null,null)));
        var b = p.hold(route);
        check(p.confirm(b.id()).confirmed());
        check(p.search("Sambhajinagar","Pune").getFirst().getFirst().seat()==2);
        check(p.search("Pune","Sambhajinagar").isEmpty());
    }

    @Test void expiry() {
        var clock = new Clock() {
            Instant now = Instant.EPOCH;
            public Instant instant(){return now;}
            public ZoneId getZone(){return ZoneOffset.UTC;}
            public Clock withZone(ZoneId zone){return Clock.fixed(now,zone);}
        };
        var p = new Planner(clock,List.of(new Planner.Trip("X",List.of("A","B"),
            List.of(LocalTime.NOON,LocalTime.of(13,0)),1)));
        var b = p.hold(p.search("A","B").getFirst());
        check(p.search("A","B").isEmpty());
        clock.now = clock.now.plusSeconds(300);
        try { p.confirm(b.id()); throw new AssertionError(); }
        catch (IllegalStateException expected) { check(p.search("A","B").size()==1); }
    }

    @Test void competingRequests() throws Exception {
        var p = Planner.demo();
        var route = p.search("Sambhajinagar","Pune").getFirst();
        var start = new CyclicBarrier(2);
        Callable<Integer> attempt = () -> {
            start.await();
            try { p.hold(route); return 1; }
            catch (IllegalStateException expected) { return 0; }
        };
        try (var pool = Executors.newFixedThreadPool(2)) {
            var a = pool.submit(attempt);
            var b = pool.submit(attempt);
            check(a.get()+b.get()==1);
        }
    }
}
