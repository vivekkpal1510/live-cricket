package app.cricket.ai;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

import app.cricket.match.Scoring.Ball;
import app.cricket.realtime.BallQueue;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.data.mongodb.core.query.*;
import org.springframework.stereotype.Service;

@Service
@org.springframework.context.annotation.Profile("!hub")
class Commentary {
    private static final org.slf4j.Logger log = LoggerFactory.getLogger(Commentary.class);
    private final MongoTemplate db;
    private final Provider provider;
    private final BallQueue queue;
    private final ScheduledExecutorService workers = Executors.newScheduledThreadPool(4);
    private final Set<Long> active = ConcurrentHashMap.newKeySet();
    private final AtomicLong requests = new AtomicLong();
    private final AtomicLong failures = new AtomicLong();

    Commentary(MongoTemplate db, Provider provider, BallQueue queue) {
        this.db = db;
        this.provider = provider;
        this.queue = queue;
    }

    private volatile List<String> bank;
    private long nextRefresh;

    // Reserve the refresh before calling the model, including across container restarts.
    private void refresh() {
        long now=System.currentTimeMillis();
        if (now<nextRefresh) return;
        try {
            var cached=db.findById("v1",CommentaryBank.Batch.class,"commentaryBank");
            if (cached!=null) {
                if (!cached.lines().isEmpty()) bank=CommentaryBank.validate(cached.lines());
                nextRefresh=cached.nextAttempt();
                if (now<nextRefresh) return;
            }
            if (provider.cooldownSeconds()>0) return;
            long next=now+86_400_000L;
            db.save(new CommentaryBank.Batch("v1",next,bank==null ? List.of() : bank),"commentaryBank");
            nextRefresh=next;
            var lines=provider.commentaryBatch();
            db.save(new CommentaryBank.Batch("v1",next,lines),"commentaryBank");
            bank=lines;
            log.info("Validated commentary batch ready");
        } catch (RuntimeException failure) {
            log.warn("Commentary refresh unavailable, retaining last validated batch or scorecard");
        }
    }

    @PostConstruct void start() {
        if (provider.savingQuota() && provider.configured())
            workers.scheduleWithFixedDelay(this::refresh,0,30,TimeUnit.SECONDS);
        db.indexOps(Ball.class).createIndex(new Index().on("commentaryStatus",Sort.Direction.ASC)
            .on("seq",Sort.Direction.ASC));
        if (provider.savingQuota() || provider.configured()) {
            for (int i=0;i<4;i++) workers.scheduleWithFixedDelay(this::process,0,250,TimeUnit.MILLISECONDS);
        }
        workers.scheduleWithFixedDelay(() -> {
            try {
                log.info("Commentary pending={} jobs/min={} failures/min={}",
                    db.count(query(pending()),Ball.class), requests.getAndSet(0), failures.getAndSet(0));
            } catch (RuntimeException error) { log.warn("Cannot read commentary backlog"); }
        },1,1,TimeUnit.MINUTES);
    }

    private Criteria pending() { return where("commentaryStatus").is("pending"); }

    // The single backend reserves only running jobs. Mongo holds the backlog across restarts.
    private void process() {
        try {
            boolean local = provider.savingQuota();
            if (!local && provider.cooldownSeconds()>0) return;
            var due = local ? pending() : pending().orOperator(where("retryAt").exists(false),where("retryAt").lte(Instant.now()));
            for (Ball b : db.find(query(due).with(Sort.by("seq")).limit(4),Ball.class)) {
                if (!active.add(b.seq())) continue;
                try {
                    Query job = query(pending().and("matchId").is(b.matchId()).and("seq").is(b.seq()));
                    var row = db.findOne(job,org.bson.Document.class,"balls");
                    if (row == null || (!local && row.getDate("retryAt") != null &&
                            row.getDate("retryAt").toInstant().isAfter(Instant.now()))) continue;
                    requests.incrementAndGet();
                    var batch=bank;
                    String source=local ? (batch==null ? "scorecard" : "provider-batch") : "provider";
                    String line;
                    try {
                        line = !local ? provider.commentary(b.seq(),lines(b)) :
                            batch==null ? lines(b).getFirst() : CommentaryBank.render(b,batch);
                    } catch (Provider.Unavailable unavailable) {
                        failures.incrementAndGet();
                        long delay = Math.max(provider.cooldownSeconds(), 1L << Math.min(6,row.getInteger("attempts",0)));
                        db.updateFirst(job,new Update().inc("attempts",1)
                            .set("retryAt",Instant.now().plusSeconds(delay)),Ball.class);
                        return;
                    }
                    var done = new Update().set("commentarySource",source).set("commentaryStatus","done").set("commentary",line).unset("retryAt");
                    if (db.updateFirst(job,done,Ball.class).getModifiedCount()==1)
                        queue.publish(new BallQueue.Line("commentary",b.matchId(),b.gameId(),b.seq(),line));
                    return;
                } finally { active.remove(b.seq()); }
            }
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException error) {
            log.warn("Commentary worker will retry pending jobs",error);
        }
    }

    static List<String> lines(Ball b) {
        String result = b.isWicket() ? "wicket" : !b.isLegal() ? b.extraType()+" for 1 extra" :
            b.runs()==0 ? "dot ball" : b.runs()==1 ? "1 run" : b.runs()+" runs";
        return List.of(b.bowler()+" to "+b.striker()+" — "+result+".",
            Character.toUpperCase(result.charAt(0))+result.substring(1)+" as "+b.bowler()+" bowls to "+b.striker()+".");
    }

    @PreDestroy void stop() { workers.shutdownNow(); }
}
