package app.cricket.ai;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.Locale;
import java.util.regex.Pattern;

// Match whole questions only. Statistics still validates the innings and player.
final class LocalQuestions {
    private static final Pattern BATTER = Pattern.compile(
        "how many runs (?:has|did) ([a-z]+) (?:score|scored)|([a-z]+)(?:'s)? runs");

    static ObjectNode classify(String question) {
        String q = question.strip().toLowerCase(Locale.ROOT).replace('’','\'')
            .replaceAll("[?.!]+$","").replaceAll("\\s+"," ")
            .replaceFirst("^(?:show me |tell me |what is |what's |who is |who's |what was |who was )?(?:the )?","");
        var result = JsonNodeFactory.instance.objectNode();
        var innings = Pattern.compile("(?: in| for| of) (?:the )?(first|second|1st|2nd) innings$").matcher(q);
        if (innings.find()) {
            result.put("innings",innings.group(1).matches("first|1st") ? 1 : 2);
            q = q.substring(0,innings.start());
        }
        String intent = switch (q) {
            case "score","current score","live score","match score","score now" -> "SCORE";
            case "wickets","how many wickets","how many wickets have fallen" -> "WICKETS";
            case "overs","how many overs","how many overs have been bowled" -> "OVERS";
            case "run rate","current run rate" -> "RUN_RATE";
            case "top scorer","highest scorer","leading scorer","who has scored the most runs" -> "TOP_SCORER";
            case "last ball","latest delivery","what happened on the last ball" -> "LATEST_DELIVERY";
            case "last over","last completed over","how many runs in the last over" -> "LAST_OVER";
            case "target","current target" -> "TARGET";
            case "runs required","how many runs are needed","how many runs are required to win" -> "RUNS_REQUIRED";
            default -> null;
        };
        if (intent != null) return result.put("intent",intent);
        var batter = BATTER.matcher(q);
        if (!batter.matches()) return null;
        return result.put("intent","BATTER_RUNS").put("player",batter.group(1)==null?batter.group(2):batter.group(1));
    }
}
