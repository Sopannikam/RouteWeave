package weave.booking;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface TripSeatRepository extends JpaRepository<TripSeat, String> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from TripSeat s where s.id = :id")
    Optional<TripSeat> lock(@Param("id") String id);
}
