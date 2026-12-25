import { lazy, StrictMode, Suspense, useEffect, useMemo, useState } from "react";
import { createRoot } from "react-dom/client";
import { BrowserRouter, Route, Routes, useNavigate } from "react-router";
import { api, getToken, setToken, subscribeEvents, type User } from "./lib/api";
import { CapabilitiesContext, emitLive, UserContext } from "./lib/app";
import { asTheme, dictionaries, LangContext, type Lang, type ThemeName, type UiMode } from "./lib/i18n";
import { LazyBoard, LazyFirstRun, LazyLogin } from "./lazyPages";
import "./theme/tokens.css";
import "./theme/fonts.css";
import "./style.css";

// The signed-in console is its own chunk; login and the TV board never fetch it.
const Console = lazy(() => import("./Console").then((m) => ({ default: m.Console })));

const UI_MODES: UiMode[] = ["dark", "light", "system"];

function asUiMode(value: unknown): UiMode | null {
  return UI_MODES.includes(value as UiMode) ? (value as UiMode) : null;
}
function storedTheme(): ThemeName {
  try {
    return asTheme(localStorage.getItem("farmeez.theme")) ?? "farmeez";
  } catch {
    return "farmeez";
  }
}
function storedUiMode(): UiMode {
  try {
    return asUiMode(localStorage.getItem("farmeez.uiMode")) ?? "dark";
  } catch {
    return "dark";
  }
}

function useLiveEvents(enabled: boolean) {
  useEffect(() => {
    if (!enabled) return;
    return subscribeEvents(["reading", "alert", "tasks", "log", "asset"], (ev) => emitLive(ev));
  }, [enabled]);
}

function App() {
  const [user, setUser] = useState<User | null>(null);
  const [ready, setReady] = useState(false);
  const [needsSetup, setNeedsSetup] = useState(false);
  const [lang, setLangState] = useState<Lang>(() => (localStorage.getItem("farmeez.lang") as Lang) || "th");
  const [themeName, setThemeNameState] = useState<ThemeName>(storedTheme);
  const [uiMode, setUiModeState] = useState<UiMode>(storedUiMode);
  const [capabilities, setCapabilities] = useState<string[]>([]);
  const [farmName, setFarmName] = useState("");
  const [largeText, setLargeText] = useState(() => {
    try { return localStorage.getItem("farmeez.largeText") === "1"; } catch { return false; }
  });
  const navigate = useNavigate();
  const boardOnly = window.location.pathname === "/board" || window.location.pathname.startsWith("/board/");

  useEffect(() => {
    // The TV board has its own board-scoped token and talks only to /api/board and
    // /api/events; do not call the console bootstrap endpoints from it.
    if (boardOnly) {
      setReady(true);
      return;
    }
    (async () => {
      try {
        const st = await api<{ needs_setup: boolean; farm_name?: string; default_theme?: string; default_ui_mode?: string; test_no_login?: boolean }>("/api/setup");
        try {
          const info = await api<{ capabilities?: string[] }>("/api/hub/info");
          setCapabilities(info.capabilities ?? []);
        } catch { /* hub info is best effort for extension visibility */ }
        setNeedsSetup(st.needs_setup);
        setFarmName(st.farm_name ?? "");
        // Farm-wide defaults apply until a signed-in user's own choice is known.
        const farmTheme = asTheme(st.default_theme);
        const farmMode = asUiMode(st.default_ui_mode);
        if (!getToken()) {
          if (farmTheme && !localStorage.getItem("farmeez.theme")) setThemeNameState(farmTheme);
          if (farmMode && !localStorage.getItem("farmeez.uiMode")) setUiModeState(farmMode);
        }
        // HC1 test mode: the test Hubs open as owner with no sign-in.
        if (!st.needs_setup && st.test_no_login && !getToken()) {
          try {
            const r = await api<{ token: string; user: User }>("/api/auth/test-login", { method: "POST" });
            setToken(r.token);
            const me = r.user;
            setUser(me);
            setLangState(me.lang);
            setThemeNameState(asTheme(me.theme) ?? farmTheme ?? "farmeez");
            setUiModeState(asUiMode(me.ui_mode) ?? farmMode ?? "dark");
          } catch { /* fall back to the sign-in screen */ }
        }
        if (!st.needs_setup && getToken()) {
          const me = await api<User>("/api/auth/me");
          setUser(me);
          setLangState(me.lang);
          const myTheme = asTheme(me.theme);
          const myMode = asUiMode(me.ui_mode);
          setThemeNameState(myTheme ?? farmTheme ?? "farmeez");
          setUiModeState(myMode ?? farmMode ?? "dark");
        }
      } catch {
        /* offline or signed out: the login screen handles it */
      } finally {
        setReady(true);
      }
    })();
  }, [boardOnly]);

  useEffect(() => {
    document.documentElement.classList.toggle("large-font", largeText);
    try { localStorage.setItem("farmeez.largeText", largeText ? "1" : "0"); } catch { /* ignore */ }
  }, [largeText]);

  useEffect(() => {
    document.documentElement.lang = lang;
    try {
      localStorage.setItem("farmeez.lang", lang);
    } catch {
      /* ignore */
    }
  }, [lang]);

  useEffect(() => {
    const apply = () => {
      const resolved =
        uiMode === "system" ? (window.matchMedia("(prefers-color-scheme: dark)").matches ? "dark" : "light") : uiMode;
      document.documentElement.dataset.theme = themeName;
      document.documentElement.dataset.mode = resolved;
    };
    apply();
    const mq = window.matchMedia("(prefers-color-scheme: dark)");
    mq.addEventListener("change", apply);
    return () => mq.removeEventListener("change", apply);
  }, [themeName, uiMode]);

  useEffect(() => {
    try {
      localStorage.setItem("farmeez.theme", themeName);
      localStorage.setItem("farmeez.uiMode", uiMode);
    } catch {
      /* ignore */
    }
  }, [themeName, uiMode]);

  useLiveEvents(!!user);

  const langCtx = useMemo(
    () => ({
      lang,
      s: dictionaries[lang],
      setLang: (l: Lang) => {
        setLangState(l);
        if (user) api("/api/auth/me", { method: "PATCH", body: { lang: l } }).catch(() => {});
      },
      theme: themeName,
      uiMode,
      setTheme: (t: ThemeName) => {
        setThemeNameState(t);
        if (user) api("/api/auth/me", { method: "PATCH", body: { theme: t } }).catch(() => {});
      },
      setUiMode: (m: UiMode) => {
        setUiModeState(m);
        if (user) api("/api/auth/me", { method: "PATCH", body: { ui_mode: m } }).catch(() => {});
      },
    }),
    [lang, user, themeName, uiMode],
  );

  if (!ready) return <div className="loading">…</div>;

  const signedIn = (u: User) => {
    setUser(u);
    setLangState(u.lang);
    const myTheme = asTheme(u.theme);
    const myMode = asUiMode(u.ui_mode);
    if (myTheme) setThemeNameState(myTheme);
    if (myMode) setUiModeState(myMode);
    setNeedsSetup(false);
    // Setup may just have named the farm; the console header must not show the old default.
    api<{ farm_name?: string }>("/api/setup")
      .then((st) => {
        if (st.farm_name) setFarmName(st.farm_name);
      })
      .catch(() => {});
    if (window.location.pathname !== "/board") navigate("/");
  };

  return (
    <LangContext.Provider value={langCtx}>
      <CapabilitiesContext.Provider value={capabilities}>
      <UserContext.Provider value={{ user, setUser }}>
        <Suspense fallback={<div className="loading">…</div>}>
          {boardOnly ? (
            <Routes>
              <Route path="/board" element={<LazyBoard />} />
            </Routes>
          ) : needsSetup ? (
            <LazyFirstRun onDone={signedIn} />
          ) : !user ? (
            <Routes>
              <Route path="*" element={<LazyLogin onDone={signedIn} />} />
            </Routes>
          ) : (
            <Console
              capabilities={capabilities}
              farmName={farmName}
              largeText={largeText}
              onToggleLargeText={() => setLargeText((v) => !v)}
            />
          )}
        </Suspense>
      </UserContext.Provider>
      </CapabilitiesContext.Provider>
    </LangContext.Provider>
  );
}

createRoot(document.getElementById("root")!).render(
  <StrictMode>
    <BrowserRouter>
      <App />
    </BrowserRouter>
  </StrictMode>,
);
