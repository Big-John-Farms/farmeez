import { StrictMode, useEffect, useMemo, useState } from "react";
import { createRoot } from "react-dom/client";
import { BrowserRouter, Navigate, NavLink, Route, Routes, useNavigate } from "react-router";
import { api, flushOutbox, getToken, outbox, type User } from "./lib/api";
import { emitLive, UserContext } from "./lib/app";
import { dictionaries, LangContext, useT, type Lang } from "./lib/i18n";
import { CodeRedirect, ItemDetail, ItemNew, Items } from "./pages/Items";
import { Login, Setup } from "./pages/Login";
import { Scan } from "./pages/Scan";
import { Sensors } from "./pages/Sensors";
import { SettingsPage } from "./pages/Settings";
import { Tasks } from "./pages/Tasks";
import { Today } from "./pages/Today";
import "./style.css";

function useLiveEvents(enabled: boolean) {
  useEffect(() => {
    if (!enabled) return;
    let es: EventSource | null = null;
    let retry: number | undefined;
    const connect = () => {
      es = new EventSource(`/api/events?t=${encodeURIComponent(getToken() ?? "")}`);
      for (const ev of ["reading", "alert", "tasks", "log", "asset"]) es.addEventListener(ev, () => emitLive(ev));
      es.onerror = () => {
        es?.close();
        retry = window.setTimeout(connect, 5000);
      };
    };
    connect();
    return () => {
      es?.close();
      window.clearTimeout(retry);
    };
  }, [enabled]);
}

function Shell({ children }: { children: React.ReactNode }) {
  const { s } = useT();
  const [online, setOnline] = useState(navigator.onLine);
  const [pending, setPending] = useState(() => outbox().length);
  useEffect(() => {
    const count = () => setPending(outbox().length);
    const flush = () =>
      flushOutbox().then((n) => {
        count();
        if (n) emitLive("tasks");
      });
    flush();
    const timer = window.setInterval(flush, 30000);
    window.addEventListener("farmeez-outbox", count);
    window.addEventListener("online", flush);
    return () => {
      window.clearInterval(timer);
      window.removeEventListener("farmeez-outbox", count);
      window.removeEventListener("online", flush);
    };
  }, []);
  useEffect(() => {
    const on = () => setOnline(true);
    const off = () => setOnline(false);
    window.addEventListener("online", on);
    window.addEventListener("offline", off);
    return () => {
      window.removeEventListener("online", on);
      window.removeEventListener("offline", off);
    };
  }, []);
  return (
    <div className="shell">
      {!online && <div className="banner">{s.offlineBanner}</div>}
      {pending > 0 && (
        <div className="banner">
          {s.pendingSync}: {pending}
        </div>
      )}
      <main>{children}</main>
      <Nav />
    </div>
  );
}

function Nav() {
  const { s } = useT();
  const tabs = [
    { to: "/", label: s.today, icon: "☀" },
    { to: "/scan", label: s.scan, icon: "▣" },
    { to: "/items", label: s.items, icon: "❦" },
    { to: "/tasks", label: s.tasks, icon: "✓" },
    { to: "/sensors", label: s.sensors, icon: "◉" },
    { to: "/settings", label: s.settings, icon: "⚙" },
  ];
  return (
    <nav className="tabs">
      {tabs.map((t) => (
        <NavLink key={t.to} to={t.to} end={t.to === "/"}>
          <span className="icon" aria-hidden>
            {t.icon}
          </span>
          {t.label}
        </NavLink>
      ))}
    </nav>
  );
}

function App() {
  const [user, setUser] = useState<User | null>(null);
  const [ready, setReady] = useState(false);
  const [needsSetup, setNeedsSetup] = useState(false);
  const [lang, setLangState] = useState<Lang>(() => (localStorage.getItem("farmeez.lang") as Lang) || "th");
  const navigate = useNavigate();

  useEffect(() => {
    (async () => {
      try {
        const st = await api<{ needs_setup: boolean }>("/api/setup");
        setNeedsSetup(st.needs_setup);
        if (!st.needs_setup && getToken()) {
          const me = await api<User>("/api/auth/me");
          setUser(me);
          setLangState(me.lang);
        }
      } catch {
        /* offline or signed out: the login screen handles it */
      } finally {
        setReady(true);
      }
    })();
  }, []);

  useEffect(() => {
    document.documentElement.lang = lang;
    try {
      localStorage.setItem("farmeez.lang", lang);
    } catch {
      /* ignore */
    }
  }, [lang]);

  useLiveEvents(!!user);

  const langCtx = useMemo(
    () => ({
      lang,
      s: dictionaries[lang],
      setLang: (l: Lang) => {
        setLangState(l);
        if (user) api("/api/auth/me", { method: "PATCH", body: { lang: l } }).catch(() => {});
      },
    }),
    [lang, user],
  );

  if (!ready) return <div className="loading">…</div>;

  const signedIn = (u: User) => {
    setUser(u);
    setLangState(u.lang);
    setNeedsSetup(false);
    navigate("/");
  };

  return (
    <LangContext.Provider value={langCtx}>
      <UserContext.Provider value={{ user, setUser }}>
        {needsSetup ? (
          <Setup onDone={signedIn} />
        ) : !user ? (
          <Routes>
            <Route path="*" element={<Login onDone={signedIn} />} />
          </Routes>
        ) : (
          <Shell key={lang}>
            <Routes>
              <Route path="/" element={<Today />} />
              <Route path="/scan" element={<Scan />} />
              <Route path="/i/:code" element={<CodeRedirect />} />
              <Route path="/items" element={<Items />} />
              <Route path="/items/new" element={<ItemNew />} />
              <Route path="/items/:id" element={<ItemDetail />} />
              <Route path="/tasks" element={<Tasks />} />
              <Route path="/sensors" element={<Sensors />} />
              <Route path="/settings" element={<SettingsPage />} />
              <Route path="/login" element={<Navigate to="/" replace />} />
              <Route path="*" element={<Navigate to="/" replace />} />
            </Routes>
          </Shell>
        )}
      </UserContext.Provider>
    </LangContext.Provider>
  );
}

if ("serviceWorker" in navigator) {
  window.addEventListener("load", () => navigator.serviceWorker.register("/sw.js").catch(() => {}));
}

createRoot(document.getElementById("root")!).render(
  <StrictMode>
    <BrowserRouter>
      <App />
    </BrowserRouter>
  </StrictMode>,
);
