"use strict";
const $ = (s) => document.querySelector(s),
  app = $("#app"),
  modal = $("#modal");
let lang = localStorage.getItem("qor-lang") || "kk",
  theme = localStorage.getItem("qor-theme") || "light",
  user = null,
  csrf = "",
  csrfHeader = "X-CSRF-TOKEN",
  products = [],
  staffProducts = [],
  orders = [],
  page = "home",
  detailId = null,
  filters = {
    q: "",
    brand: "",
    storage: "",
    max: "",
    sort: "default",
    available: false,
  };
function load(key, fallback) {
  try {
    return JSON.parse(localStorage.getItem(key)) ?? fallback;
  } catch {
    return fallback;
  }
}
let cart = load("qor-cart", {}),
  favorites = load("qor-favorites", []);
if (!cart || typeof cart !== "object" || Array.isArray(cart)) cart = {};
if (!Array.isArray(favorites)) favorites = [];
const t = (k) => (words[k] || [k, k, k])[{ kk: 0, ru: 1, en: 2 }[lang] ?? 0];
const esc = (v) =>
  String(v ?? "").replace(
    /[&<>"']/g,
    (c) =>
      ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[
        c
      ],
  );
const money = (n) => Number(n || 0).toLocaleString("ru-RU") + " ₸";
const date = (v) =>
  v
    ? new Date(v).toLocaleString(
        lang === "kk" ? "kk-KZ" : lang === "ru" ? "ru-RU" : "en-GB",
      )
    : "—";
const safeUrl = (v) =>
  typeof v === "string" &&
  (/^https:\/\//.test(v) ||
    /^\/api\/images\/\d+$/.test(v) ||
    v === "/img/iphone16promax.webp" ||
    /^\/img\/phone-\d{2}\.svg$/.test(v))
    ? v
    : "/img/phone-01.svg";
const role = () =>
  user?.role === "MANAGER"
    ? "manager"
    : user?.role === "WAREHOUSE"
      ? "warehouse"
      : "";
const countCart = () =>
  Object.values(cart).reduce((s, n) => s + Number(n || 0), 0);
function persist() {
  if (user) {
    queueStateSave();
    return;
  }
  localStorage.setItem("qor-cart", JSON.stringify(cart));
  localStorage.setItem("qor-favorites", JSON.stringify(favorites));
  localStorage.setItem("qor-recent", JSON.stringify(recent));
}
function applyTheme() {
  document.documentElement.lang = lang;
  document.body.dataset.portal = role() === "manager" ? "admin" : role() === "warehouse" ? "staff" : "shop";
  document.documentElement.dataset.theme =
    theme === "system"
      ? matchMedia("(prefers-color-scheme: dark)").matches
        ? "dark"
        : "light"
      : theme;
}
matchMedia("(prefers-color-scheme: dark)").addEventListener(
  "change",
  applyTheme,
);
function toast(msg, error = false) {
  const el = $("#toast");
  el.textContent = msg;
  el.className = error ? "error" : "";
  el.style.display = "block";
  clearTimeout(toast.timer);
  toast.timer = setTimeout(() => (el.style.display = "none"), 4200);
}
async function api(path, method = "GET", data) {
  const opts = { method, headers: {} };
  if (method !== "GET") {
    opts.headers[csrfHeader] = csrf;
    if (data !== undefined) {
      opts.headers["Content-Type"] = "application/json";
      opts.body = JSON.stringify(data);
    }
  }
  const r = await fetch("/api" + path, opts);
  if (!r.ok) {
    let msg =
      r.status === 403
        ? t("denied")
        : r.status === 401
          ? t("unauthorized")
          : t("error");
    try {
      const j = await r.json();
      if (j.error && Object.hasOwn(words, j.error)) msg = t(j.error);
      else if (j.error && lang === "en") msg = j.error;
    } catch {}
    throw new Error(msg);
  }
  return r.status === 204 ? null : r.json();
}
async function session() {
  let s;
  try {
    s = await api("/session");
  } catch (e) {
    s = await api("/session");
  }
  csrf = s.csrf;
  csrfHeader = s.header;
  user = s.user;
  await syncAccount();
  return s;
}
function button(label, act, id = "", cls = "", disabled = false) {
  return `<button type="button" class="${cls}" data-act="${act}" data-id="${esc(id)}" ${disabled ? "disabled" : ""}>${esc(t(label))}</button>`;
}
function brand() {
  return `<button type="button" class="brand" data-act="nav" data-id="${role() ? "dashboard" : "home"}"><span class="logo-mark"><img src="/logo.svg" alt=""></span><span>QOR Mobile</span></button>`;
}
function tools() {
  return `<div class="tools"><select id="lang" aria-label="Language"><option value="kk" ${lang === "kk" ? "selected" : ""}>Қаз</option><option value="ru" ${lang === "ru" ? "selected" : ""}>Рус</option><option value="en" ${lang === "en" ? "selected" : ""}>Eng</option></select><select id="theme" aria-label="Theme">${["Light", "Dark", "Soft", "System"].map((x) => `<option value="${x.toLowerCase()}" ${theme === x.toLowerCase() ? "selected" : ""}>${t("theme" + x)}</option>`).join("")}</select></div>`;
}
function nav(k) {
  return `<button type="button" class="${page === k ? "active" : ""}" data-act="nav" data-id="${k}">${esc(t(k))}${k === "cart" && countCart() ? ` (${countCart()})` : ""}</button>`;
}
const navIcons = {
  home: '<path d="m3 10 9-7 9 7v10h-6v-6H9v6H3z"/>',
  catalog: '<rect x="3" y="3" width="7" height="7" rx="1"/><rect x="14" y="3" width="7" height="7" rx="1"/><rect x="3" y="14" width="7" height="7" rx="1"/><rect x="14" y="14" width="7" height="7" rx="1"/>',
  favorites: '<path d="M20.8 4.6a5.5 5.5 0 0 0-7.8 0L12 5.7l-1.1-1.1a5.5 5.5 0 0 0-7.8 7.8L12 21l8.8-8.6a5.5 5.5 0 0 0 0-7.8Z"/>',
  cart: '<path d="M2 3h3l3 13h11l3-10H6"/><circle cx="9" cy="21" r="1"/><circle cx="18" cy="21" r="1"/>',
  track: '<rect x="3" y="5" width="18" height="15" rx="2"/><path d="M3 10h18M12 5v5"/>',
  profile: '<circle cx="12" cy="8" r="3.5"/><path d="M4 21c.5-5 4-7 8-7s7.5 2 8 7"/>',
  notifications: '<path d="M18 8a6 6 0 0 0-12 0c0 7-3 7-3 9h18c0-2-3-2-3-9Z"/><path d="M10 21h4"/>',
  support: '<path d="M21 11a9 9 0 0 1-9 9H4l2-4a9 9 0 1 1 15-5Z"/><path d="M8 11h8"/>'
};
function navIcon(k) { return `<svg viewBox="0 0 24 24" width="21" height="21" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">${navIcons[k] || navIcons.profile}</svg>`; }
function iconNav(k, icon = k, cls = "icon-btn") { return `<button type="button" class="${cls} ${page === k ? "active" : ""}" data-act="nav" data-id="${k}" title="${esc(t(k))}" aria-label="${esc(t(k))}">${navIcon(icon)}</button>`; }
function shopShell(body) {
  const links = ["home", "catalog", "favorites", "cart", "track"];
  app.innerHTML = `<header class="top"><div class="top-inner">${brand()}<nav aria-label="${esc(t("catalog"))}">${links.map(nav).join("")}</nav><div class="head-actions">${iconNav(user ? "notifications" : "support", user ? "notifications" : "support")}${tools()}${user ? iconNav("profile", "profile", "icon-btn profile-short") : button("login", "nav", "login", "primary login-short")}</div></div></header><main class="wrap page-enter">${body}</main><footer><b>QOR Mobile</b><span>${t("shopSubtitle")}</span><div>${button("about", "nav", "about", "small")} ${button("support", "nav", "support", "small")}</div></footer><nav class="mobile-nav" aria-label="${esc(t("catalog"))}">${[...links, user ? "profile" : "login"].map(k => `<button type="button" class="${page === k ? "active" : ""}" data-act="nav" data-id="${k}">${navIcon(k)}<small>${esc(t(k))}${k === "cart" && countCart() ? ` (${countCart()})` : ""}</small></button>`).join("")}</nav>`;
}
function stockPill(p) {
  return `<span class="pill ${p.available <= (p.low_threshold ?? 5) ? "low" : ""}">${p.available > 0 ? `${t("inStock")} · ${p.available} ${t("pcs")}` : t("out")}</span>`;
}
function productCard(p) {
  return `<article class="product"><button type="button" class="cover-open" data-act="detail" data-id="${p.id}" aria-label="${esc(p.name)}"><img class="image" src="${esc(safeUrl(p.image))}" alt="${esc(p.name)}" loading="lazy"></button><button class="fav ${favorites.includes(p.id) ? "active" : ""}" type="button" data-act="favorite" data-id="${p.id}" aria-label="${t("favorites")}">${favorites.includes(p.id) ? "♥" : "♡"}</button><div class="muted">${esc(p.brand)} · ${esc(p.storage)}</div><h3 data-act="detail" data-id="${p.id}">${esc(p.name)}</h3>${stockPill(p)}<div class="money">${money(p.price)}</div><div class="bottom">${button("details", "detail", p.id)}${button("addCart", "add", p.id, "primary", p.available < 1)}</div></article>`;
}
function grid(ps) {
  return ps.length
    ? `<div class="grid">${ps.map(productCard).join("")}</div>`
    : `<div class="empty">${t("empty")}</div>`;
}
function home() {
  return `<section class="hero"><div class="hero-copy"><div class="eyebrow">${t("heroKicker")}</div><h1>${t("hero")}</h1><p>${t("heroText")}</p><div class="hero-buttons">${button("browsePhones", "nav", "catalog", "primary")}${button("track", "nav", "track")}</div><form data-form="homeSearch" class="hero-search"><input aria-label="${t("search")}" name="q" placeholder="${t("storeSearch")}">${formButton("applySearch")}</form></div><div class="hero-art" aria-hidden="true"><span class="art-circle"></span><div class="floating-phone phone-one"><img src="/img/phone-01.svg" alt=""></div><div class="floating-phone phone-two"><img src="/img/iphone16promax.webp" alt=""></div><div class="floating-phone phone-three"><img src="/img/phone-07.svg" alt=""></div></div></section><div class="value-row">${["stepFind", "stepOrder", "stepReceive"].map((k,i)=>`<div><b>0${i+1}</b><span>${t(k)}</span></div>`).join("")}</div><div class="shop-teaser"><div><span class="eyebrow">QOR MOBILE</span><h2>${t("brands")}</h2><nav class="brands" aria-label="${t("brands")}">${facets.brand.map(brandLink).join("")}</nav></div>${button("catalog", "nav", "catalog", "primary")}</div><div class="section-head collection-head"><div><span class="eyebrow">${t("collection")}</span><h2>${t("new")}</h2></div>${button("browsePhones", "nav", "catalog", "link-btn")}</div>${grid(newest)}${popular.length ? `<div class="section-head collection-head"><h2>${t("popular")}</h2></div>${grid(popular)}` : ""}`;
}
function option(v, label, selected) {
  return `<option value="${esc(v)}" ${selected ? "selected" : ""}>${esc(label)}</option>`;
}
function catalog() {
  return catalogView();
}
function catalogGrid() {
  return grid(products);
}
function productDetail() {
  let p = products.find((x) => x.id === detailId);
  if (!p) return `<div class="empty">${t("empty")}</div>`;
  return `${button("back", "nav", "catalog")}<div class="detail panel"><img src="${esc(safeUrl(p.image))}" alt="${esc(p.name)}"><div><div class="muted">${esc(p.sku)} · ${esc(p.brand)}</div><h1>${esc(p.name)}</h1><p>${esc(p.description)}</p>${stockPill(p)}<p class="money">${money(p.price)}</p><div class="spec">${[
    "storage",
    "ram",
    "color",
    "display",
    "chip",
    "camera",
    "os",
    "warranty",
    "box_contents",
  ]
    .filter((k) => p[k])
    .map((k) => `<div class="muted">${t(k)}</div><div>${esc(p[k])}</div>`)
    .join(
      "",
    )}</div><p>${p.source_url?.startsWith("https://") ? `<a href="${esc(p.source_url)}" target="_blank" rel="noopener noreferrer">${t("source_url")}</a>` : ""}</p><label>${t("quantity")}<input id="detailqty" type="number" min="1" max="${p.available}" value="1" ${p.available < 1 ? "disabled" : ""}></label><div class="section-head">${button("addCart", "addDetail", p.id, "primary", p.available < 1)}${button("buy", "buyDetail", p.id, "", p.available < 1)}${button("favorites", "favorite", p.id)}</div></div></div>`;
}
function field(k, value = "", type = "text", required = true) {
  return `<label>${t(k)}<input name="${k}" type="${type}" value="${esc(value)}" ${required ? "required" : ""} ${type === "password" ? (k === "old" ? 'maxlength="72" autocomplete="current-password"' : 'minlength="6" maxlength="72" autocomplete="new-password"') : ""} ${type === "number" ? 'min="0" step="1"' : ""}></label>`;
}
function formButton(k = "save") {
  return `<button class="primary" type="submit">${t(k)}</button>`;
}
function cartPage() {
  let rows = Object.entries(cart)
    .map(([id, n]) => ({
      p: products.find((x) => x.id === Number(id)),
      n: Number(n),
    }))
    .filter((x) => x.p && x.n > 0);
  let total = rows.reduce((s, x) => s + x.p.price * x.n, 0);
  return `<h1>${t("cart")}</h1>${!rows.length ? `<div class="panel empty">${t("empty")}</div>` : `<div class="split"><div class="panel">${rows.map(({ p, n }) => `<div class="line"><img src="${esc(safeUrl(p.image))}" alt=""><div class="grow"><b>${esc(p.name)}</b><div class="muted">${money(p.price)} · ${t("available")}: ${p.available}</div>${n > p.available ? `<span class="warn">${t("stockError")}</span>` : ""}</div><div class="rowbuttons"><button data-act="minus" data-id="${p.id}">−</button><b>${n}</b><button data-act="plus" data-id="${p.id}" ${n >= p.available ? "disabled" : ""}>+</button></div><b>${money(p.price * n)}</b>${button("remove", "remove", p.id, "small")}</div>`).join("")}<div class="section-head"><b>${t("total")}</b><span class="money">${money(total)}</span></div></div><div class="panel"><h2>${t("checkout")}</h2><p class="muted">${t("guest")} · ${t("demo")}</p><form class="form" data-form="checkout">${field("full_name", user?.full_name)}${field("phone", user?.phone, "tel")}${choice("fulfillment", ["delivery", "pickup"])}${field("address", user?.address)}${choice("payment", ["cash", "terminal"])}${field("comment", "", "text", false)}<button class="primary" type="submit" ${rows.some((x) => x.n > x.p.available) ? "disabled" : ""}>${t("buy")}</button></form></div></div>`}`;
}
function loginPage() {
  return `<div class="panel login-panel"><h1>${t("login")}</h1><p class="muted">${t("loginHint")}</p><form class="form" data-form="login"><label>${t("username")}<input name="username" type="text" autocomplete="username" autocapitalize="none" spellcheck="false" required></label><label>${t("password")}<input name="password" id="login-password" type="password" autocomplete="current-password" required></label><label class="show-password"><input id="show-login-password" type="checkbox">${t("showPassword")}</label><p class="login-error" role="alert" hidden></p>${formButton("login")}</form><div class="auth-links">${button("register", "nav", "register", "link-btn")}${button("recovery", "nav", "recovery", "link-btn")}</div></div>`;
}
function registerPage() {
  return `<div class="panel login-panel register-panel"><h1>${t("register")}</h1><p class="muted">${t("registrationRules")}</p><label>${t("strength")}<meter id="strength" min="0" max="4" value="0"></meter></label><form class="form" data-form="register"><label>${t("username")}<input name="username" type="text" autocomplete="username" autocapitalize="none" spellcheck="false" minlength="3" maxlength="80" required></label>${field("password", "", "password")}${field("password_confirm", "", "password")}<label class="show-password"><input id="show-register-password" type="checkbox">${t("showPassword")}</label>${field("full_name")}${field("phone", "", "tel")}${field("address", "", "text", false)}<p class="login-error" role="alert" hidden></p>${formButton("register")}</form><div class="auth-links">${button("login", "nav", "login", "link-btn")}</div></div>`;
}
function trackPage() {
  return `<h1>${t("track")}</h1><div class="panel"><form class="form" data-form="track">${field("orderCode")}${field("phone", "", "tel")}${formButton("track")}</form></div><div id="track-result"></div>`;
}
function orderCard(o, personal = false) {
  return `<div class="panel"><div class="section-head"><b>${esc(o.code)}</b><span class="pill">${t(o.status)}</span></div><div class="muted">${date(o.created_at)}</div>${!personal && o.full_name ? `<p>${esc(o.full_name)} · ${esc(o.phone)}<br>${esc(o.address)}</p>` : ""}${o.items.map((i) => `<div class="line"><span>${esc(i.product_name)} × ${i.quantity}</span><b>${money(i.unit_price * i.quantity)}</b></div>`).join("")}<div class="section-head"><b>${t("total")}</b><b>${money(o.total)}</b></div>${orderExtras(o, personal)}${role() === "warehouse" ? orderActions(o) : ""}</div>`;
}
function orderActions(o) {
  const next = {
    NEW: "PREPARING",
    PREPARING: "READY",
    READY: o.fulfillment === "pickup" ? "COMPLETED" : "SHIPPED",
    SHIPPED: "COMPLETED",
  }[o.status];
  return `<div class="rowbuttons">${next ? button(next, "orderStatus", `${o.id}:${next}`, "primary") : ""}${["NEW", "PREPARING", "READY"].includes(o.status) ? button("cancelOrder", "orderStatus", `${o.id}:CANCELLED`, "danger") : ""}${o.status === "COMPLETED" && o.return_status === "APPROVED" ? button("returnOrder", "returnOrder", o.id) : ""}</div>`;
}
function profilePage(my = []) {
  return `<h1>${t("profile")}</h1><div class="account-layout"><div class="panel"><div class="section-head"><h2>${esc(user.username)}</h2>${button("logout", "logout")}</div><p class="muted">${t("last_login")}: ${date(user.last_login)} · ${t("created_at")}: ${date(user.created_at)}</p><form class="form" data-form="profile">${field("full_name", user.full_name)}${field("phone", user.phone, "tel")}${field("address", user.address, "text", false)}${field("old", "", "password")}${formButton()}</form></div><div class="account-side"><div class="panel"><h2>${t("changePass")}</h2><form class="form" data-form="password">${field("old", "", "password")}${field("password", "", "password")}${field("password_confirm", "", "password")}${formButton()}</form><p>${button("sessions", "sessions", "", "danger")}</p></div><div class="panel"><h2>${t("changeUsername")}</h2><form class="form" data-form="username">${field("username", user.username)}${field("old", "", "password")}${formButton()}</form></div></div></div>${!role() ? `<h2>${t("history")}</h2>${my.map((o) => orderCard(o, true)).join("") || `<div class="empty">${t("empty")}</div>`}` : ""}`;
}
const menus = {
  manager: [
    "dashboard",
    "products",
    "stock",
    "orders",
    "users",
    "staff",
    "security",
    "backup",
    "settings",
  ],
  warehouse: [
    "dashboard",
    "stock",
    "orders",
    "damaged",
    "inventory",
    "ownAudit",
    "settings",
  ],
};
function staffShell(body) {
  app.innerHTML = `<header class="staff-top"><div class="staff-top-inner"><div class="portal-title">QOR MOBILE <span>${esc(t(role()))}</span></div><div class="staff-person">${esc(user.full_name)}</div><div class="head-actions">${iconNav("notifications")}${tools()}${button("refresh", "refresh", "", "small")}${button("logout", "logout", "", "small")}</div></div></header><div class="staff-layout ${role()}"><aside class="side"><div class="portal-side-brand"><b>QOR MOBILE</b><small>${esc(t(role()))}</small></div>${menus[role()].map(nav).join("")}<div class="spacer"></div>${button("logout", "logout")}</aside><main class="staff-main page-enter">${body}</main></div>`;
}
function dashboardWelcome() { return `<div class="portal-welcome"><span class="eyebrow">QOR MOBILE · ${esc(t(role()))}</span><h2>${esc(t("welcome"))}, ${esc(user.full_name)}</h2><p>${esc(t("dashboardIntro"))}</p></div>`; }
function stats(items) {
  return `<div class="stats">${items.map(([key, val]) => `<div class="stat"><span class="muted">${t(key)}</span><strong>${esc(val)}</strong></div>`).join("")}</div>`;
}
async function warehouseOverview() {
  const { metrics: m, low } = await api("/warehouse/overview");
  return `<h1>${t("dashboard")}</h1>${dashboardWelcome()}${stats([
    ["products", m.products],
    ["available", m.available],
    ["reserved", m.reserved],
    ["damaged", m.damaged],
    ["newOrders", m.incoming],
  ])}<div class="quick">${nav("orders")}${nav("inventory")}${nav("movements")}</div>${panel("low", low.map((p) => `<div class="line"><b>${esc(p.name)}</b><span>${esc(p.sku)} · ${p.available}</span></div>`).join("") || empty())}`;
}
function table(headers, rows) {
  return `<div class="table-wrap"><table><thead><tr>${headers.map((k) => `<th>${esc(t(k))}</th>`).join("")}</tr></thead><tbody>${rows.map((row) => `<tr>${row.map((v) => `<td>${v}</td>`).join("")}</tr>`).join("")}</tbody></table></div>`;
}
function staffSearch(rows) {
  return `<input id="staffsearch" placeholder="${t("search")}"><div id="stafftable">${rows}</div>`;
}
function managerProductTable(ps) {
  return table(
    ["name", "brand", "price", "available", "status", "action"],
    ps.map((p) => [
      `${esc(p.name)}<div class="muted">${esc(p.sku)}</div>`,
      esc(p.brand),
      money(p.price),
      p.available,
      t(p.active ? "active" : "archived"),
      `<div class="rowbuttons">${button("edit", "editProduct", p.id, "small") + button("photos", "photos", p.id, "small")}${button(p.active ? "archive" : "restoreProduct", "archiveProduct", p.id, "small")}</div>`,
    ]),
  );
}
function stockTable(ps) {
  return table(
    ["name", "price", "physical", "reserved", "available", "damaged", "action"],
    ps.map((p) => [
      `${esc(p.name)}<div class="muted">${esc(p.sku)} · ${p.active ? "" : t("archived")}</div>`,
      `${money(p.price)} ${role() === "warehouse" ? `<span title="${t("locked")}">🔒</span>` : ""}`,
      p.stock,
      p.reserved,
      `<span class="${p.available <= (p.low_threshold ?? 5) ? "warn" : ""}">${p.available}</span>`,
      p.damaged,
      role() === "warehouse"
        ? button("operation", "stockOp", p.id, "small")
        : "—",
    ]),
  );
}
function usersPage(users) {
  return `<h1>${t("users")}</h1><div class="panel"><select id="account-filter">${["all", "active", "blocked", "deleted"].map((k) => option(k, t(k), userStatus === k)).join("")}</select><input id="customer-search" placeholder="${t("searchLogin")}"><div id="customer-list">${usersTable(users)}</div></div>`;
}
let managerUsers = [];
function usersTable(users) {
  users = users.filter(
    (u) =>
      !userStatus ||
      userStatus === "all" ||
      userStatus ===
        (u.deleted_at ? "deleted" : u.active ? "active" : "blocked"),
  );
  return table(
    [
      "username",
      "full_name",
      "created_at",
      "status",
      "accountReason",
      "action",
    ],
    users.map((u) => [
      esc(u.username),
      esc(u.full_name),
      date(u.created_at),
      t(u.deleted_at ? "deleted" : u.active ? "active" : "blocked"),
      esc(u.account_reason || "—"),
      `<div class="rowbuttons">${button("customerOrders", "customerOrders", u.id, "small")}${u.deleted_at ? "" : button(u.active ? "block" : "unblock", "customerState", u.id + ":" + (u.active ? "block" : "unblock"), "small") + button("resetPass", "customerPassword", u.id, "small") + button("sessions", "revokeUser", u.id, "small") + button("deleteAccount", "customerState", u.id + ":delete", "danger small")}</div>`,
    ]),
  );
}
function staffPage(s) {
  return `<h1>${t("staff")}</h1><div class="panel">${button("newStaff", "newStaff", "", "primary")}${table(
    ["username", "full_name", "last_login", "status", "action"],
    s.map((u) => [
      esc(u.username),
      esc(u.full_name) + " · " + t(u.role.toLowerCase()),
      date(u.last_login),
      t(u.active ? "active" : "blocked"),
      `<div class="rowbuttons">${button(u.active ? "block" : "unblock", "staffState", `${u.id}:${!u.active}`, "small")}${button("resetPass", "resetStaff", u.id, "small")}</div>`,
    ]),
  )}</div>`;
}
function auditTable(log) {
  return table(
    [
      "created_at",
      "action",
      "name",
      "actor",
      "db_user",
      "old_value",
      "new_value",
      "reason",
    ],
    log.map((a) => [
      date(a.created_at),
      esc(t(a.action)),
      esc(a.name || "—"),
      esc(t(a.actor)),
      esc(t(a.db_user)),
      esc(a.old_value || "—"),
      esc(a.new_value || "—"),
      esc(eventDetail(a.reason || "—")),
    ]),
  );
}
function backupPage(b) {
  return `<h1>${t("backup")}</h1><div class="panel"><p>${t("manualRestore")}</p>${button("createBackup", "backupCreate", "", "primary")}${table(
    ["name", "size", "action"],
    b.map((x) => [
      esc(x.name),
      Math.round(x.bytes / 1024) + " KB",
      `<div class="rowbuttons"><a href="/api/manager/backups/${encodeURIComponent(x.name)}/download">${t("download")}</a></div>`,
    ]),
  )}<div id="backup-result"></div></div>`;
}
async function render() {
  applyTheme();
  if (await renderWorkspacePage()) return;
  if (role()) {
    if (!menus[role()].includes(page)) page = "dashboard";
    if (page === "products") staffProducts = await api("/manager/products");
    let b = "";
    switch (page) {
      case "dashboard":
        b =
          role() === "manager"
            ? await managerOverview()
            : await warehouseOverview();
        break;
      case "products":
        b = `<div class="section-head"><h1>${t("products")}</h1>${button("addProduct", "newProduct", "", "primary")}${button("report", "report")}</div><div class="panel">${staffSearch(managerProductTable(staffProducts))}</div>`;
        break;
      case "stock":
      case "damaged":
      case "inventory":
        b = `<h1>${t(page)}</h1><div class="panel">${role() === "warehouse" ? button("exportXlsx", "stockExport") : ""}${staffSearch(stockTable(page === "damaged" ? staffProducts.filter((p) => p.damaged > 0) : staffProducts))}</div>`;
        break;
      case "orders":
        b = `<h1>${t("orders")}</h1>${orderFilters()}${
          orders
            .filter(
              (o) =>
                (!orderStatus || o.status === orderStatus) &&
                o.code.toLowerCase().includes(orderQuery),
            )
            .map((o) => orderCard(o))
            .join("") || `<div class="empty">${t("empty")}</div>`
        }`;
        break;
      case "users":
        managerUsers = await api("/manager/users");
        b = usersPage(managerUsers);
        break;
      case "staff":
        b = staffPage(await api("/manager/staff"));
        break;
      case "security":
        b = await securityView();
        break;
      case "ownAudit":
        b = `<h1>${t("ownAudit")}</h1><div class="panel">${auditTable(await api("/warehouse/audit"))}</div>`;
        break;
      case "backup":
        b = backupPage(await api("/manager/backups"));
        break;
      case "settings":
        b = profilePage() + (await devicesView());
        break;
    }
    staffShell(b);
    return;
  }
  if (["home", "catalog", "detail", "favorites", "cart"].includes(page))
    await fetchSelection();
  let b = "";
  switch (page) {
    case "home":
      b = home();
      break;
    case "catalog":
      b = catalog();
      break;
    case "detail":
      b = productDetail() + (await galleryAndRecent());
      break;
    case "favorites":
      b = `<h1>${t("favorites")}</h1>${grid(products.filter((p) => favorites.includes(p.id)))}`;
      break;
    case "cart":
      b = cartPage();
      if (user && countCart()) {
        const ad = await api("/profile/addresses");
        if (ad.length)
          b = b.replace(
            '<input name="address"',
            `<select id="saved-address">${option("", t("addresses"), true)}${ad.map((x) => option(x.address, x.label, false)).join("")}</select><input name="address"`,
          );
      }
      break;
    case "track":
      b = trackPage();
      break;
    case "login":
      b = loginPage();
      break;
    case "register":
      b = registerPage();
      break;
    case "profile":
      if (user) {
        const history = await api(
          "/profile/order-page?page=" + customerOrderPage,
        );
        customerOrderPage = history.page;
        b =
          accountLinks() +
          profilePage(history.rows) +
          pager(history.page, history.total, "customerOrderPage") +
          (await addressesView()) +
          (await devicesView());
      } else b = loginPage();
      break;
    default:
      page = "home";
      b = home();
  }
  shopShell(b);
}
function showModal(title, body) {
  modal.innerHTML = `<div class="modal-head"><h2>${esc(title)}</h2>${button("close", "closeModal", "", "small")}</div>${body}`;
  modal.showModal();
}
function productForm(p) {
  const isNew = !p;
  return `<form class="form" data-form="product" data-id="${p?.id || ""}"><div class="form-grid">${["name", "brand", "price", "storage", "color", "display", "chip", "camera", "os"].map((k) => field(k, p?.[k], k === "price" ? "number" : "text")).join("")}</div>${field("ram", p?.ram, "text", false)}${field("warranty", p?.warranty, "text", false)}${field("box_contents", p?.box_contents, "text", false)}${field("description", p?.description, "text", false)}${field("low_threshold", p?.low_threshold ?? 5, "number")}${field("image", p?.image, "text", false)}${field("source_url", p?.source_url, "url", false)}${!isNew ? field("reason", "", "text", false) : ""}${formButton()}</form>`;
}
function stockForm(p) {
  return `<p>${esc(p.name)} · ${t("physical")}: ${p.stock}, ${t("reserved")}: ${p.reserved}</p><p class="muted">🔒 ${t("locked")} · ${money(p.price)}</p><form class="form" data-form="stock" data-id="${p.id}"><label>${t("operation")}<select name="op">${["receive", "remove", "damage", "repair", "count"].map((x) => option(x, t(x === "remove" ? "issue" : x), page === "inventory" ? x === "count" : page === "damaged" ? x === "repair" : x === "receive")).join("")}</select></label>${field("quantity", "", "number")}${field("reason")}${formButton()}</form>`;
}
function add(id, n = 1) {
  const p = products.find((x) => x.id === id);
  n = Number(n);
  if (
    !p ||
    !Number.isInteger(n) ||
    n < 1 ||
    Number(cart[id] || 0) + n > p.available
  ) {
    toast(t("stockError"), true);
    return false;
  }
  cart[id] = Number(cart[id] || 0) + n;
  persist();
  toast(t("added"));
  return true;
}
async function action(act, id) {
  if (await workspaceAction(act, id)) return;
  switch (act) {
    case "nav":
      page = id;
      saveLocation();
      break;
    case "refresh":
      await session();
      break;
    case "detail":
      detailId = Number(id);
      recent = [detailId, ...recent.filter((x) => x !== detailId)].slice(0, 20);
      persist();
      page = "detail";
      saveLocation();
      break;
    case "favorite": {
      let n = Number(id);
      favorites = favorites.includes(n)
        ? favorites.filter((x) => x !== n)
        : [...favorites, n];
      persist();
      break;
    }
    case "add":
    case "plus":
      add(Number(id));
      break;
    case "addDetail":
    case "buyDetail":
      if (add(Number(id), $("#detailqty")?.value || 1) && act === "buyDetail")
        page = "cart";
      break;
    case "minus":
      cart[id] = Math.max(0, Number(cart[id] || 0) - 1);
      if (!cart[id]) delete cart[id];
      persist();
      break;
    case "remove":
      delete cart[id];
      persist();
      break;
    case "closeModal":
      modal.close();
      return;
    case "logout":
      history.replaceState(null, "", "/");
      await stateSaving;
      await fetch("/logout", {
        method: "POST",
        headers: { [csrfHeader]: csrf },
      });
      await session();
      page = "home";
      break;
    case "sessions":
      if (!confirm(t("sessions"))) return;
      await api("/profile/sessions", "POST");
      location.reload();
      return;
    case "newProduct":
      showModal(t("addProduct"), productForm(null));
      return;
    case "editProduct":
      showModal(
        t("edit"),
        productForm(staffProducts.find((p) => p.id === Number(id))),
      );
      return;
    case "archiveProduct": {
      const p = staffProducts.find((x) => x.id === Number(id));
      if (!confirm(t(p.active ? "archive" : "restoreProduct") + "?")) return;
      await api("/manager/products/" + id + "/archive", "POST", {
        active: !p.active,
      });
      break;
    }
    case "stockOp":
      showModal(
        t("operation"),
        stockForm(staffProducts.find((x) => x.id === Number(id))),
      );
      return;
    case "customerOrders": {
      const items = await api("/manager/users/" + id + "/orders");
      showModal(
        t("customerOrders"),
        items.map((o) => orderCard(o, true)).join("") || `<p>${t("empty")}</p>`,
      );
      return;
    }
    case "customerState": {
      const [uid, op] = id.split(":");
      showModal(
        t(op === "delete" ? "deleteAccount" : op),
        `<form class="form" data-form="customerState" data-id="${esc(uid)}"><input type="hidden" name="operation" value="${esc(op)}">${op === "delete" ? `<p>${t("deleteNote")}</p>` : ""}${field("reason")}${formButton()}</form>`,
      );
      return;
    }
    case "customerPassword":
      showModal(
        t("resetPass"),
        `<form class="form" data-form="customerPassword" data-id="${esc(id)}">${field("password", "", "password")}${field("password_confirm", "", "password")}${formButton()}</form>`,
      );
      return;
    case "newStaff":
      showModal(
        t("newStaff"),
        `<p>${t("staffRule")}</p><form class="form" data-form="staff">${field("username")}${field("full_name")}${choice("role", ["WAREHOUSE", "MANAGER"])}${field("password", "", "password")}${formButton()}</form>`,
      );
      return;
    case "blockStaff": {
      const [uid, active] = id.split(":");
      if (!confirm(t(active === "true" ? "unblock" : "block") + "?")) return;
      await api("/manager/staff/" + uid + "/active", "POST", {
        active: active === "true",
      });
      break;
    }
    case "resetStaff":
      showModal(
        t("resetPass"),
        `<form class="form" data-form="resetStaff" data-id="${id}">${field("password", "", "password")}${formButton()}</form>`,
      );
      return;
    case "orderStatus": {
      const [oid, status] = id.split(":");
      if (status === "CANCELLED" && !confirm(t("cancelOrder") + "?")) return;
      await api("/warehouse/orders/" + oid + "/status", "POST", { status });
      break;
    }
    case "returnOrder":
      showModal(
        t("returnOrder"),
        `<p>${t("returnBad")}</p><div class="rowbuttons">${button("returnGood", "returnConfirm", id + ":false")}${button("returnDamaged", "returnConfirm", id + ":true", "danger")}</div>`,
      );
      return;
    case "returnConfirm": {
      const [oid, damaged] = id.split(":");
      await api("/warehouse/orders/" + oid + "/status", "POST", {
        status: "RETURNED",
        damaged: damaged === "true",
      });
      modal.close();
      break;
    }
    case "report":
      page = "reports";
      break;
    case "backupCreate":
      toast(t("working"));
      await api("/manager/backups", "POST");
      toast(t("success"));
      break;
    default:
      return;
  }
  await render();
}
document.addEventListener("click", async (e) => {
  const el = e.target.closest("[data-act]");
  if (!el || el.disabled) return;
  const isButton = el.tagName === "BUTTON";
  if (isButton) el.disabled = true;
  try {
    await action(el.dataset.act, el.dataset.id);
  } catch (err) {
    toast(err.message, true);
  } finally {
    if (isButton && el.isConnected) el.disabled = false;
  }
});
document.addEventListener("submit", async (e) => {
  const f = e.target.closest("form[data-form]");
  if (!f) return;
  e.preventDefault();
  const b = Object.fromEntries(new FormData(f)),
    type = f.dataset.form,
    id = f.dataset.id,
    submit = f.querySelector("button[type=submit]");
  if (submit) submit.disabled = true;
  try {
    if (await workspaceForm(type, b, f)) return;
    switch (type) {
      case "login": {
        const r = await fetch("/login", {
          method: "POST",
          headers: {
            "Content-Type": "application/x-www-form-urlencoded",
            [csrfHeader]: csrf,
          },
          body: new URLSearchParams(b),
        });
        if (!r.ok)
          throw new Error(
            t(
              r.status === 429
                ? "loginLimited"
                : r.status === 401
                  ? "loginError"
                  : "loginServiceError",
            ),
          );
        await session();
        if (!user) throw new Error(t("loginServiceError"));
        history.replaceState(null, "", role() ? "/" + role() : "/");
        page = role() ? "dashboard" : "home";
        break;
      }
      case "register":
        if (b.password !== b.password_confirm)
          throw new Error(t("passwordMismatch"));
        if (new TextEncoder().encode(b.password).length > 72)
          throw new Error(t("passwordInvalid"));
        await api("/register", "POST", b);
        page = "login";
        break;
      case "checkout": {
        await stateSaving;
        b.request_id = checkoutKey(b);
        b.items = Object.entries(cart)
          .filter(
            ([id, n]) => n > 0 && products.some((p) => p.id === Number(id)),
          )
          .map(([id, quantity]) => ({
            id: Number(id),
            quantity: Number(quantity),
          }));
        const r = await api("/orders", "POST", b);
        sessionStorage.removeItem("qor-checkout");
        cart = {};
        persist();
        page = "track";
        await render();
        $("#track-result").innerHTML =
          `<div class="panel"><h2>${t("orderOK")}</h2><p>${t("orderCode")}: <b>${esc(r.code)}</b></p><p>${t("total")}: ${money(r.total)}</p></div>`;
        $("#track-result").scrollIntoView({ block: "nearest" });
        return;
      }
      case "track": {
        const r = await api("/track", "POST", {
          code: b.orderCode,
          phone: b.phone,
        });
        $("#track-result").innerHTML = orderCard(r, true);
        return;
      }
      case "profile":
        await api("/profile/details", "PUT", b);
        await session();
        break;
      case "username":
        await api("/profile/username", "POST", b);
        location.reload();
        return;
      case "customerState":
      case "customerPassword":
        if (!confirm(t("confirmAccount"))) return;
        b.confirm = true;
        await api(
          "/manager/users/" +
            id +
            (type === "customerState" ? "/state" : "/password"),
          "POST",
          b,
        );
        modal.close();
        break;
      case "password":
        await api("/profile/password", "POST", b);
        location.reload();
        return;
      case "product": {
        if (id) {
          const p = staffProducts.find((x) => x.id === Number(id));
          if (Math.abs(Number(b.price) - p.price) * 100 > p.price * 30) {
            if (!confirm(t("confirmPrice"))) return;
            b.confirm = true;
          }
        }
        await api(
          "/manager/products" + (id ? "/" + id : ""),
          id ? "PUT" : "POST",
          b,
        );
        modal.close();
        break;
      }
      case "stock":
        b.request_id = f.dataset.key || (f.dataset.key = crypto.randomUUID());
        await api("/warehouse/products/" + id + "/stock", "POST", b);
        modal.close();
        break;
      case "staff":
        await api("/manager/staff", "POST", b);
        modal.close();
        break;
      case "resetStaff":
        await api("/manager/staff/" + id + "/password", "POST", b);
        modal.close();
        break;
      default:
        return;
    }
    toast(t("success"));
    await render();
  } catch (err) {
    if (type === "login" || type === "register") {
      const error = f.querySelector(".login-error");
      if (error) {
        error.textContent = err.message;
        error.hidden = false;
      }
    }
    toast(err.message, true);
  } finally {
    if (submit && submit.isConnected) submit.disabled = false;
  }
});
document.addEventListener("change", async (e) => {
  const x = e.target;
  try {
    if (x.id === "lang") {
      lang = x.value;
      if (user)
        await api("/profile/preferences", "PUT", { language: lang, theme: theme === "soft" ? "light" : theme });
      localStorage.setItem("qor-lang", lang);
      await render();
    } else if (x.id === "theme") {
      theme = x.value;
      if (user)
        await api("/profile/preferences", "PUT", { language: lang, theme: theme === "soft" ? "light" : theme });
      localStorage.setItem("qor-theme", theme);
      applyTheme();
    } else {
      const keys = {
        brandfilter: "brand",
        storagefilter: "storage",
        sort: "sort",
        availablefilter: "available",
        maxprice: "max",
      };
      if (keys[x.id]) {
        filters[keys[x.id]] = x.type === "checkbox" ? x.checked : x.value;
        $("#catalog-grid").innerHTML = catalogGrid();
      }
    }
  } catch (err) {
    toast(err.message, true);
  }
});
document.addEventListener("input", (e) => {
  if (e.target.id === "customer-search") {
    $("#customer-list").innerHTML = usersTable(
      managerUsers.filter((u) =>
        (u.username + " " + u.full_name)
          .toLowerCase()
          .includes(e.target.value.toLowerCase()),
      ),
    );
  } else if (e.target.id === "search") {
    filters.q = e.target.value;
    $("#catalog-grid").innerHTML = catalogGrid();
  } else if (e.target.id === "staffsearch") {
    const q = e.target.value.toLowerCase();
    let ps = staffProducts.filter((p) =>
      (p.name + " " + p.sku + " " + p.brand).toLowerCase().includes(q),
    );
    if (page === "damaged") ps = ps.filter((p) => p.damaged > 0);
    $("#stafftable").innerHTML =
      page === "products" ? managerProductTable(ps) : stockTable(ps);
  }
});
async function startApp() {
  applyTheme();
  app.innerHTML = `<main class="wrap loading"><h1>QOR Mobile</h1><p>${t("working")}</p></main>`;
  try {
    await session();
    page = role()
      ? "dashboard"
      : !user && new URLSearchParams(location.search).get("login") === "1"
        ? "login"
        : "home";
    restoreLocation();
    await render();
  } catch (e) {
    app.innerHTML = `<main class="wrap"><h1>QOR Mobile</h1><p>${esc(e.message)}</p><button data-act="refresh">${t("refresh")}</button></main>`;
  }
}

// Refresh the dashboard automatically, without interrupting an open form.
setInterval(() => {
  if (role() && page === "dashboard" && !modal.open && !document.hidden)
    render().catch(() => {});
}, 15000);

document.addEventListener("change", (e) => {
  if (e.target.id === "show-login-password") {
    const p = $("#login-password");
    if (p) p.type = e.target.checked ? "text" : "password";
  }
});

document.addEventListener("change", (e) => {
  if (e.target.id === "show-register-password") {
    for (const p of e.target
      .closest("form")
      .querySelectorAll(
        'input[name="password"],input[name="password_confirm"]',
      ))
      p.type = e.target.checked ? "text" : "password";
  }
});
