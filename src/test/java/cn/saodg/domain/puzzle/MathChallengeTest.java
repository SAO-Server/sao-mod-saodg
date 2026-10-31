package cn.saodg.domain.puzzle;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class MathChallengeTest {
    private static void clear(MathChallenge state) {
        while (!state.completed()) { state.answer(state.revision(), state.questions().get(state.question()).answer()); }
    }
    @Test void randomBankKeepsDifficultyAndAnswersMathematicallyCorrect() {
        var variants = new HashSet<List<MathChallenge.Question>>(); var keys = new HashSet<String>(); var slots = new HashSet<Integer>();
        for (int seed=0;seed<1000;seed++) {
            var state = new MathChallenge(seed); variants.add(state.questions());
            assertEquals(5,state.questions().size()); assertEquals(3,state.questions().subList(0,3).stream().map(MathChallenge.Question::key).distinct().count());
            assertTrue(state.questions().get(3).key().contains("integral")); assertTrue(state.questions().get(4).key().contains("ode"));
            for (var question : state.questions()) {
                assertEquals(3,new HashSet<>(question.options()).size()); keys.add(question.key()); slots.add(question.answer());
                var a = question.arguments();
                String answer = switch (question.key().substring("saodg.math.question.".length())) {
                    case "order" -> ""+(a.get(0)+a.get(1)*a.get(2));
                    case "equation" -> ""+((a.get(2)-a.get(1))/a.get(0));
                    case "area" -> ""+(a.get(0)*a.get(1));
                    case "addition" -> ""+(a.get(0)+a.get(1));
                    case "square" -> ""+(a.get(0)*a.get(0));
                    case "average" -> ""+((a.get(0)+a.get(1)+a.get(2))/3);
                    case "integral_linear" -> ""+(a.get(1)*a.get(0)*a.get(0)/2);
                    case "integral_constant" -> ""+(a.get(0)*a.get(1));
                    case "ode_linear" -> (a.get(0)/2)+"x² + "+a.get(1);
                    case "ode_constant" -> a.get(0)+"x + "+a.get(1);
                    default -> throw new AssertionError(question);
                };
                assertEquals(answer,question.options().get(question.answer()));
            }
        }
        assertEquals(1000,variants.size()); assertEquals(10,keys.size()); assertEquals(Set.of(0,1,2),slots);
    }
    @Test void thirdCorrectAnswerClearsBeforeEitherBonusAndWrongBasicCanRetry() {
        var state = new MathChallenge(20); long revision = state.revision();
        assertFalse(state.answer(revision,(state.questions().get(0).answer()+1)%3).correct());
        assertEquals(0,state.question()); assertTrue(state.revision()>revision);
        assertThrows(IllegalStateException.class,()->state.answer(revision,0));
        clear(state); assertTrue(state.completed()); assertTrue(state.awaitingBonus()); assertEquals(0,state.bonuses());
        assertThrows(IllegalStateException.class,()->state.answer(state.revision(),state.questions().get(3).answer()));
    }
    @Test void eachOptionalAnswerIsOneShotAndFifthRewardDoesNotDependOnFourth() {
        var state = new MathChallenge(21); clear(state); state.startBonus(state.revision());
        long revision = state.revision();
        assertFalse(state.answer(revision,(state.questions().get(3).answer()+1)%3).bonus());
        assertEquals(4,state.question()); assertThrows(IllegalStateException.class,()->state.answer(revision,0));
        assertTrue(state.answer(state.revision(),state.questions().get(4).answer()).bonus());
        assertTrue(state.finished()); assertTrue(state.completed()); assertEquals(1,state.bonuses());
        assertThrows(IllegalStateException.class,()->state.answer(state.revision(),0));
        assertThrows(IllegalStateException.class,()->state.startBonus(state.revision()));
    }
    @Test void skipPreservesBaseAndAnyPreviouslyEarnedBonus() {
        var a = new MathChallenge(8); clear(a); a.skipBonus(a.revision());
        assertTrue(a.completed()); assertTrue(a.finished()); assertEquals(0,a.bonuses());
        assertEquals(a.state(),new MathChallenge(a.state()).state());
        var b = new MathChallenge(9); clear(b); b.startBonus(b.revision());
        b.answer(b.revision(),b.questions().get(3).answer()); b.skipBonus(b.revision());
        assertEquals(1,b.bonuses()); assertTrue(b.finished()); assertEquals(b.state(),new MathChallenge(b.state()).state());
    }
    @Test void savedSessionAndChoicesRemainStableAndIndependentAcrossInstances() {
        var a = new MathChallenge(23); var independent = new MathChallenge(23); clear(a); a.startBonus(a.revision());
        a.answer(a.revision(),a.questions().get(3).answer()); var restored = new MathChallenge(a.state());
        assertEquals(a.questions(),restored.questions()); assertEquals(a.state(),restored.state());
        assertEquals(0,independent.question()); assertEquals(0,independent.bonuses());
        restored.answer(restored.revision(),restored.questions().get(4).answer());
        assertEquals(2,restored.bonuses()); assertEquals(1,a.bonuses());
    }
    @Test void malformedSavedStateCannotManufactureEarlyBonus() {
        assertThrows(IllegalArgumentException.class,()->new MathChallenge(new MathChallenge.State(1,2,2,false,false,1)));
        assertThrows(IllegalArgumentException.class,()->new MathChallenge(new MathChallenge.State(1,4,5,false,false,0)));
        assertThrows(IllegalArgumentException.class,()->new MathChallenge(new MathChallenge.State(1,5,5,false,false,0)));
    }
}
