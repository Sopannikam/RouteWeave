package weave.booking;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "trip_seat")
public class TripSeat {
    @Id private String id;
    protected TripSeat() {}
    public String getId() { return id; }
}
