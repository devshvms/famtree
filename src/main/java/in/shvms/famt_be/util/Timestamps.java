package in.shvms.famt_be.util;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;

/** Entities store the server's local time; clients need to know which zone that was. */
public final class Timestamps {

    private Timestamps() {}

    public static OffsetDateTime withOffset(LocalDateTime serverTime) {
        return serverTime == null ? null : serverTime.atZone(ZoneId.systemDefault()).toOffsetDateTime();
    }
}
