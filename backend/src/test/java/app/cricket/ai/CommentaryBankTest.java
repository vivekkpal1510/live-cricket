package app.cricket.ai;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import app.cricket.match.Scoring;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;

class CommentaryBankTest {
    @Test void allNineOutcomesUseTheCorrectFacts() {
        var lines=CommentaryBank.validate(CommentaryBank.options().stream().map(List::getFirst).toList());
        var results=List.of("No run","One run","Two runs","Three runs","Four runs","Six runs",
            "Wicket","Wide, one extra","No-ball, one extra");
        for (var outcome:Scoring.Outcome.values()) {
            var ball=Scoring.apply(Scoring.demo(),outcome,Instant.EPOCH).ball();
            assertEquals(ball.bowler()+" to "+ball.striker()+" — "+results.get(outcome.ordinal())+".",
                CommentaryBank.render(ball,lines));
        }
    }

    @Test void partialOrMisorderedOrInventedBatchIsRejectedInFull() {
        var lines=new ArrayList<>(CommentaryBank.options().stream().map(List::getLast).toList());
        assertThrows(Provider.Unavailable.class,()->CommentaryBank.validate(lines.subList(1,9)));
        Collections.swap(lines,0,1);
        assertThrows(Provider.Unavailable.class,()->CommentaryBank.validate(lines));
        Collections.swap(lines,0,1);
        lines.set(8,"Invented 999 runs");
        assertThrows(Provider.Unavailable.class,()->CommentaryBank.validate(lines));
    }

    @Test void persistentReservationsLimitSummaryAndInteractiveTrafficAcrossRestarts() {
        var db=mock(MongoTemplate.class);
        var stored=new java.util.concurrent.atomic.AtomicReference<ProviderBudget.Usage>();
        when(db.findById("shared",ProviderBudget.Usage.class,"providerUsage")).thenAnswer(i->stored.get());
        when(db.save(any(ProviderBudget.Usage.class),eq("providerUsage"))).thenAnswer(i->{
            stored.set(i.getArgument(0));
            return stored.get();
        });
        var now=Clock.fixed(Instant.EPOCH,ZoneOffset.UTC);
        var budget=new ProviderBudget(db,now,2,3,1);
        budget.reserve(true);
        assertThrows(Provider.QuotaExceeded.class,()->budget.reserve(true));
        budget.reserve(false);
        assertEquals(60,assertThrows(Provider.QuotaExceeded.class,()->budget.reserve(false)).seconds);
        var later=new ProviderBudget(db,Clock.offset(now,Duration.ofMinutes(1)),2,3,1);
        later.reserve(false);
        assertEquals(86340,assertThrows(Provider.QuotaExceeded.class,()->later.reserve(false)).seconds);
        new ProviderBudget(db,Clock.offset(now,Duration.ofDays(1)),2,3,1).reserve(true);
        // The interactive call at minute one remains inside the rolling window.
        assertEquals(List.of(new ProviderBudget.Call(60_000L,false),
            new ProviderBudget.Call(86_400_000L,true)),stored.get().calls());
    }
}
