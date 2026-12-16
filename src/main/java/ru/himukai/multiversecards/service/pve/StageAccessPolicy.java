package ru.himukai.multiversecards.service.pve;

import ru.himukai.multiversecards.infra.config.pve.PveContentLoader;
import ru.himukai.multiversecards.infra.db.pve.PveCampaignRepository;

import java.time.Instant;
import java.util.List;

/** Enforces the ordered-unlock, defeat-lock, and cooldown gates before a fight starts. */
public final class StageAccessPolicy {
    public enum Denial { NONE, PREVIOUS_STAGE_NOT_CLEARED, LOCKED_AFTER_DEFEAT, COOLDOWN }

    public Denial check(List<PveContentLoader.Stage> orderedStages,
                        PveCampaignRepository.CampaignState progress,
                        String stageId, Instant now) {
        int index = indexOf(orderedStages, stageId);
        if (index < 0) throw new IllegalArgumentException("Unknown stage: " + stageId);
        if (index > 0) {
            var previous = progress == null ? null : progress.stages().get(orderedStages.get(index - 1).id());
            if (previous == null || previous.victories() == 0 || previous.lockedAfterLoss()) {
                return Denial.PREVIOUS_STAGE_NOT_CLEARED;
            }
        }
        var state = progress == null ? null : progress.stages().get(stageId);
        if (state == null) return Denial.NONE;
        if (state.lockedAfterLoss()) return Denial.LOCKED_AFTER_DEFEAT;
        if (state.cooldownUntil() != null && now.isBefore(state.cooldownUntil())) return Denial.COOLDOWN;
        return Denial.NONE;
    }

    private static int indexOf(List<PveContentLoader.Stage> stages, String id) {
        for (int i = 0; i < stages.size(); i++) if (stages.get(i).id().equals(id)) return i;
        return -1;
    }
}
