"use strict";
const app = document.querySelector("#app"),
  dialog = document.querySelector("#dialog");
let state = null,
  view = "schedule",
  category = "ALL",
  search = "",
  day = "ALL",
  users = [],
  loginRole = "MEMBER",
  busy = false,
  timer;
const roles = { MEMBER: "Қатысушы", TRAINER: "Жаттықтырушы", ADMIN: "Әкімші" },
  cats = {
    ALL: "Барлығы",
    MIND_BODY: "Mind & Body",
    STRENGTH: "Күш",
    FUNCTIONAL: "Функционал",
    CARDIO: "Кардио",
    DANCE: "Би",
  },
  plans = { NONE: "Жоқ", MONTHLY: "Monthly", ANNUAL: "Annual", TRIAL: "Trial" };
const esc = (v) =>
  String(v ?? "").replace(
    /[&<>"']/g,
    (c) =>
      ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[
        c
      ],
  );
const months = [
  "қаң.",
  "ақп.",
  "нау.",
  "сәу.",
  "мам.",
  "мау.",
  "шіл.",
  "там.",
  "қыр.",
  "қаз.",
  "қар.",
  "жел.",
];
const date = (s) =>
    `${Number(s.slice(8, 10))} ${months[Number(s.slice(5, 7)) - 1]} ${s.slice(0, 4)}`,
  time = (s) => s.slice(11, 16);
const empty = (a, b) =>
  `<div class="empty"><strong>${esc(a)}</strong>${esc(b)}</div>`;
async function api(path, body) {
  const r = await fetch("/api/" + path, {
    credentials: "same-origin",
    ...(body !== undefined
      ? {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify(body),
        }
      : {}),
  });
  const d = await r.json();
  if (!r.ok) {
    if (r.status === 401) {
      state = null;
      await loginPage();
    }
    throw Error(d.error || "Әрекет орындалмады");
  }
  return d;
}
function toast(message, error = false) {
  clearTimeout(timer);
  const el = document.querySelector("#toast");
  el.textContent = message;
  el.className = "visible" + (error ? " error" : "");
  timer = setTimeout(() => (el.className = ""), 5500);
}
async function refresh(silent = false) {
  const next = await api("state");
  const changed =
    JSON.stringify({ ...next, now: null }) !==
    JSON.stringify({ ...state, now: null });
  state = next;
  if (!silent || changed) render();
}
async function mutate(path, body, close = true) {
  if (busy) return false;
  busy = true;
  try {
    const result = await api(path, body);
    if (close) dialog.close();
    await refresh();
    toast(result.message);
    return true;
  } catch (e) {
    toast(e.message, true);
    return false;
  } finally {
    busy = false;
  }
}
async function loginPage() {
  clearTimeout(timer);
  document.querySelector("#toast").className = "";
  document.querySelector("#toast").textContent = "";
  users = await api("users");
  renderLogin();
}
function renderLogin() {
  app.innerHTML = `<main class="login"><section class="login-art"><div class="brand">INVICTUS <b>FIT</b><small>TRAIN. CONNECT. PROGRESS.</small></div><h1>Өз ырғағың.<br><span>Өз кеңістігің.</span></h1><p>Жаттығуды таңда. Кезекке қосыл. Орын босағанда, біз хабарлаймыз.</p><div class="login-graphic" aria-hidden="true">${"<i></i>".repeat(9)}</div></section><section class="login-form"><div class="eyebrow">ЖАТТЫҒУ КЕҢІСТІГІ</div><h2>Қош келдіңіз</h2><p>Оқу демонстрациясы үшін профильді таңдаңыз.</p><div class="profile-tabs">${Object.entries(
    roles,
  )
    .map(
      ([k, v]) =>
        `<button class="chip ${loginRole === k ? "active" : ""}" data-action="login-role" data-value="${k}">${v}</button>`,
    )
    .join("")}</div><div class="user-picker">${users
    .filter((u) => u.role === loginRole)
    .map(
      (u) =>
        `<button class="user-choice" data-action="login" data-id="${u.id}"><span class="avatar">${esc(u.name[0])}</span><span class="user-info"><strong>${esc(u.name)}</strong><small>${roles[u.role]}${u.id === 3 ? " · автоматты кезекті сынау" : u.id === 4 ? " · мерзімі өткен абонемент" : ""}</small></span><span class="badge">Кіру</span></button>`,
    )
    .join(
      "",
    )}</div><p class="disclaimer">Жасанды деректері бар жергілікті оқу жобасы. Профиль таңдауы өндірістік құпиясөзбен қорғалған кіруді алмастырмайды.</p></section></main>`;
}
function render() {
  if (!state) return;
  const u = state.user,
    nav = [
      ["schedule", "▦", "Сабақтар"],
      ["bookings", "◷", "Менің кестем"],
      ["notifications", "◇", "Хабарламалар"],
    ];
  if (u.role === "ADMIN") nav.push(["members", "◎", "Қатысушылар"]);
  if (u.role !== "MEMBER") nav.push(["reports", "▤", "Есептер"]);
  app.innerHTML = `<div class="layout"><aside class="sidebar"><div class="brand">INVICTUS <b>FIT</b><small>ЖАТТЫҒУ КЕҢІСТІГІ</small></div><nav class="nav" aria-label="Басты мәзір">${nav.map(([v, icon, title]) => `<button class="${view === v ? "active" : ""}" data-action="nav" data-value="${v}"><span class="nav-icon">${icon}</span>${title}</button>`).join("")}</nav><div class="sidebar-bottom"><div class="demo-note"><strong>Жаттығуға дайынсыз ба?</strong>Толық сабаққа кезекке тұрыңыз. Бос орын автоматты беріледі.</div><div class="account"><div class="avatar">${esc(u.name[0])}</div><div><strong>${esc(u.name)}</strong><small>${roles[u.role]}</small></div></div><button class="switch" data-action="logout">Профильді ауыстыру</button></div></aside><main class="main"><header class="topbar"><span>Invictus Fit / ${nav.find((n) => n[0] === view)?.[2] || "Сабақтар"}</span><div class="live"><span class="dot"></span><span id="connection">Деректер жаңартылды</span><button class="mobile-switch" data-action="logout">Профиль</button></div></header>${content()}<footer class="footer"><span>INVICTUS FIT · Жеке оқу жобасы</span><span>Asia/Almaty · Жергілікті демо</span></footer></main></div>`;
}
function heading(a, b, c = "") {
  return `<div class="head"><div><div class="eyebrow">СЕНІҢ КҮНІҢ. СЕНІҢ ҚАРҚЫНЫҢ.</div><h1>${a}</h1><p>${b}</p></div>${c}</div>`;
}
function content() {
  const u = state.user;
  if (view === "notifications")
    return (
      heading("Хабарламалар", "Сізге қатысты өзгерістер — бір жерде.") +
      `<section class="panel">${notifications(state.notifications)}</section>`
    );
  if (view === "members")
    return (
      heading(
        "Қатысушылар",
        "Абонементтер, жарамдылық мерзімі және келу тарихы.",
        '<button class="button" data-action="new-member">＋ Қатысушы</button>',
      ) +
      `<section class="panel table-wrap"><table class="member-table"><thead><tr><th>Қатысушы</th><th>Абонемент</th><th>Мерзімі</th><th>Келу</th><th>Әрекет</th></tr></thead><tbody>${state.members.map((m) => `<tr><td><strong>${esc(m.name)}</strong><br><span class="muted small">${esc(m.phone)}</span></td><td>${plans[m.membership]}<br><span class="badge ${m.active ? "" : "red"}">${m.active ? "Белсенді" : "Жарамсыз"}</span></td><td>${esc(m.endDate) || "—"}</td><td>${m.visits}</td><td><button class="button light" data-action="renew" data-id="${m.id}">Жаңарту</button></td></tr>`).join("")}</tbody></table></section>`
    );
  if (view === "reports")
    return (
      heading(
        "Клуб жүктемесі",
        "Сабақтар, бос орындар және кезек туралы нақты деректер.",
        '<a class="button" href="/api/report.csv">CSV жүктеу</a>',
      ) +
      `<section class="panel"><h2>Сабақтардың толуы</h2>${state.classes
        .filter((g) => u.role === "ADMIN" || g.trainerId === u.id)
        .map(
          (g) =>
            `<div class="report-row"><span>${esc(g.name)}<br><small class="muted">${date(g.start)} ${time(g.start)}</small></span><meter class="meter" min="0" max="${g.capacity}" value="${g.enrolled}" aria-label="${esc(g.name)} толуы"></meter><strong>${Math.round((g.enrolled / g.capacity) * 100)}%</strong></div>`,
        )
        .join(
          "",
        )}<p class="helper">CSV: сыйымдылық, жазылу, кезек, бос орын және тоқтатылған күй.</p></section>${
        state.plansValue
          ? `<section class="panel report-summary"><h2>Ағымдағы абонементтер құны</h2><p class="small muted">Жоспарлардың жиынтық құны; төлемдер тарихы емес.</p>${Object.entries(
              state.plansValue,
            )
              .map(
                ([k, v]) =>
                  `<div class="roster-row"><span>${esc({ AnnualMembership: "Жылдық · Annual", MonthlyMembership: "Айлық · Monthly", TrialMembership: "Сынақ · Trial" }[k] || k)}</span><strong>${new Intl.NumberFormat("ru-KZ").format(v)} ₸</strong></div>`,
              )
              .join("")}</section>`
          : ""
      }`
    );
  const upcoming = state.classes.filter((g) => !g.cancelled && !g.past),
    mine = upcoming.filter((g) => g.status !== "NONE");
  const metrics =
    u.role === "MEMBER"
      ? [
          [
            mine.filter((g) => g.status === "ENROLLED").length,
            "Менің сабақтарым",
            "Алдағы жаттығулар",
          ],
          [
            mine.filter((g) => g.status === "WAITLISTED").length,
            "Күту тізімінде",
            "Орын автоматты беріледі",
          ],
          [
            upcoming.filter((g) => g.free > 0).length,
            "Бос орны бар",
            "Қолжетімді сабақтар",
          ],
          [
            state.notifications.filter((n) => !n.read).length,
            "Жаңа хабарлама",
            "Сізге қатысты жаңалық",
          ],
        ]
      : [
          [upcoming.length, "Алдағы сабақтар", "Клуб кестесі"],
          [
            upcoming.reduce((s, g) => s + g.enrolled, 0),
            "Жазылу",
            "Сабақтар бойынша",
          ],
          [
            upcoming.reduce((s, g) => s + g.waiting, 0),
            "Кезекте",
            "Бос орын күтуде",
          ],
          [
            upcoming.reduce((s, g) => s + g.free, 0),
            "Бос орын",
            "Қолжетімді орын",
          ],
        ];
  return (
    heading(
      view === "bookings" ? "Менің кестем" : `Сәлем, ${esc(u.name)}.`,
      view === "bookings"
        ? "Сабақтарыңыз және күту тізіміндегі орныңыз."
        : "Бүгінгі бір қадам — ертеңгі жаңа мүмкіндік.",
      u.role === "ADMIN"
        ? '<button class="button" data-action="new-class">＋ Сабақ қосу</button>'
        : "",
    ) +
    (!u.active && u.role === "MEMBER"
      ? '<div class="alert">Абонементіңіз жарамсыз. Жазылу үшін әкімші арқылы жаңартыңыз.</div>'
      : "") +
    `<div class="stats">${metrics.map(([n, title, note], i) => `<div class="stat ${i === 0 ? "featured" : ""}"><div class="stat-top"><span>${title}</span><span>${["◷", "≋", "◈", "◇"][i]}</span></div><b>${n}</b><small>${note}</small></div>`).join("")}</div><div class="workspace"><section class="panel"><div class="panel-head"><h2>${view === "bookings" ? "Сіздің сабақтарыңыз" : "Жаттығулар кестесі"}</h2><small>${date(state.now)}</small></div><div class="toolbar"><input class="search" id="search" placeholder="Сабақ немесе тренер іздеу…" aria-label="Сабақ іздеу" value="${esc(search)}"><select class="select" id="day" aria-label="Күн"><option value="ALL">Барлық күн</option>${[...new Set(state.classes.map((g) => g.start.slice(0, 10)))].map((d) => `<option value="${d}" ${day === d ? "selected" : ""}>${date(d)}</option>`).join("")}</select></div><div class="chips">${Object.entries(
      cats,
    )
      .filter(
        ([k]) => k === "ALL" || state.classes.some((g) => g.category === k),
      )
      .map(
        ([k, v]) =>
          `<button class="chip ${category === k ? "active" : ""}" data-action="category" data-value="${k}">${v}</button>`,
      )
      .join(
        "",
      )}</div><div class="class-grid" id="cards">${cards()}</div><p class="helper">Кезек реті сақталады. Кезекке жазылу ақы алмайды.</p></section><aside class="right-rail">${membership()}<section class="panel"><div class="panel-head"><h2>Соңғы жаңалықтар</h2><span>◇</span></div>${notifications(state.notifications.slice(0, 5))}<button class="link-button" data-action="nav" data-value="notifications">Барлық хабарлама</button></section><section class="panel"><div class="notice">Сабақ толып кетті ме? Кезекке қосылыңыз немесе бос орны бар баламасын таңдаңыз.</div></section></aside></div>`
  );
}
function membership() {
  const u = state.user;
  return u.role === "MEMBER"
    ? `<section class="panel membership"><div class="eyebrow">МЕНІҢ АБОНЕМЕНТІМ</div><h2>INVICTUS ${plans[u.membership]}</h2><p>${u.membership === "TRIAL" ? `${u.visitsLeft} кіру қалды · 14 күндік жоспар` : u.membership === "NONE" ? "Әкімшіге жүгініңіз" : "Өзіңе бөлінген уақыт."}</p><div class="membership-bottom"><span>${u.endDate ? "Аяқталуы: " + date(u.endDate) : "Белсенді жоспар жоқ"}</span><span class="badge">${u.active ? "Белсенді" : "Жарамсыз"}</span></div></section>`
    : `<section class="panel membership"><div class="eyebrow">${roles[u.role]}</div><h2>Бәрі бақылауда</h2><p>Кестені басқарыңыз, қатысушыларды көріңіз және өзгерістерден хабардар болыңыз.</p><div class="membership-bottom"><span>Клубты басқару</span><span>INVICTUS FIT</span></div></section>`;
}
function cards() {
  const list = state.classes.filter(
    (g) =>
      (view !== "bookings" ||
        (state.user.role === "MEMBER"
          ? g.status !== "NONE"
          : state.user.role === "ADMIN" || g.trainerId === state.user.id)) &&
      (category === "ALL" || g.category === category) &&
      (day === "ALL" || g.start.startsWith(day)) &&
      `${g.name} ${g.trainer}`.toLowerCase().includes(search.toLowerCase()),
  );
  return list.length
    ? list.map(card).join("")
    : empty(
        "Сабақ табылмады",
        "Сүзгіні өзгертіңіз немесе кестеден сабақ таңдаңыз.",
      );
}
function card(g) {
  const status = g.cancelled
    ? ["Тоқтатылды", "red"]
    : g.past
      ? ["Басталған / аяқталған", ""]
      : g.status === "WAITLISTED"
        ? [`Кезек №${g.queuePosition}`, "wait"]
        : g.status === "ENROLLED"
          ? ["Жазылғансыз", ""]
          : g.free === 0
            ? ["Орын толық", "wait"]
            : [`${g.free} бос орын`, ""];
  let actions = "";
  if (state.user.role === "MEMBER" && !g.cancelled && !g.past) {
    actions =
      g.status !== "NONE"
        ? `<button class="button light" data-action="cancel" data-id="${esc(g.id)}">${g.status === "WAITLISTED" ? "Кезектен шығу" : "Бас тарту"}</button>`
        : `<button class="button ${g.free ? "lime" : "light"}" data-action="enroll" data-id="${esc(g.id)}" ${!g.eligible || (g.waiting >= 5 && !g.free) ? "disabled" : ""}>${!g.eligible ? "Қолжетімсіз" : g.free ? "Жазылу" : g.waiting >= 5 ? "Кезек толық" : "Кезекке тұру"}</button>`;
    if (!g.free)
      actions += `<button class="link-button" data-action="alternatives" data-id="${esc(g.id)}">Балама сабақтар</button>`;
    if (!g.eligible && g.status === "NONE")
      actions += `<p class="helper">${esc(g.reason)}</p>`;
  }
  if (g.canManage)
    actions = `<button class="button light" data-action="roster" data-id="${esc(g.id)}">Қатысушылар</button>${!g.cancelled && !g.past ? `<button class="button ghost" data-action="manage" data-id="${esc(g.id)}">Басқару</button>` : ""}${g.cancelled && state.user.role === "ADMIN" ? `<button class="button danger" data-action="delete-class" data-id="${esc(g.id)}">Жою</button>` : ""}`;
  return `<article class="card ${g.status !== "NONE" ? "mine" : ""} ${g.cancelled ? "cancelled" : ""}"><div class="card-top"><span class="category">${cats[g.category]}</span><span class="badge ${status[1]}">${status[0]}</span></div><h3>${esc(g.name)}</h3><div class="trainer"><span class="trainer-dot">${esc(g.trainer[0])}</span>${esc(g.trainer)} · ${g.level === "EASY" ? "Жеңіл" : "Орташа"}</div><div class="class-time"><strong>${date(g.start)} · ${time(g.start)}</strong><span class="muted">${g.duration} мин</span></div><meter class="meter" min="0" max="${g.capacity}" value="${g.enrolled}" aria-label="Сабақтың толуы"></meter><div class="availability"><span>${g.enrolled}/${g.capacity} орын</span><span>${g.waiting ? g.waiting + " адам кезекте" : "Кезек жоқ"}</span></div><div class="actions">${actions}</div></article>`;
}
function notifications(list) {
  return list.length
    ? list
        .map(
          (n) =>
            `<div class="notification ${n.read ? "read" : ""}"><span class="notice-icon">${n.type === "PROMOTED" ? "✓" : n.type === "EXPIRY" ? "!" : "◇"}</span><div><p>${esc(n.message)}</p><small>${date(n.createdAt)} · ${time(n.createdAt)}</small>${!n.read ? `<button data-action="read" data-id="${esc(n.id)}">Оқылды деп белгілеу</button>` : ""}</div></div>`,
        )
        .join("")
    : empty(
        "Әзірге хабарлама жоқ",
        "Жазылу мен кесте өзгерістері осында келеді.",
      );
}
function modal(title, html) {
  document.querySelector("#dialog-body").innerHTML =
    `<div class="dialog-head"><h2>${esc(title)}</h2><button class="close" data-action="close" aria-label="Жабу">×</button></div>${html}`;
  if (!dialog.open) dialog.showModal();
}
function confirmAction(title, text, action, id) {
  modal(
    title,
    `<p>${esc(text)}</p><div class="form-footer"><button class="button ghost" data-action="close">Қалдыру</button><button class="button danger" data-action="${action}" data-id="${esc(id)}">Растау</button></div>`,
  );
}
function roster(g) {
  modal(
    g.name,
    `<p class="small muted">${date(g.start)} · ${time(g.start)} · ${g.enrolled}/${g.capacity} орын</p><p class="section-label">ЖАЗЫЛҒАНДАР</p>${g.roster.length ? g.roster.map((m) => `<div class="roster-row"><span>${esc(m.name)}</span>${m.checkedIn ? '<span class="badge">Келді</span>' : `<button class="button light" data-action="check-in" data-id="${esc(g.id)}" data-member="${m.id}" ${g.cancelled ? "disabled" : ""}>Келуді тіркеу</button>`}</div>`).join("") : empty("Жазылғандар жоқ", "")}<p class="section-label">КҮТУ ТІЗІМІ</p>${g.waitlist.length ? g.waitlist.map((m, i) => `<div class="roster-row"><span>${i + 1}. ${esc(m.name)}</span><span class="badge wait">Кезекте</span></div>`).join("") : empty("Кезек бос", "")}<p class="helper">Келу сабаққа 30 минут қалғанда және сабақ кезінде тіркеледі.</p>`,
  );
}
function newClass() {
  modal(
    "Жаңа сабақ",
    `<form data-form="classes/create"><label>Сабақ атауы<input name="name" required maxlength="80" placeholder="Мысалы: Morning Yoga"></label><div class="form-grid"><label>Бағыт<select name="category">${Object.entries(
      cats,
    )
      .filter(([k]) => k !== "ALL")
      .map(([k, v]) => `<option value="${k}">${v}</option>`)
      .join(
        "",
      )}</select></label><label>Деңгей<select name="level"><option value="EASY">Жеңіл</option><option value="MEDIUM">Орташа</option></select></label><label>Тренер<select name="trainerId">${state.trainers.map((t) => `<option value="${t.id}">${esc(t.name)}</option>`).join("")}</select></label><label>Орын саны<input name="capacity" type="number" min="1" max="100" value="10" required></label><label>Күн және уақыт<input name="start" type="datetime-local" required></label><label>Ұзақтығы, мин<input name="duration" type="number" min="15" max="180" value="60" required></label></div><div class="form-footer"><button class="button lime">Сабақ қосу</button></div></form>`,
  );
}
document.addEventListener("click", async (e) => {
  const b = e.target.closest("[data-action]");
  if (!b || b.disabled) return;
  const a = b.dataset.action,
    id = b.dataset.id,
    g = state?.classes.find((x) => x.id === id);
  try {
    switch (a) {
      case "login-role":
        loginRole = b.dataset.value;
        renderLogin();
        break;
      case "login":
        if (busy) return;
        busy = true;
        try {
          await api("login", { userId: Number(id) });
          view = "schedule";
          category = "ALL";
          search = "";
          day = "ALL";
          await refresh();
        } finally {
          busy = false;
        }
        break;
      case "logout":
        await api("logout", {});
        state = null;
        await loginPage();
        break;
      case "nav":
        view = b.dataset.value;
        render();
        break;
      case "category":
        category = b.dataset.value;
        render();
        break;
      case "close":
        dialog.close();
        break;
      case "enroll":
        await mutate("enroll", { classId: id });
        break;
      case "cancel":
        confirmAction(
          "Жазылудан бас тарту",
          g.status === "WAITLISTED"
            ? "Кезектен шығасыз. Қайта қосылсаңыз, кезектің соңына тұрасыз."
            : "Бос орын кезектегі келесі жарамды қатысушыға автоматты беріледі.",
          "confirm-cancel",
          id,
        );
        break;
      case "confirm-cancel":
        await mutate("cancel", { classId: id });
        break;
      case "read":
        await mutate("read", { id });
        break;
      case "roster":
        roster(g);
        break;
      case "manage":
        modal(
          g.name,
          `<form data-form="capacity" data-id="${esc(id)}"><label>Орын саны<input name="capacity" type="number" min="${g.enrolled || 1}" max="100" value="${g.capacity}" required></label><button class="button light">Орын санын сақтау</button></form><form data-form="reschedule" data-id="${esc(id)}"><label>Жаңа күн мен уақыт<input name="start" type="datetime-local" value="${g.start.slice(0, 16)}" required></label><button class="button light">Кестені сақтау</button></form><div class="form-footer"><button class="button danger" data-action="cancel-class" data-id="${esc(id)}">Сабақты тоқтату</button></div>`,
        );
        break;
      case "new-class":
        newClass();
        break;
      case "cancel-class":
        confirmAction(
          "Сабақты тоқтату",
          "Жазылулар мен кезек жойылып, қатысушыларға хабарлама жіберіледі.",
          "confirm-cancel-class",
          id,
        );
        break;
      case "confirm-cancel-class":
        await mutate("classes/cancel", { classId: id });
        break;
      case "delete-class":
        confirmAction(
          "Сабақты жою",
          "Тоқтатылған сабақ кестеден жойылады. Хабарламалар сақталады.",
          "confirm-delete-class",
          id,
        );
        break;
      case "confirm-delete-class":
        await mutate("classes/delete", { classId: id });
        break;
      case "check-in":
        if (
          await mutate(
            "check-in",
            { classId: id, memberId: Number(b.dataset.member) },
            false,
          )
        )
          roster(state.classes.find((x) => x.id === id));
        break;
      case "new-member":
        modal(
          "Қатысушы қосу",
          '<form data-form="members/create"><label>Аты-жөні<input name="name" maxlength="80" required></label><label>Телефон<input name="phone" maxlength="30" required placeholder="+7 700 000 00 00"></label><div class="form-footer"><button class="button lime">Қосу</button></div></form>',
        );
        break;
      case "renew":
        modal(
          "Абонемент тағайындау",
          `<form data-form="membership" data-member="${id}"><p class="small muted">Жоспар бүгіннен басталатын жаңа жоспарға ауыстырылады. Бағалар — оқу деректері; төлем алынбайды.</p><label>Абонемент<select name="kind"><option value="MONTHLY">Monthly · 30 күн · 25 000 ₸</option><option value="ANNUAL">Annual · 365 күн · 219 000 ₸</option><option value="TRIAL">Trial · 14 күн / 3 кіру · 2 990 ₸</option></select></label><div class="form-footer"><button class="button lime">Тағайындау</button></div></form>`,
        );
        break;
      case "alternatives": {
        const list = await api(
          "alternatives?classId=" + encodeURIComponent(id),
        );
        modal(
          "Бос орны бар баламалар",
          list.length
            ? '<p class="small muted">Осы бағыттағы, уақыты сіздің кестеңізбен қабаттаспайтын сабақтар.</p>' +
                list
                  .map(
                    (x) =>
                      `<div class="roster-row"><span><strong>${esc(x.name)}</strong><br>${date(x.start)} · ${time(x.start)} · ${x.free} орын</span><button class="button lime" data-action="enroll" data-id="${esc(x.id)}">Жазылу</button></div>`,
                  )
                  .join("")
            : empty(
                "Қазір балама табылмады",
                "Кезекте қала аласыз немесе басқа бағытты таңдаңыз.",
              ),
        );
        break;
      }
    }
  } catch (err) {
    toast(err.message, true);
  }
});
document.addEventListener("input", (e) => {
  if (e.target.id === "search") {
    search = e.target.value;
    document.querySelector("#cards").innerHTML = cards();
  }
});
document.addEventListener("change", (e) => {
  if (e.target.id === "day") {
    day = e.target.value;
    document.querySelector("#cards").innerHTML = cards();
  }
});
document.addEventListener("submit", async (e) => {
  const f = e.target.closest("form[data-form]");
  if (!f) return;
  e.preventDefault();
  const body = Object.fromEntries(new FormData(f));
  if (f.dataset.id) body.classId = f.dataset.id;
  if (f.dataset.member) body.memberId = Number(f.dataset.member);
  for (const k of ["capacity", "trainerId", "duration"])
    if (k in body) body[k] = Number(body[k]);
  await mutate(f.dataset.form, body);
});
setInterval(async () => {
  if (
    !state ||
    busy ||
    dialog.open ||
    ["INPUT", "SELECT"].includes(document.activeElement?.tagName)
  )
    return;
  try {
    await refresh(true);
  } catch {
    const el = document.querySelector("#connection");
    if (el) el.textContent = "Байланыс үзілді · қайта қосылуда";
  }
}, 5000);
(async () => {
  try {
    await refresh();
  } catch (e) {
    if (!state)
      try {
        await loginPage();
      } catch {
        app.innerHTML = empty(
          "Сервер қолжетімсіз",
          "Бағдарламаның іске қосылғанын тексеріңіз.",
        );
      }
    else toast(e.message, true);
  }
})();
