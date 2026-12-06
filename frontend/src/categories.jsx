import { useEffect, useState } from "react";
import { api } from "./api.js";

export function themeKey(value) {
  return String(value || "").trim().replace(/\s+/g, " ").toLowerCase();
}

export function categoriesFor(themes, themeText) {
  const key = themeKey(themeText);
  if (!key || !Array.isArray(themes)) return [];
  const found = themes.find((item) => themeKey(item.theme) === key);
  return found && Array.isArray(found.categories) ? found.categories : [];
}

export function keepCategory(themes, themeText, category) {
  const current = category || "";
  if (!current) return "";
  if (themes == null) return current;
  return categoriesFor(themes, themeText).some((item) => item.name === current) ? current : "";
}

export function useThemeCatalog() {
  const [themes, setThemes] = useState(null);

  useEffect(() => {
    let stop = false;
    function load() {
      api.plans().then((rows) => {
        if (!stop) setThemes(rows || []);
      }).catch(() => {});
    }
    load();
    function onFocus() {
      load();
    }
    window.addEventListener("focus", onFocus);
    return () => {
      stop = true;
      window.removeEventListener("focus", onFocus);
    };
  }, []);

  return themes;
}

export function CategorySelect({ theme, category, themes, onChange, id = "category" }) {
  const options = categoriesFor(themes, theme);
  if (options.length === 0) return null;
  const full = String(theme || "").trim().replace(/\s+/g, " ");
  const label = full.length > 48 ? `${full.slice(0, 48)}…` : full;
  return (
    <label className="category-pick" htmlFor={id}>
      <span>Category</span>
      <select
        id={id}
        value={options.some((item) => item.name === category) ? category : ""}
        onChange={(event) => onChange(event.target.value)}
      >
        <option value="">None</option>
        {options.map((item) => (
          <option key={item.id} value={item.name}>{item.name}</option>
        ))}
      </select>
      <p className="hint">Optional. Time always counts on {label}. Choose a category and the same time also counts there.</p>
    </label>
  );
}
