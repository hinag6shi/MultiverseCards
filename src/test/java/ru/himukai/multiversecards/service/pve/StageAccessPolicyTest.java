package ru.himukai.multiversecards.service.pve;

import org.junit.jupiter.api.Test;
import ru.himukai.multiversecards.infra.config.pve.PveContentLoader;
import ru.himukai.multiversecards.infra.db.pve.PveCampaignRepository;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class StageAccessPolicyTest {
    private final StageAccessPolicy policy = new StageAccessPolicy();
    private final Instant now = Instant.parse("2026-12-16T18:00:00Z");
    private final List<PveContentLoader.Stage> stages = List.of(stage("one"), stage("two"));

    @Test void firstStageIsAvailableAtStart() {
        assertEquals(StageAccessPolicy.Denial.NONE, policy.check(stages, null, "one", now));
    }

    @Test void nextStageRequiresPreviousVictory() {
        assertEquals(StageAccessPolicy.Denial.PREVIOUS_STAGE_NOT_CLEARED,
                policy.check(stages, progress(Map.of()), "two", now));
        assertEquals(StageAccessPolicy.Denial.NONE,
                policy.check(stages, progress(Map.of("one", new PveCampaignRepository.StageState(1, null, false))), "two", now));
        assertEquals(StageAccessPolicy.Denial.PREVIOUS_STAGE_NOT_CLEARED,
                policy.check(stages, progress(Map.of("one", new PveCampaignRepository.StageState(1, null, true))), "two", now));
    }

    @Test void defeatLockAndCooldownAreIndependentGates() {
        var previousCleared = new PveCampaignRepository.StageState(1, null, false);
        assertEquals(StageAccessPolicy.Denial.LOCKED_AFTER_DEFEAT,
                policy.check(stages, progress(Map.of("one", previousCleared,
                        "two", new PveCampaignRepository.StageState(5, now.minusSeconds(1), true))), "two", now));
        assertEquals(StageAccessPolicy.Denial.COOLDOWN,
                policy.check(stages, progress(Map.of("one", previousCleared,
                        "two", new PveCampaignRepository.StageState(5, now.plusSeconds(1), false))), "two", now));
        assertEquals(StageAccessPolicy.Denial.NONE,
                policy.check(stages, progress(Map.of("one", previousCleared,
                        "two", new PveCampaignRepository.StageState(5, now, false))), "two", now));
    }

    private static PveContentLoader.Stage stage(String id) {
        return new PveContentLoader.Stage(id, "e", "NORMAL", id, 0, 0, List.of(), List.of());
    }

    private static PveCampaignRepository.CampaignState progress(Map<String, PveCampaignRepository.StageState> states) {
        return new PveCampaignRepository.CampaignState("one", List.of(), Map.of(), states);
    }
}
