package app.cricket.ai;

import app.cricket.match.Scoring.Ball;
import app.cricket.match.Scoring.Outcome;
import java.util.*;
import java.util.stream.Stream;

// Model composes the call from a player clause and an outcome clause.
// Only complete sentences from the correct outcome's grammar can be published.
final class CommentaryBank {
    record Batch(String id, long nextAttempt, List<String> lines, Integer failures) {}
    static List<List<String>> options() {
        return Arrays.stream(Outcome.values()).map(outcome -> {
            var phrases = switch (outcome) {
                case DOT -> List.of("No run", "A dot ball");
                case SINGLE -> List.of("One run", "A single");
                case TWO -> List.of("Two runs", "A pair of runs");
                case THREE -> List.of("Three runs", "They take three");
                case FOUR -> List.of("Four runs", "Four on the board");
                case SIX -> List.of("Six runs", "Six more");
                case WICKET -> List.of("Wicket", "A wicket falls");
                case WIDE -> List.of("Wide, one extra", "One extra for a wide");
                case NO_BALL -> List.of("No-ball, one extra", "One extra for a no-ball");
            };
            return phrases.stream().flatMap(p -> Stream.of(
                "{bowler} to {striker} — "+p+".",p+"! {bowler} bowls to {striker}.")).toList();
        }).toList();
    }

    static List<String> validate(List<String> lines) {
        var choices=options();
        if (lines==null || lines.size()!=choices.size()) throw new Provider.Unavailable();
        for (int i=0;i<lines.size();i++)
            if (lines.get(i)==null || !choices.get(i).contains(lines.get(i))) throw new Provider.Unavailable();
        return List.copyOf(lines);
    }

    static String render(Ball ball,List<String> lines) {
        var outcome=ball.isWicket() ? Outcome.WICKET :
            !ball.isLegal() ? ("wide".equals(ball.extraType()) ? Outcome.WIDE : Outcome.NO_BALL) :
            switch (ball.runs()) {
                case 0 -> Outcome.DOT;
                case 1 -> Outcome.SINGLE;
                case 2 -> Outcome.TWO;
                case 3 -> Outcome.THREE;
                case 4 -> Outcome.FOUR;
                case 6 -> Outcome.SIX;
                default -> throw new IllegalArgumentException("Unexpected runs");
            };
        return lines.get(outcome.ordinal()).replace("{bowler}",ball.bowler()).replace("{striker}",ball.striker());
    }
}
