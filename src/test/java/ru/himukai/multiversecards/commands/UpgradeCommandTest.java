package ru.himukai.multiversecards.commands;

import org.junit.jupiter.api.Test;
import ru.himukai.multiversecards.domain.card.TemplateId;
import ru.himukai.multiversecards.service.CardUpgradeService;

import static org.junit.jupiter.api.Assertions.assertEquals;

class UpgradeCommandTest {

    @Test
    void rendersSpentRemainingAndNextUpgradeResources() {
        String text = UpgradeCommand.successMessage(new TemplateId("sanrio_kuromi_common"),
                new CardUpgradeService.UpgradeReceipt(100, 0, 900, 20, true, 20, 135));

        assertEquals("""
                Карточка усилена: sanrio_kuromi_common.
                Потрачено: 💰 100 коинов · 🔹 0 осколков
                Осталось: 💰 900 коинов · 🔹 20 осколков
                Следующее улучшение: 🔹 20 осколков / 💰 135 коинов""", text);
    }
}
