package app.cricket.ai;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import app.cricket.match.Scoring;
import static app.cricket.ai.ProviderBudget.Operation.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;

class CommentaryBankTest {
    @Test void sharedLimitsPreserveChatCapacityAndCountLegacyAttempts() {
        var db=mock(MongoTemplate.class);
        var stored=new java.util.concurrent.atomic.AtomicReference<>(
            new ProviderBudget.Usage("shared",List.of(new ProviderBudget.Call(0,false,null))));
        when(db.findById("shared",ProviderBudget.Usage.class,"providerUsage")).thenAnswer(i->stored.get());
        when(db.save(any(ProviderBudget.Usage.class),eq("providerUsage"))).thenAnswer(i->{
            stored.set(i.getArgument(0));
            return stored.get();
        });
        var now=Clock.fixed(Instant.EPOCH,ZoneOffset.UTC);
        var budget=new ProviderBudget(db,now,4,20,4,5);
        budget.reserve(COMMENTARY);
        budget.reserve(SUMMARY);
        assertEquals(60,assertThrows(Provider.QuotaExceeded.class,()->budget.reserve(ASK)).seconds);
        budget.reserve(CHAT);
        assertThrows(Provider.QuotaExceeded.class,()->budget.reserve(CHAT));
        for(int minute=1;minute<=4;minute++) {
            var next=new ProviderBudget(db,Clock.offset(now,Duration.ofMinutes(minute)),4,20,4,5);
            for(int i=0;i<3;i++) next.reserve(ASK);
        }
        var later=new ProviderBudget(db,Clock.offset(now,Duration.ofMinutes(5)),4,20,4,5);
        for(var op:List.of(COMMENTARY,SUMMARY,ASK))
            assertThrows(Provider.QuotaExceeded.class,()->later.reserve(op));
        for(int i=0;i<4;i++) later.reserve(CHAT);
        assertEquals(20,stored.get().calls().size());
        assertEquals(86100,assertThrows(Provider.QuotaExceeded.class,()->later.reserve(CHAT)).seconds);
    }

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
        var budget=new ProviderBudget(db,now,2,3,1,0);
        budget.reserve(SUMMARY);
        assertThrows(Provider.QuotaExceeded.class,()->budget.reserve(SUMMARY));
        budget.reserve(ASK);
        assertEquals(60,assertThrows(Provider.QuotaExceeded.class,()->budget.reserve(ASK)).seconds);
        var later=new ProviderBudget(db,Clock.offset(now,Duration.ofMinutes(1)),2,3,1,0);
        later.reserve(ASK);
        assertEquals(86340,assertThrows(Provider.QuotaExceeded.class,()->later.reserve(ASK)).seconds);
        new ProviderBudget(db,Clock.offset(now,Duration.ofDays(1)),2,3,1,0).reserve(SUMMARY);
        // The interactive call at minute one remains inside the rolling window.
        assertEquals(List.of(new ProviderBudget.Call(60_000L,false,false),
            new ProviderBudget.Call(86_400_000L,true,false)),stored.get().calls());
    }
}
