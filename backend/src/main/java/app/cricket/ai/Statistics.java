package app.cricket.ai;

import static app.cricket.match.Scoring.*;
import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

import app.cricket.match.MatchEngine;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;

@Service
class Statistics {
    static final String UNKNOWN = "I can’t answer that from the recorded match data.";
    private final MongoTemplate db;
    private final MatchEngine engine;

    Statistics(MongoTemplate db, MatchEngine engine) {
        this.db = db;
        this.engine = engine;
    }

    record Request(String intent,int innings,String player) {}

    static Request validate(JsonNode obj, String question, State state) {
        if (!obj.isObject() || !obj.path("intent").isTextual()) return null;
        String intent = obj.get("intent").textValue();
        int innings = state.innings();
        if (obj.has("innings")) {
            if (intent.equals("WIN_OUTLOOK")) return null;
            if (!obj.get("innings").isInt()) return null;
            innings = obj.get("innings").intValue();
            if (innings<1 || innings>state.innings()) return null;
        }
        boolean individual = intent.equals("BATTER_RUNS");
        if (obj.size()!=1+(obj.has("innings")?1:0)+(individual?1:0)) return null;
        String name = obj.path("player").textValue();
        if (individual && (name==null || name.isBlank() ||
            !Pattern.compile("\\b"+Pattern.quote(name)+"\\b",Pattern.CASE_INSENSITIVE).matcher(question).find()))
            return null;
        return new Request(intent,innings,name);
    }

    State snapshot() { return engine.current(); }

    MatchContext context(State state) {
        var scope = where("matchId").is(state.id()).and("gameId").is(state.gameId())
            .and("seq").lte(state.lastSeq());
        return MatchContext.build(state,db.find(query(scope).with(Sort.by("seq")),Ball.class));
    }

    String answer(JsonNode obj, String question, State state) {
        Request r = validate(obj,question,state);
        if (r==null) return UNKNOWN;
        var criteria = where("matchId").is(state.id()).and("gameId").is(state.gameId())
            .and("seq").lte(state.lastSeq());
        if (r.intent().equals("WIN_OUTLOOK")) return outlook(state);
        if (r.intent().equals("BEST_BOWLER") && !obj.has("innings"))
            return bowling(db.find(query(criteria),Ball.class),"this match");
        criteria.and("innings").is(r.innings());
        return format(r,state,db.find(query(criteria).with(Sort.by("seq")),Ball.class));
    }

    private State forecastState;
    private String forecast;
    private synchronized String outlook(State state) {
        if (!state.equals(forecastState)) {
            forecast = WinOutlook.estimate(state);
            forecastState = state;
        }
        return forecast;
    }

    static String bowling(List<Ball> balls,String scope) {
        if (balls.isEmpty()) return "No deliveries yet in "+scope+".";
        record Figures(String name,int wickets,int runs,int legal) {}
        var figures = new HashMap<String,Figures>();
        for (Ball b : balls) {
            var f = figures.getOrDefault(b.bowlerId(),new Figures(b.bowler(),0,0,0));
            figures.put(b.bowlerId(),new Figures(f.name(),f.wickets()+(b.isWicket()?1:0),
                f.runs()+b.runs()+b.extras(),f.legal()+(b.isLegal()?1:0)));
        }
        // Compare economy without rounding. Extras count as runs, never legal balls.
        var ranked = figures.values().stream().filter(f -> f.legal()>0)
            .sorted(Comparator.comparingInt(Figures::wickets).reversed()
                .thenComparingDouble(f -> (double)f.runs()/f.legal()).thenComparing(Figures::name)).toList();
        if (ranked.isEmpty()) return "No legal balls yet in "+scope+".";
        var best = ranked.getFirst();
        var leaders = ranked.stream().filter(f -> f.wickets()==best.wickets()
            && f.runs()*best.legal()==best.runs()*f.legal()).map(f -> f.name()+" ("+
            f.wickets()+" for "+f.runs()+" in "+f.legal()/6+"."+f.legal()%6+" overs)").toList();
        return (leaders.size()==1?"Best bowler":"Joint best bowlers")+" in "+scope+": "+
            String.join(" and ",leaders)+". Ranked by wickets, then lowest economy.";
    }

    static String format(Request r, State state, List<Ball> balls) {
        var team = r.innings()==state.innings() ? state.batting() : state.bowling();
        Ball last = balls.isEmpty() ? null : balls.getLast();
        int runs = last==null ? 0 : last.totalRuns();
        int wickets = last==null ? 0 : last.totalWickets();
        return switch (r.intent()) {
            case "BEST_BOWLER" -> bowling(balls,r.innings()==1?"the first innings":"the second innings");
            case "SCORE" -> team.name()+" are "+runs+"/"+wickets+".";
            case "WICKETS" -> team.name()+" have lost "+wickets+(wickets==1?" wicket.":" wickets.");
            case "OVERS" -> (last==null?"0.0":last.overs())+" overs bowled.";
            case "RUN_RATE" -> String.format(Locale.ROOT,"Run rate %.2f per over.",last==null?0.0:last.runRate());
            case "TARGET" -> r.innings()!=2 ? UNKNOWN : "The target is "+state.target()+".";
            case "RUNS_REQUIRED" -> r.innings()!=2 ? UNKNOWN : team.name()+" need "+(state.target()-runs)+" to win.";
            case "LATEST_DELIVERY" -> last==null ? UNKNOWN : Commentary.lines(last).getFirst();
            case "LAST_OVER" -> {
                if (last==null || last.legalBalls()<6) yield UNKNOWN;
                int over = last.legalBalls()/6;
                int total = balls.stream().filter(b -> b.over()==over).mapToInt(b -> b.runs()+b.extras()).sum();
                yield "Over "+over+" produced "+total+(total==1?" run.":" runs.");
            }
            case "TOP_SCORER","BATTER_RUNS" -> {
                var totals = balls.stream().collect(Collectors.groupingBy(Ball::strikerId,
                    Collectors.summingInt(Ball::runs)));
                if (r.player()!=null) {
                    yield team.players().stream().filter(p -> p.name().equalsIgnoreCase(r.player()))
                        .map(p -> p.name()+" has scored "+totals.getOrDefault(p.id(),0)+".")
                        .findFirst().orElse(UNKNOWN);
                }
                if (totals.isEmpty()) yield UNKNOWN;
                int high = Collections.max(totals.values());
                var names = team.players().stream().filter(p -> Objects.equals(high,totals.get(p.id())))
                    .map(Player::name).toList();
                yield String.join(" and ",names)+(names.size()==1?" leads with "+high+".":" are tied on "+high+".");
            }
            default -> UNKNOWN;
        };
    }
}
