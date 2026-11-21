package dev.aforo.application;

import dev.aforo.application.model.BookingEntity;
import dev.aforo.application.model.UserEntity;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * RN-13 attendee CSV: RFC 4180 (CRLF, quoted when needed), header
 * {@code bookingId,displayName,email,seats,status,createdAt,checkedInAt}; a cell starting with
 * {@code = + - @ TAB CR} gets a leading single quote (CSV injection).
 */
public final class AttendeeCsv {

    /** Header row. */
    public static final String HEADER = "bookingId,displayName,email,seats,status,createdAt,checkedInAt";

    private AttendeeCsv() {
    }

    /**
     * A rendered export.
     *
     * @param filename file name for {@code Content-Disposition}
     * @param content  CSV text
     */
    public record Document(String filename, String content) {
    }

    /**
     * @param eventId  event
     * @param bookings attendees in order
     * @param users    their users by id
     * @return the document
     */
    public static Document render(UUID eventId, List<BookingEntity> bookings, Map<UUID, UserEntity> users) {
        StringBuilder csv = new StringBuilder(HEADER).append("\r\n");
        for (BookingEntity b : bookings) {
            UserEntity user = users.get(b.getUserId());
            csv.append(String.join(",",
                    cell(b.getId().toString()),
                    cell(user == null ? "" : user.getDisplayName()),
                    cell(user == null ? "" : user.getEmail()),
                    cell(Integer.toString(b.getSeats())),
                    cell(b.getStatus().wire()),
                    cell(Wire.time(b.getCreatedAt())),
                    cell(b.getCheckedInAt() == null ? "" : Wire.time(b.getCheckedInAt()))))
                    .append("\r\n");
        }
        return new Document("attendees-" + eventId + ".csv", csv.toString());
    }

    /**
     * @param value raw value
     * @return the defused and RFC 4180 escaped cell
     */
    static String cell(String value) {
        String text = value;
        if (!text.isEmpty() && "=+-@\t\r".indexOf(text.charAt(0)) >= 0) {
            text = "'" + text;
        }
        if (text.contains(",") || text.contains("\"") || text.contains("\r") || text.contains("\n")) {
            return "\"" + text.replace("\"", "\"\"") + "\"";
        }
        return text;
    }
}
