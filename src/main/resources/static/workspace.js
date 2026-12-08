"use strict";
let facets = { brand: [], storage: [], ram: [], os: [], color: [] },
  newest = [],
  popular = [],
  catalogTotal = 0;
let recent = load("qor-recent", []),
  accountId = null,
  stateSaving = Promise.resolve(),
  chatsArchived = false,
  chatQuery = "",
  thread = null,
  threadRows = [],
  loadingMessages = false,
  orderQuery = "",
  orderStatus = "",
  stockPage = 1,
  stockOrder = "sku",
  userStatus = "",
  userQuery = "";
const baseFilters = {
  q: "",
  brand: "",
  storage: "",
  ram: "",
  os: "",
  color: "",
  min: "",
  max: "",
  sort: "byNew",
  available: false,
  page: 1,
};
filters = { ...baseFilters, ...load("qor-filters", {}) };
menus.manager = [
  "dashboard",
  "products",
  "brands",
  "stock",
  "orders",
  "returnRequests",
  "users",
  "staff",
  "messages",
  "notifications",
  "recoveryQueue",
  "reports",
  "security",
  "backup",
  "settings",
];
menus.warehouse = [
  "dashboard",
  "stock",
  "orders",
  "inventory",
  "damaged",
  "movements",
  "messages",
  "notifications",
  "settings",
];
words.recoveryQueue = words.recovery;
function choice(k, values, selected = values[0]) {
  return `<label>${esc(t(k))}<select name="${esc(k)}">${values.map((v) => option(v, t(v), v === selected)).join("")}</select></label>`;
}
function hidden(k, value) {
  return `<input type="hidden" name="${esc(k)}" value="${esc(value)}">`;
}
function form(kind, content, submit = "save", id = "") {
  return `<form class="form" data-form="${kind}" data-id="${esc(id)}">${content}${formButton(submit)}</form>`;
}
function panel(title, content) {
  return `<section class="panel"><h2>${esc(t(title))}</h2>${content}</section>`;
}
function empty() {
  return `<p class="empty">${t("empty")}</p>`;
}
function tagged(name) {
  return `<span class="pill">${esc(t(name))}</span>`;
}
function accountLinks() {
  return `<nav class="quick">${["messages", "notifications", "favorites", "track"].map(nav).join("")}</nav>`;
}
function applyState(s) {
  cart = JSON.parse(s.cart);
  favorites = JSON.parse(s.favorites);
  recent = JSON.parse(s.recent);
}
async function syncAccount() {
  if (user?.language) lang = user.language;
  if (user?.theme && !(theme === "soft" && user.theme === "light")) theme = user.theme;
  if (!user) {
    if (accountId !== null) {
      cart = load("qor-cart", {});
      favorites = load("qor-favorites", []);
      recent = load("qor-recent", []);
    }
    accountId = null;
    return;
  }
  if (accountId === user.id) return;
  if (user.role === "CUSTOMER") {
    const guestCart = load("qor-cart", {}),
      guestFav = load("qor-favorites", []),
      guestRecent = load("qor-recent", []);
    if (
      Object.keys(guestCart).length ||
      guestFav.length ||
      guestRecent.length
    ) {
      let key = localStorage.getItem("qor-merge") || crypto.randomUUID();
      localStorage.setItem("qor-merge", key);
      applyState(
        await api("/profile/state", "PUT", {
          cart: guestCart,
          favorites: guestFav,
          recent: guestRecent,
          merge_id: key,
        }),
      );
      for (const k of ["qor-cart", "qor-favorites", "qor-recent", "qor-merge"])
        localStorage.removeItem(k);
    } else applyState(await api("/profile/state"));
  }
  accountId = user.id;
}
function queueStateSave() {
  if (user?.role !== "CUSTOMER") return;
  const snapshot = structuredClone({ cart, favorites, recent });
  stateSaving = stateSaving
    .then(() => api("/profile/state", "PUT", snapshot))
    .catch((e) => toast(e.message, true));
}
function checkoutKey(b) {
  const signature = JSON.stringify([user?.id, cart, b]);
  let stored;
  try {
    stored = JSON.parse(sessionStorage.getItem("qor-checkout"));
  } catch {}
  if (stored?.signature === signature) return stored.id;
  const id = crypto.randomUUID();
  sessionStorage.setItem("qor-checkout", JSON.stringify({ signature, id }));
  return id;
}
function catalogRequest(args) {
  return api("/catalog?" + new URLSearchParams(args));
}
async function fetchSelection() {
  if (page === "home" || page === "catalog")
    facets = await api("/catalog/facets");
  if (page === "home") {
    const [n, p] = await Promise.all([
      catalogRequest({ sort: "byNew", size: 4 }),
      catalogRequest({ sort: "bySales", soldOnly: true, size: 4 }),
    ]);
    newest = n.rows;
    popular = p.rows;
    products = [...newest, ...popular];
    return;
  }
  if (page === "catalog") {
    const data = await catalogRequest(filters);
    products = data.rows;
    catalogTotal = data.total;
    filters.page = data.page || 1;
    return;
  }
  const ids =
    page === "cart"
      ? Object.keys(cart)
      : page === "favorites"
        ? favorites
        : [detailId, ...recent];
  products = (await catalogRequest({ ids: ids.join(","), size: 250 })).rows;
}
function brandLink(v) {
  return `<button data-act="brandFilter" data-id="${esc(v)}">${esc(v)}</button>`;
}
function catalogView() {
  const facet = (k) =>
    `<label>${t(k)}<select name="${k}">${option("", t("all"), !filters[k])}${facets[k].map((v) => option(v, v, filters[k] === v)).join("")}</select></label>`;
  return `<div class="section-head catalog-heading"><div><span class="eyebrow">${t("collection")}</span><h1>${t("catalog")}</h1><p class="muted">${t("catalogHint")}</p></div></div><div class="catalog-layout"><form data-form="filter" class="filters"><h3>${t("filtersTitle")}</h3><label>${t("search")}<input type="search" name="q" value="${esc(filters.q)}" placeholder="${t("storeSearch")}"></label>${[
    "brand",
    "storage",
    "ram",
    "os",
    "color",
  ]
    .filter((k) => facets[k].length)
    .map(facet)
    .join(
      "",
    )}<label>${t("minPrice")}<input type="number" min="0" name="min" value="${esc(filters.min)}"></label><label>${t("maxPrice")}<input type="number" min="0" name="max" value="${esc(filters.max)}"></label>${choice("sort", ["byNew", "bySales", "byName", "asc", "desc"], filters.sort)}<label><input type="checkbox" name="available" ${filters.available ? "checked" : ""}>${t("inStock")}</label>${formButton("apply")}${button("resetFilters", "filterReset")}</form><div class="catalog-results"><div class="catalog-toolbar"><span class="muted">${t("found")}: ${catalogTotal}</span></div>${grid(products)}<nav class="pager">${button("prev", "catalogPage", filters.page - 1, "", filters.page <= 1)}<span>${filters.page} / ${Math.max(1, Math.ceil(catalogTotal / 12))}</span>${button("next", "catalogPage", filters.page + 1, "", filters.page * 12 >= catalogTotal)}</nav></div></div>`;
}
async function galleryAndRecent() {
  const photos = await api(`/products/${detailId}/images`),
    others = recent
      .filter((n) => n !== detailId)
      .map((n) => products.find((p) => p.id === n))
      .filter(Boolean);
  return `${photos.length ? `<div class="gallery">${photos.map((p) => `<img src="/api/images/${p.id}" alt="${t("photos")}">`).join("")}</div>` : ""}${button("contact", "productQuestion", detailId)}${others.length ? panel("recent", grid(others.slice(0, 4))) : ""}`;
}
function orderExtras(o, personal) {
  const trace = (o.history || [])
    .map((h) => `<li>${esc(t(h.status))} · ${date(h.created_at)}</li>`)
    .join("");
  let actions = "";
  if (personal && user?.role === "CUSTOMER" && page === "profile") {
    actions = button("repeatOrder", "repeatOrder", o.id);
    if (["NEW", "PREPARING", "READY"].includes(o.status))
      actions += button("cancelOrder", "customerCancel", o.id);
    if (o.status === "COMPLETED" && !o.return_status)
      actions += button("requestReturn", "requestReturn", o.id);
  }
  if (role() === "manager") {
    actions += button("notes", "orderNotes", o.id);
    if (["NEW", "PREPARING", "READY"].includes(o.status))
      actions += button("cancelOrder", "serviceOrder", o.id + ":cancel");
    if (o.status === "COMPLETED" && !o.return_status)
      actions += button("requestReturn", "serviceOrder", o.id + ":return");
  }
  return `${o.return_status ? tagged(o.return_status) : ""}${o.fulfillment ? `<p>${tagged(o.fulfillment)} ${tagged(o.payment)} ${esc(o.comment || "")}</p>` : ""}${trace ? `<details><summary>${t("history")}</summary><ol>${trace}</ol></details>` : ""}<div class="rowbuttons">${actions}</div>`;
}
async function addressesView() {
  const rows = await api("/profile/addresses");
  return panel(
    "addresses",
    rows
      .map(
        (x) =>
          `<div class="line"><b>${esc(x.label)}</b><span>${esc(x.address)}</span>${button("remove", "deleteAddress", x.id)}</div>`,
      )
      .join("") + form("address", field("label") + field("address")),
  );
}
async function devicesView() {
  const rows = await api("/profile/sessions");
  return panel(
    "devices",
    table(
      ["created_at", "last_login", "status"],
      rows.map((r) => [
        date(r.started_at),
        date(r.last_seen),
        r.current ? t("current") : "—",
      ]),
    ) + button("signOthers", "signOthers"),
  );
}
let chatSubject = "",
  reportDates = { from: isoDay(), to: isoDay() };
function isoDay(d = new Date()) {
  return new Intl.DateTimeFormat("en-CA", {
    timeZone: "Asia/Almaty",
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
  }).format(d);
}
function dayShift(day, n) {
  let d = new Date(day + "T12:00:00Z");
  d.setUTCDate(d.getUTCDate() + n);
  return d.toISOString().slice(0, 10);
}
function recoveryPage() {
  return `<h1>${t("recovery")}</h1><div class="split">${panel("requestId", `<p>${t("resetGuide")}</p>` + form("requestReset", field("username"), "send"))}${panel("changePass", form("completeReset", field("requestId", sessionStorage.getItem("qor-recovery") || "") + field("code") + field("password", "", "password") + field("password_confirm", "", "password")))}</div>`;
}
function supportPage() {
  return `<h1>${t("support")}</h1>${user ? button("messages", "nav", "messages", "primary") : `<div class="split">${panel("contact", `<p>${t("ticketHint")}</p>` + form("guestTicket", field("subject", chatSubject) + field("body"), "send"))}${panel("ticket", form("readTicket", field("ticket", sessionStorage.getItem("qor-ticket") || ""), "open"))}</div>`}${button("recovery", "nav", "recovery")}`;
}
async function chatsPage() {
  const targets = ["MANAGER", "WAREHOUSE"].filter((x) => x !== user.role);
  const rows = await api(
    "/profile/chats?" +
      new URLSearchParams({ q: chatQuery, archived: chatsArchived }),
  );
  let ordersForChat =
    user.role === "CUSTOMER"
      ? await api("/profile/orders")
      : await api("/" + role() + "/orders");
  const compose = `<details ${chatSubject ? "open" : ""}><summary>${t("newChat")}</summary>${form("newChat", `<label>${t("target")}<select name="target">${targets.map((x) => option(x, t(x.toLowerCase()), false)).join("")}</select></label><label>${t("order_id")}<select name="order_id">${option("", t("none"), true)}${ordersForChat.map((x) => option(x.id, x.code, false)).join("")}</select></label>` + field("subject", chatSubject) + field("body"), "send")}</details>`;
  let guests = "";
  if (role() === "manager") {
    const tickets = await api("/manager/support");
    guests = panel(
      "publicTickets",
      tickets
        .map(
          (r) =>
            `<details><summary>${esc(r.subject)}</summary><p>${esc(r.body)}</p><p>${esc(r.reply || "")}</p>${form("guestReply", field("body"), "send", r.id)}</details>`,
        )
        .join("") || empty(),
    );
  }
  return `<h1>${t("messages")}</h1>${panel("newChat", compose)}<section class="panel">${form("chatSearch", field("q", chatQuery, "search", false), "applySearch")}${button(chatsArchived ? "activeChats" : "closedChats", "chatArchive")} ${rows.map((r) => `<div class="line"><span class="grow"><b>${esc(r.subject)}</b><br>${esc(r.username)} · ${t(r.target_role.toLowerCase())}</span>${r.unread ? tagged(String(r.unread)) : ""}${button("openChat", "openChat", r.id)}</div>`).join("") || empty()}</section>${guests}`;
}
async function pollChat() {
  if (!thread || page !== "thread" || loadingMessages) return;
  loadingMessages = true;
  const id = thread.id;
  try {
    let fresh = await api(
      `/profile/chats/${id}/messages?after=${threadRows.at(-1)?.id || 0}`,
    );
    if (!thread || thread.id !== id || page !== "thread" || !fresh.length)
      return;
    threadRows.push(...fresh);
    const box = $("#thread-messages");
    if (box) {
      box.innerHTML = messageBubbles();
      await api(`/profile/chats/${id}/read`, "POST", { last: fresh.at(-1).id });
    }
  } finally {
    loadingMessages = false;
  }
}
function messageBubbles() {
  return threadRows
    .map(
      (m) =>
        `<article class="bubble"><b>${esc(m.username)}</b><time>${date(m.created_at)}</time><p>${esc(m.body)}</p></article>`,
    )
    .join("");
}
function threadView() {
  return `<h1>${t("messages")}</h1>${button("back", "nav", "messages")}<section class="panel"><div id="thread-messages" aria-live="polite">${messageBubbles()}</div>${thread.closed ? "" : form("chatSend", field("body"), "send") + button("closeChat", "closeChat", thread.id)}</section>`;
}
setInterval(() => {
  if (!document.hidden) pollChat().catch((e) => toast(e.message, true));
}, 4500);
async function notificationsPage() {
  let rows = await api("/profile/notifications");
  return `<h1>${t("notifications")}</h1><section class="panel">${button("readAll", "readAll")}${rows.map((r) => `<div class="line"><div class="grow"><b>${esc(t(r.kind))}</b><p>${esc(r.reference)}</p><small>${date(r.created_at)}</small></div>${r.read_at ? "" : tagged("unread")}${button("remove", "deleteNotice", r.id, "small")}</div>`).join("") || empty()}</section>`;
}
async function recoveryQueue() {
  let rows = await api("/manager/recovery");
  return `<h1>${t("recovery")}</h1>${panel(
    "requestId",
    table(
      ["username", "created_at", "status", "reason", "action"],
      rows.map((r) => [
        esc(r.username),
        date(r.created_at),
        tagged(r.status),
        esc(r.reason),
        r.status === "PENDING"
          ? button("approve", "reviewRecovery", r.id + ":yes") +
            button("reject", "reviewRecovery", r.id + ":no")
          : "—",
      ]),
    ),
  )}`;
}
async function returnsPage() {
  let rows = await api("/manager/returns");
  return `<h1>${t("returnRequests")}</h1>${table(
    ["orderCode", "reason", "status", "action"],
    rows.map((r) => [
      esc(r.code),
      esc(r.reason),
      tagged(r.status),
      r.status === "PENDING"
        ? button("approve", "decideReturn", r.id + ":yes") +
          button("reject", "decideReturn", r.id + ":no")
        : "—",
    ]),
  )}`;
}
function bars(title, rows, key, name, asMoney = false) {
  if (!rows.length) return panel(title, empty());
  let highest = Math.max(1, ...rows.map((r) => Math.abs(Number(r[key]))));
  return panel(
    title,
    rows
      .map(
        (r) =>
          `<div class="barline"><span>${esc(r[name])}</span><meter min="0" max="${highest}" value="${Math.abs(Number(r[key]))}"></meter><b>${asMoney ? money(r[key]) : esc(r[key])}</b></div>`,
      )
      .join(""),
  );
}
async function managerOverview() {
  const [m, messageCount, trend, delta, events] = await Promise.all([
    api("/manager/overview"),
    api("/profile/unread"),
    api(
      "/manager/analytics?from=" + dayShift(isoDay(), -6) + "&to=" + isoDay(),
    ),
    api("/manager/stock-trend"),
    api("/manager/audit?size=8"),
  ]);
  const cards = [
    ["todayOrders", m.orders, "orders"],
    ["todaySales", money(m.revenue), "reports"],
    ["refunds", money(m.refunds), "returnRequests"],
    ["cancelled", m.cancelled, "orders"],
    ["completedrevenue", money(m.completedrevenue), "reports"],
    ["products", m.products, "products"],
    ["physical", m.physical, "stock"],
    ["low", m.low, "stock"],
    ["absent", m.absent, "stock"],
    ["users", m.users, "users"],
    ["staff", m.staff, "staff"],
    ["messages", messageCount.unread, "messages"],
    ["recovery", m.recovery, "recoveryQueue"],
  ];
  return `<h1>${t("dashboard")}</h1>${dashboardWelcome()}<div class="stats">${cards.map(([k, v, link]) => `<button class="stat" data-act="nav" data-id="${link}"><span>${esc(t(k))}</span><strong>${esc(v)}</strong></button>`).join("")}</div><div class="split">${bars("trend", trend.trend, "revenue", "day", true)}${bars("orders", trend.trend, "orders", "day")}${bars("stockLevel", delta, "stock", "day")}</div>${panel("audit", auditTable(events.slice(0, 8)))}`;
}
async function reportsView() {
  let data = await api(
    "/manager/analytics?" + new URLSearchParams(reportDates),
  );
  let archive = await api("/manager/archive");
  const metrics = [
    "orders",
    "sales",
    "revenue",
    "average",
    "refunds",
    "cancelled",
  ];
  return `<h1>${t("reports")}</h1><div class="panel"><div class="quick">${["day", "week", "month"].map((k) => button(k, "period", k)).join("")}</div>${form("reportRange", field("from", reportDates.from, "date") + field("to", reportDates.to, "date"), "apply")}${button("exportXlsx", "exportRange", "", "primary")}</div>${table(
    ["analytics", "period", "previous"],
    metrics.map((k) => [
      t(k),
      ["revenue", "average", "refunds"].includes(k)
        ? money(data.current[k])
        : data.current[k],
      ["revenue", "average", "refunds"].includes(k)
        ? money(data.previous[k])
        : data.previous[k],
    ]),
  )}<div class="split">${bars("trend", data.trend, "revenue", "day", true)}${bars("brands", data.brands, "revenue", "brand", true)}</div>${panel(
    "popular",
    table(
      ["name", "quantity", "revenue"],
      data.models.map((r) => [
        esc(r.product_name),
        r.quantity,
        money(r.revenue),
      ]),
    ),
  )}${panel("archiveReports", archive.map((r) => `<div class="line"><b>${esc(r.day)}</b>${button("exportXlsx", "exportArchive", r.day)}</div>`).join("") || empty())}`;
}
async function securityView() {
  let [audit, events, sessions, accounts] = await Promise.all([
    api("/manager/audit"),
    api("/manager/security"),
    api("/manager/active-sessions"),
    api("/manager/users"),
  ]);

  let blocked = accounts.filter((x) => !x.active);
  return `<h1>${t("security")}</h1><div class="quick">${nav("recoveryQueue")}${nav("backup")}</div>${panel(
    "devices",
    table(
      ["username", "created_at", "last_login"],
      sessions.map((s) => [
        esc(s.username),
        date(s.started_at),
        date(s.last_seen),
      ]),
    ),
  )}${panel("blocked", blocked.map((u) => `<p>${esc(u.username)} · ${esc(u.account_reason)}</p>`).join("") || empty())}${panel("investigate", suspicious(events))}${panel("audit", `<form class="filters" data-form="auditFilter">${field("actor", "", "text", false)}${field("action", "", "text", false)}${field("db_user", "", "text", false)}${field("from", "", "date", false)}${field("to", "", "date", false)}${formButton("apply")}</form><div id="filtered-audit">${auditTable(audit)}</div>`)}${panel(
    "securityLog",
    table(
      ["created_at", "actor", "action", "details"],
      events.map((e) => [
        date(e.created_at),
        esc(e.actor),
        esc(t(e.action)),
        esc(eventDetail(e.detail)),
      ]),
    ),
  )}`;
}
function suspicious(events) {
  const groups = new Map();
  for (let r of events.filter((e) => e.action === "LOGIN_FAILED")) {
    let a = groups.get(r.actor) || [];
    a.push(Date.parse(r.created_at));
    groups.set(r.actor, a);
  }
  let names = [...groups].filter(([, times]) =>
    times.some((d, i) => i + 4 < times.length && d - times[i + 4] <= 300000),
  );
  return names.map(([n]) => `<p>${esc(n)}</p>`).join("") || empty();
}
function eventDetail(s) {
  return words[s] ? t(s) : s;
}
async function renderWorkspacePage() {
  const pages = {
    ...(role()
      ? {
          orders: staffOrdersPage,
          stock: inventoryPage,
          damaged: inventoryPage,
          inventory: inventoryPage,
        }
      : {}),
    brands: brandsPage,
    about: async () =>
      `<h1>${t("about")}</h1>${panel("storeTitle", `<p>${t("aboutBody")}</p><p>${t("returnInfo")}</p>${button("contact", "nav", "support")}`)}<p>${t("photoCredit")} · <a href="https://commons.wikimedia.org/wiki/File:IPhone_16_Pro_Max_Desert_Titanium_Rear.png">Padgriffin</a> · <a href="https://creativecommons.org/licenses/by/4.0/">CC BY 4.0</a></p>`,
    support: supportPage,
    recovery: recoveryPage,
    messages: chatsPage,
    thread: threadView,
    notifications: notificationsPage,
    recoveryQueue,
    returnRequests: returnsPage,
    reports: reportsView,
    movements: async () =>
      `<h1>${t("movements")}</h1>${table(
        [
          "created_at",
          "sku",
          "operation",
          "physical",
          "reserved",
          "damaged",
          "actor",
          "reason",
        ],
        (await api("/warehouse/movements")).map((r) => [
          date(r.created_at),
          esc(r.sku),
          esc(t(r.operation)),
          `${r.stock_before} → ${r.stock_after}`,
          `${r.reserved_before} → ${r.reserved_after}`,
          `${r.damaged_before} → ${r.damaged_after}`,
          esc(r.actor),
          esc(r.reason),
        ]),
      )}`,
  };
  if (!pages[page]) return false;
  if (!user && !["about", "support", "recovery"].includes(page)) {
    page = "login";
    return false;
  }
  const body = await pages[page]();
  (role() ? staffShell : shopShell)(body);
  if (page === "thread") await pollChat();
  return true;
}
async function workspaceAction(act, id) {
  switch (act) {
    case "serviceOrder": {
      const [oid, op] = id.split(":");
      showModal(
        t(op === "return" ? "requestReturn" : "cancelOrder"),
        form("serviceOrder", hidden("op", op) + field("reason"), "save", oid),
      );
      return true;
    }
    case "returnOrder": {
      const o = orders.find((v) => v.id === Number(id));
      if (!o) return true;
      showModal(
        t("returnOrder"),
        form(
          "inspectReturn",
          o.items
            .map(
              (i) =>
                `<label>${esc(i.product_name)} · ${t("damaged")} (0–${i.quantity})<input type="number" min="0" max="${i.quantity}" step="1" name="${i.product_id}" value="0" required></label>`,
            )
            .join(""),
          "save",
          id,
        ),
      );
      return true;
    }
    case "customerOrderPage":
      customerOrderPage = Number(id);
      break;
    case "ordersPage":
      orderPage = Number(id);
      break;
    case "inventoryPage":
      inventoryFilter.page = Number(id);
      break;
    case "exportStockFilters":
      location.assign(
        "/api/warehouse/export?" +
          new URLSearchParams({ ...inventoryFilter, lang }),
      );
      return true;
    case "renameBrand":
      showModal(
        t("brand"),
        form(
          "renameBrand",
          hidden("brand", id) + field("name", id) + field("reason"),
          "save",
        ),
      );
      return true;
    case "revokeUser":
      if (!confirm(t("sessions"))) return true;
      await api("/manager/users/" + id + "/revoke", "POST");
      break;
    case "staffState": {
      const [uid, flag] = id.split(":");
      showModal(
        t(flag === "true" ? "unblock" : "block"),
        form("staffState", hidden("flag", flag) + field("reason"), "save", uid),
      );
      return true;
    }
    case "brandFilter":
      filters = { ...baseFilters, brand: id };
      page = "catalog";
      break;
    case "filterReset":
      filters = { ...baseFilters };
      break;
    case "catalogPage":
      filters.page = Number(id);
      break;
    case "stockPage":
      stockPage = Number(id);
      break;
    case "productQuestion":
      chatSubject = products.find((p) => p.id === Number(id))?.name || "";
      page = user ? "messages" : "support";
      break;
    case "customerCancel":
      if (!confirm(t("cancelOrder") + "?")) return true;
      await api(`/profile/orders/${id}/action`, "POST", { op: "cancel" });
      break;
    case "requestReturn":
      showModal(
        t("requestReturn"),
        form("requestReturn", field("reason"), "send", id),
      );
      return true;
    case "repeatOrder": {
      const o = (await api("/profile/orders")).find((o) => o.id === Number(id));
      if (!o) return true;
      products = (
        await catalogRequest({
          ids: o.items.map((i) => i.product_id).join(","),
          size: 100,
        })
      ).rows;
      for (const i of o.items) {
        const p = products.find((x) => x.id === i.product_id);
        if (!p || Number(cart[p.id] || 0) + i.quantity > p.available) {
          toast(t("stockError"), true);
          return true;
        }
      }
      for (const i of o.items)
        cart[i.product_id] = Number(cart[i.product_id] || 0) + i.quantity;
      persist();
      page = "cart";
      break;
    }
    case "orderNotes": {
      const rows = await api(`/manager/orders/${id}/notes`);
      showModal(
        t("notes"),
        rows
          .map(
            (r) =>
              `<p>${esc(r.actor)} · ${date(r.created_at)}<br>${esc(r.body)}</p>`,
          )
          .join("") + form("orderNote", field("body"), "save", id),
      );
      return true;
    }
    case "deleteAddress":
      if (!confirm(t("remove") + "?")) return true;
      await api("/profile/addresses/" + id, "DELETE");
      break;
    case "signOthers":
      if (!confirm(t("signOthers") + "?")) return true;
      await api("/profile/sessions/others", "DELETE");
      break;
    case "readAll":
      await api("/profile/notifications/read", "POST");
      break;
    case "deleteNotice":
      await api("/profile/notifications/" + id, "DELETE");
      break;
    case "chatArchive":
      chatsArchived = !chatsArchived;
      break;
    case "openChat":
      thread = { id: Number(id), closed: chatsArchived };
      threadRows = [];
      page = "thread";
      break;
    case "closeChat":
      if (!confirm(t("closeChat") + "?")) return true;
      await api(`/profile/chats/${id}/close`, "POST");
      page = "messages";
      break;
    case "reviewRecovery": {
      const [key, approve] = id.split(":");
      showModal(
        t(approve === "yes" ? "approve" : "reject"),
        form(
          "reviewRecovery",
          hidden("approve", approve) +
            field("reason") +
            (approve === "yes"
              ? `<label><input type="checkbox" required name="verified">${t("verified")}</label>`
              : ""),
          "save",
          key,
        ),
      );
      return true;
    }
    case "decideReturn": {
      if (!confirm(t("confirmAccount"))) return true;
      const [key, decision] = id.split(":");
      await api(`/manager/returns/${key}`, "POST", {
        approve: decision === "yes",
      });
      break;
    }
    case "period": {
      const d = isoDay();
      reportDates = {
        from:
          id === "month"
            ? d.slice(0, 8) + "01"
            : id === "week"
              ? dayShift(d, -((new Date(d + "T12:00:00Z").getUTCDay() + 6) % 7))
              : d,
        to: d,
      };
      break;
    }
    case "exportRange":
      location.assign(
        "/api/manager/report?" + new URLSearchParams({ ...reportDates, lang }),
      );
      return true;
    case "exportArchive":
      location.assign(
        "/api/manager/report?" + new URLSearchParams({ archived: id, lang }),
      );
      return true;
    case "stockExport":
      location.assign(
        "/api/warehouse/export?" +
          new URLSearchParams({
            lang,
            q: $("#staffsearch")?.value || "",
            damagedOnly: page === "damaged",
          }),
      );
      return true;
    case "photos": {
      const rows = await api(`/manager/products/${id}/images`);
      showModal(
        t("photos"),
        `<p>${t("photoHint")}</p>` +
          form(
            "uploadPhoto",
            `<input type="file" name="photo" required accept="image/jpeg,image/png">`,
            "upload",
            id,
          ) +
          rows
            .map(
              (r) =>
                `<div class="line"><span class="mono">#${r.id}</span>${button("remove", "removePhoto", id + ":" + r.id)}</div>`,
            )
            .join(""),
      );
      return true;
    }
    case "removePhoto": {
      if (!confirm(t("remove") + "?")) return true;
      const [p, i] = id.split(":");
      await api(`/manager/products/${p}/images/${i}`, "DELETE");
      modal.close();
      return workspaceAction("photos", p);
    }
    default:
      return false;
  }
  if (["brandFilter", "filterReset", "catalogPage"].includes(act))
    localStorage.setItem("qor-filters", JSON.stringify(filters));
  await render();
  return true;
}
async function workspaceForm(type, b, f) {
  const id = f.dataset.id;
  switch (type) {
    case "homeSearch":
      filters = { ...baseFilters, q: b.q };
      page = "catalog";
      localStorage.setItem("qor-filters", JSON.stringify(filters));
      break;
    case "filter":
      filters = { ...baseFilters, ...b, available: !!b.available, page: 1 };
      localStorage.setItem("qor-filters", JSON.stringify(filters));
      break;
    case "inventoryFilter":
      inventoryFilter = { q: b.q, kind: b.kind, sort: b.sort, page: 1 };
      break;
    case "renameBrand":
      await api("/manager/brands", "POST", b);
      modal.close();
      break;
    case "staffState":
      await api("/manager/staff/" + id + "/active", "POST", {
        active: b.flag === "true",
        reason: b.reason,
      });
      modal.close();
      break;
    case "orderFilters":
      orderPage = 1;
      orderQuery = b.q.trim().toLowerCase();
      orderStatus = b.status;
      break;
    case "serviceOrder":
      if (!confirm(t("confirmAccount"))) return true;
      await api("/manager/orders/" + id + "/service", "POST", b);
      modal.close();
      break;
    case "inspectReturn":
      if (!confirm(t("confirmAccount"))) return true;
      await api(
        "/warehouse/orders/" + id + "/inspect",
        "POST",
        Object.fromEntries(Object.entries(b).map(([k, v]) => [k, Number(v)])),
      );
      modal.close();
      break;
    case "requestReset": {
      let r = await api("/recovery", "POST", b);
      sessionStorage.setItem("qor-recovery", r.id);
      await render();
      showModal(
        t("requestId"),
        `<p class="mono">${esc(r.id)}</p><p>${t("resetGuide")}</p>`,
      );
      return true;
    }
    case "completeReset":
      await api(
        `/recovery/${encodeURIComponent(b.requestId)}/complete`,
        "POST",
        b,
      );
      sessionStorage.removeItem("qor-recovery");
      page = "login";
      break;
    case "guestTicket": {
      let r = await api("/support", "POST", b);
      sessionStorage.setItem("qor-ticket", r.id);
      await render();
      showModal(
        t("ticket"),
        `<p class="mono">${esc(r.id)}</p><p>${t("ticketHint")}</p>`,
      );
      return true;
    }
    case "readTicket": {
      let r = await api("/support/status", "POST", { id: b.ticket });
      showModal(r.subject, `<p>${esc(r.reply || t("PENDING"))}</p>`);
      return true;
    }
    case "guestReply":
      await api("/manager/support/" + id, "POST", b);
      break;
    case "newChat": {
      let r = await api("/profile/chats", "POST", b);
      chatSubject = "";
      thread = { id: r.id, closed: false };
      threadRows = [];
      page = "thread";
      break;
    }
    case "chatSearch":
      chatQuery = b.q;
      break;
    case "chatSend":
      await api(`/profile/chats/${thread.id}/messages`, "POST", b);
      f.reset();
      await pollChat();
      return true;
    case "address":
      await api("/profile/addresses", "POST", b);
      break;
    case "requestReturn":
      await api(`/profile/orders/${id}/action`, "POST", {
        op: "return",
        reason: b.reason,
      });
      modal.close();
      break;
    case "orderNote":
      await api(`/manager/orders/${id}/notes`, "POST", b);
      modal.close();
      break;
    case "reviewRecovery": {
      const result = await api(`/manager/recovery/${id}`, "POST", {
        ...b,
        approve: b.approve === "yes",
        verified: !!b.verified,
      });
      modal.close();
      await render();
      if (result.code)
        showModal(
          t("secureCode"),
          `<strong class="code">${esc(result.code)}</strong><p>${t("resetGuide")}</p>`,
        );
      return true;
    }
    case "reportRange":
      reportDates = { from: b.from, to: b.to };
      break;
    case "auditFilter": {
      const query = new URLSearchParams();
      for (const [key, value] of Object.entries(b)) {
        if (!value) continue;
        let term = value;
        if (key === "action" || key === "db_user") {
          const match = Object.keys(words).find(
            (k) => t(k).toLowerCase() === value.toLowerCase(),
          );
          term = match || value;
        }
        query.set(key, term);
      }
      $("#filtered-audit").innerHTML = auditTable(
        await api("/manager/audit?" + query),
      );
      return true;
    }
    case "uploadPhoto": {
      const payload = new FormData();
      payload.append("file", f.elements.photo.files[0]);
      let resp = await fetch(`/api/manager/products/${id}/images`, {
        method: "POST",
        headers: { [csrfHeader]: csrf },
        body: payload,
      });
      if (!resp.ok) throw Error(t("imageInvalid"));
      modal.close();
      await workspaceAction("photos", id);
      return true;
    }
    default:
      return false;
  }
  await render();
  toast(t("success"));
  return true;
}
document.addEventListener("change", (e) => {
  const x = e.target;
  if (x.name === "fulfillment") {
    let a = x.form.elements.address;
    a.required = x.value === "delivery";
    a.closest("label").hidden = !a.required;
  }
  if (x.id === "saved-address" && x.value)
    x.form.elements.address.value = x.value;
});
document.addEventListener("input", (e) => {
  if (e.target.name === "password" && $("#strength")) {
    const v = e.target.value;
    $("#strength").value = Math.min(
      4,
      (v.length >= 6 ? 1 : 0) +
        (v.length >= 10 ? 1 : 0) +
        (v.length >= 14 ? 1 : 0) +
        (/[a-zA-Zа-яА-Я]/.test(v) && /[^a-zA-Zа-яА-Я]/.test(v) && v.length >= 6
          ? 1
          : 0),
    );
  }
});

function orderFilters() {
  return form(
    "orderFilters",
    field("q", orderQuery, "search", false) +
      `<label>${t("status")}<select name="status">${option("", t("allStatuses"), !orderStatus)}${["NEW", "PREPARING", "READY", "SHIPPED", "COMPLETED", "CANCELLED", "RETURNED"].map((k) => option(k, t(k), k === orderStatus)).join("")}</select></label>`,
    "apply",
  );
}
document.addEventListener("change", (e) => {
  if (e.target.id === "account-filter") {
    userStatus = e.target.value;
    $("#customer-search").dispatchEvent(new Event("input", { bubbles: true }));
  }
});
let customerOrderPage = 1;
let inventoryFilter = { q: "", kind: "all", sort: "sku", page: 1 },
  lastInventoryPage = "",
  orderPage = 1;
function pager(n, total, act) {
  let pages = Math.max(1, Math.ceil(total / 20));
  return `<nav class="pager">${button("prev", act, n - 1, "", n <= 1)}<span>${n} / ${pages}</span>${button("next", act, n + 1, "", n >= pages)}</nav>`;
}
async function inventoryPage() {
  if (lastInventoryPage !== page) {
    inventoryFilter = {
      ...inventoryFilter,
      kind: page === "damaged" ? "damaged" : "all",
      page: 1,
    };
    lastInventoryPage = page;
  }
  let r = await api(
    "/" + role() + "/inventory?" + new URLSearchParams(inventoryFilter),
  );
  staffProducts = r.rows;
  inventoryFilter.page = r.page;
  let f = `<form data-form="inventoryFilter" class="filters">${field("q", inventoryFilter.q, "search", false)}${choice("kind", ["all", "low", "absent", "damaged", "archived"], inventoryFilter.kind)}${choice("sort", ["sku", "available", "byName", "byNew"], inventoryFilter.sort)}${formButton("apply")}</form>`;
  let rows = r.rows.map((p) => [
    `${esc(p.name)}<br><small>${esc(p.brand)} · #${p.id}</small>`,
    `<span class="mono">${esc(p.sku)}</span>`,
    money(p.price),
    p.stock,
    p.reserved,
    p.available,
    p.damaged,
    p.sold,
    p.returned,
    t(p.active ? "active" : "archived"),
    date(p.last_changed),
    esc(p.actor || "—"),
    role() === "warehouse" ? button("operation", "stockOp", p.id) : "—",
  ]);
  return `<div class="section-head"><h1>${t(page)}</h1>${role() === "warehouse" ? button("exportXlsx", "exportStockFilters") : ""}</div>${f}${table(["name", "sku", "price", "physical", "reserved", "available", "damaged", "sold", "returned", "status", "updated_at", "actor", "action"], rows)}${pager(r.page, r.total, "inventoryPage")}`;
}
async function staffOrdersPage() {
  const r = await api(
    "/" +
      role() +
      "/order-page?" +
      new URLSearchParams({
        q: orderQuery,
        status: orderStatus,
        page: orderPage,
      }),
  );
  orders = r.rows;
  orderPage = r.page;
  return `<h1>${t("orders")}</h1>${orderFilters()}${orders.map((o) => orderCard(o)).join("") || empty()}${pager(r.page, r.total, "ordersPage")}`;
}
async function brandsPage() {
  const rows = await api("/manager/brands");
  return `<h1>${t("brands")}</h1>${table(
    ["brand", "products", "action"],
    rows.map((r) => [
      esc(r.brand),
      r.products,
      button("edit", "renameBrand", r.brand),
    ]),
  )}`;
}

function saveLocation() {
  const path = role() ? "/" + role() : "/";
  const fragment = page === "detail" ? "detail/" + detailId : page;
  const next = path + "#" + fragment;
  if (location.pathname + location.hash !== next)
    history.pushState(null, "", next);
}
function restoreLocation() {
  const raw = location.hash.slice(1);
  if (!raw) return;
  const [view, id] = raw.split("/");
  if (role()) {
    if (menus[role()].includes(view)) page = view;
    return;
  }
  if (
    [
      "home",
      "catalog",
      "favorites",
      "cart",
      "track",
      "login",
      "register",
      "recovery",
      "about",
      "support",
      ...(user ? ["profile", "messages", "notifications"] : []),
    ].includes(view)
  )
    page = view;
  if (view === "detail" && /^[1-9][0-9]*$/.test(id || "")) {
    detailId = Number(id);
    page = "detail";
  }
}
window.addEventListener("popstate", () => {
  page = role() ? "dashboard" : "home";
  restoreLocation();
  render().catch((e) => toast(e.message, true));
});
startApp();
