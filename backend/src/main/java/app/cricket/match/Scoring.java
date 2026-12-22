package app.cricket.match;

import com.fasterxml.jackson.annotation.JsonIgnore;
import java.time.Instant;
import java.util.List;
import java.util.stream.IntStream;
import org.springframework.data.mongodb.core.mapping.Document;

public final class Scoring {
    private Scoring() {}

    public enum Outcome {
        DOT(0), SINGLE(1), TWO(2), THREE(3), FOUR(4), SIX(6), WICKET(0), WIDE(0), NO_BALL(0);
        final int runs;
        public boolean legal() { return this != WIDE && this != NO_BALL; }
        public int total() { return runs + (legal() ? 0 : 1); }
        Outcome(int runs) { this.runs = runs; }
    }

    public record Player(String id, String name) {}
    public record Team(String name, List<Player> players) {
        static Team create(String name, int firstId, String... names) {
            return new Team(name, IntStream.range(0, names.length)
                .mapToObj(i -> new Player("p" + (firstId + i), names[i])).toList());
        }
    }

    public record Result(long gameId, int firstRuns, int secondRuns, String winner, long finalSeq) {}
    public record Window(int innings, int over) {}
    public record Snapshot(String id, long gameId, String status, String battingTeam, String bowlingTeam,
                           int innings, int runs, int wickets, int legalBalls, String overs,
                           double runRate, Integer target, long lastSeq, Window nextPrediction) {}

    @Document("matches")
    public record State(String id, long gameId, long lastSeq, Team batting, Team bowling, int innings,
                        int runs, int wickets, int legalBalls, Integer target, int striker, int partner,
                        int nextBatter, int bowler, int overRuns, boolean overStarted, Result lastResult) {
        int over() { return legalBalls / 6 + 1; }

        public Snapshot snapshot() {
            int upcoming = over() + (overStarted ? 1 : 0);
            return new Snapshot(id, gameId, "live", batting.name, bowling.name, innings, runs, wickets,
                legalBalls, overs(legalBalls), rate(runs, legalBalls), target, lastSeq,
                upcoming > 20 ? null : new Window(innings, upcoming));
        }
    }

    @Document("balls")
    public record Ball(String type, String matchId, long gameId, long seq, int innings, int over, int ball,
                       String strikerId, String striker, String bowlerId, String bowler,
                       int runs, int extras, String extraType, boolean isLegal, boolean isWicket,
                       int totalRuns, int totalWickets, int legalBalls, String overs, double runRate,
                       Instant occurredAt, @JsonIgnore String commentaryStatus,
                       @JsonIgnore Long updatedGameId, @JsonIgnore Boolean overClosed,
                       @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
                       String commentary) {
        // Historical reads can already contain the line. A live delivery always
        // carries just the immutable facts and is followed by its own line frame.
        public Ball live(Long transition, Boolean closed) {
            return new Ball(type,matchId,gameId,seq,innings,over,ball,strikerId,striker,bowlerId,bowler,
                runs,extras,extraType,isLegal,isWicket,totalRuns,totalWickets,legalBalls,overs,runRate,
                occurredAt,commentaryStatus,transition,closed,null);
        }
    }

    @Document("overs")
    public record Over(String id, String matchId, long gameId, int innings, int over,
                       int runs, boolean closed, String settlementStatus, Result result) {}
    public record Delivery(State state, Ball ball, Over over) {}

    public static State demo() {
        Team goa = Team.create("Goa", 1, "Asha", "Mira", "Ravi", "Ira", "Arun", "Tara",
            "Nia", "Kiran", "Samir", "Leela", "Kabir");
        Team delhi = Team.create("Delhi", 12, "Aman", "Riya", "Jay", "Dev", "Anu", "Zoya",
            "Neil", "Priya", "Ishan", "Meera", "Varun");
        return start("demo", 1, 0, goa, delhi, null, null);
    }

    private static State start(String id, long game, long seq, Team batting, Team bowling,
                               Integer target, Result result) {
        return new State(id, game, seq, batting, bowling, target == null ? 1 : 2,
            0, 0, 0, target, 0, 1, 2, 3, 0, false, result);
    }

    private static String overs(int legal) { return legal / 6 + "." + legal % 6; }
    private static double rate(int runs, int legal) { return legal == 0 ? 0 : 6.0 * runs / legal; }

    public static Delivery apply(State s, Outcome outcome, Instant now) {
        String extra = switch (outcome) {
            case WIDE -> "wide";
            case NO_BALL -> "no-ball";
            default -> null;
        };
        int extras = extra == null ? 0 : 1;
        boolean wicket = outcome == Outcome.WICKET;
        int legal = s.legalBalls + (extra == null ? 1 : 0);
        int wickets = s.wickets + (wicket ? 1 : 0);
        int runs = s.runs + outcome.total();
        int overRuns = s.overRuns + outcome.runs + extras;
        long seq = s.lastSeq + 1;
        boolean endOver = extra == null && legal % 6 == 0;
        boolean endInnings = wickets == 10 || legal == 120 || (s.target != null && runs >= s.target);

        // The final delivery belongs to the old innings even when the snapshot rolls over.
        Player striker = s.batting.players.get(s.striker);
        Player bowler = s.bowling.players.get(s.bowler);
        Ball ball = new Ball("ball", s.id, s.gameId, seq, s.innings, s.over(), s.legalBalls % 6 + 1,
            striker.id, striker.name, bowler.id, bowler.name, outcome.runs, extras, extra,
            extra == null, wicket, runs, wickets, legal, overs(legal), rate(runs, legal), now, "pending",
            !s.overStarted || endInnings ? Long.valueOf(s.gameId + (endInnings && s.innings == 2 ? 1 : 0)) : null, endOver || endInnings, null);
        boolean closed = endOver || endInnings;
        String key = s.id + ":" + s.gameId + ":" + s.innings + ":" + s.over();

        State next;
        if (endInnings && s.innings == 1) {
            next = start(s.id, s.gameId, seq, s.bowling, s.batting, runs + 1, s.lastResult);
        } else if (endInnings) {
            int first = s.target - 1;
            String winner = runs == first ? "tie" : runs > first ? s.batting.name : s.bowling.name;
            Result result = new Result(s.gameId, first, runs, winner, seq);
            next = start(s.id, s.gameId + 1, seq, s.bowling, s.batting, null, result);
        } else {
            int batter = wicket ? s.nextBatter : s.striker;
            boolean swap = (outcome.runs % 2 == 1) ^ endOver;
            next = new State(s.id, s.gameId, seq, s.batting, s.bowling, s.innings, runs, wickets,
                legal, s.target, swap ? s.partner : batter, swap ? batter : s.partner,
                s.nextBatter + (wicket ? 1 : 0), endOver ? (s.bowler + 1) % 11 : s.bowler,
                endOver ? 0 : overRuns, !endOver, s.lastResult);
        }
        Over over = new Over(key, s.id, s.gameId, s.innings, s.over(), overRuns,
            closed, closed ? "pending" : "open", next.gameId != s.gameId ? next.lastResult : null);
        return new Delivery(next, ball, over);
    }
}
