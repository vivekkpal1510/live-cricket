package app.cricket.ai;

import static app.cricket.match.Scoring.*;
import java.util.*;
import java.util.stream.Collectors;

/** Only public scoring facts from one game. Never serialize accounts, chat or generated text. */
record MatchContext(Map<String,String> facts) {
    static String score(State state) {
        return state.batting().name()+" are "+state.runs()+"/"+state.wickets()+" after "+
            state.snapshot().overs()+" overs against "+state.bowling().name()+".";
    }

    static String chase(State s) {
        int need = s.target()-s.runs(), left = 120-s.legalBalls();
        return String.format(Locale.ROOT,"%s need %d from %d balls with %d wickets left (required rate %.2f).",
            s.batting().name(),need,left,10-s.wickets(),6.0*need/left);
    }

    static MatchContext build(State state,List<Ball> balls) {
        var facts = new LinkedHashMap<String,String>();
        facts.put("score",score(state));
        facts.put("rate",String.format(Locale.ROOT,"Current run rate %.2f.",state.snapshot().runRate()));
        if (state.innings()==2) facts.put("chase",chase(state));
        for (int i=1;i<=state.innings();i++) {
            int n = i;
            var rows = balls.stream().filter(b -> b.innings()==n).toList();
            if (rows.isEmpty()) continue;
            String team = (n==state.innings()?state.batting():state.bowling()).name();
            String prefix = "i"+n+"_";
            Ball last = rows.getLast();
            facts.put(prefix+"score",team+" innings "+n+": "+last.totalRuns()+"/"+last.totalWickets()+" after "+last.overs()+" overs.");
            var overs = rows.stream().collect(Collectors.groupingBy(Ball::over,TreeMap::new,Collectors.toList()));
            overs.forEach((over,group) -> facts.put(prefix+"over"+over,
                team+" over "+over+(group.stream().filter(Ball::isLegal).count()<6?" (partial)":"")+": "+summary(group)));
            var power = rows.stream().filter(b -> b.over()<=6).toList();
            facts.put(prefix+"powerplay",team+" powerplay through "+power.getLast().overs()+" overs: "+summary(power));
            rows.stream().collect(Collectors.groupingBy(Ball::striker,TreeMap::new,Collectors.toList()))
                .forEach((name,group) -> facts.put(prefix+"bat_"+name,name+" scored "+
                    group.stream().mapToInt(Ball::runs).sum()+" runs, including "+
                    group.stream().filter(b -> b.runs()>=4).count()+" boundaries."));
            rows.stream().collect(Collectors.groupingBy(Ball::bowler,TreeMap::new,Collectors.toList()))
                .forEach((name,group) -> facts.put(prefix+"bowl_"+name,name+" bowled "+
                    group.stream().filter(Ball::isLegal).count()+" legal balls: "+summary(group)));
            String falls = rows.stream().filter(Ball::isWicket)
                .map(b -> b.striker()+" at "+b.totalRuns()+"/"+b.totalWickets()+" ("+b.overs()+")")
                .collect(Collectors.joining(", "));
            if (!falls.isEmpty()) facts.put(prefix+"falls",team+" lost "+falls+".");
            if (n==state.innings()) {
                int start = Math.max(0,last.legalBalls()-12);
                var recent = rows.stream().filter(b -> b.legalBalls()>start || (!b.isLegal() && b.legalBalls()==start)).toList();
                facts.put("recent",team+" in the latest "+(last.legalBalls()-start)+" legal balls: "+summary(recent));
                int since = rows.size();
                while (since>0 && !rows.get(since-1).isWicket()) since--;
                facts.put("stand","Current partnership: "+summary(rows.subList(since,rows.size())));
                for (int j=0;j<Math.min(6,rows.size());j++)
                    facts.put("latest"+j,Commentary.lines(rows.get(rows.size()-1-j)).getFirst());
            }
        }
        return new MatchContext(Collections.unmodifiableMap(facts));
    }

    private static String summary(List<Ball> rows) {
        return rows.stream().mapToInt(b -> b.runs()+b.extras()).sum()+" runs, "+
            rows.stream().filter(Ball::isWicket).count()+" wickets.";
    }
}
