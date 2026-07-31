package com.sahayak.agent;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What the smart router hands to the tiny local brain.
 *
 * isSimple() == true means "a 3B model answering in one or two sentences is
 * fine here". Getting that wrong is not a performance detail: a person saying
 * they feel hopeless must never be met with a two-line greeting-bot reply.
 */
class ProviderRoutingTest {

    private void tiny(String message) {
        assertTrue(ProviderAccessService.isSimple(message),
                () -> "should stay on the free local brain: \"" + message + "\"");
    }

    private void fullEngine(String message) {
        assertFalse(ProviderAccessService.isSimple(message),
                () -> "should escalate to the full engine: \"" + message + "\"");
    }

    @Test
    void smallTalkStaysOnTheFreeLocalBrain() {
        tiny("hi");
        tiny("hello there");
        tiny("good morning");
        tiny("how are you");
        tiny("kaise ho");
        tiny("thanks!");
    }

    @Test
    void feelingsGoToTheFullEngine() {
        fullEngine("i feel really stuck lately");
        fullEngine("I am feeling sad today");
        fullEngine("i'm so lonely");
        fullEngine("been very anxious this week");
        fullEngine("i am depressed");
        fullEngine("everything feels hopeless");
        fullEngine("my grandfather died last month");
        fullEngine("going through a breakup");
    }

    @Test
    void philosophyGoesToTheFullEngine() {
        fullEngine("what makes life meaningful");
        fullEngine("is there free will");
        fullEngine("tell me your philosophy of happiness");
        fullEngine("does god exist");
        fullEngine("what is consciousness");
        fullEngine("is morality objective");
    }

    /** Word stems must cover their endings — \\b(philosoph)\\b never matches "philosophy". */
    @Test
    void wordStemsMatchTheirLongerForms() {
        fullEngine("philosophy");
        fullEngine("depression");
        fullEngine("anxiety");
        fullEngine("grieving");
        fullEngine("motivation");
        fullEngine("confused");
        fullEngine("ethics");
        fullEngine("existential");
        fullEngine("inspiring");
        fullEngine("regretting it");
    }

    @Test
    void questionsAndActionsStillEscalate() {
        fullEngine("what's the weather in Delhi?");
        fullEngine("post this on LinkedIn");
        fullEngine("remind me in 2 hours");
        fullEngine("how many commits do I have");
    }

    @Test
    void longMessagesAreNeverSimple() {
        fullEngine("a".repeat(400));
    }
}
