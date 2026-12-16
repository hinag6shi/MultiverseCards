package ru.himukai.multiversecards.dialogue;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class DialogueMachineTest {
    @Test void registrationFlowsThroughExplicitStatesAndPersistsContext() {
        var store = new MemoryStore();
        var machine = new DialogueMachine(store);
        assertEquals(DialogueState.AWAITING_REGISTRATION_NAME,
                machine.dispatch(9, new DialogueEvent.Start()).session().state());
        var outcome = machine.dispatch(9, new DialogueEvent.Text("  Alex  "));
        assertEquals(DialogueState.REGISTERED, outcome.session().state());
        assertEquals("Alex", outcome.session().context().get("name"));
        assertEquals("register", store.find(9).orElseThrow().context().get("intent"));
    }

    @Test void sessionCanBeRestoredAfterMachineRestart() {
        var sharedStore = new MemoryStore();
        new DialogueMachine(sharedStore).dispatch(10, new DialogueEvent.Start());
        DialogueSession restored = new DialogueMachine(sharedStore).dispatch(10, new DialogueEvent.Text("Mina")).session();
        assertEquals(DialogueState.REGISTERED, restored.state());
        assertEquals("Mina", restored.context().get("name"));
    }

    @Test void cancelHelpAndHintsAreContextual() {
        var machine = new DialogueMachine(new MemoryStore());
        assertTrue(machine.dispatch(11, new DialogueEvent.Help()).message().contains("/start"));
        machine.dispatch(11, new DialogueEvent.Start());
        assertTrue(machine.dispatch(11, new DialogueEvent.Help()).message().contains("имя"));
        assertTrue(machine.dispatch(11, new DialogueEvent.Cancel()).accepted());
        assertEquals(DialogueState.IDLE, machine.dispatch(11, new DialogueEvent.Text("unexpected")).session().state());
    }

    @Test void staleCallbacksAreRejected() {
        var machine = new DialogueMachine(new MemoryStore());
        var registered = machine.dispatch(12, new DialogueEvent.Start());
        var result = machine.dispatch(12, new DialogueEvent.Callback(registered.session().revision() - 1, "rename"));
        assertFalse(result.accepted());
        assertEquals(DialogueState.AWAITING_REGISTRATION_NAME, result.session().state());
    }

    @Test void registeredUserCanRenameAndReturnToRegisteredState() {
        var store = new MemoryStore();
        var machine = new DialogueMachine(store);
        var registered = new DialogueSession(14, DialogueState.REGISTERED, Map.of(), 3, null);
        store.save(registered);
        var prompt = machine.dispatch(14, new DialogueEvent.Callback(3, "rename"));
        assertEquals(DialogueState.AWAITING_RENAME, prompt.session().state());
        var renamed = machine.dispatch(14, new DialogueEvent.Text("New Name"));
        assertEquals(DialogueState.REGISTERED, renamed.session().state());
        assertEquals("New Name", renamed.session().context().get("name"));
    }

    @Test void registrationTimeoutReturnsToIdle() {
        var store = new MemoryStore();
        store.save(new DialogueSession(13, DialogueState.AWAITING_REGISTRATION_NAME, Map.of(), 1, Instant.now().minusSeconds(1)));
        var result = new DialogueMachine(store).dispatch(13, new DialogueEvent.Text("late"));
        assertFalse(result.accepted());
        assertEquals(DialogueState.IDLE, result.session().state());
    }

    private static final class MemoryStore implements DialogueSessionStore {
        private final Map<Long, DialogueSession> data = new HashMap<>();
        @Override public Optional<DialogueSession> find(long id) { return Optional.ofNullable(data.get(id)); }
        @Override public void save(DialogueSession session) { data.put(session.userId(), session); }
    }
}
