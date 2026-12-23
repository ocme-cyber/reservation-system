package com.example.reservation_system;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import static org.springframework.http.HttpStatus.*;

@Service
class BookingService {
    private final JdbcTemplate db;
    private static final RowMapper<Resource> RESOURCE = (rs, i) ->
            new Resource(rs.getLong("id"), rs.getString("name"), Kind.valueOf(rs.getString("kind")));
    private static final RowMapper<Reservation> RESERVATION = (rs, i) ->
            new Reservation(rs.getLong("id"), rs.getLong("resource_id"), rs.getString("owner_name"),
                    rs.getTimestamp("starts_at").toInstant(), rs.getTimestamp("ends_at").toInstant());

    BookingService(JdbcTemplate db) {
        this.db = db;
    }

    Resource add(ResourceInput body) {
        if (body.kind() == null) throw new ResponseStatusException(BAD_REQUEST, "Specify ROOM or EQUIPMENT");
        return db.queryForObject("INSERT INTO resources(name,kind) VALUES (?,?) RETURNING *",
                RESOURCE, ApiErrors.required(body.name(), 100), body.kind().name());
    }

    static void checkWindow(Instant from, Instant to) {
        if (from == null || to == null || !from.isBefore(to)
                || from.getNano() % 1000 != 0 || to.getNano() % 1000 != 0
                || from.isBefore(Instant.EPOCH) || to.isAfter(Instant.parse("9999-12-31T23:59:59Z")))
            throw new ResponseStatusException(BAD_REQUEST, "Use from < to with microsecond precision or coarser");
    }

    List<Resource> resources(Instant from, Instant to) {
        if (from == null && to == null) return db.query("SELECT * FROM resources ORDER BY id", RESOURCE);
        checkWindow(from, to);
        return db.query("""
                SELECT * FROM resources r WHERE NOT EXISTS (
                  SELECT 1 FROM reservations b WHERE b.resource_id = r.id AND b.cancelled_at IS NULL
                  AND b.starts_at < ? AND b.ends_at > ?
                ) ORDER BY id
                """, RESOURCE, Timestamp.from(to), Timestamp.from(from));
    }

    List<Reservation> list(Long resourceId) {
        String query = "SELECT * FROM reservations WHERE cancelled_at IS NULL ";
        if (resourceId == null) return db.query(query + "ORDER BY starts_at, id", RESERVATION);
        return db.query(query + "AND resource_id=? ORDER BY starts_at", RESERVATION, resourceId);
    }

    List<Slot> freeSlots(long id, Instant from, Instant to) {
        checkWindow(from, to);
        if (!db.queryForObject("SELECT EXISTS(SELECT 1 FROM resources WHERE id=?)", Boolean.class, id))
            throw new ResponseStatusException(NOT_FOUND, "Unknown resource");
        List<Slot> busy = db.query("""
                SELECT starts_at, ends_at FROM reservations WHERE resource_id=?
                AND cancelled_at IS NULL AND starts_at < ? AND ends_at > ? ORDER BY starts_at
                """, (r, i) -> new Slot(r.getTimestamp(1).toInstant(), r.getTimestamp(2).toInstant()),
                id, Timestamp.from(to), Timestamp.from(from));
        return gaps(from, to, busy);
    }

    static List<Slot> gaps(Instant from, Instant to, List<Slot> sortedBusy) {
        List<Slot> result = new ArrayList<>();
        Instant cursor = from;
        for (Slot slot : sortedBusy) {
            if (cursor.isBefore(slot.from())) result.add(new Slot(cursor, slot.from()));
            if (cursor.isBefore(slot.to())) cursor = slot.to();
        }
        if (cursor.isBefore(to)) result.add(new Slot(cursor, to));
        return result;
    }

    @Transactional
    public Reservation reserve(BookingInput input) {
        checkWindow(input.from(), input.to());
        String owner = ApiErrors.required(input.owner(), 100);
        long id = input.resourceId();
        // Lock the parent even when there are no bookings yet. Under READ COMMITTED
        // the following statement sees any earlier writer's committed reservation.
        if (db.queryForList("SELECT id FROM resources WHERE id=? FOR UPDATE", Long.class, id).isEmpty())
            throw new ResponseStatusException(NOT_FOUND, "Unknown resource");
        Timestamp from = Timestamp.from(input.from());
        Timestamp to = Timestamp.from(input.to());
        boolean taken = db.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM reservations WHERE resource_id=?
                    AND cancelled_at IS NULL AND starts_at < ? AND ends_at > ?)
                """, Boolean.class, id, to, from);
        if (taken) throw new ResponseStatusException(CONFLICT, "Resource is already booked");
        return db.queryForObject("""
                INSERT INTO reservations(resource_id, owner_name, starts_at, ends_at)
                VALUES (?,?,?,?) RETURNING *
                """, RESERVATION, id, owner, from, to);
    }

    void cancel(long id) {
        if (db.update("UPDATE reservations SET cancelled_at=coalesce(cancelled_at,now()) WHERE id=?", id) == 0)
            throw new ResponseStatusException(NOT_FOUND, "Unknown reservation");
    }
}
