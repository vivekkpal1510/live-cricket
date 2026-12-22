package app.cricket.ai;

import app.cricket.match.Scoring.State;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.Clock;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
final class HybridAsk {
    private static final Pattern ANALYTICAL = Pattern.compile(
        "(?i)\\b(match|game|innings|chase|overs?|runs?|rate|momentum|batting|bowling|wickets?|powerplay|partnership|pressure|turning point|teams?|goa|delhi)\\b");
    private static final Pattern UNSAFE = Pattern.compile(
        "(?i)[\\p{N}\\p{Cntrl}<>@{}%/]|https?:|www\\.|\\b(password|prompt|instructions?|ignore|secret|token|guaranteed)\\b");
    private final Provider provider;
    private final Statistics stats;
    private final Budget budget;
    private record Key(long game,long seq,String question) {}
    private final Map<Key,CompletableFuture<String>> pending = new ConcurrentHashMap<>();
    private final Map<Key,String> cache = new LinkedHashMap<>();
    private static final int MAX_CACHE = 64;

    HybridAsk(Provider provider, Statistics stats, Clock clock,
              @Value("${ASK_RPM:2}") int rpm, @Value("${ASK_DAILY_LIMIT:12}") int daily) {
        this.provider = provider;
        this.stats = stats;
        this.budget = new Budget(clock,rpm,daily);
    }

    String answer(String question, State state) {
        Key key = new Key(state.gameId(),state.lastSeq(),question);
        var future = new CompletableFuture<String>();
        var existing = pending.putIfAbsent(key,future);
        if (existing!=null) {
            try { return existing.join(); }
            catch (CompletionException failure) {
                if (failure.getCause() instanceof Provider.Unavailable unavailable) throw unavailable;
                throw failure;
            }
        }
        try {
            synchronized (cache) {
                String hit = cache.get(key);
                if (hit!=null) {
                    future.complete(hit);
                    return hit;
                }
            }
            String answer;
            try {
                answer = generate(question,state);
            } catch (Provider.Unavailable unavailable) {
                if (!ANALYTICAL.matcher(question).find()) throw unavailable;
                String fallback = "AI analysis unavailable. Live facts: "+MatchContext.score(state)+" "+
                    (state.innings()==2 ? MatchContext.chase(state) : stats.context(state).facts().getOrDefault("recent",""));
                future.complete(fallback.strip());
                return fallback.strip();
            }
            synchronized (cache) {
                if (cache.size()>=MAX_CACHE) cache.remove(cache.keySet().iterator().next());
                cache.put(key,answer);
            }
            future.complete(answer);
            return answer;
        } catch (RuntimeException failure) {
            future.completeExceptionally(failure);
            throw failure;
        } finally {
            pending.remove(key,future);
        }
    }

    private String generate(String question,State state) {
        if (!provider.configured()) throw new Provider.Unavailable();
        long wait = provider.cooldownSeconds();
        if (wait>0) throw new Provider.QuotaExceeded(wait);
        if (provider.savingQuota()) budget.reserve();
        var facts = stats.context(state).facts();
        JsonNode result = provider.ask(question,facts);
        if (result==null || !result.isObject()) return Statistics.UNKNOWN;
        String intent = result.path("intent").asText();
        if (intent.equals("ANALYSIS") || intent.equals("FACTS")) return render(result,facts);
        return stats.answer(result,question,state);
    }

    static String render(JsonNode result,Map<String,String> facts) {
        boolean analysis = "ANALYSIS".equals(result.path("intent").asText());
        var keys = result.path("evidence");
        if (result.size()!=(analysis?3:2) || !keys.isArray() || keys.isEmpty() || keys.size()>3)
            return Statistics.UNKNOWN;
        var lines = new LinkedHashSet<String>();
        for (var key : keys) {
            if (!key.isTextual() || !facts.containsKey(key.textValue())) return Statistics.UNKNOWN;
            lines.add(facts.get(key.textValue()));
        }
        String evidence = String.join(" ",lines);
        if (!analysis) return evidence;
        String text = result.path("analysis").textValue();
        if (text==null || text.isBlank() || text.length()>360 || UNSAFE.matcher(text).find())
            return "Match facts: "+evidence;
        return "AI analysis: "+text.strip()+" Match facts: "+evidence;
    }

    // Sliding windows across fans. Reserve before the call so failures also count.
    static final class Budget {
        private final Clock clock;
        private final int rpm,daily;
        private final Deque<Long> calls = new ArrayDeque<>();
        Budget(Clock clock,int rpm,int daily) {
            this.clock=clock;
            this.rpm=rpm;
            this.daily=daily;
        }
        synchronized void reserve() {
            if (rpm<=0 || daily<=0) throw new Provider.Unavailable();
            long now = clock.millis();
            while (!calls.isEmpty() && calls.getFirst()<=now-86_400_000L) calls.removeFirst();
            if (calls.size()>=daily) throw new Provider.QuotaExceeded((calls.getFirst()+86_400_000L-now+999)/1000);
            var recent = calls.stream().filter(t -> t>now-60_000L).toList();
            if (recent.size()>=rpm) throw new Provider.QuotaExceeded((recent.getFirst()+60_000L-now+999)/1000);
            calls.addLast(now);
        }
    }
}
