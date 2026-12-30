# Responsive monitoring console

Cover the React console, shared layout, localization, dashboard viewing and AI review components. Reuse the existing dashboard preview work.

First measure the current workflows and review prototypes with the owner. Following owner feedback, review the [live Harbor comparison](../../../frontend/harbor-review.html) at 1920×1080 first (see [review instructions](baseline.md)), then adapt the agreed direction to the [tablet and phone prototypes](review.html). Retain both tablet orientations in acceptance. Use progressive disclosure for advanced filters and preserve visible active constraints. Keep the manual path independent of model availability.

Launch scope covers all reachable customer routes. Assess transport map placement and advanced ML separately. Keep unfinished optional modules outside the launch navigation with explicit feature controls and preserve supported deployments.

## Starting points

Inspect frontend/src/app/AppLayout.tsx, pages under frontend/src/pages, TelemetryOverviewPage and MaintenanceCalendarPage. Use the [audit](../../../docs/current/product-audit.md) as the issue inventory. Reuse review components from [dashboard preview](../redesign-ai-assistant-dashboard-preview/tasks.md).

## Decisions and dependencies

Start before backend work with fixtures. Define layout decisions with the product owner at prototype review. Implement a shared shell before converting route groups. Manual workflows remain available without model service. Server-side authorization or feature switches must match navigation visibility.

## Desktop Home review

Рабочий итог обсуждения с владельцем по задаче 1.2. На этом этапе сохраняем [Б2 с виджетами](http://localhost:3000/first-visit.html?home=templates) как основу для следующего обсуждения. Сравнение с [исходным Б2](http://localhost:3000/first-visit.html?home=balance) доступно через верхнюю полосу макета. Эта полоса не входит в интерфейс продукта. Для просмотра нужны локальный фронтенд, сервисы и вход в консоль на localhost:3000. Ранние варианты в [аудите](baseline.md) показывают ход обсуждения.

### Что сохраняем в макете

- Главная охватывает доступное рабочее пространство. Показатели одного дашборда или выбранной группы устройств нельзя выдавать за общую картину. Пользовательские дашборды остаются для подробного анализа.
- На десктопе сохраняем левое меню и привычные значки. Над чатом один ряд из двух компактных виджетов. Их можно заменить, поменять местами и сбросить к шаблону. Повтор одного виджета и добавление третьего недоступны. Это ограничение Главной не распространяется на дашборды.
- В Б2 кольцо показывает все открытые тревоги с разделением по критичности. Заголовок сообщает, сколько тревог поступило за последние 24 часа, включая уже закрытые. Такой порядок помогает различить накопившиеся и новые события. Отсутствие новых тревог не подтверждает исправность оборудования.
- Подсказки и строка помощника остаются рядом со сводкой и не занимают место виджета. В строке есть добавление контекста, микрофон и отправка. Силуэт канарейки скрывается при вводе. После отправки диалог заменяет сводку. После возврата продолжение диалога доступно над строкой. Отдельный маскот и настройки голосового ввода отложены.

| Шаблон | Слева | Справа |
| --- | --- | --- |
| Первый вход | Демо без оборудования | Переход в «Устройства» для подключения |
| Обзор | Кольцо открытых тревог | Сводка за сутки и разбивка открытых тревог |
| Мониторинг | Устройства и количество вне сети | Критические тревоги и число затронутых устройств |
| Обслуживание | Работы на ближайшую неделю | Устройства и количество вне сети |

При отсутствии сохранённого выбора макет предлагает «Первый вход» при пустом списке устройств и «Обзор» при наличии оборудования. Стартовые плитки можно комбинировать с другими виджетами.

### Границы проверки

[Шаблоны](../../../frontend/home-templates.tsx) собираются через [DashboardCanvas](../../../frontend/src/features/dashboards/components/DashboardCanvas.tsx) с дополнительным способом отрисовки. Семь компактных виджетов определены локально для макета. В опубликованный каталог они не добавлены. [Данные пространства](../../../frontend/workspace-home.tsx) поступают из API консоли. Выбор хранится в sessionStorage с привязкой к пользователю и пространству. Демо и ответы чата иллюстративные. Маршруты входа, серверные настройки и пользовательские дашборды не изменены.

Для повторной проверки включить Full HD, сравнить «Б2 · Доли» и «Б2 · Виджеты», открыть «Настроить», переключить четыре шаблона. В «Первом входе» открыть и закрыть демо. В «Мониторинге» заменить правый виджет плиткой подключения, проверить ссылку на /devices и вернуть «Обзор». Эти сценарии проверены в настольном макете. Пятисекундная читаемость остаётся целью для пользовательской проверки.

### Открытые решения

1. Как совместить Главную, выбранный стартовый дашборд и возврат по прямой ссылке. Когда менять стартовый шаблон после подключения первого устройства.
2. Кто задаёт шаблон пространства, какие изменения личные и как сохранять их между устройствами.
3. Как учитывать подтверждённые тревоги. Б2 считает OPEN, штатный виджет активных инцидентов включает также ACKNOWLEDGED. Как показывать неполные или устаревшие данные, отсутствие прав и недоступность помощника.
4. Для завершения 1.2 отдельно обсудить список устройств, просмотр графика и проверку группы перед подтверждением. На планшете проверить обе ориентации и согласовать навигацию, размеры текста, интервалы и место карты.

## Desktop Devices review

Гипотезы для обсуждения по задаче 1.2. [Сравнение и проверка](baseline.md#12-сравнение-устройств--desktop-full-hd). Продуктовый вариант пока не выбран.

- А помогает искать оборудование по физическому месту. Небольшие группы делят ряд, длинные используют всю ширину. На большом парке повторяются значки и подписи.
- Б помогает сравнивать показатели и выбирать группу. В широкой таблице тип выделен отдельно ради плотности строк. В требует места для графика, зато можно последовательно проверять соседние устройства без переходов. Полная страница сохраняет настройки, аналитику и операции устройства.
- Разделяем регистрацию, давность измерения, открытые тревоги, риск и работы. Для макета порядок внимания определяют критические открытые тревоги, прочие открытые тревоги, статус вне сети, высокий или критический риск и проблемы с показаниями активного устройства. Свежесть повторяет текущий обзор устройства. Отсутствие мощности не заменяет проверку наличия показаний. Устаревший прогноз требует проверки даты расчёта.
- Сначала согласовать основной вид и место быстрого просмотра. Проверить, нужны ли все быстрые фильтры постоянно, как учитывать подтверждённые тревоги, периоды передачи разных устройств и незавершённое подключение. Для группы согласовать проверку прав, область выбора и обработку частичных результатов. Решить, как передавать выбранные устройства помощнику и сохранять личные настройки между сеансами.

## Repeatable acceptance example

Use 390×844, 768×1024, 1024×768 and 1440×900 CSS pixels as regression fixtures. Test Russian and English, long device names, zoom, keyboard focus and touch. At each size capture initial view, expanded filters and a confirmation dialog. No clipped primary actions or page overflow. Wide tables may scroll locally.

Use the [execution rules](../README.md#execution) and map each result to the scenario and task ID.
