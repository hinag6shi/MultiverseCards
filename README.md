# Multiverse Cards 🃏

Коллекционная игра в Telegram: игрок собирает карты Sanrio, улучшает их и проходит PvE-кампанию. Проект написан на Java и хранит игровые данные в PostgreSQL.

## Основные возможности

- Регистрация, профиль и коллекция карт.
- Усиление HP, ST и DF за золото или осколки.
- Ежедневный бонус с Telegram-анимацией слота и напоминанием о доступной награде.
- Кампания Sanrio из пяти этапов, сохраняемые HP отряда, бои, награды и прогресс.
- Краткая статья Википедии для поддерживаемых персонажей.
- Регистрация и переименование как сохраняемый диалоговый сценарий.

## Дополнительные баллы

Оценка ниже — аудит репозитория, а не уже выставленные преподавателем баллы.

| Критерий | Статус и оценка | Подтверждение и демонстрация |
|---|---|---|
| Telegram-бот (+2) | Реализован, подтверждено **2/2** | [Main](src/main/java/ru/himukai/multiversecards/Main.java), [TelegramBot](src/main/java/ru/himukai/multiversecards/bot/TelegramBot.java), [CommandDispatcher](src/main/java/ru/himukai/multiversecards/core/CommandDispatcher.java). Запустить бота и показать `/start`, `/menu`, `/cards`. |
| Возможности Telegram (+2) | Реализованы, подтверждено **2/2** | Inline-клавиатуры и callback query, фото карт, редактирование текстовых сообщений, `sendDice` и покадровое редактирование боя в [TelegramBot](src/main/java/ru/himukai/multiversecards/bot/TelegramBot.java) и [PveCommand](src/main/java/ru/himukai/multiversecards/commands/pve/PveCommand.java). Тесты: [PveCommandTest](src/test/java/ru/himukai/multiversecards/commands/pve/PveCommandTest.java). Показать коллекцию, бонус и бой в Telegram. |
| Внешние источники и API (+1) | Частично, подтверждено **0/1** | [MediaWikiCharacterInfoService](src/main/java/ru/himukai/multiversecards/wiki/MediaWikiCharacterInfoService.java) подключён к [CardsCommand](src/main/java/ru/himukai/multiversecards/commands/CardsCommand.java): краткая статья, ссылка, RU/EN fallback, TTL-кеш и ограничения HTTP; есть [mock-тесты](src/test/java/ru/himukai/multiversecards/wiki/MediaWikiCharacterInfoServiceTest.java). [CommonsGalleryService](src/main/java/ru/himukai/multiversecards/wiki/CommonsGalleryService.java) получает Commons imageinfo и лицензионные метаданные, но не подключён к Telegram-галерее; лицензии реальных изображений не подтверждены. Потенциально **+1** после интеграции и проверки галереи. |
| Git и CI (+2) | Частично, подтверждено **1/2** | Ветки, осмысленные коммиты, PR и [GitHub Actions](.github/workflows/maven.yml) на push/PR есть; CI выполняет `mvn clean verify`. [PR #16–27](https://github.com/hinag6shi/MultiverseCards/pulls?q=is%3Apr+is%3Amerged) относятся к декомпозиции и интеграции задачи 5; ранее выполненные задачи не следует считать разработанными в рамках этих PR. В GitHub нет подтверждённых независимых code review. Потенциально ещё **+1** после независимого ревью. |
| Модульные тесты и покрытие (+2) | Частично, подтверждено **1/2** | [JUnit 5](pom.xml), 139 тестов в `mvn clean verify`, JaCoCo: **57,34% строк**, **46,07% ветвей**. Проверены ключевые правила боя, наград, FSM, JSON и граничные случаи; [тесты движка](src/test/java/ru/himukai/multiversecards/domain/pve/BattleEngineTest.java) и [диалогов](src/test/java/ru/himukai/multiversecards/dialogue/DialogueMachineTest.java). PostgreSQL IT в [PostgresPveCampaignRepositoryIT](src/test/java/ru/himukai/multiversecards/infra/db/pve/PostgresPveCampaignRepositoryIT.java) требуют запущенной БД; запуск в этой среде не состоялся. Потенциально ещё **+1** после успешного воспроизводимого IT-прогона в CI. |
| Техническая сложность (+2) | Реализована, подтверждено **2/2** | [DialogueMachine](src/main/java/ru/himukai/multiversecards/dialogue/DialogueMachine.java) использует таблицу `(состояние, тип события)`, [PostgresDialogueSessionStore](src/main/java/ru/himukai/multiversecards/dialogue/PostgresDialogueSessionStore.java) сохраняет сессии, предусмотрены контекстный `/help`, подсказки, `/cancel` и устаревшие callbacks. Код разделён на `bot`, `commands`, `dialogue`, `domain`, `service`, `infra`. Схема FSM ниже; [тесты](src/test/java/ru/himukai/multiversecards/dialogue/DialogueMachineTest.java). |
| Деплой (+1) | Не реализован, **0/1** | [Docker Compose](docker-compose.yml) поднимает только локальный PostgreSQL. Production-хостинг и автоматическое обновление приложения не обнаружены. |

**Подтверждено: 8 из 12 баллов. Потенциал после выполнения отмеченных условий: до 12 из 12.** Это оценка по доступным доказательствам, не гарантия начисления.

## Игровая концепция

Коллекционные карточки имеют вселенную, редкость, готовые характеристики и изображение. Игрок может получить дубликат; он превращается в один осколок. Враги кампании хранятся отдельно и не являются коллекционными картами.

## Карточки, характеристики и усиления

Каталог находится в `src/main/resources/cards/`, правила улучшения — в `src/main/resources/balance/upgrade-rules.json`.

| Редкость | Множитель при подготовке каталога | Цена улучшения в осколках |
|---|---:|---:|
| COMMON | ×1 | 20 |
| UNCOMMON | ×2 | 17 |
| RARE | ×4 | 14 |
| EPIC | ×8 | 11 |
| MYTHIC | ×16 | 8 |
| LEGENDARY | ×32 | 5 |
| DIVINE | ×64 | 2 |

В карточный JSON записываются готовые HP/ST/DF; игра повторно множитель редкости не применяет. Усиление добавляет HP 2,5%, ST 3,5% или DF 3% от готовой характеристики. Значение округляется до целого, для ненулевой характеристики минимум равен 1. Максимум — 21 улучшение на карту. Золотая цена задаётся `C(n) = C0 + a·n + b·n²`; текущие `C0=100`, `a=25`, `b=10` остаются предварительным балансом.

## Коллекция и профиль

`/cards` открывает коллекцию по вселенным; кнопки листают страницы и открывают карту с оригинальным локальным изображением, характеристиками, кнопкой улучшения и разделом «О персонаже». Wikipedia-справка показывается отдельным текстовым сообщением; возврат снова открывает исходную карточку. Если статья не найдена или API недоступно, бот сообщает об этом. Изображение файла карточки не заменяется API-изображением.

Профиль показывает Telegram ID и баланс. Имя можно задать при `/start` и изменить через `/name`.

## Ежедневный бонус

Первый бонус доступен через 24 часа после регистрации, последующие — через 24 часа после предыдущего получения. Готовый бонус не истекает и не накапливается. Игрок выбирает «Золото» или пока не реализованные «Крутки»; получение золота расходует попытку, заглушка круток — нет.

Для золота бот отправляет `sendDice` 🎰 и начисляет: 777 — 200 коинов, BAR BAR BAR — 100, тройные ягоды — 75, лимоны — 50, прочие результаты — случайные 20–40. Пока бонус доступен, бот отправляет не более одного напоминания за 24 часа; отметка сохраняется в PostgreSQL.

## PvE-кампания

Рабочий JSON-контент первой кампании находится в `src/main/resources/pve/campaigns/sanrio.json`, каталог противников — в `src/main/resources/pve/enemies/enemies.json`. Размер отряда — две карты; этапы конфигурируются JSON и проходят по порядку. Игрок выбирает принадлежащие ему карты Sanrio, может сменить состав перед боем, а состояние отряда и кампании сохраняется между перезапусками.

Инициатива случайна. Первая сторона атакует целиком; затем, если противник жив, отвечает. Отряд наносит `max(1, сумма ST живых карт − DF врага)`. Враг отдельно атакует каждую живую карту с уроном `max(1, ST врага − DF карты)`. Промах с вероятностью 5% отменяет атаку целой стороны. При поражении HP отряда восстанавливается, а этап блокируется до повторного прохождения предыдущей главы. После пятой победы по этапу действует двухчасовой cooldown; это ограничение независимо от блокировки после поражения.

Обычный и элитный этап дают золото и не более одной случайной карты из настроенного списка. Босс гарантирует карту из заданного пула и может дополнительно выдать одну карту по шансу. Повторная награда защищена от дубликатов операции в БД. Карты противников, их усиление и выдача из кампании не реализованы.

```mermaid
flowchart LR
    Menu[Меню PvE] --> Campaign[Выбор кампании]
    Campaign --> Stages[Плитки этапов]
    Stages --> Formation[Выбор отряда]
    Formation --> Validate{Размер и доступ проверены}
    Validate -->|Да| Battle[Бой по раундам]
    Battle --> Outcome{Результат}
    Outcome -->|Победа| Reward[Золото и возможная карта]
    Reward --> Progress[Прогресс, победы и cooldown]
    Progress --> Next[Следующий этап или повтор]
    Outcome -->|Поражение| Restore[Восстановить HP и применить блокировку]
    Restore --> Stages
```

## Внешние API и изображения

`MediaWikiCharacterInfoService` запрашивает Wikipedia Action API только при открытии справки, использует RU/EN статьи, ограниченный timeout, размер ответа и TTL-кеш. Mock HTTP-тесты не требуют сети в CI.

`CommonsGalleryService` отдельно реализует поиск Commons, imageinfo, extmetadata, кеш и проверку URL/лицензионных полей. Этот сервис не подключён к команде Telegram; фактическое получение трёх проверенных изображений на персонажа и отображение галереи не подтверждены. Поэтому балл за готовую галерею не заявлен.

```mermaid
flowchart LR
    Card[Карточка в Telegram] --> CardsCommand[CardsCommand]
    CardsCommand --> Info[MediaWikiCharacterInfoService]
    Info --> Wiki[Wikipedia Action API]
    Info --> Cache[(TTL-кеш)]
    CardsCommand -->|текст статьи и ссылка| User[Игрок]
    Commons[CommonsGalleryService] -. отдельный, не подключённый UI-сервис .-> CommonsAPI[Wikimedia Commons API]
```

## Команды бота

| Команда | Назначение |
|---|---|
| `/start` | Регистрация или открытие меню |
| `/menu` | Главное меню |
| `/help [команда]` | Список команд или описание выбранной |
| `/about`, `/author` | Информация о проекте и авторах |
| `/name <имя>` | Переименование |
| `/profile` | Профиль игрока |
| `/cards` | Коллекция; карточки, справка, переходы доступны кнопками |
| `/upgrade <id> <hp\|st\|df> <gold\|shards>` | Улучшение характеристики |
| `/daily` | Ежедневный бонус |
| `/pve` | Кампании; дальше — кнопочная навигация |
| `/cancel` | Отмена активного диалога |

## Архитектура

```mermaid
flowchart LR
    Telegram[Telegram Bot API] <--> Bot[TelegramBot: транспорт]
    Bot --> Queue[KeyedExecutor: последовательность по игроку]
    Queue --> Dispatcher[CommandDispatcher и CommandRegistry]
    Dispatcher --> Commands[Команды]
    Commands --> Services[Сервисы и игровые сценарии]
    Services --> Domain[Карточки, бой, правила, FSM]
    Services --> Repos[Репозитории]
    Repos --> DB[(PostgreSQL)]
    Main[Main: сборка зависимостей] --> Bot
    Main --> Services
    JSON[JSON-каталоги и баланс] --> Main
    Commands --> Wiki[Wikipedia Action API]
```

Транспорт отвечает за Telegram Update/Response, клавиатуры и сообщения. Предметные правила расположены в `domain` и `service`; PostgreSQL реализован в `infra.db`. Команды используют интерфейсы сервисов и репозиториев.

## Конечный автомат диалогов

FSM обслуживает регистрацию и переименование. Состояние, контекст, revision и срок регистрации сохраняются в `dialogue_sessions`; при рестарте сессия восстанавливается. `/help`, подсказки, `/cancel` и устаревшие callbacks обрабатываются с учётом состояния.

```mermaid
stateDiagram-v2
    [*] --> IDLE
    IDLE --> AWAITING_REGISTRATION_NAME: Start
    AWAITING_REGISTRATION_NAME --> REGISTERED: корректное имя
    REGISTERED --> AWAITING_RENAME: Callback(rename)
    AWAITING_RENAME --> REGISTERED: новое имя
    AWAITING_REGISTRATION_NAME --> IDLE: Cancel / Back / timeout
    AWAITING_RENAME --> IDLE: Cancel / Back
    IDLE --> IDLE: Help / подсказка
    AWAITING_REGISTRATION_NAME --> AWAITING_REGISTRATION_NAME: Help / подсказка
    REGISTERED --> REGISTERED: Help / подсказка
    AWAITING_RENAME --> AWAITING_RENAME: Help / подсказка
```

## База данных и сохранение

Flyway применяет последовательные миграции `V1`–`V6`. Игровые профили, карточки, ежедневный бонус, PvE-прогресс/HP/награды и диалоги переживают перезапуск.

```mermaid
erDiagram
    players ||--o{ player_cards : owns
    card_templates ||--o{ player_cards : template
    players ||--o{ pve_campaign_progress : advances
    pve_campaign_progress ||--o{ pve_campaign_formation : selects
    pve_campaign_progress ||--o{ pve_campaign_card_hp : tracks
    pve_campaign_progress ||--o{ pve_stage_progress : records
    pve_campaign_progress ||--o{ pve_reward_claims : grants
    players {
        bigint id PK
        text name
        bigint cash
        boolean daily_bonus_available
        timestamptz daily_bonus_available_at
        timestamptz daily_bonus_reminded_at
    }
    card_templates {
        text id PK
        text name
        text universe
        text rarity
        int base_hp
        int base_st
        int base_df
    }
    player_cards {
        bigint player_id FK
        text template_id FK
        int hp_boost
        int st_boost
        int df_boost
        int shards
    }
    pve_campaign_progress {
        bigint player_id FK
        text campaign_id
        text current_stage_id
    }
    pve_campaign_formation {
        bigint player_id FK
        text campaign_id
        text template_id FK
        smallint slot
    }
    pve_campaign_card_hp {
        bigint player_id FK
        text campaign_id
        text template_id FK
        int hp
        int max_hp
    }
    pve_stage_progress {
        bigint player_id FK
        text campaign_id
        text stage_id
        smallint victories
        timestamptz cooldown_until
        boolean locked_after_loss
    }
    pve_reward_claims {
        bigint player_id FK
        uuid reward_key
        text campaign_id
        text stage_id
    }
    dialogue_sessions {
        bigint user_id PK
        text state_key
        jsonb context_json
        bigint revision
        timestamptz expires_at
    }
```

## Тестирование и покрытие

Запуск: `mvn -B clean verify`. В этой проверке: **139 тестов, 0 ошибок, 0 падений**. JaCoCo 0.8.14: **57,34% строк**, **46,07% ветвей**, **65,91% методов**, **86,32% классов**. Отчёт создаётся в `target/site/jacoco/`; CI сохраняет отчёты как артефакты.

PostgreSQL integration tests находятся в `PostgresPveCampaignRepositoryIT` и запускаются отдельно:

```bash
docker compose up -d
PVE_POSTGRES_IT=true mvn -B -Dtest=PostgresPveCampaignRepositoryIT test
```

Они покрывают миграции с чистой схемы и с версии 3, идемпотентность PvE-наград и резервирование напоминаний. В этом аудите отдельный запуск не прошёл: PostgreSQL на `localhost:5432` был недоступен. Эти IT не входят в обычный Surefire набор `mvn clean verify`.

## Git и непрерывная интеграция

`.github/workflows/maven.yml` запускается на `push`, `pull_request` и вручную: устанавливает Java 25, проверяет сообщения коммитов и выполняет `mvn -B clean verify`. Секреты и сборочные артефакты исключены через `.gitignore`; `.env` не отслеживается.

PR #26 интегрировал задачу 5 в `main`, PR #27 — исправления интерфейса и обратной связи. PR #16–25 разделили части работы задачи 5 на ветви; не следует трактовать их как первоначальные PR ранних задач. Проверка GitHub PR review не обнаружила независимых отзывов на код. Не все изменения задач 1–4 можно приписывать конкретному автору только по поздним PR.

## Технологический стек

- Java 25, Maven.
- TelegramBots Long Polling 9.5.0 и Telegram Bot API.
- PostgreSQL 17, HikariCP, Flyway.
- JUnit 5.13.4, Maven Surefire 3.5.3, JaCoCo 0.8.14.
- Wikimedia Action API для справочного текста; Commons-клиент пока отдельно от UI.

## Сборка и запуск

Нужны Java 25, Maven, Docker и Docker Compose. Проверить Docker можно командами `docker --version` и `docker compose version`.

1. Создать локальную конфигурацию: `cp .env.example .env`.
2. Заполнить `BOT_TOKEN` и `DB_PASSWORD`; включить `PROXY_ENABLED=true` и задать адрес прокси, только если он требуется сети.
3. Запустить PostgreSQL: `docker compose up -d`.
4. Запустить бота: `mvn exec:java`.

При старте Flyway применяет миграции, затем загружаются карточки и PvE JSON. Не публикуйте `.env` и токены.

## Деплой

Production-размещение и автоматическое обновление не настроены. `docker-compose.yml` предназначен для локального PostgreSQL, это не деплой бота.

## Распределение задач и авторы

По плану проекта Сергей (`hinag6shi`) и Олеся (`0leacs`) совместно выполняли задачи 1–4. В задаче 5 план распределил между Сергеем движок боя, хранение прогресса и FSM, а между Олесей — контент, Wiki/Commons и навигацию; фактические коммиты показывают участие обоих авторов в интеграции и исправлениях. Сопоставление обязанностей и фактического Git-вклада см. в [`FirstPlanMultiverseCards.md`](FirstPlanMultiverseCards.md) и истории PR.

- Сергей — [@hinag6shi](https://github.com/hinag6shi).
- Олеся — [@0leacs](https://github.com/0leacs).

Авторство исторических коммитов не менялось этим README; ретроспективная декомпозиция PR задачи 5 отдельно оговорена выше.

## Ограничения и дальнейшее развитие

- Распознавание статьи Википедии ограничено фиксированной таблицей персонажей; текст и ссылки загружаются по запросу.
- Commons gallery не доступна из Telegram, изображения/лицензии вживую не принимались.
- Нет коллекционных карт врагов, гачи и магазина; «Крутки» остаются заглушкой.
- Ручная приёмка текущего бота в Telegram в этом аудите не проводилась.
- Не подтверждены production-хостинг и автоматический деплой.

## Дополнительная документация

- [План задач и принятый игровой контракт](FirstPlanMultiverseCards.md)
- [Инструкция по db-tool](db-tool/README.md)
- [Использование db-tool](db-tool/USAGE.md)
- [Последние PR проекта](https://github.com/hinag6shi/MultiverseCards/pulls)
- [GitHub Actions](https://github.com/hinag6shi/MultiverseCards/actions/workflows/maven.yml)
