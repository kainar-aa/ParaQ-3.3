const lang = localStorage.getItem("qor-lang") || "kk";
document.documentElement.lang = lang;
const mode = localStorage.getItem("qor-theme") || "system";
document.documentElement.dataset.theme =
  mode === "system"
    ? matchMedia("(prefers-color-scheme: dark)").matches
      ? "dark"
      : "light"
    : mode;
const labels = {
  403: ["Рұқсат жоқ", "Доступ ограничен", "Access denied"],
  404: ["Бет табылмады", "Страница не найдена", "Page not found"],
  500: ["Сервер қатесі", "Ошибка сервера", "Server error"],
};
document.querySelector("#error-title").textContent =
  labels[document.querySelector("[data-code]").dataset.code][
    { kk: 0, ru: 1, en: 2 }[lang] || 0
  ];
