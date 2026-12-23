package com.example.reservation_system;

import java.time.Instant;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
class ReservationController {
    private final BookingService bookings;

    ReservationController(BookingService bookings) {
        this.bookings = bookings;
    }

    @PostMapping("/resources")
    @ResponseStatus(HttpStatus.CREATED)
    Resource add(@RequestBody ResourceInput body) {
        return bookings.add(body);
    }

    @GetMapping("/resources")
    List<Resource> resources(@RequestParam(required = false) Instant from,
                             @RequestParam(required = false) Instant to) {
        return bookings.resources(from, to);
    }

    @GetMapping("/resources/{id}/availability")
    List<Slot> availability(@PathVariable long id, @RequestParam Instant from,
                            @RequestParam Instant to) {
        return bookings.freeSlots(id, from, to);
    }

    @GetMapping("/reservations")
    List<Reservation> list(@RequestParam(required = false) Long resourceId) {
        return bookings.list(resourceId);
    }

    @PostMapping("/reservations")
    @ResponseStatus(HttpStatus.CREATED)
    Reservation reserve(@RequestBody BookingInput body) {
        return bookings.reserve(body);
    }

    @DeleteMapping("/reservations/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void cancel(@PathVariable long id) {
        bookings.cancel(id);
    }
}

enum Kind { ROOM, EQUIPMENT }
record ResourceInput(String name, Kind kind) {}
record Resource(long id, String name, Kind kind) {}
record BookingInput(long resourceId, String owner, Instant from, Instant to) {}
record Reservation(long id, long resourceId, String owner, Instant from, Instant to) {}
record Slot(Instant from, Instant to) {}
