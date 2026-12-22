package app.cricket.match;

import static app.cricket.match.Scoring.*;
import static org.springframework.data.domain.Sort.Direction.ASC;
import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

import app.cricket.realtime.BallQueue;
import app.cricket.prediction.Predictions;
import app.cricket.prediction.Predictions.Prediction;
import app.cricket.prediction.Predictions.Ranking;
import jakarta.annotation.PostConstruct;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.MongoTransactionManager;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class MatchEngine {
    private final MongoTemplate db;
    private final TransactionTemplate transaction;
    private final Clock clock;

    private final BallQueue events;
    private final Predictions predictions;

    MatchEngine(MongoTemplate db, Clock clock, BallQueue events, Predictions predictions) {
        this.predictions = predictions;
        this.events = events;
        this.db = db;
        this.clock = clock;
        this.transaction = new TransactionTemplate(new MongoTransactionManager(db.getMongoDatabaseFactory()));
    }

    private static Index overIndex() {
        return new Index().on("matchId", ASC).on("gameId", ASC).on("innings", ASC).on("over", ASC);
    }

    @org.springframework.beans.factory.annotation.Value("${HUB_ONLY:false}")
    private boolean hubOnly;

    @PostConstruct
    void initialize() {
        if (hubOnly) return;
        // MongoDB already enforces uniqueness of State.id through _id.
        db.indexOps(Ball.class).createIndex(new Index().on("matchId", ASC).on("seq", ASC).unique());
        db.indexOps(Ball.class).createIndex(overIndex());
        db.indexOps(Over.class).createIndex(overIndex().unique());
        if (db.findById("demo", State.class) == null) db.insert(demo());
        State state = current();
        for (Over over : db.find(query(where("closed").is(true).and("settlementStatus").is("pending")), Over.class)) {
            boolean ended = state.gameId() != over.gameId() || state.innings() != over.innings();
            boolean last = ended && !db.exists(query(where("matchId").is(over.matchId())
                .and("gameId").is(over.gameId()).and("innings").is(over.innings())
                .and("over").gt(over.over())), Over.class);
            transaction.executeWithoutResult(status -> predictions.settle(over, last));
        }
    }

    // Mongo acknowledges the single-document insert before the delivery writer can enter.
    public synchronized Prediction predict(String userId, Window window, String bucket) {
        return predictions.insert(current(), userId, window, bucket);
    }

    public Ranking ranking() {
        return predictions.ranking(current().gameId());
    }

    public java.util.List<app.cricket.ai.InningsSummaries.Summary> recentSummaries(long through) {
        return db.find(query(where("lastSeq").lte(through).and("summary").ne(null))
            .with(Sort.by(Sort.Direction.DESC,"lastSeq")).limit(2),app.cricket.ai.InningsSummaries.Job.class)
            .stream().map(app.cricket.ai.InningsSummaries.Job::summary).toList();
    }

    public State current() {
        return Objects.requireNonNull(db.findById("demo", State.class), "Missing demo match");
    }

    public List<Ball> history(long since, long through) {
        return db.find(query(where("matchId").is("demo").and("seq").gt(since).lte(through))
            .with(Sort.by(ASC, "seq")), Ball.class);
    }

    // One writer for the single demo match. Keep the lock through commit.
    public synchronized Delivery advance(Outcome outcome) {
        Delivery committed = transaction.execute(status -> {
            State previous = current();
            Delivery delivery = apply(previous, outcome, clock.instant().truncatedTo(ChronoUnit.MILLIS));
            db.insert(delivery.ball());
            if (previous.innings()!=delivery.state().innings())
                db.insert(app.cricket.ai.InningsSummaries.Job.pending(delivery.ball(),previous.batting().name()));
            db.save(delivery.over());
            db.save(delivery.state());
            predictions.settle(delivery.over(), previous.innings() != delivery.state().innings());
            return delivery;
        });
        events.publish(committed.ball());
        return committed;
    }
}
