package app.cricket.ai;

import app.cricket.match.MatchEngine;
import app.cricket.match.Scoring.*;
import java.util.*;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.web.bind.annotation.*;
import static org.springframework.data.domain.Sort.Direction.ASC;
import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

@RestController
class AnalysisController {
    private final MatchEngine engine;
    private final MongoTemplate db;
    private Analysis cached;
    private final Map<Long,Point> completed = new HashMap<>();

    AnalysisController(MatchEngine engine, MongoTemplate db) {
        this.engine = engine;
        this.db = db;
        db.indexOps(Ball.class).createIndex(new Index().on("matchId",ASC).on("gameId",ASC).on("seq",ASC));
    }

    record Point(int innings, String overs, double first, double second, double tie) {}
    record Analysis(long gameId, long lastSeq, List<Team> teams, List<Ball> balls, List<Point> trend) {}

    static Point point(int innings, String overs, int runs, int wickets, int legal, Integer target) {
        var odds = WinOutlook.odds(runs,wickets,legal,target);
        return innings == 1 ? new Point(1,overs,odds.batting(),odds.bowling(),odds.tie())
            : new Point(2,overs,odds.bowling(),odds.batting(),odds.tie());
    }

    // Share the simulation across viewers. Never acquire the match writer's lock.
    @GetMapping("/api/matches/demo/analysis")
    synchronized Analysis analysis() {
        State s = engine.current();
        if (cached != null && cached.lastSeq()==s.lastSeq()) return cached;
        if (cached == null || cached.gameId()!=s.gameId()) completed.clear();
        var balls = db.find(query(where("matchId").is("demo").and("gameId").is(s.gameId())
            .and("seq").lte(s.lastSeq())).with(org.springframework.data.domain.Sort.by("seq")), Ball.class);
        var trend = new ArrayList<Point>();
        for (Ball b : balls) {
            if (b.seq()==s.lastSeq() || !b.isLegal() || b.legalBalls()%6!=0) continue;
            trend.add(completed.computeIfAbsent(b.seq(), ignored -> point(b.innings(),b.overs(),b.totalRuns(),
                b.totalWickets(),b.legalBalls(),b.innings()==1 ? null : s.target())));
        }
        trend.add(point(s.innings(),s.snapshot().overs(),s.runs(),s.wickets(),s.legalBalls(),s.target()));
        var teams = s.innings()==1 ? List.of(s.batting(),s.bowling()) : List.of(s.bowling(),s.batting());
        return cached = new Analysis(s.gameId(),s.lastSeq(),teams,balls,trend);
    }
}
