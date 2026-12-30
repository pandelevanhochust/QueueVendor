package com.favorifoto.queue.service;

import com.favorifoto.queue.entity.Room;

/**
 * Single source of truth for how long a Session block lasts.
 *
 * <p>A flexible Room shoots 7-10 minutes: one shoot reserves the upper end, and several back-to-back shoots
 * reserve the summed minimum rounded UP to 5 minutes (2 -> 15, 3 -> 25, 5 -> 35). A fixed Room uses its own
 * minutes per shoot, with the same rounding once there is more than one shoot.
 *
 * <p>To change the minimum, change only {@link #MIN_SHOOT_MINUTES}; everything else is derived from it.
 */
public final class SessionDurationPolicy {
    public static final int MIN_SHOOT_MINUTES = 7;
    private static final int ROUND_TO_MINUTES = 5;

    /** Upper end of a single flexible shoot (10 while the minimum is 7). */
    public static final int MAX_SHOOT_MINUTES = roundUp(MIN_SHOOT_MINUTES);

    public static final int MAX_SHOOTS = 12;
    public static final int MIN_SESSION_MINUTES = 5;
    public static final int MAX_ROOM_MINUTES = 120;
    public static final int MAX_SESSION_MINUTES = 480;

    private SessionDurationPolicy() {}

    /** Per-shoot minutes that get summed when a block covers several shoots. */
    public static int perShoot(Room room) {
        return room.isFixedDuration() ? room.getDefaultDurationMinutes() : MIN_SHOOT_MINUTES;
    }

    /** Minutes reserved for a single shoot. */
    public static int single(Room room) {
        return room.isFixedDuration() ? room.getDefaultDurationMinutes() : MAX_SHOOT_MINUTES;
    }

    public static int minutesFor(Room room, int shoots) {
        return shoots <= 1 ? single(room) : roundUp(perShoot(room) * shoots);
    }

    private static int roundUp(int minutes) {
        return (minutes + ROUND_TO_MINUTES - 1) / ROUND_TO_MINUTES * ROUND_TO_MINUTES;
    }
}
