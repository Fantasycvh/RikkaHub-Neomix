import i18n from "i18next";
import { initReactI18next } from "react-i18next";

import enUSCommon from "./locales/en-US/common.json";
import enUSInput from "./locales/en-US/input.json";
import enUSMarkdown from "./locales/en-US/markdown.json";
import enUSMessage from "./locales/en-US/message.json";
import enUSPage from "./locales/en-US/page.json";
import ruRUCommon from "./locales/ru-RU/common.json";
import ruRUInput from "./locales/ru-RU/input.json";
import ruRUMarkdown from "./locales/ru-RU/markdown.json";
import ruRUMessage from "./locales/ru-RU/message.json";
import ruRUPage from "./locales/ru-RU/page.json";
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

export const SUPPORTED_LANGUAGES = ["zh-CN", "zh-TW", "en-US", "ru-RU"] as const;
export type SupportedLanguage = (typeof SUPPORTED_LANGUAGES)[number];

function isSupportedLanguage(value: string | null | undefined): value is SupportedLanguage {
  return (SUPPORTED_LANGUAGES as readonly string[]).includes(value ?? "");
}

export function resolveSupportedLanguage(language?: string | null): SupportedLanguage {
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

  if (normalized.startsWith("ru")) {
    return "ru-RU";
  }

  return "en-US";
}

function getInitialLanguage(): SupportedLanguage {
  if (typeof window === "undefined") {
    return "zh-CN";
  }

  try {
    const fromStorage = window.localStorage.getItem("lang");
    if (isSupportedLanguage(fromStorage)) {
      return fromStorage;
    }
  } catch {
    // Ignore storage access errors (e.g. restricted private mode)
  }

  const browserLanguage = window.navigator.languages?.[0] ?? window.navigator.language;
  return resolveSupportedLanguage(browserLanguage);
}

const initialLanguage = getInitialLanguage();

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
    "ru-RU": {
      common: ruRUCommon,
      input: ruRUInput,
      markdown: ruRUMarkdown,
      message: ruRUMessage,
      page: ruRUPage,
    },
  },
  lng: initialLanguage,
  fallbackLng: {
    "zh-TW": ["zh-CN", "en-US"],
    default: ["en-US"],
  },
  supportedLngs: [...SUPPORTED_LANGUAGES],
  defaultNS: "common",
  ns: ["common", "input", "markdown", "message", "page"],
  interpolation: {
    escapeValue: false,
  },
});

if (typeof document !== "undefined") {
  document.documentElement.lang = initialLanguage;
}

void i18n.on("languageChanged", (language) => {
  const resolved = resolveSupportedLanguage(language);
  if (typeof window !== "undefined") {
    try {
      window.localStorage.setItem("lang", resolved);
    } catch {
      // Ignore storage access errors
    }
  }
  if (typeof document !== "undefined") {
    document.documentElement.lang = resolved;
  }
});

export default i18n;
