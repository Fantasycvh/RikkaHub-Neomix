import i18n from "i18next";
import { initReactI18next } from "react-i18next";

import enUSCommon from "./locales/en-US/common.json";
import enUSInput from "./locales/en-US/input.json";
import enUSMarkdown from "./locales/en-US/markdown.json";
import enUSMessage from "./locales/en-US/message.json";
import enUSPage from "./locales/en-US/page.json";
import zhCNCommon from "./locales/zh-CN/common.json";
import zhCNInput from "./locales/zh-CN/input.json";
import zhCNMarkdown from "./locales/zh-CN/markdown.json";
import zhCNMessage from "./locales/zh-CN/message.json";
import zhCNPage from "./locales/zh-CN/page.json";
import zhTWCommon from "./locales/zh-TW/common.json";
import zhTWInput from "./locales/zh-TW/input.json";
import zhTWMarkdown from "./locales/zh-TW/markdown.json";
import zhTWMessage from "./locales/zh-TW/message.json";
import zhTWPage from "./locales/zh-TW/page.json";

export const SUPPORTED_LANGUAGES = ["zh-CN", "zh-TW", "en-US"] as const;
export type BuiltinLanguage = (typeof SUPPORTED_LANGUAGES)[number];
export type SupportedLanguage = BuiltinLanguage;

export const EXTERNAL_PACK_PREFIX = "pack:";
const KNOWN_NAMESPACES = ["common", "input", "markdown", "message", "page"] as const;

export interface ExternalLocalePackMeta {
  id: string;
  locale: string;
  nativeName: string;
  versionCode: number;
  versionName: string;
}

interface ExternalLocaleCatalogResponse {
  activePackId?: string | null;
  packs?: ExternalLocalePackMeta[];
}

interface ExternalLocaleBundleResponse {
  id: string;
  locale: string;
  nativeName: string;
  namespaces: Record<string, Record<string, unknown>>;
}

let externalPacksSnapshot: ReadonlyArray<ExternalLocalePackMeta> = [];
const externalListeners = new Set<() => void>();
const loadedBundleVersions = new Map<string, number>();

function notifyExternalPacksChanged() {
  for (const listener of externalListeners) {
    listener();
  }
}

export function subscribeExternalLanguages(listener: () => void): () => void {
  externalListeners.add(listener);
  return () => {
    externalListeners.delete(listener);
  };
}

export function getExternalLanguages(): ReadonlyArray<ExternalLocalePackMeta> {
  return externalPacksSnapshot;
}

export function externalLanguageKey(packId: string): string {
  return `${EXTERNAL_PACK_PREFIX}${packId}`;
}

export function isExternalLanguageKey(value: string | null | undefined): boolean {
  return Boolean(value && value.startsWith(EXTERNAL_PACK_PREFIX) && value.length > EXTERNAL_PACK_PREFIX.length);
}

function isBuiltinLanguage(value: string | null | undefined): value is BuiltinLanguage {
  return (SUPPORTED_LANGUAGES as readonly string[]).includes(value ?? "");
}

export function resolveSupportedLanguage(language?: string | null): BuiltinLanguage {
  if (!language) {
    return "en-US";
  }

  const normalized = language.trim().toLowerCase().replace(/_/g, "-");
  if (normalized.startsWith("zh")) {
    if (
      normalized.includes("hant") ||
      normalized.includes("-tw") ||
      normalized.includes("-hk") ||
      normalized.includes("-mo")
    ) {
      return "zh-TW";
    }
    return "zh-CN";
  }

  return "en-US";
}

function readStoredLanguage(): string | null {
  if (typeof window === "undefined") {
    return null;
  }
  try {
    return window.localStorage.getItem("lang");
  } catch {
    return null;
  }
}

function getInitialBuiltinLanguage(): BuiltinLanguage {
  if (typeof window === "undefined") {
    return "zh-CN";
  }

  const fromStorage = readStoredLanguage();
  if (isBuiltinLanguage(fromStorage)) {
    return fromStorage;
  }

  const browserLanguage = window.navigator.languages?.[0] ?? window.navigator.language;
  return resolveSupportedLanguage(browserLanguage);
}

const initialLanguage = getInitialBuiltinLanguage();

void i18n.use(initReactI18next).init({
  resources: {
    "zh-CN": {
      common: zhCNCommon,
      input: zhCNInput,
      markdown: zhCNMarkdown,
      message: zhCNMessage,
      page: zhCNPage,
    },
    "zh-TW": {
      common: zhTWCommon,
      input: zhTWInput,
      markdown: zhTWMarkdown,
      message: zhTWMessage,
      page: zhTWPage,
    },
    "en-US": {
      common: enUSCommon,
      input: enUSInput,
      markdown: enUSMarkdown,
      message: enUSMessage,
      page: enUSPage,
    },
  },
  lng: initialLanguage,
  fallbackLng: {
    "zh-TW": ["zh-CN", "en-US"],
    default: ["en-US"],
  },
  defaultNS: "common",
  ns: [...KNOWN_NAMESPACES],
  interpolation: {
    escapeValue: false,
  },
});

export function resolveDisplayLocale(language?: string | null): string {
  if (isExternalLanguageKey(language)) {
    const id = language!.slice(EXTERNAL_PACK_PREFIX.length);
    const meta = externalPacksSnapshot.find((p) => p.id === id);
    try {
      return Intl.getCanonicalLocales(meta?.locale || "en-US")[0] || "en-US";
    } catch {
      // Packs installed by older clients and restored backups may contain invalid tags.
      return "en-US";
    }
  }
  return resolveSupportedLanguage(language);
}

function updateDocumentLang(language: string) {
  if (typeof document === "undefined") return;
  document.documentElement.lang = resolveDisplayLocale(language);
}

updateDocumentLang(initialLanguage);

void i18n.on("languageChanged", (language) => {
  const persisted = isExternalLanguageKey(language) ? language : resolveSupportedLanguage(language);
  if (typeof window !== "undefined") {
    try {
      window.localStorage.setItem("lang", persisted);
    } catch {
      // Ignore storage access errors
    }
  }
  updateDocumentLang(persisted);
});

async function fetchAndRegisterBundle(packId: string, expectedVersion?: number): Promise<boolean> {
  if (typeof window === "undefined" || typeof fetch === "undefined") return false;
  if (expectedVersion !== undefined && loadedBundleVersions.get(packId) === expectedVersion) {
    return true;
  }
  try {
    const response = await fetch(`/api/locales/${encodeURIComponent(packId)}`, {
      cache: "no-cache",
    });
    if (!response.ok) return false;
    const bundle = (await response.json()) as ExternalLocaleBundleResponse;
    const lngKey = externalLanguageKey(bundle.id);
    for (const ns of KNOWN_NAMESPACES) {
      const content = bundle.namespaces?.[ns];
      if (content && typeof content === "object") {
        i18n.addResourceBundle(lngKey, ns, content, true, true);
      }
    }
    if (expectedVersion !== undefined) {
      loadedBundleVersions.set(packId, expectedVersion);
    }
    return true;
  } catch {
    return false;
  }
}

export async function ensureAndChangeLanguage(target: string): Promise<void> {
  if (!isExternalLanguageKey(target)) {
    await i18n.changeLanguage(resolveSupportedLanguage(target));
    return;
  }
  const packId = target.slice(EXTERNAL_PACK_PREFIX.length);
  const meta = externalPacksSnapshot.find((p) => p.id === packId);
  const loaded = await fetchAndRegisterBundle(packId, meta?.versionCode);
  if (loaded) {
    await i18n.changeLanguage(target);
  }
}

export async function loadExternalLanguages(): Promise<void> {
  if (typeof window === "undefined" || typeof fetch === "undefined") return;
  try {
    const response = await fetch("/api/locales", { cache: "no-cache" });
    if (!response.ok) return;
    const catalog = (await response.json()) as ExternalLocaleCatalogResponse;
    const packs = Array.isArray(catalog.packs) ? catalog.packs : [];
    externalPacksSnapshot = packs;
    notifyExternalPacksChanged();

    const stored = readStoredLanguage();
    const desiredExternalId = isExternalLanguageKey(stored)
      ? stored!.slice(EXTERNAL_PACK_PREFIX.length)
      : stored === null && catalog.activePackId
        ? catalog.activePackId
        : null;

    if (desiredExternalId) {
      const matched = packs.find((p) => p.id === desiredExternalId);
      if (matched) {
        const ok = await fetchAndRegisterBundle(matched.id, matched.versionCode);
        if (ok) {
          await i18n.changeLanguage(externalLanguageKey(matched.id));
        }
      }
    }
  } catch {
    // Embedded backend may not be reachable in standalone dev mode
  }
}

if (typeof window !== "undefined") {
  void loadExternalLanguages();
}

export default i18n;
