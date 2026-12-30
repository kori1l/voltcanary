import labels from "./widget-preview.ru.json";
const Approach = Object.freeze({
  Compact: "summary",
  Minimal: "minimal",
  Brief: "brief",
  Focus: "focus",
  Rings: "rings",
  Pulse: "pulse",
  Balance: "balance",
  Templates: "templates",
  Groups: "groups",
  Widgets: "widgets",
  Agent: "agent",
  Overview: "overview",
  Workspace: "workspace",
});
const approaches = [
  [
    Approach.Widgets,
    "Г · Виджеты",
    "Сводка из опубликованного дашборда",
    "Виджеты используют настройки и данные выбранного дашборда. На старте показаны прогнозы и график. Открытия через «Развернуть» и каталог учитываются в этой вкладке. Закреплённые виджеты сохраняют приоритет. Исходный дашборд не меняется.",
  ],
  [
    Approach.Agent,
    "А · Ассистент",
    "Вопрос вместо поиска",
    "Человек может начать со своей задачи или выбрать подсказку. Для быстрого утреннего обхода есть минус — подробности появляются только после вопроса.",
  ],
  [
    Approach.Overview,
    "Б · Сводка",
    "Сначала важное",
    "Сводка выделяет одно отклонение и показывает, на чём основан вывод. Если нужно проверить весь парк, откройте дашборд. Главной достаточно показать повод для проверки и следующий шаг.",
  ],
  [
    Approach.Workspace,
    "В · Рабочее пространство",
    "Продолжение работы",
    "Знакомые дашборды и недавние объекты открываются в один клик. Здесь удобно начинать повторяющиеся задачи. Слабое место — изменение состояния оборудования заметно меньше, чем в сводке.",
  ],
];
const fleet = [
  [1, "3,2", "0"],
  [2, "3,6", "0"],
  [3, "7,0", "74,2"],
  [4, "3,9", "0"],
  [5, "3,4", "0"],
  [6, "4,1", "0,47"],
];
const demoIncidentUnit = 3;
const questions = [
  [
    "Что требует внимания?",
    "Сначала проверьте камеру №3. В 07:20 температура превысила порог +5 °C и к 08:00 достигла +7 °C. На остальных пяти камерах превышений нет.",
  ],
  [
    "Что с камерой №3?",
    "Температура выросла с +3 до +7 °C. Модель оценивает риск отказа на ближайшие 7 дней в 74,2%. Это прогноз, а причину роста температуры ещё нужно проверить.",
  ],
  [
    "Когда обслуживание?",
    "Плановый осмотр камеры №6 назначен на завтра, 10:00. Для камеры №3 уже есть повод проверить показания сегодня.",
  ],
];
const widgetSource = (params) => params.get("id");
const art = {
  chart: "M3 3v18h18M7 15l5-6 4 3 5-7",
  device: "M6 2h12v20H6zM6 9h12M9 5v1m0 6v3",
  clock: "M21 12A9 9 0 1 1 12 3a9 9 0 0 1 9 9M12 7v5l4 2",
  calendar: "M3 5h18v16H3zM3 10h18M8 3v4m8-4v4M8 15h3",
  alert: "M12 3 1 21h22ZM12 10v4m0 3v.2",
  arrow: "M4 12h16m-6-6 6 6-6 6",
  grid: "M3 3h7v7H3zM14 3h7v7h-7zM3 14h7v7H3zM14 14h7v7h-7z",
  close: "M6 6l12 12M6 18 18 6",
};
const icon = (path) =>
  `<svg aria-hidden="true" width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="${path}"/></svg>`;
const trace =
  "M0 112L25 107 44 114 77 110 91 115 113 109 143 111 164 104 191 106 212 103 230 94 250 82 269 75 285 64 303 53 322 51 343 34 361 37 383 28 400 24";
function plot() {
  return `<div class="plot" role="img" aria-label="Температура камеры №3 за два часа выросла с 3 до 7 градусов. Порог 5 градусов превышен в 07:20.">
  <div class="levels"><span>+7°</span><span>+5°</span><span>+3°</span></div>
  <svg viewBox="0 0 400 140" preserveAspectRatio="none">
  <defs><linearGradient id="fillTemp" x1="0" y1="0" x2="0" y2="1"><stop stop-color="#6863e6" stop-opacity=".22"/><stop offset="1" stop-color="#6863e6" stop-opacity=".01"/></linearGradient></defs>
  <path d="M0 24H400M0 112H400" stroke="#e5e9f1"/>
  <path d="${trace}V140H0Z" fill="url(#fillTemp)"/>
  <path d="M0 75H400" stroke="#c67236" stroke-dasharray="5 4"/>
  <path d="${trace}" stroke="#605bde" stroke-width="2.6" stroke-linejoin="round" fill="none" vector-effect="non-scaling-stroke"/>
  </svg><div class="times"><span>06:00</span><span>07:00</span><span>08:00</span></div></div>`;
}
const stamp = '<div class="stamp">Harbor · 6 камер <span>Сегодня, 08:00 · Демо</span></div>';
const report = `<div class="report">
<div class="reportText"><div class="flag">${icon(art.alert)} Требует проверки</div>
<h2>Камера №3 теплее нормы на 2 °C</h2>
<p>В 07:20 температура превысила порог +5 °C и продолжила расти. У остальных пяти камер показания в норме.</p>
<div class="actions"><button class="primary" data-unit>Проверить камеру</button><button data-ask>Разобрать с ИИ</button></div></div>
<div class="chartArea"><div class="bar"><strong>Температура за 2 часа</strong><b>+7 °C</b></div>${plot()}</div></div>`;
const row = (path, title, sub, action) =>
  `<button class="shortcut" ${action}><span class="glyph">${icon(path)}</span><span><strong>${title}</strong><small>${sub}</small></span>${icon(art.arrow)}</button>`;
const upcoming = row(art.calendar, "Осмотр камеры №6", "Завтра, 10:00 · Обслуживание", "data-plan");
const boards = row(art.grid, "Мониторинг камер", "6 устройств · Дашборд", "data-board");
const analytics = row(
  art.chart,
  "Предиктивная аналитика",
  "Прогноз на 7 дней · Дашборд",
  "data-forecast",
);
const screens = {
  [Approach.Agent]: `<div class="askFirst">${stamp}<h1>Что проверим сегодня?</h1>
 <p>Спросите о показаниях, прогнозах или ближайшем обслуживании.</p>
 <div class="suggest">${questions.map(([q], i) => `<button data-question="${i}">${icon([art.alert, art.device, art.calendar][i])}${q}</button>`).join("")}</div>
 </div>`,
  [Approach.Overview]: `${stamp}<h1>Утренняя сводка</h1>${report}<div class="quick">${boards}${upcoming}</div>`,
  [Approach.Workspace]: `${stamp}<h1>Рабочее пространство</h1>
 <div class="bar"><h2>Избранные дашборды</h2><button class="link" data-board>Все камеры</button></div>
 <div class="quick boardCards">
 <button data-board><div class="mini"><svg viewBox="0 0 400 140" preserveAspectRatio="none"><path d="${trace}" fill="none" stroke="#5b56cd" stroke-width="3"/><path d="M0 108L60 104 111 115 203 107 299 115 400 104" stroke="#118778" stroke-width="2" fill="none"/></svg></div><strong>Мониторинг камер</strong><small>6 устройств · 1 превышение порога</small></button>
 <button data-forecast><div class="mini bars">${fleet.map(([, , risk]) => `<i style="height:${risk.replace(",", ".")}%"></i>`).join("")}</div><strong>Предиктивная аналитика</strong><small>Риск отказа · Ближайшие 7 дней</small></button>
 </div><h2>Недавно открывали</h2><div class="quick">${row(art.device, "Камера №3", "+7 °C · Выше порога", "data-unit")}${upcoming}</div>`,
};
const detail = {
  unit: `<h2>Холодильная камера №3</h2><p>Сегодня, 08:00 · Демо</p>${report.replace('<button class="primary" data-unit>Проверить камеру</button>', "<button data-board>Все камеры</button>")}<p>Риск отказа на 7 дней — <b>74,2%</b> по прогнозу модели. Зафиксированный рейтинг риска — 30 баллов. Это разные показатели.</p>`,
  plan: `<h2>Осмотр камеры №6</h2><p>Завтра, 10:00 · Плановое обслуживание</p><p>Последнее показание +4,1 °C. В демонстрационном плане предусмотрены осмотр уплотнителей и сверка показаний датчика.</p><button data-board>Показания всех камер</button>`,
};
function dashboard(forecast) {
  return `<h2>${forecast ? "Предиктивная аналитика" : "Мониторинг камер"}</h2><p>Harbor · Сегодня, 08:00 · Демо</p>
 <table><thead><tr><th>Камера</th><th>Температура</th><th>${forecast ? "Рейтинг риска" : "Порог"}</th><th>${forecast ? "Риск отказа за 7 дней" : "Состояние"}</th></tr></thead>
 <tbody>${fleet.map(([id, temp, risk]) => `<tr class="${id === demoIncidentUnit ? "alarm" : ""}"><td>${id === demoIncidentUnit ? '<button class="link" data-unit>Камера №3</button>' : "Камера №" + id}</td><td>+${temp} °C</td><td>${forecast ? "30 баллов" : "+5 °C"}</td><td>${forecast ? risk + "%" : id === demoIncidentUnit ? "Выше порога" : "В норме"}</td></tr>`).join("")}</tbody></table>
 <div class="actions"><button data-unit>Проверить камеру №3</button><button ${forecast ? "data-board" : "data-forecast"}>${forecast ? "Мониторинг" : "Прогнозы"}</button></div>`;
}

export function mountHome({ d, main, frame, field, log, guide, exchange, talking, stopVoice }) {
  const params = new URLSearchParams(location.search);
  const bar = document.querySelector("header");
  const refinements = [Approach.Pulse, Approach.Balance, Approach.Groups, Approach.Templates];
  const refining =
    refinements.includes(params.get("home")) ||
    (params.get("home") === Approach.Brief && params.has("compareBrief"));
  if (refining) params.set("compareBrief", "1");
  const variants = refining
    ? [Approach.Brief, ...refinements]
    : [Approach.Minimal, Approach.Brief, Approach.Focus, Approach.Rings];
  const comparingHome = [...variants, Approach.Compact].includes(params.get("home"));
  const choices = comparingHome
    ? [
        ...(refining ? [] : [[Approach.Compact, labels.before, labels.why, labels.reason]]),
        ...variants.map((key) => [key, ...labels.briefModes[key]]),
      ]
    : widgetSource(params)
      ? [...approaches.slice(1), approaches[0]]
      : approaches.slice(1);
  const options = document.createElement("div");
  options.className = "tools";
  bar.querySelector("nav").replaceWith(options);
  for (const el of bar.querySelectorAll("#variants,#entry")) el.hidden = true;
  document.title = frame.title = "VoltCanary · Главная с оборудованием";
  bar.querySelector("#intro").textContent = "Harbor · Демо";
  const back = bar.querySelector("#compareReturn");
  back.textContent = "Первый вход";
  back.href = location.pathname;
  if (refining) {
    back.textContent = labels.otherModes;
    back.href = "?home=brief";
  } else if (comparingHome) {
    back.textContent = labels.compareBrief;
    back.href = "?home=balance";
  }
  const css = d.createElement("link");
  css.rel = "stylesheet";
  css.href = "/home-review.css";
  d.head.append(css);
  d.querySelector(".space strong").textContent = "Harbor";
  const landing = main.querySelector(".landing"),
    assist = main.querySelector(".assist");
  const content = d.createElement("div");
  content.className = "scene";
  const starter = d.createElement("template");
  starter.id = "starterTiles";
  starter.content.append(...landing.querySelectorAll(".tile"));
  d.body.append(starter);
  landing.replaceChildren(content, assist);
  const brief = d.createElement("div");
  brief.className = "briefHost";
  if (comparingHome) assist.prepend(brief);
  landing.classList.add("connected");
  const examples = main.querySelector(".examples");
  examples.replaceChildren();
  const modal = d.createElement("dialog");
  modal.className = "equipment";
  d.body.append(modal);
  let current;
  function ask(index) {
    modal.close();
    const [q, a] = questions[index];
    exchange(q, a);
  }
  function action(answer) {
    const btn = d.createElement("button");
    btn.setAttribute("data-unit", "");
    btn.textContent = "Открыть камеру №3";
    answer.append(d.createElement("br"), btn);
  }
  function answerFor(text) {
    if (variants.includes(current)) {
      if (refinements.includes(current)) {
        const question = /нов|сутк|24|поступ/i.test(text)
          ? labels.askRecent
          : /устрой|каки|где/i.test(text)
            ? labels.askDevices
            : /критич|тревог|откры|оповещ/i.test(text)
              ? labels.askBreakdown
              : text;
        const answer = [...brief.querySelectorAll("[data-answer]")].find(
          (button) => button.textContent === question,
        );
        if (answer) return answer.dataset.answer;
      }
      if (current === Approach.Rings) {
        const topic = /нов|поступ|период|за /i.test(text)
          ? labels.newAlerts
          : /откры|критич|тревог|оповещ/i.test(text)
            ? labels.openTitleLabel
            : null;
        if (topic)
          return (
            [...brief.querySelectorAll("[data-fact]")].find((el) => el.dataset.fact === topic)
              ?.dataset.reply ?? labels.missing
          );
        return labels.alertExample;
      }
      const topic = /обслуж|план|работ[ыау]|календар/i.test(text)
        ? labels.askWeek
        : /сети|офлайн|связ/i.test(text)
          ? labels.askFleet
          : /оповещ|тревог|критич|провер/i.test(text)
            ? labels.askAlarm
            : text;
      return (
        [...brief.querySelectorAll("[data-answer]")].find((button) => button.textContent === topic)
          ?.dataset.answer ?? labels.mockAnswer
      );
    }
    if (current === Approach.Widgets || current === Approach.Compact)
      return "В этом макете чат не анализирует показания. Чтобы проверить источник и время измерений, откройте информацию на карточке виджета.";
    const index = /обслуж|осмотр|план/i.test(text)
      ? 2
      : /температур|риск|прогноз|3|трет/i.test(text)
        ? 1
        : 0;
    return questions[index][1];
  }
  const actions = new MutationObserver((changes) => {
    for (const change of changes)
      for (const node of change.addedNodes) {
        if (
          node.matches?.("p:not(.mine)") &&
          questions.slice(0, 2).some(([, a]) => a === node.textContent)
        )
          action(node);
      }
    log.scrollTop = log.scrollHeight;
  });
  actions.observe(log, { childList: true });
  function show(html) {
    modal.innerHTML = `<button class="close" aria-label="Закрыть" data-close>${icon(art.close)}</button>${html}`;
    if (!modal.open) modal.showModal();
    modal.scrollTop = 0;
  }
  function handle(e) {
    const btn = e.target.closest("button");
    if (!btn) return;
    const data = btn.dataset;
    if ("answer" in data) exchange(btn.textContent, data.answer);
    if ("demoTile" in data) {
      show(document.getElementById("sample").innerHTML);
      const trigger = modal.querySelector(".alert");
      trigger.onclick = () => {
        trigger.hidden = true;
        modal.querySelector(".result").hidden = false;
      };
      const link = d.createElement("a");
      link.href = "/devices";
      link.target = "_blank";
      link.rel = "noopener";
      link.textContent = modal.querySelector(".setup").textContent;
      modal.querySelector(".setup").replaceWith(link);
    }
    if ("question" in data) ask(Number(data.question));
    if ("unit" in data) show(detail.unit);
    if ("plan" in data) show(detail.plan);
    if ("ask" in data) ask(1);
    if ("board" in data) show(dashboard(false));
    if ("forecast" in data) show(dashboard(true));
    if ("close" in data) modal.close();
  }
  main.addEventListener("click", handle);
  modal.addEventListener("click", handle);
  const info = document.createElement("div");
  guide.replaceChildren(info, guide.querySelector("form"));
  function select(key) {
    const item = choices.find(([value]) => key === value) || choices[1];
    current = item[0];
    delete field.dataset.homePrompt;
    stopVoice();
    modal.close();
    talking(false);
    landing.classList.toggle("agentFirst", current === Approach.Agent);
    const compact = comparingHome;
    landing.dataset.layout = current;
    landing.classList.toggle("refined", refinements.includes(current));
    landing.classList.toggle("withBrief", variants.includes(current));
    field.dataset.homePrompt = variants.includes(current) ? labels.briefPrompt : "";
    if (current === Approach.Rings) field.dataset.homePrompt = labels.askRings;
    if (variants.includes(current)) field.placeholder = field.dataset.homePrompt;
    const widgets = current === Approach.Widgets || compact;
    landing.classList.toggle("compactHome", compact);
    if (compact && !content.firstElementChild)
      d.querySelector(".space strong").textContent = labels.space;
    landing.classList.toggle("widgetsHome", widgets);
    bar.querySelector("#intro").textContent = widgets ? "Главная · Макет" : "Harbor · Демо";
    if (compact && content.firstElementChild) {
      content.firstElementChild.contentWindow.dispatchEvent(new Event("home-layout"));
    } else if (widgets) {
      const panel = d.createElement("iframe");
      panel.title = compact ? labels.briefLabel : labels.widgets;
      panel.className = "widgetSource";
      panel.onload = () => {
        const root = panel.contentDocument.getElementById("root");
        if (!root) return;
        const observer = new ResizeObserver(() => {
          const height = root.offsetHeight;
          if (height) panel.style.height = height + "px";
        });
        observer.observe(root);
        panel.contentWindow.addEventListener("pagehide", () => observer.disconnect(), {
          once: true,
        });
      };
      panel.src = compact
        ? "/widget-preview.html?summary"
        : "/widget-preview.html?id=" + encodeURIComponent(widgetSource(params));
      content.replaceChildren(panel);
    } else content.innerHTML = screens[current];
    examples.hidden = current === Approach.Agent;
    if (current === Approach.Agent) {
      examples.hidden = false;
      examples.replaceChildren(content.querySelector(".suggest"));
    } else examples.replaceChildren();
    for (const [i, btn] of [...options.children].entries())
      btn.setAttribute("aria-pressed", String(choices[i][0] === current));
    info.innerHTML = `<h2>${item[2]}</h2><p>${item[3]}</p><h3>Попробуйте один сценарий</h3><p>Узнайте, какая камера требует внимания, когда температура вышла за порог и когда запланирован следующий осмотр. Переключите вариант и сравните путь.</p><p id="helper">Показания, планы, дашборды и ответы ИИ в центре — демонстрационные. Ссылки боковой панели открывают настоящую консоль в новой вкладке.</p>`;
    if (compact)
      info.querySelector("h3 + p").textContent = variants.includes(current)
        ? labels.testBrief
        : labels.scenario;
    if (widgets)
      info.querySelector("#helper").textContent =
        "Здесь используются реальные данные текущей сессии. Время ответа не означает, что измерения свежие. Чат остаётся демонстрационным. Ссылки открывают действующую консоль.";
    if (variants.includes(current)) info.querySelector("#helper").textContent = labels.briefNote;
    if (refining) info.querySelector("h3 + p").textContent = labels.compareTest;
    if (current === Approach.Templates)
      info.querySelector("h3 + p").textContent = labels.templateTest;
    params.set("home", current);
    history.replaceState(null, "", "?" + params.toString());
  }
  for (const [key, label] of choices) {
    const btn = document.createElement("button");
    btn.textContent = label;
    btn.onclick = () => select(key);
    options.append(btn);
  }
  select(params.get("home"));
  return answerFor;
}
