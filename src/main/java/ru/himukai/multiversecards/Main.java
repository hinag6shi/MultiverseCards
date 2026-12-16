package ru.himukai.multiversecards;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.cdimascio.dotenv.Dotenv;
import okhttp3.OkHttpClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.telegram.telegrambots.longpolling.TelegramBotsLongPollingApplication;
import org.telegram.telegrambots.longpolling.util.TelegramOkHttpClientFactory;
import ru.himukai.multiversecards.bot.KeyedExecutor;
import ru.himukai.multiversecards.bot.TelegramBot;
import ru.himukai.multiversecards.dialogue.DialogueMachine;
import ru.himukai.multiversecards.dialogue.PostgresDialogueSessionStore;
import ru.himukai.multiversecards.commands.AboutCommand;
import ru.himukai.multiversecards.commands.AuthorCommand;
import ru.himukai.multiversecards.commands.CardsCommand;
import ru.himukai.multiversecards.commands.HelpCommand;
import ru.himukai.multiversecards.commands.NameCommand;
import ru.himukai.multiversecards.commands.StartCommand;
import ru.himukai.multiversecards.commands.UpgradeCommand;
import ru.himukai.multiversecards.commands.MenuCommand;
import ru.himukai.multiversecards.commands.ProfileCommand;
import ru.himukai.multiversecards.commands.DailyBonusCommand;
import ru.himukai.multiversecards.commands.pve.PveCommand;
import ru.himukai.multiversecards.core.CommandDispatcher;
import ru.himukai.multiversecards.core.CommandRegistry;
import ru.himukai.multiversecards.domain.card.UpgradeRules;
import ru.himukai.multiversecards.infra.config.CardJsonLoader;
import ru.himukai.multiversecards.infra.config.UpgradeBalanceLoader;
import ru.himukai.multiversecards.infra.config.pve.PveContentLoader;
import ru.himukai.multiversecards.infra.db.Database;
import ru.himukai.multiversecards.infra.db.PostgresCardTemplateRepository;
import ru.himukai.multiversecards.infra.db.PostgresPlayerRepository;
import ru.himukai.multiversecards.infra.db.pve.PostgresPveCampaignRepository;
import ru.himukai.multiversecards.domain.pve.BattleEngine;
import ru.himukai.multiversecards.service.pve.PveService;
import ru.himukai.multiversecards.service.CardCatalog;
import ru.himukai.multiversecards.service.CardUpgradeService;
import ru.himukai.multiversecards.service.DefaultCardCatalog;
import ru.himukai.multiversecards.service.DefaultPlayerService;
import ru.himukai.multiversecards.service.PlayerService;
import ru.himukai.multiversecards.service.DailyBonusService;
import ru.himukai.multiversecards.service.DailyBonusReminderService;
import ru.himukai.multiversecards.service.SlotMachine;
import org.telegram.telegrambots.client.okhttp.OkHttpTelegramClient;
import org.telegram.telegrambots.meta.api.methods.send.SendDice;
import java.time.Clock;
import java.util.concurrent.ThreadLocalRandom;

import java.net.InetSocketAddress;
import java.net.Proxy;
import java.util.function.Supplier;

public final class Main {

    private static final Logger log = LoggerFactory.getLogger(Main.class);

    /** Сколько игроков бот обрабатывает параллельно; соединений с БД должно хватать на всех */
    private static final int USER_LANES = 8;

    private Main() {
    }

    public static void main(String[] args) throws Exception {
        // .env можно не заводить — тогда берём настройки из переменных окружения
        Dotenv env = Dotenv.configure().ignoreIfMissing().load();

        String botToken = env.get("BOT_TOKEN");
        if (botToken == null || botToken.isBlank()) {
            throw new IllegalStateException("Не задана переменная BOT_TOKEN.");
        }

        OkHttpClient httpClient = createHttpClient(env);

        // Сначала перестаём принимать апдейты, потом разбираем очередь и в конце закрываем БД
        try (Database database = Database.connect(env);
             KeyedExecutor executor = new KeyedExecutor(USER_LANES)) {

            ObjectMapper mapper = new ObjectMapper();
            var templates = CardJsonLoader.load(mapper);
            var upgradeBalance = UpgradeBalanceLoader.load(mapper);
            UpgradeRules upgradeRules = new UpgradeRules(upgradeBalance);
            new PostgresCardTemplateRepository(database.dataSource()).synchronize(templates);
            CardCatalog catalog = new DefaultCardCatalog(templates);
            log.info("Загружено шаблонов карточек: {}", templates.size());

            var playerRepository = new PostgresPlayerRepository(database.dataSource());
            PlayerService players = new DefaultPlayerService(playerRepository, catalog);
            var pveContent = loadPveContent(mapper, templates);
            var pveRepository = new PostgresPveCampaignRepository(database.dataSource());
            var pveService = new PveService(pveContent, pveRepository, players, upgradeRules,
                    new BattleEngine(), ThreadLocalRandom.current());
            var dialogueSessionStore = new PostgresDialogueSessionStore(database.dataSource(), mapper);
            var dialogueMachine = new DialogueMachine(dialogueSessionStore);
            CardUpgradeService cardUpgrades = new CardUpgradeService(playerRepository, upgradeBalance);
            Clock clock = Clock.systemUTC();
            DailyBonusService dailyBonuses = new DailyBonusService(playerRepository, clock,
                    () -> ThreadLocalRandom.current().nextInt(20, 41));
            var bonusTelegramClient = new OkHttpTelegramClient(httpClient, botToken);
            SlotMachine slotMachine = chatId -> {
                try {
                    var message = bonusTelegramClient.execute(
                            SendDice.builder().chatId(String.valueOf(chatId)).emoji("🎰").build());
                    // sendDice returns as soon as Telegram accepts the message; give its client animation time to finish.
                    Thread.sleep(3_500);
                    return message.getDice().getValue();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("Ожидание анимации 🎰 прервано", e);
                } catch (Exception e) {
                    throw new IllegalStateException("Не удалось запустить 🎰", e);
                }
            };
            CommandDispatcher dispatcher = new CommandDispatcher(
                    createRegistry(players, upgradeRules, cardUpgrades,
                            new DailyBonusCommand(dailyBonuses, slotMachine, clock),
                            new PveCommand(pveContent, pveRepository, players, pveService, upgradeRules, clock)));
            try (TelegramBot bot = new TelegramBot(botToken, dispatcher, httpClient, executor, players,
                    dialogueMachine, dialogueSessionStore)) {
                try (TelegramBotsLongPollingApplication application =
                             new TelegramBotsLongPollingApplication(ObjectMapper::new, () -> httpClient)) {
                    application.registerBot(botToken, bot);
                    try (DailyBonusReminderService reminders = new DailyBonusReminderService(
                            playerRepository, clock, bot::sendDailyBonusReminder)) {
                        reminders.start();
                        log.info("Бот запущен");
                        Thread.currentThread().join();
                    }
                }
            }
        }
    }

    private static CommandRegistry createRegistry(PlayerService players, UpgradeRules upgradeRules,
                                                 CardUpgradeService cardUpgrades, DailyBonusCommand dailyBonus,
                                                 PveCommand pve) {
        CommandRegistry registry = new CommandRegistry();
        return registry.register(
                new HelpCommand(registry, players),
                new AuthorCommand(players),
                new AboutCommand(players),
                new NameCommand(players),
                new CardsCommand(players, upgradeRules),
                new UpgradeCommand(cardUpgrades),
                new StartCommand(players),
                new MenuCommand(players),
                new ProfileCommand(players),
                dailyBonus,
                pve
        );
    }

    private static PveContentLoader.Content loadPveContent(ObjectMapper mapper,
                                                            java.util.List<ru.himukai.multiversecards.domain.card.CardTemplate> templates) throws java.io.IOException {
        try (var campaign = resource("pve/campaigns/sanrio.json");
             var enemies = resource("pve/enemies/enemies.json")) {
            return PveContentLoader.load(campaign, enemies,
                    templates.stream().map(card -> card.id().value()).collect(java.util.stream.Collectors.toSet()), mapper);
        }
    }

    private static java.io.InputStream resource(String name) {
        var stream = Main.class.getClassLoader().getResourceAsStream(name);
        if (stream == null) throw new IllegalStateException("PvE resource not found: " + name);
        return stream;
    }

    private static OkHttpClient createHttpClient(Dotenv env) {
        boolean proxyEnabled = Boolean.parseBoolean(env.get("PROXY_ENABLED", "false"));
        if (!proxyEnabled) {
            log.info("HTTP proxy disabled");
            return new TelegramOkHttpClientFactory.DefaultOkHttpClientCreator().get();
        }

        String host = env.get("PROXY_HOST", "127.0.0.1");
        int port = Integer.parseInt(env.get("PROXY_PORT", "2080"));
        Proxy proxy = new Proxy(Proxy.Type.HTTP, new InetSocketAddress(host, port));
        Supplier<OkHttpClient> creator =
                new TelegramOkHttpClientFactory.HttpProxyOkHttpClientCreator(() -> proxy, () -> null);
        log.info("HTTP proxy enabled: {}:{}", host, port);
        return creator.get();
    }
}
