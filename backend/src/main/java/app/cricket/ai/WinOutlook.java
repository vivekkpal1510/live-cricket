package app.cricket.ai;

import app.cricket.match.Scoring.State;
import app.cricket.match.Scoring.Outcome;
import app.cricket.simulator.Simulator;
import java.util.Locale;
import java.util.SplittableRandom;

final class WinOutlook {
    private static final int TRIALS = 2000;

    // Independent of the live random stream. Only scores and innings limits
    // affect this simulator's probabilities, so no player rotation is needed.
    private static int finish(SplittableRandom rng,int runs,int wickets,int balls,int target) {
        while (balls<120 && wickets<10 && runs<target) {
            var outcome = Simulator.choose(rng);
            if (outcome.legal()) balls++;
            if (outcome==Outcome.WICKET) wickets++;
            runs += outcome.total();
        }
        return runs;
    }

    record Odds(double batting, double bowling, double tie) {}

    static Odds odds(int runs, int wickets, int legal, Integer target) {
        var rng = new SplittableRandom(2027);
        int wins = 0, ties = 0;
        for (int i=0;i<TRIALS;i++) {
            int batting = finish(rng,runs,wickets,legal,
                target==null?Integer.MAX_VALUE:target);
            int bowling = target==null ? finish(rng,0,0,0,batting+1) : target-1;
            if (batting>bowling) wins++;
            else if (batting==bowling) ties++;
        }
        int losses = TRIALS-wins-ties;
        return new Odds(100.0*wins/TRIALS,100.0*losses/TRIALS,100.0*ties/TRIALS);
    }

    static String estimate(State s) {
        var odds = odds(s.runs(),s.wickets(),s.legalBalls(),s.target());
        String lead = Math.abs(odds.batting()-odds.bowling())<5 ? "Too close to call."
            : (odds.batting()>odds.bowling()?s.batting():s.bowling()).name()+" are favoured.";
        return String.format(Locale.ROOT,"%s Estimated from %,d simulations at %s %d/%d after %s overs: "+
            "%s %.2f%%, %s %.2f%%, tie %.2f%%. These estimates change with each delivery.",
            lead,TRIALS,s.batting().name(),s.runs(),s.wickets(),s.snapshot().overs(),
            s.batting().name(),odds.batting(),s.bowling().name(),odds.bowling(),odds.tie());
    }
}
