package app.cricket.ai;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;

// One API writer owns all outbound requests. Hubs never call the provider.
@Component
final class ProviderBudget {
    record Call(long time, boolean summary) {}
    record Usage(String id, List<Call> calls) {}
    private final MongoTemplate db;
    private final Clock clock;
    private final int rpm, daily, summaries;

    ProviderBudget(MongoTemplate db, Clock clock, @Value("${LLM_RPM:4}") int rpm,
                   @Value("${LLM_DAILY_LIMIT:20}") int daily,
                   @Value("${SUMMARY_DAILY_LIMIT:4}") int summaries) {
        this.db=db;
        this.clock=clock;
        this.rpm=rpm;
        this.daily=daily;
        this.summaries=summaries;
    }

    // Count attempts including failures. Rolling windows survive restarts.
    synchronized void reserve(boolean summary) {
        long now=clock.millis();
        Usage usage=db.findById("shared",Usage.class,"providerUsage");
        var calls=usage==null ? new ArrayList<Call>() : new ArrayList<>(usage.calls());
        calls.removeIf(c -> c.time()<=now-86_400_000L);
        check(calls,daily,86_400_000L,now);
        if (summary) check(calls.stream().filter(Call::summary).toList(),summaries,86_400_000L,now);
        check(calls.stream().filter(c -> c.time()>now-60_000L).toList(),rpm,60_000L,now);
        calls.add(new Call(now,summary));
        db.save(new Usage("shared",calls),"providerUsage");
    }

    private static void check(List<Call> calls,int limit,long window,long now) {
        if (limit<=0) throw new Provider.QuotaExceeded(window/1000);
        if (calls.size()>=limit)
            throw new Provider.QuotaExceeded((calls.get(calls.size()-limit).time()+window-now+999)/1000);
    }
}
