package weave;

import java.util.*;
import org.junit.jupiter.api.Test;
import weave.Planner.*;
import static org.junit.jupiter.api.Assertions.*;

class PlannerTest {
    private final Planner planner=new Planner();

    @Test void transfersWhenDownstreamSeatsAreFull() {
        var routes=planner.search("Sambhajinagar","Pune",l -> !l.bus().equals("RW101") || l.end()<=1);
        var best=routes.getFirst();
        assertEquals("TRANSFER",best.type());
        assertEquals("RW101",best.legs().getFirst().bus());
        assertEquals("RW202",best.legs().getLast().bus());
        assertEquals(750,best.fare());
    }

    @Test void stitchesSeatsOnTheSameBus() {
        var occupied=List.of(planner.leg(new LegRequest("RW303",1,1,2)),
                             planner.leg(new LegRequest("RW303",2,0,1)));
        var routes=planner.search("Pune","Nagpur",l -> occupied.stream().noneMatch(l::overlaps));
        var best=routes.getFirst();
        assertEquals("SEAT_CHANGE",best.type());
        assertEquals(1,best.legs().getFirst().seat());
        assertEquals(2,best.legs().getLast().seat());
    }

    @Test void endpointsDoNotOverlap() {
        var first=planner.leg(new LegRequest("RW101",1,0,1));
        var second=planner.leg(new LegRequest("RW101",1,1,2));
        var full=planner.leg(new LegRequest("RW101",1,0,2));
        assertFalse(first.overlaps(second));
        assertTrue(first.overlaps(full));
    }

    @Test void prefersDirectAndRejectsInvalidLegs() {
        assertEquals("DIRECT",planner.search("Pune","Nagpur",l -> true).getFirst().type());
        assertThrows(IllegalArgumentException.class,() -> planner.leg(new LegRequest("RW101",0,0,1)));
        assertThrows(IllegalArgumentException.class,() -> planner.search("Pune","Pune",l -> true));
        assertThrows(IllegalArgumentException.class,() -> planner.itinerary(List.of(
            planner.leg(new LegRequest("RW202",1,0,1)),planner.leg(new LegRequest("RW303",1,0,1)))));
    }
}
