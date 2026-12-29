package nzbcast.server

import com.github.benmanes.caffeine.cache.Ticker
import java.time.Duration
import java.time.Instant

/** Adapts an [Instant] clock to a zero-based Caffeine [Ticker] without nanosecond overflow. */
internal fun instantTicker(clock: () -> Instant): Ticker {
    val origin = clock()
    return Ticker { Duration.between(origin, clock()).toNanos() }
}

/** Adapts a millisecond clock to a zero-based Caffeine [Ticker] without nanosecond overflow. */
internal fun millisTicker(clock: () -> Long): Ticker {
    val origin = clock()
    return Ticker { (clock() - origin) * 1_000_000L }
}
