package support;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

/**
 * A clock whose time is moved forward by the tests, to check the cache expiry without waiting.
 *
 * @author Saqlain Tahir
 */
public class MutableClock extends Clock {

    private Instant now;

    /**
     * Creates the clock.
     *
     * @param start the initial time
     * @author Saqlain Tahir
     */
    public MutableClock(Instant start) {
        this.now = start;
    }

    /**
     * Moves the time forward.
     *
     * @param duration how much to move
     * @author Saqlain Tahir
     */
    public void advance(Duration duration) {
        now = now.plus(duration);
    }

    /**
     * Returns UTC.
     *
     * @return UTC
     * @author Saqlain Tahir
     */
    @Override
    public ZoneId getZone() {
        return ZoneOffset.UTC;
    }

    /**
     * Not used by the application.
     *
     * @param zone ignored
     * @return this clock
     * @author Saqlain Tahir
     */
    @Override
    public Clock withZone(ZoneId zone) {
        return this;
    }

    /**
     * Returns the current test time.
     *
     * @return the current test time
     * @author Saqlain Tahir
     */
    @Override
    public Instant instant() {
        return now;
    }
}
