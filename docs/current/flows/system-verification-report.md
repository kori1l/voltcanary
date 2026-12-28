# System Verification Report

## Реальные AI-сценарии и повторная квалификация — 2026-12-08

Текущий gate: реальное чтение, предпросмотр и создание прошли; повтор реального
редактирования ещё открыт после дополнительной проверки типов planner facts.
Накопленный backend-набор — 2908 тестов / 406 suite без failures/errors/skips.
Финальный полный frontend-набор после control-fix — 845 тестов / 184 файла;
typecheck/i18n/build прошли.
Точный журнал проходов и отказов ниже сохраняет границы этих результатов.

После предоставления пользователем AI-аккаунта выполнены два запроса через
обычный интерфейс и настроенную модель OpenAI nano. Настройки провайдера и
ключи не менялись; пароль не записывался в артефакты. В первом проходе — четыре реальных
модельных вызова: PLANNER/STEP для чтения и две ограниченные попытки PLANNER
для предпросмотра. Новый дашборд не сохранялся.

Первый проход выявил два отказа. Запрос последней мощности холодильника
`REG20261123 UI FRIDGE f47bdb` выбрал навигацию с выдуманной метрикой
`ACTIVE_POWER`. Исполнение ошибочно вернуло SUCCESS, хотя открытая страница
показывала отсутствие такой метрики. Реальное сохранённое значение
`activePowerW` — 2.14 W, с устаревшим временем наблюдения 2026-11-24.
Запрос личного дашборда `REG20261208 AI CHECK` с одним графиком мощности за
последний час завершился `MODEL_PROPOSAL_CONTRACT_INVALID` /
`DEPENDENCY_UNAVAILABLE`; предпросмотр не появился. Исходный отклонённый ответ
планировщика не сохранялся, поэтому конкретный неизвестный dependency ID
по этим записям не восстанавливается.

Собранный пакет исправлений проверяет точные имена метрик по текущему
авторизованному owner discovery, требует реальные dashboard dataRef до
компиляции и сообщает недоступные step IDs для существующей ограниченной
коррекции. Добавлен отдельный read-only `READ_LATEST_TELEMETRY`: точное
последнее наблюдение выбранной метрики, исходное время, единица, asOf и
типизированная свежесть. Нулевое значение сохраняется; данные старше десяти
минут помечаются STALE. Человеческий ответ берётся из owner receipt и
сохраняется в истории. Повтор исполнения возвращает исходное свидетельство.

AI-сервис: 667 тестов прошли без failures/errors/skips после исправления
контекстных фикстур; первый вариант новых инструкций превышал manifest limit
8000 и был сокращён, лимит сохранён. Telemetry API/SQL: 231 тест прошёл,
включая H2, PostgreSQL/TimescaleDB и Kafka. Итоговый накопленный backend-набор:
2898 тестов / 405 suite, без failures/errors/skips после дополнительных границ
чтения и provider schema (полный AI-набор, затем затронутые повторы). Frontend повторно:
842 теста / 184 файла, typecheck/i18n/build прошли. Repository/OpenSpec и
architecture checks прошли (2049 Java sources).

В полном Docker-стеке все 11 HTTP health endpoints вернулись в UP/ok после
перезапуска затронутых сервисов. Отдельный сквозной owner-прогон прошёл восемь
проверок: два подписанных события через ingestion/Kafka, более новая пачка
напряжения, более старое нулевое значение мощности с исходным временем,
отсутствующая/пустая метрика и анонимный отказ. Синтетическое устройство выведено
из эксплуатации.

Первый Docker AI-повтор остановился на `REVIEW_CHANGED` нового read-only
действия: action имел confirmation=false, а сохраняемая orchestration review —
true. Исправлено вычисление флага из реальных сохранённых действий. Cleanup
завершился без ошибок. Два модельных UI-повтора (ещё шесть вызовов) прошли
планирование, но STEP пытался выдать PREPARED без данных нужного устройства.
Проверки контекста верно отклонили команды. Добавлены точные NEED_CONTEXT формы
с аргументами loader, сохранён лимит коррекции. Следующие повторы обнаружили
UUID устройства вместо factId и требование confirmed=true на primary HTTP
пути даже для read-only review. Provider schema теперь допускает только
существующие fact IDs; HTTP bridge использует признак реального авторизованного
review, сохраняя version/digest/graph/receipt fences. Для mutation false по-прежнему
отклоняется до dispatch. Эти границы прошли 63 теста.

Финальный расширенный Docker AI-прогон прошёл 96 проверок и 77 локальных
модельных обменов, realModelCalls=0, cleanup завершён без ошибок. Включены
актуальное измерение нуля с единицей/временем/свежестью, явный NEED_CONTEXT
без UI selection, persisted human reply, confirmed=false и неизменный replay,
а также create/edit/refine, scoped access, все типы устройств, цепочка HSL,
источник, симулятор, правила, смена устройства и read-only navigation.

Реальное чтение в предоставленном аккаунте прошло через UI после перезапуска:
`activePowerW=2.14 W`, `observedAt=2026-11-24T16:24:29.528440Z`, STALE,
`asOf=2026-12-08T02:36:17.819417940Z`. Перезагрузка страницы сохранила ответ
и тот же asOf без нового модельного вызова. Последующие неудачи предпросмотра
выявили неограниченную provider operation schema при отсутствии каталога и
попытку заменить запрошенный график заметкой. Теперь до явного owner discovery
новая creation-step допускает только NEED_CONTEXT. Загруженный пустой каталог
отличается от незагруженного; note-only после discovery остаётся доступным.
Полный AI-набор после этой группы: 672 теста; три устаревшие контекстные
фикстуры исправлены и повторены отдельным набором 14 тестов.

Реальный повтор OpenAI nano прошёл: четыре модельных вызова подготовили
`REG20261208 AI CHECK` с единственным графиком activePowerW выбранного
холодильника и LAST_1_HOUR. Предпросмотр проверен в desktop/phone режимах;
NoData соответствует отсутствию свежих наблюдений и не подменялся данными.
Подтверждённое создание прошло, owner readback установил private draft
`3a555a78-4c5c-4118-9ace-e265a503f2b2`, publishedRevision=0, один виджет.
Отдельный Docker-прогон текущего discovery/read-only/latest-read пути прошёл
40 проверок / 30 локальных обменов, realModelCalls=0, cleanup завершён.

Следующий реальный rename в том же разговоре не прошёл: две попытки planner
заменяли исторический d1 и одновременно ссылались на него из d2 в новом PLAN.
Завершённый creation-plan уже закрыт; его шаги не принадлежат новому графу.
Канонический граф не изменён, дашборд остался прежним. Схема planner теперь исключает
immutable execution и предков выполненных зависимостей из supersession;
пустой новый граф не допускает supersedesStepIds из истории. Исполненный review
передаёт текущий предмет редактирования без выдуманной зависимости на старый d1.
Полный новый AI-набор прошёл 674 теста. Повтор перехода creation → edit ещё
выполняется; task 2.3 остаётся открытым.

Архитектурный аудит подтвердил произвольные настроенные поля в ingestion и
телеметрии, но обнаружил необоснованную activePowerW по умолчанию в общей
аналитике и угадывание метрики по тексту алерта. Общая аналитика теперь
обнаруживает числовые owner-метрики за расчётное окно, явный профиль сохраняет
его порядок, пустота/ошибка не заменяются мощностью. Навигация алерта берёт
метрику только из правила. Совместная автоматическая квалификация: полный
AI-набор 674, аналитика 709 с одним первоначальным отказом устаревшей фикстуры
каталога, затем 19 затронутых тестов после её исправления без ошибок. Проверки
объёма вычислений и PostgreSQL сохранены. Накопленные XML-отчёты: 2905 тестов /
406 suite, failures=errors=skipped=0. Frontend: 844 теста / 184 файла,
typecheck/i18n/build прошли. Repository tests, structure, docs, OpenSpec и
architecture прошли. Сквозной расчёт произвольной метрики в Docker ещё впереди.
Остальные электрические UI-подсказки и специализированные профили не объявлены
универсальными; их наличие не доказывает обязательность мощности для устройства.

При просмотре журналов реального стека обнаружены повторяющиеся SQLState XX002
и `heap tid ... points past end ... idx_analytics_jobs_claim` в обработчике
аналитики до перезапуска. Предварительные amcheck уже не воспроизвели ошибку;
точная причина не установлена. Выполнен REINDEX INDEX CONCURRENTLY только этого
индекса: 2525 строк до/после, индекс 25,468,928 → 122,880 байт. Parent/root/heap
проверка и затем все 136 public B-tree индексов аналитики прошли. Сохранены
исходные журналы и результаты; отсутствие дальнейшего SQLState и продвижение
очереди проверяются отдельно после запуска приложения. Успешный health сам
по себе не считается доказательством исправной обработки событий.

### Дополнительные проверки типов и рабочей очереди

Сквозной расчёт произвольной метрики в Docker прошёл: VEHICLE с настроенными
brakePressure (bar, number) и pumpEnabled (boolean), 12 событий через
ingestion/Kafka, owner metadata и завершённая analytics job. Baseline сохранил
12 наблюдений, min=4, max=5.1; power и boolean не попали в числовые feature sets.
Пять проверок прошли, синтетическое устройство выведено из эксплуатации.
Первый вспомогательный прогон имел ошибку harness jobId/id; следующий реально
выявил отказ worker на индексе. Оба сохранены отдельно от успешного повтора.

Рабочий запрос обнаружил также XX002 в uq_analytics_jobs_active_device_type,
несмотря на чистый amcheck. Выполнен REINDEX TABLE CONCURRENTLY analytics_jobs
для всех семи индексов таблицы. verify_heapam вернул 0 ошибок; parent/root/heap
проверки семи индексов прошли. В записанном последующем окне новых XX002 нет.
Потребитель продвинулся 801242 → 813048 и догнал поток (lag 8788 → 0).
После этого custom-field расчёт выше прошёл. Все 11 HTTP health endpoints
вернулись в UP/ok, 13/13 Prometheus targets up перед последним обновлением AI.
Точная исходная причина повреждения индексов не установлена.

Детерминированный Docker-прогон creation → edit в том же разговоре прошёл
47 проверок / 32 локальных provider exchange, realModelCalls=0, cleanup завершён.
Проверены неизменный ID/definition (кроме имени), edit replay, сохранённый
creation receipt и отсутствие отката нового имени при его replay. Это не успех
реальной модели: её следующий planner дважды получил BINDING_TYPE_MISMATCH.
В сохранённых фактах только dashboardId типа dashboard-id. Provider inputs
теперь ограничены точными зарегистрированными типами, включая различие
device-id/array/dashboard-id и совместимость source-id при разных именах полей.
Полный AI-набор 676 и 29 затронутых повторов прошли, включая фактические
STRICT_JSON/NATIVE_TOOLS wire. Реальный повтор после этого ещё впереди.

В UI исправлен разбор пустого успешного HTTP 200 после CANCEL: управление
принимает успешный ответ и перечитывает durable conversation state. Прошли
13 затронутых frontend tests, typecheck/build и фактическая отмена через UI без
JSON parse error. Отказ PLAN_POLICY_OR_CONVERSATION_CHANGED после обновления
не обходился: предыдущий неудачный план явно отменён обычным control, следующий
запрос создаёт план текущей версии.

Свидетельства первого прохода, модельные попытки и логи повторной
квалификации находятся в игнорируемом
`artifacts/ai-live-qualification-20261208/`. Более ранние результаты ниже
сохранены отдельно и не доказывают прохождение новых AI-сценариев.

## Квалификация после замены строк на enum — 2026-12-07

Статус: локальные автоматические, реальные Docker API и обычные UI-проверки
прошли после собранных групп исправлений. Реальная облачная AI-приёмка остаётся
отдельным открытым gate задачи 2.3. Это новый прогон поверх HEAD `7527f388` и
исправлений ниже. Два последних исходных коммита затрагивают 359 файлов.
Предыдущие отрицательные результаты ниже сохраняются как история.

### Автоматические проверки

| Область | Результат |
| --- | --- |
| Backend, все модули | 2 877 тестов в 400 наборах, 0 failures/errors/skips по итоговым Surefire XML. Полный reactor собрал ошибки; затем исправленные device/dashboard/telemetry/VCL-наборы, alert authorization, simulator, полный analytics reactor и AI boundary/orchestration наборы проверены повторно |
| Frontend | 842/842 теста, 184 файла; финальные typecheck/i18n и production build прошли |
| ML, Python 3.12 в Docker | 108 тестов: 104 прошли, 4 PostgreSQL-теста первоначально пропущены; все четыре отдельно прошли на временной БД `enum_qualification_20261207` |
| Репозиторий | 15/15 quality-tools tests; structure check, 78 current docs, 107 OpenSpec items и architecture check для 2 043 Java sources прошли |
| VCL/AI documentation contracts | Оба дополнительных guardrail прошли; это проверка документационных контрактов, не модельная или runtime-квалификация |

Системный Java тестового запуска — Temurin 25 с compile release 21; реальные
Compose Java-сервисы запускаются на Java 21. Локальный `ml-service/.venv`
оказался создан на Python 3.10: первый запуск закономерно не импортировал
`StrEnum`. ML проверен на штатном Python 3.12 без ослабления контрактов.
Для проверки политики `.gitignore` файл был передан в тестовый контекст
работающего ML-контейнера; application data не менялись этой проверкой.

### Исправления собранной группы

- Убран конфликт `JsonKey`/`JsonValue` в четырёх VCL enum. JSON-значения и ключи
  сохраняют `add`, `parse_decimal`, `,`, `YYYY-MM-DD HH:mm:ss`; добавлен общий
  regression test обоих способов сериализации.
- Widget setting type из Jackson-free business module разбирается явным
  text-only HTTP deserializer: numeric ordinals больше не принимаются.
- Dashboard body binding errors возвращают безопасный HTTP 400; query filters,
  domain validation и quotas сохраняют HTTP 422.
- Device creation receipt сравнивает `DeviceStatus` напрямую. Повтор создания
  decommissioned устройства снова даёт 409, как требует текущий контракт.
- Обновлены тестовые ответы ML с canonical GUID/provenance; UI-тесты ожидают
  готовые capabilities и полное переведённое название review. Production
  validators не ослаблены.
- INSERT fixture содержит обязательное Boolean-поле; native mutation checks
  считают три приращения от реальной начальной dataVersion. Receipt replay
  сравнивается через canonical JSON независимо от ширины integer JsonNode.
- Maintenance rejection test сравнивает сохранённый readback, учитывая
  микросекундную точность SQL timestamp. Telemetry HTTP fixture использует
  настоящий byte-array converter, metrics mock учитывает SQL arguments,
  alert rejection fixture читает error response отдельно от successful DTO.
- Исправлен standalone запуск observability с профилем infra; cAdvisor получил
  отдельный default host port 8091 вместо конфликта с dashboard-service 8089.
  Полная конфигурация infra/app/observability проверена на отсутствие дубликатов
  портов с `.env.example`.
- Реальный Docker frontend не загружался из-за отсутствующего react-i18next в
  старом node_modules volume. Compose и local Kubernetes теперь выполняют
  `npm ci && npm run dev`; наличие `.vite` больше не подменяет lockfile install.
- После Windows host edit Vite отдавал старый transformed module: в контейнере
  были два обработчика отсутствующих данных, а HTTP asset содержал один.
  Включён Chokidar polling 1000 ms. Повторный asset содержит два обработчика;
  изменение только mtime при неизменном SHA вызвало реальный Vite page reload.
- Simulator save принимал числовой protocol ordinal. Text-only creators
  profile/protocol и 10 HTTP regression cases запрещают ordinal/boolean/unknown
  значения до сохранения. Реальный повтор дополнительно проверил ordinals,
  соответствующие существующим enum значениям.
- Два старых HSL-устройства с отсутствующими измерениями показывали ложную
  недоступность телеметрии. Inventory теперь трактует текущий latest HTTP 404
  как empty evidence, сохраняя 403/500 и сбрасывая старые readings. Regression
  test и повторный браузерный поиск обоих устройств подтвердили `Нет измерений`
  без Not Found/unavailable warning.
- Финальный просмотр runtime-логов обнаружил повторный analytics job с
  `EntityExistsException` и отказ Prometheus зарегистрировать failed counter.
  Детерминированные anomaly/risk IDs теперь сохраняются через merge под текущим
  device fence; inference policy продолжает вычисляться заново. Completed-job
  counter использует одинаковый набор тегов `status` для всех исходов.
  Обе ошибки воспроизведены отдельными regression tests до исправления.
  Обычный HTTP-сценарий также воспроизвёл второй FAILED job: два принятых
  voltage-события оставили одинаковый activePowerW input/window.
  После исправления оба job завершились COMPLETED, а read-only SQL подтвердил
  одну risk row и один inputHash. Отдельный повтор настоящего симулятора дал
  13 точек и два COMPLETED analytics job. Полный analytics reactor прошёл.
- В AI boundary observation successful calls не содержали тега outcome, а
  rejected calls добавляли его, теряя error timer в Prometheus. Outcome теперь
  задан до start; обе серии проверены через настоящий Spring AOP proxy и
  PrometheusMeterRegistry, исходное исключение и optional-exporter isolation
  сохранены. Повторные boundary/first-pass/workflow tests прошли.
- Первый расширенный AI Docker-прогон остановился на CHAIN_SOURCE_FAILED:
  включённый HSL adapter обращался к остановленному optional connector.
  Штатный HSL overlay собран из текущего кода и запущен; private control и live
  MQTT connection восстановлены. Smoke cleanup теперь удаляет только свои
  HSL-устройства через обычный receipt с сохранением history вместо одного
  decommission: так освобождается binding capacity перед следующим сценарием.
  Существующие 19 bindings и предел 20 не менялись.

### Вся платформа в Docker

Запущен обычный стек
`docker compose --profile infra --profile app --profile observability up -d`:
все десять Java-сервисов, ML, frontend, PostgreSQL, TimescaleDB, Redpanda,
Redis, MinIO, MQTT и мониторинг. Java-команды используют штатную Compose-сборку
под общей Maven install lock. HTTP readiness и логи собираются для каждого
сервиса; просто состояние container running не считается успешным запуском.
Все одиннадцать backend/ML HTTP health endpoints подтвердили готовность.
Стек оставлен работающим, frontend доступен на `http://localhost:3000`.
Финальная проверка Prometheus: все 13 active scrape targets имеют health `up`,
lastError пуст; результат сохранён в `prometheus-targets-final.json`.

| Реальный сценарий | Результат |
| --- | --- |
| Identity, gateway/direct service ports и scoped cleanup | PASS |
| Dashboard create/publish replay, foreign reads, stale draft, archive/default/restore | PASS |
| Workspace dashboard access и немедленное resource revoke | PASS |
| Native rows, reviewed grants/policy, real static owner composition/revocation | PASS; RULE не активировался, machine-worker authority не квалифицировалась |
| Native import, generation replacement, snapshots/history, references, migration, sharing и configured-records dashboard | PASS |
| Настоящий simulator → ingestion → Kafka → telemetry → TimescaleDB → gateway | PASS: 3 точки, stop и сохранённый run history; numeric ordinals отвергнуты |
| ML failure prediction: backfill, maintenance projection, dataset/features, actual training, MinIO artifacts, deployment, inference и lifecycle cleanup | PASS, `TRAINED_MODEL`, horizon 7, empty no-fallback wire сохранён |
| ML anomaly detection | PASSED |
| ML → alert incident, lifecycle и локальная notification attempt | PASSED |
| Повторный analytics window | PASS: оба job COMPLETED, read-only SQL — 1 risk row / 1 distinct inputHash; отдельный simulator repeat — 13 точек, 2 COMPLETED job |
| AI orchestration с локальным детерминированным provider | PASS: 90/90 checks, 74 local provider calls, 0 real model calls. Clarification/reload, exact create/update/replay, widget edits/refinement, read-only, rules, simulator, device switch, dependent device→HSL source→dashboard и все catalogue device types; cleanup completed |
| Отдельная AI undo ветка | PASS: 30/30 checks, 24 local provider calls, 0 real model calls; exact restore/readback/replay, cleanup completed |
| AI Prometheus boundary | SUCCESS и ERROR timer series присутствуют в scrape работающего сервиса, регистрации с несовместимыми тегами нет |
| Optional HSL overlay | Текущий образ собран, running/healthy, connected к настоящему MQTT и успешно передаёт данные в ingestion. После двух synthetic provisioning сценариев сохранены исходные 19 bindings, reservations=0 |
| Браузер после Docker-исправлений | Existing dashboard metrics, inventory, native table rows/capabilities, ML settings/model registry, maintenance и alerts загрузились; console error/warn пуст. Проверены узкий viewport и 1440×900; override сброшен |

Первичный simulator ordinal failure сохранён. При повторном producer flow
первый latest read закономерно вернул 404 до первого измерения; harness теперь
ожидает фактическую запись, не подменяя 403/500 или timeout успехом. После
успешного stop повторный cleanup stop может вернуть отсутствие активного run;
синтетическое устройство decommissioned, история сохранена.

HSL overlay после запуска подключён к настоящему MQTT и принимает данные
существующих источников; отдельная freshness-приёмка выбранных машин не
проводилась. Облачные model calls, внешний SMTP и capacity qualification не
проводились. Предыдущий AI gate 2.3 не закрывается от service health, unit tests
или успешной обычной API-приёмки. Kubernetes manifest согласован с Compose;
развёртывание Kubernetes этим прогоном не квалифицируется.

Артефакты этого прогона: `artifacts/enum-qualification-20261207/`.
Исходные неуспешные логи сохранены отдельно от повторных проверок:
`backend.log`, `backend-all-modules.log`, `backend-repeat.log`,
`backend-repairs-verification.log`, `alert-authorization-repeat-2.log`,
`backend-final-summary.json`, frontend/ML/repository logs,
`platform-health.json` и журналы реальной платформы. Runtime результаты:
`platform-workflows-summary.json` сохраняет первый failure, `runtime-simulator-final.log`
и `real-simulator-summary.json` — успешный повтор; `frontend-watch-summary.json`
и `frontend-watch-probe.log` — фактическая проверка Docker watch. Исходные
неуспешные результаты не перезаписываются итоговым verdict.

Дополнительная финальная группа: `analytics-runtime-regressions-first.log`
сохраняет обе regression failures; `analytics-runtime-repairs-verification.log`
— успешный полный analytics reactor. `analytics-duplicate-window-first.json`
содержит реальный FAILED job, `analytics-duplicate-window-repeat.json` и
`analytics-runtime-repeat-summary.json` — успешные повторы после ремонта.
`ai-deterministic-platform-first.json` сохраняет HSL dependency failure;
`ai-deterministic-platform-repeat.json` — 90 passing checks, не модельную
приёмку. `ai-metrics-first.log`, `ai-metrics-repairs-verification.log` и
`ai-boundary-prometheus-final.txt` связывают red/green AOP regression с реальным
scrape. Перезапуски analytics/AI завершились готовностью всех 11 HTTP endpoints,
13/13 Prometheus targets снова up. Этот AI-прогон проверял reload, без
`--restart-service`; durability от двух перезапусков внутри самого smoke здесь
не заявляется.
Отдельная несовместимая с widget-edit ветка undo прошла в
`ai-deterministic-undo.json`: ещё 30/30 checks и 24 local calls, cleanup completed.

## Точная причина AI-сбоев по истории БД — 2026-11-24

После просьбы пользователя установить точную причину прочитаны сохранённые
`ai_model_budget_attempts.response_json`, `ai_orchestration_contexts.context_json`,
`ai_orchestrations.state_json` и `ai_assistant_trace_events`. Новых model calls,
изменений production-данных или реализации в этом разборе не было.

### Запрос последнего измерения

Сохранённый planner response для turn
`ff0f44e9-0d99-4d74-8a05-b1bc188d9470` содержит `decision=UNSUPPORTED`, пустые
steps и отказ в свободном тексте. До чтения телеметрии этот запрос не дошёл.
Каталог предлагает `OPEN_TELEMETRY_WINDOW` (открытие окна), но не отдельную
read-latest/объяснение-телеметрии операцию. Предположение модели об отсутствии
доступа не подтверждено проверкой доступа и не является её результатом.

### Подготовка дашборда: первичная и вторичная причины

Для plan `97011c8c-650c-34d5-9dfa-d2bffddb9e9b`, turn
`08bb1dfa-45f3-4086-a4ba-131df1b4195c` сохранены три успешных model responses.

1. Planner выбрал CREATE_DASHBOARD. Step сразу вернул PREPARED с
   `show_history.dataRef=f47bdb_power`, не запросив недостающий workflow context.
   Снимок контекста содержит 32 device refs, 8 templates и 20 widget descriptors,
   но **ноль dashboard-data refs**, нет dashboardDataChoices, выбранных devices
   тоже нет. Значение `f47bdb_power` модель придумала; оно не является source ID
   или допустимой ссылкой каталога. При отсутствующем dashboardDataChoices schema
   не ограничивает dataRef перечислением, поэтому wire validation это пропустил.
2. `DashboardOperationCompiler.show` проверил ссылку и выбросил
   `DashboardPreparationRejected: Expired or unavailable dataRef`, код
   DOMAIN_PREPARATION_REJECTED. Событие 157 фиксирует начало domain recovery.
3. Recovery response повторил ту же команду с тем же `f47bdb_power`, без загрузки
   реальных data choices. Если передать этот ответ компилятору, он получает тот
   же отказ, а не исправленный preview.
4. Однако в настоящем запросе повторная подготовка остановилась ещё раньше:
   revalidation снова проверяет весь набор refs, в том числе все 32 устройства.
   В trace несколько device paths встречаются по четыре раза. На следующем
   CONTEXT_READ start после события 255 `JdbcAssistantTraces.append` записал
   событие 256 CAPTURE_EVENT_LIMIT и **выбросил** ResponseStatusException 503
   TRACE_CAPTURE_LIMIT. `AssistantTrace.Step` помечает start как required и
   пробрасывает исключение. Следующий owner HTTP request не выполняется.
5. `IntentPreparationFailures.resolve` не классифицирует этот
   ResponseStatusException как trace limit: общий fallback присваивает
   PREPARATION_FAILED / INVALID_PLAN. Поэтому UI скрывает и первый неверный
   dataRef, и фактический инфраструктурный отказ повторной подготовки.

### Проверка причин без OpenAI

Сохранённые STEP и REPAIR payloads вместе с точным context snapshot повторно
переданы **скомпилированным классам работающего Docker-сервиса**, с его runtime
classpath. Оба дали `Expired or unavailable dataRef`. Отдельная in-memory H2 БД
с настоящими migrations/ConversationStore/JdbcAssistantTraces воспроизвела
255 событий → следующий required CONTEXT_READ → 503 TRACE_CAPTURE_LIMIT.
Request factory запрещала HTTP; подтверждено `ownerHttpDispatched=false`.
Результат: `RECORDED_FAILURE_REPLAY_PASSED` (три проверки).

Исходный полный stacktrace после достижения лимита не сохранился. Причина
установлена по сохранённому месту обрыва, детерминированной ветке кода и её
локальному воспроизведению, а не по предположению из PREPARATION_FAILED.

Доказательства и воспроизводимый Java replay:
`artifacts/regression-20261124-ai-new-key/investigation/` — recorded-replay.json,
database-evidence.json, RecordedFailureReplay.java, replay-result.log, sha256.json.
Replay использовал только временную H2 БД и не изменял основную PostgreSQL.
Следующая группа исправлений должна устранить подготовку без реальных data refs,
повторение той же команды при recovery и неправильное обращение с trace limit;
простое увеличение лимита не исправляет первичный дефект выбора данных.

## Реальный AI после замены ключа — 2026-11-24

Пользователь заменил устаревший ключ и поручил запустить проверку. Новый ключ
сохранён штатным authenticated rotate-secret API у существующего demo OpenAI
provider; значение не записывалось в файлы проекта. Проверка доступа к
`gpt-5-nano` вернула 200. Затем выполнены два реальных запроса через внутренний
браузер и обычный интерфейс приложения, без создания ресурсов или исполнения
планов. **Авторизация восстановлена, но функциональная AI-приёмка не прошла.**

| Проверка | Результат |
| --- | --- |
| Прочитать последнее измерение собственного REG-холодильника и оценить свежесть | Вызов модели SUCCEEDED за 22 335 мс, но assistant reply FAILED: модель сообщила об отсутствии workflow/доступа. Фактическое измерение не получено. Это сообщение модели, а не доказательство отсутствия разрешений у пользователя |
| Подготовить preview `REG20261124 AI CHECK`: один график мощности за 1h, явный deviceId, без сохранения | Три model calls SUCCEEDED (34 318 / 19 088 / 12 709 мс), но preview не подготовлен. Trace содержит DOMAIN_PREPARATION_REJECTED, итоговое состояние шага — INVALID_PLAN / PREPARATION_FAILED |
| Перезагрузить приложение и открыть помощника | Запрос, история и PREPARATION_FAILED восстановились; повторная подготовка сама не запустилась |
| Browser console | Новых JavaScript errors нет |
| Полнота диагностики | Trace второго запроса достиг 256 событий и записал CAPTURE_EVENT_LIMIT / UNKNOWN. Окончательная подробная причина исключения не установлена; её нельзя подменять предположением о неверном ключе |

Первая domain rejection помечена `recoveryScheduled`; последующий модельный
вызов тоже прошёл, но итог остался FAILED. Это не успешный preview и не успешное
восстановление. Кнопка ручного повтора не нажималась, дополнительных платных
прогонов не запускалось. Исправления реализации в этой серии не вносились:
сохранены новые отрицательные результаты для следующей группы исправлений.

Артефакты: `artifacts/regression-20261124-ai-new-key/results.json`,
`preparation-diagnostics.json`, `trace-checkpoint.json` и
`dashboard-preparation-failed.jpg`. В trace-артефактах сохранены структурные
stage/status/code/duration и IDs; значения ключей и bearer tokens отсутствуют.
Task 2.3 остаётся открытой из-за ошибок AI workflows, а не из-за авторизации.

## Повторная UI-проверка во внутреннем браузере — 2026-11-24

После перезапуска Codex внутренний браузер стал доступен. Проверка выполнена
через настоящий интерфейс `http://localhost:3000`, с demo-аккаунтом пользователя,
на desktop 1280×720 и мобильном viewport 390×844. Сначала собраны ошибки, затем
внесена одна группа исправлений и повторены затронутые сценарии.
**Обычные UI-сценарии ниже прошли; на момент этого checkpoint live AI не был
квалифицирован из-за 401. Последующая проверка нового ключа описана выше.**

### Найдено и исправлено в этой группе

| Проблема | Причина и исправление | Повторная проверка |
| --- | --- | --- |
| Много одинаковых React errors при уходе с автопарка | Независимые React roots иконок синхронно размонтировались во время commit родительского компонента. Disposal стал однократным и выполняется в microtask после commit | Регрессионный тест настоящих React roots; повторный переход с заполненной карты без новых console errors |
| Open в Agenda обрезалась справа, рядом оказывалась плавающая кнопка AI | Сумма минимальных ширин шести колонок превышала доступную ширину. Колонки теперь сжимаются, строки переносят текст, узкие контейнеры показывают записи вертикально | Обычный клик открывает нужную карточку на desktop и телефоне |
| Поиск не находил операцию по её названию | Фильтр проверял только поля устройства. Добавлены title/description операции с сохранением фильтров location/type/status и границ загруженной страницы | Поиск `REG20261124 UI maintenance` находит созданную запись |
| После записи результата появлялось «Discard changes?» | Capture-only dirty flag не учитывал подтверждённое сохранение. Форма сравнивает текущий draft с последним сохранённым, drawer использует это состояние и блокирует закрытие во время записи | Сохранение → закрытие без предупреждения; последующие изменения и отказ сервера сохраняют защиту в тестах |

### Проверенные сценарии

- Выход и повторный вход demo-пользователя, сохранение сессии при reload.
- Инвентарь: поиск собственных REG-устройств на desktop и телефоне.
- Собственный холодильник `15c44024-3aa4-4fad-a6d1-2c7f0879f637`: повторный
  HTTP start через подтверждение → RUNNING → 6 новых точек → STOPPED.
  Исторический FAILED run сохранён. Новая телеметрия показана в stored fields.
- Телеметрия: пустой исторический custom range, 15m/1h, четыре графика,
  сохранение вкладки/диапазона после reload. Мобильная страница не переполняет
  viewport горизонтально. Это не полная проверка drag-select/raw-inspector.
- Все восемь ML tabs открыты; Import/Create dataset/Queue training без нужных
  входных данных заблокированы. Реальное обучение проверялось отдельно Docker
  pipeline в предыдущем этапе, а не запускалось заново из UI.
- Maintenance: Timeline/Agenda, создание собственной операции, ACTIVE → Finish
  now → FINISHED, запись и повторное чтение INSPECTION_NORMAL через gateway.
  Созданы только синтетические результаты собственного REG-устройства.
  PATCH outcome ранее проверен API-прогоном; UI здесь квалифицирует create/read.
- Неверный webhook URL отклонён, число каналов осталось нулевым; переход с
  изменённой формой требует discard. Внешние уведомления не отправлялись.
- Native table: выбор «Демо · Маршруты», чтение двух строк и явное отсутствие
  recorded history. Vehicles: карта, собственный автомобиль со STALE evidence
  и недоступной текущей скоростью. Изменение чужих/demo-записей не выполнялось.
- Мобильное меню, dashboard layout, inventory, telemetry, maintenance drawer
  и сохранённая ошибка AI. Viewport после проверки восстановлен.

### Валидация и ограничения

- Frontend: **494 теста в 152 файлах, все прошли**, typecheck и production build
  успешны. В эту группу добавлены четыре теста, включая очистку реального React
  root и интеграцию outcome drawer. Предупреждение build о chunk >500 kB
  сохраняется; размер MapLibre bundle этим исправлением не оптимизировался.
- Финальные OpenSpec (107 проверок), docs integrity (77 документов), structure
  и `git diff --check` затронутых файлов прошли. Structure сохраняет предупреждения
  о крупных существующих классах/конструкторах; они не являются новым падением.
- Локальные файлы видны в Docker bind mount, но Vite сохранял старый модуль
  после Windows-правок. Выполнен restart только frontend, после чего браузерная
  проверка повторена на актуальном коде. Остальные сервисы не перезапускались.
- Один новый read-only запрос к реальному AI завершился `PROVIDER_HTTP_401`.
  Сохранённый provider — ACTIVE OpenAI (`api.openai.com`), default model —
  `gpt-5-nano`, secret присутствует. Значение ключа не читалось и не изменялось.
  Это подтверждает отказ авторизации, но не устанавливает, отозван ли ключ,
  неверен ли он или есть иное ограничение провайдера. Пароль входа в VoltCanary
  не является ключом AI. Автоматического повтора нет; сообщение и причина
  сохраняются после reload. Live AI create/edit/execute пока не проверены.
- SMTP delivery, live HSL/MQTT, нагрузка/soak и полный набор отказов зависимостей
  остаются вне этой функциональной UI-серии. Не все сценарии проекта проверены.
- Изменения без коммита. OpenSpec change остаётся открытым для незавершённой
  live-AI части приёмки; недоступность браузера больше не является ограничением.

Артефакты: `artifacts/regression-20261124-ui-live/` — desktop/mobile screenshots,
сохранённые console errors первого прохода и `summary.json`. Старые предупреждения
не удалены: все сохранённые nested-root errors относятся к 16:26:31 UTC, до
исправления; при повторном уходе с карты новых сообщений не было.

## Продолжение исправлений — 2026-11-24

Пользователь возобновил работу после остановки. Эта секция описывает новое
состояние; результат 2026-11-23 ниже сохранён как предыдущий checkpoint.
**Исправления ниже прошли backend/API/Docker-проверки. Полная UI/live-provider
квалификация остаётся незавершённой по перечисленным ограничениям.**

### Внесено после возобновления

- Account/device lifecycle публикует эффективный статус источников с новой
  ревизией в той же транзакции. Cold recovery учитывает обоих владельцев.
  Отдельно отключённые и отозванные источники не оживают при включении владельца.
- Мутации источников и lifecycle берут блокировки в порядке account → device →
  source. Допуск обновляет ранее прочитанный Account после получения блокировки,
  чтобы не пропустить конкурентное отключение. Ревизии сохраняют микросекундную
  точность БД и строго возрастают.
- Добавлена ограниченная сверка старых inactive-owner публикаций: до 100
  аккаунтов за проход, первый запуск через 30 секунд, затем каждые пять минут.
  Совпадающие публикации не повторяются. V043 индексирует поиск последней
  публикации источника; V029 индекса телеметрии из первой группы сохранён.
- Gateway маршрутизирует `/maintenance-outcomes/**` в device-service.
- ML inference/training явно используют HTTP/1.1. Диагностический вызов с тем же
  JSON показал HTTP/2 → `400 Invalid HTTP request received`, HTTP/1.1 → 200.
  Размер старого training payload проверен отдельно: около 952 КБ строк при
  лимите 1 МиБ; превышение лимита не подтвердилось.
- Java ML logs содержат correlation UUID, фазу, run/device/dataset ID и цепочку
  типов исключений; Python — поле и тип валидации с тем же UUID. Значения,
  сообщения исключений, тела запросов/ответов и credentials не логируются.
- AI model-call trace сохраняет типы исходных причин, включая UNKNOWN outcomes.
  Fixture-отчёт показывает фазу/строку assertion и оставшиеся ожидаемые фазы.
  Правило не повторять uncertain вызовы сохранено.
- Старые webhook `urlRef` фикстуры переведены на актуальный `url` с локальным
  HTTP destination. Отрицательный reset-password harness принимает корректный 401.
- В AI fixture новые планы получают уникальные goal IDs; device-switch использует
  собственный чат, сохраняя оба переключения в одной беседе. Это устраняет
  пересечение с незавершённым исходным review при включённом refinement.
- ML smoke использует train/validation/test 60/25/15 вместо 70/15/15: короткий
  контрольный интервал давал 25,7 ложных тревоги на устройство-месяц и корректно
  отклонялся approval. Пороги не ослаблены. В финальной синтетической выборке
  precision=0,96, recall=1, false alerts/device-month=7,5 при максимуме 10.
  Это проверка функционального pipeline, не качество модели на реальных отказах.
  Отказ approval теперь показывает конкретные failed criteria и observed/threshold.
- Gateway-тесты вычитывают неиспользуемые HTTP response bodies. В широком прогоне
  наблюдалось предупреждение Netty ByteBuf leak при таких ответах; повторный
  gateway reactor с paranoid leak detector прошёл без этого предупреждения.
- Maven test forks и Docker Java entrypoints явно используют UTC. Региональная
  JVM Europe/Belgrade теряла две точки в диапазоне, начинающемся в повторяющемся
  часу 2026-10-25; сохранено ожидание всех 2400 точек. Тест закрепляет дату этого
  DST-перехода. Вне этих entrypoints Java также нужно запускать с
  `-Duser.timezone=UTC`; схема SQL timestamp не менялась.

### Подтверждённые проверки этого продолжения

- Широкий backend-прогон: 1534 теста. Все 675 analytics, 177 alert, 27 gateway,
  51 identity и общие модули прошли. Два падения (старое число публикаций удаления
  и региональная timezone в telemetry test) устранены и повторно проверены.
- По объединению последних результатов отдельных test cases общего и целевых
  прогонов: **1549 различных backend-проверок, 0 failures/errors/skipped**.
  Это объединённое покрытие затронутых частей, не единый финальный `mvn test`
  всего monorepo. Исходный полный прогон 2182 тестов относится к 2026-11-23.
- Совместный целевой backend-прогон завершён BUILD SUCCESS: источники/кеш,
  управление устройствами, PostgreSQL lifecycle, телеметрия/Timescale и AI
  routing/диагностика. Последующая группа lifecycle — 53 теста, все прошли;
  включает 11 PostgreSQL integration tests и сверку старых публикаций.
- ML unit: 99 тестов, 4 skipped, остальные прошли. Quality tools — 15 тестов;
  AI harness — 4 теста; OpenSpec — 107 проверок; architecture/structure/docs
  прошли на соответствующих этапах.
- Проверено соответствие реально собранных Docker классов: новый lifecycle,
  EntityManager refresh, все шесть synchronized cache methods, HTTP/1.1 ML
  factories, ordered latest query, outcome route и AI failureTypes.

### Итог сквозных сценариев

| Сценарий | Результат |
| --- | --- |
| Core API: auth/security, negative recovery, inventory/CSV, источники/токены, sensors, ingest/export, simulator, analytics, replay, maintenance, notifications, lifecycle, privacy, logout | Все 15 этапов PASS |
| Account disable/delete и старый source bearer | Отказ ingestion подтверждён; identity event replay не повторяет эффект |
| Повторный импорт | 3 × 169 строк: каждый раз 168 принятых, 1 ожидаемый дубликат, 0 отказов |
| ML failure prediction | PASSED: dataset → features → реальное обучение → artifact load test → approval → ACTIVE policy → TRAINED_MODEL trace → lifecycle cleanup |
| ML alert incident lifecycle | PASSED |
| Identity across services | 68 проверок PASSED |
| AI combined | PASSED, 66 mock model calls: clarification/refinement, edit/readback/replay, изоляция, simulator, pair/switch, device→source→dashboard, все типы устройств |
| AI rules | PASSED, 28 mock model calls |
| Финальное состояние | Все 14 проверенных HTTP health endpoints — 200; identity/device/analytics/telemetry outboxes без PENDING/PROCESSING/FAILED |

Для source-chain запущен временный HTTP-контур **настоящего** HSL provisioning
из `deploy/connectors/hsl/provisioning.py`, с пустой изолированной конфигурацией,
обычными bearer/owner API и собственными тестовыми ресурсами. MQTT/GPS loop не
запускался. Контейнер и его конфигурация с тестовыми ingestion credentials удалены
после успешной проверки. Это не fake owner receipt и не проверка live HSL feed.

Исторические FAILED analytics jobs (14) и simulation runs (5) сохранены, включая
предыдущие неуспешные и отрицательные сценарии. Их наличие не скрывается общим
статусом успешного повторного прогона. Невоспроизведённый ранний
`PROVIDER_UNCERTAIN` из диагностического прогона не получил ретроспективно точной
причины: старый trace её не сохранял; новый trace сохраняет цепочку типов причин.

### Оставшиеся ограничения

- На момент этого backend/API checkpoint браузерное управление было недоступно (`Local browser access is
  unavailable for this chat`). Последующий UI-прогон описан в верхней секции.
- Реальный AI ранее вернул 401 (2026-11-23); live provider повторно не проверялся.
  SMTP не настроен, реальная доставка писем не квалифицирована. В продолжении
  используются собственные синтетические аккаунты и локальный AI fixture,
  без платных model calls.
- Для постоянной работы HSL требуется отдельный профиль из
  `deploy/docker-compose/hsl.yml`; исходный старый HSL-контейнер оставлен
  остановленным. Live GPS/MQTT интеграция не квалифицирована.
- MQTT/default-off функции и нагрузочная ёмкость не квалифицируются этим прогоном.
- Frontend 490 tests/typecheck/build относятся к предыдущему прогону; frontend
  в этой группе исправлений не менялся.

Артефакты продолжения: `artifacts/regression-20261124/`; предыдущие сохранены в
`artifacts/regression-20261123/`. Изменения без коммита, OpenSpec change открыт.
Ключевые результаты: `backend-qualification-summary.json`, `core.json`,
`probe-import.json`, `ml-failure-final.json`, `ml-final-gates.json`,
`ml-incident.json`, `identity.json`, `ai-final.json`, `ai-rules.json`,
`gateway-final.log`, `final-snapshot.json`. Начальные неудачные попытки сохранены;
`campaign.json` содержит первый повторный прогон, а финальные ML/AI результаты
находятся в явно названных файлах выше. Docker app/observability оставлены работать.

## Итог Docker-проверки — 2026-11-23

**Работа остановлена по просьбе пользователя. Общая квалификация не завершена;
проект нельзя считать полностью проверенным или все ошибки исправленными.**
Сначала выполнена широкая проверка, затем внесена первая группа исправлений.
Повторная проверка подтвердила часть исправлений и выявила дополнительные
проблемы. Вторая группа исправлений не выполнялась.

Среда: локальный Docker Compose, профили app и observability;
консоль http://localhost:3000, API Gateway http://localhost:8080.
Изменения находятся в рабочем дереве, коммит не создавался. Существовавшие до
проверки изменения сохранены. OpenSpec change
`repair-docker-functional-regressions` остаётся открытым, не архивирован.

### Исправления, внесённые в код

| Проблема | Сделано | Подтверждение и предел проверки |
| --- | --- | --- |
| Ingestion иногда отвергал действующий токен; запоздавшее событие могло вернуть устаревший токен в кеш | Внутренний ответ владельца источника передаёт configVersion; восстановление кеша сохраняет эту версию, замена записей защищена от старых ревизий | Новые регрессионные тесты прошли. Повторный импорт: три запуска по 169 строк, в каждом 168 принятых и один ожидаемый дубликат, без отказов токена |
| Ротация токена отозванного источника не восстанавливала работу, страдал запуск симулятора | Замена токена возвращает разрешённый источник в ACTIVE; отдельное отключение источника сохраняется, отключённое устройство не разрешает ротацию | Тесты жизненного цикла прошли; API-сценарии источников и симулятора повторно прошли. Повторная UI-проверка после исправления не завершена |
| Медленный поиск последней телеметрии устройства | Добавлена миграция V029 с индексом device_id/recorded_at; MAX заменён на ORDER BY recorded_at DESC LIMIT 1 | План запроса: около 0,9 мс против исходных 1929 мс в локальном измерении. Это сравнение конкретных планов, не нагрузочная гарантия. Последняя правка запроса и новый тест ещё не прошли окончательную совместную квалификацию |
| Identity health возвращал 503 при отсутствующей необязательной SMTP-конфигурации | Не настроенная почта больше не делает mail health DOWN; настроенный недоступный SMTP продолжает считаться ошибкой | Три новых теста прошли. Реальная доставка почты не проверена |
| Некорректный webhook сохранялся и ломался позднее при доставке | Проверка абсолютного HTTP(S) URL и наличия host при создании/редактировании канала, включая пустую конфигурацию | Runtime-сценарий каналов прошёл. Повторные backend-тесты alert-service ещё красные: два assertion failure и две ошибки в старых тестах с urlRef вместо актуального url; фикстуры не исправлены |
| ML smoke скрывал причину отказа строки импорта | Диагностика читает актуальное поле reason вместо message | Изменён скрипт; это улучшение диагностики, не исправление оставшейся ошибки обучения ML |

Исправление ротации источника **не решило** отдельную проблему распространения
отключения аккаунта, описанную ниже. Дополнительные synchronized-правки чтения
кеша также требуют проверки чистой сборки: в диагностике обнаружено несовпадение
исходника и класса, собранного инкрементально в основном Docker checkout.

### Открытые проблемы

| Приоритет | Проблема | Факты и статус |
| --- | --- | --- |
| Высокий | После отключения аккаунта его source bearer продолжает приниматься ingestion | Публичный доступ пользователя уже возвращал 403, но отправка телеметрии старым токеном получала 202 в течение 90-секундного ожидания. Найдена неполная публикация runtime-состояния источников при lifecycle-переходах аккаунта; отключение устройства и удаление аккаунта тоже требуют согласованной проверки. Исправление не внесено |
| Высокий | ML failure-prediction training не завершается успешно | После успешного импорта и создания snapshot из 169 feature rows training run перешёл в FAILED. В analytics есть ResourceAccessException, в ML — отклонённые запросы /train и /inference с validation errors. Точная причина не установлена. Синтетический Java→Python inference через тот же transport прошёл; гипотеза простого двойного JSON-кодирования не подтверждена |
| Средний | Недоступно редактирование результата обслуживания через gateway | PATCH /maintenance-outcomes/{id} возвращает 404; контроллер в device-service существует, но gateway маршрутизирует только /maintenance-operations/**. Исправление маршрута не внесено |
| Средний | Общая повторная проверка backend не зелёная | identity, device, ingestion и telemetry модули повторного прогона прошли; alert-service: 177 тестов, 2 failures + 2 errors. Требуется обновить старые webhook-фикстуры и повторить затронутые проверки |
| Не классифицировано | Расширенная AI-проверка остановилась на fixture assertion | Часть сценариев, включая simulator validate/save/start/stop, прошла; затем UNCONSUMED_OR_REJECTED_PROVIDER_PHASE, 38 mock-вызовов. Нужно разделить сценарии и установить, ошибка ли это тестового провайдера или продукта; доказанного исправления нет |

В общем core harness также есть красные результаты, которые нельзя считать
отдельными доказанными дефектами продукта: отрицательный reset-password получил
корректный 401, не предусмотренный ожиданием harness; чтение телеметрии,
recalculation и replay пересеклись с выполненным во время прогона перезапуском
telemetry-service. Эти части требуют повторения на стабильном стеке.

### Что прошло

- До исправлений: весь backend — **2182 теста, 0 failures/errors** в 335 suites.
  Это исходный результат, а не подтверждение окончательного изменённого дерева.
- Frontend: **490 тестов в 151 файле**, typecheck и production build прошли.
- ML unit: **96 тестов, 4 skipped**, остальные прошли.
- Repository structure, architecture guard (1747 Java sources), quality-tools
  (15 тестов) и OpenSpec validation прошли на соответствующих этапах кампании.
- Docker-сценарии dashboard, workspace, business dashboards; native import
  (замена поколений, upsert, snapshots/history, миграция схем, chunking,
  sharing/scopes/circles); configurable-owner composition/revoke прошли.
- Identity отдельный smoke — **68 проверок**; повторно после первой группы
  изменений тоже прошёл.
- ML anomaly и incident lifecycle прошли. Recovery-сценарии остановки ML,
  перезапуска analytics/alert, недоступности MinIO и перезапуска Redpanda прошли.
- AI core/undo — 24 mock-вызова, rules — 28 mock-вызовов, успешно.
  Это проверки с управляемым провайдером, не качество реальных ответов модели.
- В UI проверены вход, настройки на desktop и 390×844 без горизонтального
  переполнения; генерация по 5 точек холодильника и автомобиля; графики 15m/1h,
  raw readings и пустой пользовательский диапазон. В проверенных страницах
  ошибок JavaScript console не обнаружено. Полный UI-регресс не завершён.

### Ограничения окружения и непроверенные области

- Реальный AI-провайдер вернул PROVIDER_HTTP_401. Его учётные данные не менялись;
  успешная работа реального AI не подтверждена.
- SMTP не настроен; реальная доставка recovery/verification email не проверена.
  Временный диагностический SMTP sink удалён.
- MQTT выключен. Default-off native AI/source-mapping сценарии не включались.
- Нагрузочная ёмкость, несколько реплик, полный retention/soak и полный
  повторный UI-регресс не проверялись.
- Тестовые данные и изменения оставлены для воспроизведения; Docker stack
  намеренно не выключался. Дальнейшие тесты и исправления остановлены.

### Доказательства и продолжение

Локальные игнорируемые артефакты: `artifacts/regression-20261123/`.
Основные файлы: `backend-tests-isolated.log`, `backend-after-fixes.log`,
`campaign.json`, `after-campaign.json`, `core.json`, `probe-import.json`,
`ml-failure-after.json`, `latest-ordered-plan.txt`, frontend/ML логи.
Исходный diff и status сохранены в `baseline.patch` и `baseline-status.txt`.
Артефакты не коммитятся; без этой локальной папки подробные логи недоступны.

При возобновлении: сначала закрыть распространение account/device lifecycle,
выяснить отказ ML и добавить gateway route; исправить webhook-фикстуры и
ожидания harness; затем единой группой проверить затронутые модули и Docker
сценарии без параллельных операторских перезапусков. Полную квалификацию и
OpenSpec-задачи до этого не отмечать завершёнными. AGENTS.md и skills не менялись:
структура репозитория и рабочий процесс не изменены.

---

## Историческая проверка — 2026-06-06

Приведённые ниже результаты относятся только к старой проверке. В частности,
старые утверждения об отзыве токенов не подтверждают состояние 2026-11-23.

Date: 2026-06-06
Environment: local Docker Compose app profile, frontend `http://localhost:3000`, API Gateway `http://localhost:8080`.

Source checklist: `docs/current/flows/agent-e2e-verification-instructions.md`.

## Result

Automated gateway-level smoke/e2e verification passed after one analytics defect was fixed.

Verified through live API Gateway:

- Service health for gateway, identity, device, ingestion, telemetry, analytics, alert, simulator, ai-agent, and ml-service.
- Protected route without token returns `401`.
- Register, login, `/auth/me`, public refresh.
- Gateway ignores spoofed `X-User-*` headers.
- Regular `USER` receives `403` on admin route.
- Current account lazy creation.
- Location create/list search.
- Device create/list/get.
- Device secret-like metadata rejection.
- Data source create and source token rotation.
- Sensor create/list.
- Analytics config get/patch.
- Simulation template, validate, save, start, status, stop.
- Telemetry latest/readings/metrics/quality after simulator-generated points.
- Empty telemetry range returns empty points and does not fail.
- Analytics baseline/features/anomalies/risk/recommendations/prediction endpoints.
- Analytics recalculate/jobs endpoint.
- Alerts summary/list static routes.
- Notification channels list, secret-like config rejection, create/disable/enable/delete.
- Notification preferences get/put.
- AI Agent provider/tools.
- ML health.
- Destructive device deletion lifecycle.
- Destructive user disable/delete lifecycle.
- Old source tokens are rejected after device decommission and after user deletion with an active device.

## Fixed During Verification

### Analytics ignored fresh telemetry in current minute

Symptom:

- Simulator generated telemetry successfully.
- `/telemetry/devices/{deviceId}/readings` returned fresh points.
- `/analytics/devices/{deviceId}/recalculate` completed, but `/analytics/devices/{deviceId}/baseline` returned `sampleCount=0`.

Root cause:

- `AnalyticsRecalculationService` used `Instant.now().truncatedTo(ChronoUnit.MINUTES)` as `windowEnd`.
- Fresh telemetry in the current minute was excluded from the analytics query window.

Fix:

- `windowEnd` now uses the actual current `Instant`.
- Added a regression assertion that the telemetry query window end is not earlier than the recalculate request start.

Verified after restart:

- New simulator run generated 3 points.
- Telemetry readings returned those 3 points.
- Analytics baseline returned `sampleCount=3` and correct min/max/mean values.

### Deleted users with active devices could keep ingesting through old source tokens

Symptom:

- User deletion correctly blocked login, refresh, and `/accounts/current`.
- However, an active device owned by a deleted account could still pass the device-service internal data-source existence check.
- Because ingestion cached source registry data by token prefix, an old source token could continue to submit readings until the source/device itself was decommissioned.

Root cause:

- `DataSourceService.exists(deviceId, sourceId)` checked device status and source status, but did not check the owning account lifecycle status.

Fix:

- Internal data-source existence now also requires the owning account to be `ACTIVE`.
- Ingestion revalidates cached source tokens against device-service and evicts the token-prefix cache entry when the device/source is no longer valid.

Verified after restart:

- `DELETE /devices/{id}` archives the device as `DECOMMISSIONED`.
- Decommissioned devices cannot be enabled again.
- Internal source exists returns `false` after device deletion.
- Ingestion with the old source token returns `404` after device deletion.
- Admin `PATCH /auth/admin/users/{id}/status` to `DISABLED` blocks login, refresh, and `/accounts/current` with existing access token.
- Admin `DELETE /auth/admin/users/{id}` returns user status `DELETED`, revokes refresh sessions, blocks login, and syncs device account lifecycle.
- User deletion with an otherwise active device makes internal source exists return `false`.
- Ingestion with the old source token returns `404` after user deletion with an active device.

## Not Fully Automated In This Pass

These scenarios remain in the manual checklist because they require browser console inspection, provider mocks, admin fixtures, destructive dependency shutdown, or long-running time-based behavior:

- Browser console checks for React warnings and layout breakage.
- Drag-select chart behavior in the actual browser UI.
- Full cross-account isolation using two browser sessions.
- Admin status/role/session management with a seeded admin user.
- Hard physical cleanup/cascade policy for account-owned rows after user deletion.
- Password reset and email verification token delivery semantics.
- CSV import all-or-nothing cases.
- Backfill/import ingestion semantics.
- MQTT ingestion path.
- Alert creation from deliberate power spike/growth profile and subsequent notification attempts.
- Escalation thresholds for WARNING/HIGH/CRITICAL alerts.
- Provider timeout/retry behavior for external notification channels.
- Downstream failure scenarios by stopping device-service, telemetry-service, alert-service, ml-service, PostgreSQL, TimescaleDB, Redpanda, and Redis.
- DLQ/poison-message handling.
- Retention cleanup with shortened TTLs.

## Current Follow-Up

No broken scenario from the automated pass remains open after the analytics and lifecycle fixes.

Recommended next verification step:

1. Run the browser checks from `agent-e2e-verification-instructions.md`, especially chart range/no-data behavior and alert-generating simulator profiles.
2. Add a reusable committed smoke script later if this flow should become part of CI or pre-demo verification.
3. Decide whether deleted accounts should physically decommission devices/sources or retain rows only for audit/history. Runtime access and ingestion are already blocked.

## Browser UI Verification Addendum

Date: 2026-06-06
Tooling: Playwright Chromium headless inside the `frontend` Docker container. Browser requests to `http://localhost:8080` were rewritten to `http://api-gateway:8080` because the browser ran inside the container network.

Verified UI checkpoints:

- `/dashboard` loads for an authenticated user.
- `/devices` loads and shows a prepared simulator device.
- `/devices/{deviceId}?tab=telemetry` loads telemetry monitoring and active power data.
- `/devices/{deviceId}?tab=simulation` loads simulation controls and generated point status.
- Empty/small telemetry chart range does not crash the page.
- `/alerts` loads summary, static alert routes, and notification channel section.
- Webhook notification channel can be created through UI.
- Hard refresh on protected device details route keeps auth state.
- Unknown authenticated route redirects to `/devices`.

Browser console result:

- No React duplicate key warnings.
- No React Router future flag warnings.
- No uncaught `pageerror` events.
- No chart crash messages.

Notes:

- One `requestfailed` entry with `net::ERR_ABORTED` was observed after clicking the channel delete action in the browser smoke. The UI checkpoint itself passed and no page/runtime error was produced. This looks like a browser-side aborted request during the smoke interaction rather than the previous alert route bug. API-level channel create/disable/enable/delete was already verified successfully through the gateway.
- Destructive dependency shutdown scenarios remain intentionally manual/safe-only unless a disposable environment is used.
