package weave.booking;

import java.util.UUID;

public record BookingEvent(UUID id, String owner, String type) {}
