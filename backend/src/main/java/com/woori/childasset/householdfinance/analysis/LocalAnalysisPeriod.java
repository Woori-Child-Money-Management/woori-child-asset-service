package com.woori.childasset.householdfinance.analysis;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import java.time.*;
import java.util.function.Supplier;

/** Request-scoped historical clock for the fixed local Mock MyData fixture; never changes the service clock. */
@Component
@Profile("local")
public class LocalAnalysisPeriod {
    private final ThreadLocal<Instant> requested = new ThreadLocal<>();
    public <T> T at(Instant instant, Supplier<T> action) {
        if (requested.get()!=null) throw new IllegalStateException("Nested analysis period");
        requested.set(instant);try{return action.get();}finally{requested.remove();}
    }
    public Clock clock(Clock fallback) {
        return new Clock() {
            public ZoneId getZone(){return fallback.getZone();}
            public Clock withZone(ZoneId zone){return LocalAnalysisPeriod.this.clock(fallback.withZone(zone));}
            public Instant instant(){var instant=requested.get();return instant==null?fallback.instant():instant;}
        };
    }
}
