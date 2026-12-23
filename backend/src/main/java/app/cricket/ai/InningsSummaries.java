package app.cricket.ai;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;
import app.cricket.match.Scoring.Ball;
import app.cricket.realtime.BallQueue;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

@Service
@Profile("!hub")
public class InningsSummaries {
    public record Summary(String type,String matchId,long gameId,int innings,long lastSeq,List<String> highlights) {}

    @Document("inningsSummaries")
    public record Job(String id,String matchId,long gameId,int innings,long lastSeq,
                      String team,Instant due,int attempts,Summary summary) {
        public static Job pending(Ball b,String team) {
            return new Job(b.matchId()+":"+b.gameId()+":"+b.innings(),b.matchId(),b.gameId(),
                b.innings(),b.seq(),team,Instant.EPOCH,0,null);
        }
    }

    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor();
    private final MongoTemplate db;
    private final Provider provider;
    private final BallQueue queue;

    InningsSummaries(MongoTemplate db,Provider provider,BallQueue queue) {
        this.db=db;
        this.provider=provider;
        this.queue=queue;
    }

    @PostConstruct void start() {
        db.indexOps(Job.class).createIndex(new Index().on("due",Sort.Direction.ASC));
        db.indexOps(Job.class).createIndex(new Index().on("lastSeq",Sort.Direction.DESC));
        if (provider.configured()) worker.scheduleWithFixedDelay(this::process,0,1,TimeUnit.SECONDS);
    }

    private void process() {
        try {
            if (!provider.savingQuota() && provider.cooldownSeconds()>0) return;
            Job job=db.findOne(query(where("due").lte(Instant.now())).with(Sort.by("due")),Job.class);
            if (job==null) return;
            var pending=query(where("_id").is(job.id()).and("summary").is(null));
            var balls=db.find(query(where("matchId").is(job.matchId()).and("gameId").is(job.gameId())
                .and("innings").is(job.innings()).and("seq").lte(job.lastSeq())).with(Sort.by("seq")),Ball.class);
            if (balls.isEmpty() || balls.getLast().seq()!=job.lastSeq()) throw new IllegalStateException("Missing final ball");
            Summary summary;
            String source="provider";
            var options=choices(job.team(),balls);
            try {
                var lines=provider.summarize(options);
                if (!valid(options,lines)) throw new Provider.Unavailable();
                summary=new Summary("innings_summary",job.matchId(),job.gameId(),job.innings(),job.lastSeq(),lines);
            } catch (Provider.QuotaExceeded exhausted) {
                // Keep live innings timely even after background quota is spent.
                source="scorecard";
                summary=new Summary("innings_summary",job.matchId(),job.gameId(),job.innings(),job.lastSeq(),
                    options.stream().map(List::getFirst).toList());
            } catch (Provider.Unavailable unavailable) {
                long delay=Math.max(provider.cooldownSeconds(),2L<<Math.min(9,job.attempts()));
                db.updateFirst(pending,new Update().inc("attempts",1).set("due",Instant.now().plusSeconds(delay)),Job.class);
                return;
            }
            if (db.updateFirst(pending,new Update().set("summarySource",source).set("summary",summary).unset("due"),Job.class)
                    .getModifiedCount()==1) queue.publish(summary);
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException problem) {
            org.slf4j.LoggerFactory.getLogger(getClass()).warn("Innings summary will retry",problem);
        }
    }

    static boolean valid(List<List<String>> options,List<String> lines) {
        if (lines==null || lines.size()!=3) return false;
        for (int i=0;i<3;i++) if (lines.get(i)==null || !options.get(i).contains(lines.get(i))) return false;
        return true;
    }

    static List<List<String>> choices(String team,List<Ball> balls) {
        var last=balls.getLast();
        Map<String,Integer> runs=new LinkedHashMap<>();
        Map<String,String> names=new HashMap<>();
        int fours=0,sixes=0,extras=0;
        for (var b:balls) {
            runs.merge(b.strikerId(),b.runs(),Integer::sum);
            names.put(b.strikerId(),b.striker());
            if (b.runs()==4) fours++;
            if (b.runs()==6) sixes++;
            extras+=b.extras();
        }
        int high=Collections.max(runs.values());
        var leaders=runs.keySet().stream().filter(id->runs.get(id)==high).map(names::get).toList();
        String who=String.join(" and ",leaders);
        String score=last.totalRuns()+"/"+last.totalWickets()+" in "+last.overs()+" overs";
        return List.of(
            List.of(team+" finished on "+score+".",team+" closed at "+score+"."),
            high==0 ? List.of("No batter scored a run.","All batters were scoreless.") :
                List.of("Top score of "+high+" by "+who+".",who+(leaders.size()==1?" led with ":" shared the lead with ")+high+"."),
            List.of("Fours "+fours+" · Sixes "+sixes+" · Extras "+extras,
                (fours+sixes)+" boundary hits contributed "+(4*fours+6*sixes)+" runs, with "+extras+" extras."));
    }

    @PreDestroy void stop() { worker.shutdownNow(); }
}
