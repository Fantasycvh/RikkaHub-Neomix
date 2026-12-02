import assert from "node:assert/strict";

// Exercise the public catalog/locale path with a legacy pack, including pre-login startup.
const storage = new Map<string, string>();
Object.defineProperty(globalThis, "window", {
  configurable: true,
  value: {
    localStorage: {
      getItem: (key: string) => storage.get(key) ?? null,
      setItem: (key: string, value: string) => storage.set(key, value),
    },
    navigator: { languages: ["en-US"], language: "en-US" },
  },
});
const html = { lang: "" };
Object.defineProperty(globalThis, "document", { configurable: true, value: { documentElement: html } });
let locale = "en-12";
globalThis.fetch = (async (input: unknown) => ({
  ok: true,
  json: async () => String(input) === "/api/locales"
    ? { packs: [{ id: "legacy", locale, nativeName: "Legacy", versionCode: 1 }] }
    : { id: "legacy", namespaces: { common: { locale_test: "Translated" } } },
})) as typeof fetch;

const { default: i18n, loadExternalLanguages, resolveDisplayLocale, ensureAndChangeLanguage } = await import("./i18n");
for (const invalid of ["en-12", "en-US-US", "ja_JP", "en--US"]) {
  locale = invalid;
  await loadExternalLanguages();
  assert.equal(resolveDisplayLocale("pack:legacy"), "en-US", invalid);
  assert.doesNotThrow(() => new Intl.DateTimeFormat(resolveDisplayLocale("pack:legacy")));
}
await ensureAndChangeLanguage("pack:legacy");
assert.equal(i18n.t("locale_test"), "Translated");
assert.equal(html.lang, "en-US");
for (const [input, expected] of [["RU-ru", "ru-RU"], ["zh-hant-tw", "zh-Hant-TW"], ["es-419", "es-419"]]) {
  locale = input;
  await loadExternalLanguages();
  assert.equal(resolveDisplayLocale("pack:legacy"), expected);
  assert.doesNotThrow(() => new Intl.DateTimeFormat(resolveDisplayLocale("pack:legacy")));
}
console.log("PASS i18n: invalid legacy locales fall back safely; valid locales and translations remain usable");
