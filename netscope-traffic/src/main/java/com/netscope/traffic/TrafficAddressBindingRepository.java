package com.netscope.traffic;

import java.time.Instant;
import java.util.List;

/** Persistence boundary for time-bounded device address bindings. */
public interface TrafficAddressBindingRepository {
    /** Closes every currently open binding at {@code at}, preserving the closed history. */
    void closeAllOpenBindings(Instant at);

    void saveBinding(TrafficAddressBinding binding);

    /** Bindings whose validity covers the closed interval {@code [fromInclusive, toInclusive]}. */
    List<TrafficAddressBinding> findBindingsCovering(Instant fromInclusive, Instant toInclusive);

    List<TrafficAddressBinding> findBindings();
}
