package app.cricket.prediction;

import static app.cricket.match.Scoring.*;
import static org.springframework.data.domain.Sort.Direction.ASC;
import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.annotation.PostConstruct;
import java.time.Clock;
import java.time.Instant;
import java.util.*;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

@Service
public class Predictions {
    private static final List<String> BUCKETS = List.of("0-5", "6-10", "11+");

    @Document("predictions")
    public record Prediction(String id, String matchId, long gameId, String userId, int innings,
                             int over, String bucket, String status, Integer points,
                             @JsonIgnore Instant submittedAt, @JsonIgnore String name) {}
    public record Rank(int rank, String userId, String name, int points) {}
    public record Ranking(long gameId, List<Rank> leaderboard) {}
    public static class Locked extends RuntimeException {}

    private final MongoTemplate db;
    private final Clock clock;

    public Predictions(MongoTemplate db, Clock clock) {
        this.db = db;
        this.clock = clock;
    }

    @org.springframework.beans.factory.annotation.Value("${HUB_ONLY:false}")
    private boolean hubOnly;

    @PostConstruct
    void initialize() {
        if (hubOnly) return;
        db.indexOps(Prediction.class).createIndex(new Index().on("userId", ASC).on("matchId", ASC)
            .on("gameId", ASC).on("innings", ASC).on("over", ASC));
        db.indexOps(Prediction.class).createIndex(new Index().on("matchId", ASC).on("gameId", ASC)
            .on("innings", ASC).on("over", ASC).on("userId", ASC).unique());
    }

    public record Pick(long gameId, int innings, int over, String bucket, String status, Integer points, Integer runs) {}

    public List<Pick> history(String user) {
        var recent = db.find(query(where("userId").is(user).and("matchId").is("demo"))
            .with(org.springframework.data.domain.Sort.by("gameId","innings","over").descending())
            .limit(100), Prediction.class);
        var ids = recent.stream().filter(p -> "scored".equals(p.status())).map(Predictions::overId).toList();
        var totals = new HashMap<String,Integer>();
        for (var over : db.find(query(where("_id").in(ids)), Over.class)) totals.put(over.id(), over.runs());
        return recent.stream().map(p -> new Pick(p.gameId(),p.innings(),p.over(),p.bucket(),p.status(),
            p.points(),totals.get(overId(p)))).toList();
    }

    private static String overId(Prediction p) {
        return p.matchId()+":"+p.gameId()+":"+p.innings()+":"+p.over();
    }

    static String canonical(String bucket) {
        String normalized = bucket.replace('–', '-');
        if (!BUCKETS.contains(normalized)) throw new IllegalArgumentException("Invalid bucket");
        return normalized;
    }

    static int points(String bucket, int runs) {
        int actual = runs <= 5 ? 0 : runs <= 10 ? 1 : 2;
        return switch (Math.abs(BUCKETS.indexOf(canonical(bucket)) - actual)) {
            case 0 -> 10;
            case 1 -> 3;
            default -> 0;
        };
    }

    public Prediction insert(State state, String userId, Window requested, String bucket) {
        String normalized = canonical(bucket);
        if (!requested.equals(state.snapshot().nextPrediction())) throw new Locked();
        var user = db.findById(userId, org.bson.Document.class, "users");
        if (user == null) throw new IllegalStateException("Missing account");
        return db.insert(new Prediction(UUID.randomUUID().toString(), state.id(), state.gameId(),
            userId, requested.innings(), requested.over(), normalized, "pending", null,
            clock.instant(), user.getString("name")));
    }

    private Criteria pending(Over over) {
        return where("matchId").is(over.matchId()).and("gameId").is(over.gameId())
            .and("innings").is(over.innings()).and("status").is("pending");
    }

    // Runs in the same transaction as the final delivery, or on startup for legacy pending overs.
    public void settle(Over over, boolean inningsEnded) {
        if (!over.closed()) return;
        for (String bucket : BUCKETS) {
            var eligible = pending(over).and("over").is(over.over()).and("bucket").is(bucket);
            db.updateMulti(query(eligible), new Update().set("status","scored")
                .set("points",points(bucket, over.runs())), Prediction.class);
        }
        if (inningsEnded) {
            db.updateMulti(query(pending(over).and("over").gt(over.over())),
                new Update().set("status","void").set("points",null), Prediction.class);
        }
        db.updateFirst(query(where("_id").is(over.id()).and("settlementStatus").is("pending")),
            new Update().set("settlementStatus","settled"), Over.class);
    }

    public Ranking ranking(long gameId) {
        var scored = where("matchId").is("demo").and("gameId").is(gameId).and("status").is("scored");
        return rank(gameId, db.find(query(scored), Prediction.class));
    }

    static Ranking rank(long gameId, List<Prediction> rows) {
        Map<String,Integer> totals = new HashMap<>();
        Map<String,String> names = new HashMap<>();
        for (Prediction row : rows) {
            if (row.gameId != gameId || !"scored".equals(row.status)) continue;
            totals.merge(row.userId, row.points, Integer::sum);
            names.put(row.userId, row.name);
        }
        var ids = totals.keySet().stream()
            .sorted(Comparator.<String>comparingInt(totals::get).reversed().thenComparing(Comparator.naturalOrder()))
            .toList();
        var ranks = new ArrayList<Rank>();
        for (String id : ids) ranks.add(new Rank(ranks.size()+1, id, names.get(id), totals.get(id)));
        return new Ranking(gameId, ranks);
    }
}
