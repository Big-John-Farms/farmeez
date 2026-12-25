// The console frame: grouped menu, top bar with search, alerts, "Record" and the user menu.
import { useEffect, useRef, useState, type ReactNode } from "react";
import { Link, NavLink, useLocation, useNavigate } from "react-router";
import { AlarmBar } from "./AlarmBar";
import { api, setToken, type Alert } from "../lib/api";
import { fmtDate, itemName, personInitial, personName, useLoad, useUser } from "../lib/app";
import EXT_MODULES, { extRoutes, type NavGroup } from "../lib/extensions";
import { resolveMode, useT } from "../lib/i18n";
import { Icon, typeIcon } from "./icons";
import { LangSwitch } from "./LangSwitch";
import { WorkSymbol, workKind } from "./workSymbols";

type NavItem = { to: string; label: string; icon: string; group: NavGroup };

/** Where a page belongs. Work and Settings show their pages as tabs, so the menu stays short. */
function useNav(capabilities: string[], owner = false) {
  const { s, lang } = useT();
  const { user } = useUser();
  const items: NavItem[] = [
    { to: "/", label: s.overview, icon: "home", group: "top" },
    { to: "/tasks", label: s.work, icon: "work", group: "top" },
    { to: "/calendar", label: s.calendar, icon: "calendar", group: "top" },
    { to: "/animals", label: s.animals, icon: "animal", group: "farm" },
    { to: "/crops", label: s.crops, icon: "plant", group: "farm" },
    { to: "/map", label: s.mapPlaces, icon: "map", group: "farm" },
    { to: "/sensors", label: s.sensors, icon: "sensor", group: "farm" },
    { to: "/holds", label: lang === "th" ? "เว้นระยะยา" : "Treatment holds", icon: "alert", group: "farm" },
    { to: "/stock", label: lang === "th" ? "คลังวัสดุ" : "Stock", icon: "stock", group: "farm" },
    { to: "/sales", label: lang === "th" ? "ขายและเก็บเกี่ยว" : "Sales & harvest", icon: "money", group: "business" },
    { to: "/settings", label: s.settings, icon: "settings", group: "bottom" },
    { to: "/settings", label: s.settings, icon: "settings", group: "settings" },
    { to: "/tasks", label: s.tasks, icon: "work", group: "work" },
    { to: "/logs", label: s.history, icon: "history", group: "work" },
    ...(owner || user?.role === "manager"
      ? [{ to: "/crop-plan", label: s.cropPlan, icon: "plant", group: "work" as const },
         { to: "/please-check", label: s.pleaseCheck, icon: "money", group: "work" as const }]
      : []),
    { to: "/map", label: s.map, icon: "map", group: "places" },
    { to: "/places", label: s.placesEquipment, icon: "land", group: "places" },
    { to: "/items", label: s.allItems, icon: "stock", group: "places" },
  ];
  if (!extRoutes(capabilities, owner).some((r) => r.path === "/people"))
    items.push({ to: "/people", label: s.people, icon: "people", group: "business" });
  items.push({ to: "/money", label: s.money, icon: "money", group: "business" });
  for (const m of Object.values(EXT_MODULES))
    for (const n of m.navItems ?? [])
      if ((!n.capability || capabilities.includes(n.capability)) && (!n.ownerOnly || owner))
        items.push({ to: n.to, label: lang === "th" ? n.label.th : n.label.en, icon: n.icon ?? "land", group: n.group ?? "farm" });
  return items;
}

const TAB_GROUPS: { group: NavGroup; parent: string }[] = [
  { group: "work", parent: "/tasks" },
  { group: "places", parent: "/map" },
  { group: "settings", parent: "/settings" },
];

export function Shell({
  children,
  capabilities,
  farmName,
  largeText,
  onToggleLargeText,
}: {
  children: ReactNode;
  capabilities: string[];
  farmName: string;
  largeText: boolean;
  onToggleLargeText: () => void;
}) {
  const { s } = useT();
  const { user } = useUser();
  const owner = user?.role === "owner";
  const { pathname } = useLocation();
  const [menuOpen, setMenuOpen] = useState(false);
  const [online, setOnline] = useState(navigator.onLine);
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
  const nav = useNav(capabilities, owner);
  const tabSet = TAB_GROUPS.find((g) => nav.some((n) => n.group === g.group && n.to === pathname));
  const tabs = tabSet ? nav.filter((n) => n.group === tabSet.group) : [];
  const groups: { key: NavGroup; title?: string }[] = [
    { key: "top" },
    { key: "farm", title: s.groupFarm },
    { key: "business", title: s.groupBusiness },
    { key: "bottom" },
  ];
  const close = () => setMenuOpen(false);
  return (
    <div className="shell">
      <aside id="hub-sidebar" className={`sidebar${menuOpen ? " open" : ""}`}>
        <Link to="/" className="side-brand" onClick={close}>
          <img src="/brand/farmeez-wordmark.png" alt={s.appName} />
        </Link>
        {farmName && <div className="side-farm">{farmName}</div>}
        <nav className="side-nav" aria-label={s.menu}>
          {groups.map(({ key, title }) => {
            const list = nav.filter((n) => n.group === key);
            if (!list.length) return null;
            return (
              <div key={key} className={`side-group ${key}`}>
                {title && <div className="side-title">{title}</div>}
                {list.map((n) => (
                  <NavLink
                    key={n.to}
                    to={n.to}
                    end={n.to === "/"}
                    className={({ isActive }) => (isActive || tabSet?.parent === n.to ? "active" : "")}
                    onClick={close}
                  >
                    <Icon name={n.icon} />
                    {n.label}
                  </NavLink>
                ))}
                {key === "bottom" && (
                  <Link to="/board" className="side-board" target="_blank" rel="noreferrer" onClick={close}>
                    <Icon name="tv" />
                    {s.board}
                  </Link>
                )}
              </div>
            );
          })}
        </nav>
      </aside>
      <main className="content">
        <TopBar
          menuOpen={menuOpen}
          onMenu={() => setMenuOpen((v) => !v)}
          largeText={largeText}
          onToggleLargeText={onToggleLargeText}
        />
        <AlarmBar />
        {!online && <div className="banner">{s.offlineBanner}</div>}
        {tabs.length > 1 && (
          <nav className="sub-nav">
            {tabs.map((t) => (
              <NavLink key={t.to} to={t.to}>{t.label}</NavLink>
            ))}
          </nav>
        )}
        {children}
      </main>
    </div>
  );
}

function TopBar({
  menuOpen,
  onMenu,
  largeText,
  onToggleLargeText,
}: {
  menuOpen: boolean;
  onMenu: () => void;
  largeText: boolean;
  onToggleLargeText: () => void;
}) {
  const { s, lang, uiMode, setUiMode } = useT();
  const dark = resolveMode(uiMode) === "dark";
  const { user, setUser } = useUser();
  const [userOpen, setUserOpen] = useState(false);
  const box = useRef<HTMLDivElement>(null);
  const { data: alerts } = useLoad(() => api<Alert[]>("/api/alerts"), [], ["alert"]);
  const open = (alerts ?? []).filter((a) => !a.resolved_at).length;
  const urgent = (alerts ?? []).some((a) => !a.resolved_at && a.severity === "critical");
  useEffect(() => {
    if (!userOpen) return;
    const away = (e: MouseEvent) => !box.current?.contains(e.target as Node) && setUserOpen(false);
    document.addEventListener("mousedown", away);
    return () => document.removeEventListener("mousedown", away);
  }, [userOpen]);
  const name = user ? personName(user.display_name, lang, user.nickname) : "";
  return (
    <div className="topbar">
      <button type="button" className="ui-icon-btn mobile-menu-btn" aria-expanded={menuOpen} aria-controls="hub-sidebar" aria-label={s.menu} onClick={onMenu}>
        <Icon name={menuOpen ? "close" : "menu"} />
      </button>
      <SearchBox />
      <span className="topbar-space" />
      <LangSwitch />
      <button type="button" className="ui-icon-btn mode-switch" aria-label={dark ? s.modeLight : s.modeDark} title={dark ? s.modeLight : s.modeDark} onClick={() => setUiMode(dark ? "light" : "dark")}>
        <Icon name={dark ? "sun" : "moon"} />
      </button>
      <Link to="/sensors" className={`ui-icon-btn${urgent ? " urgent" : ""}`} aria-label={`${s.openAlerts}: ${open}`}>
        <Icon name="bell" />
        {open > 0 && <span className="ui-badge">{open > 99 ? "99+" : open}</span>}
      </Link>
      <Link to="/logs?record=1" className="btn topbar-record">
        <Icon name="plus" /> <span>{s.record}</span>
      </Link>
      <div className="user-menu" ref={box}>
        <button type="button" className="avatar small" aria-expanded={userOpen} aria-label={name} onClick={() => setUserOpen((v) => !v)}>
          {personInitial(user?.display_name ?? "?", user?.nickname)}
        </button>
        {userOpen && (
          <div className="user-drop ui-card">
            <strong>{name}</strong>
            <button type="button" onClick={onToggleLargeText}><Icon name="text" /> {largeText ? s.normalText : s.largeText}</button>
            <Link to="/settings" onClick={() => setUserOpen(false)}><Icon name="settings" /> {s.settings}</Link>
            <button
              type="button"
              onClick={() => {
                setToken(null);
                setUser(null);
                location.href = "/login";
              }}
            >
              <Icon name="logout" /> {s.signOut}
            </button>
          </div>
        )}
      </div>
    </div>
  );
}

interface Found {
  items: { id: string; type: string; name: string; name_th: string | null; code: string }[];
  tasks: { id: string; type: string; title: string; day: string }[];
  history: { id: string; type: string; title: string; day: string }[];
  people: { id: string; name: string; nickname?: string | null; role: string }[];
}

/** Search over items, work and people. Waits until typing pauses; an old answer never replaces a newer one. */
function SearchBox() {
  const { s, lang } = useT();
  const navigate = useNavigate();
  const [q, setQ] = useState("");
  const [found, setFound] = useState<Found | null>(null);
  const [failed, setFailed] = useState(false);
  const [open, setOpen] = useState(false);
  const [expanded, setExpanded] = useState(false); // phone only: the search field opens over the top bar
  const box = useRef<HTMLDivElement>(null);
  const field = useRef<HTMLInputElement>(null);
  useEffect(() => {
    const text = q.trim();
    setFound(null);
    setFailed(false);
    if (!text) return;
    let alive = true;
    const t = window.setTimeout(() => {
      api<Found>(`/api/search?q=${encodeURIComponent(text)}`)
        .then((r) => alive && setFound(r))
        .catch(() => alive && setFailed(true));
    }, 250);
    return () => {
      alive = false;
      window.clearTimeout(t);
    };
  }, [q]);
  useEffect(() => {
    const away = (e: MouseEvent) => !box.current?.contains(e.target as Node) && setOpen(false);
    document.addEventListener("mousedown", away);
    return () => document.removeEventListener("mousedown", away);
  }, []);
  const rows = found
    ? [
        ...found.items.map((i) => ({ key: i.id, icon: <Icon name={typeIcon(i.type)} />, title: itemName(i, lang), sub: i.code, to: `/items/${i.id}` })),
        ...found.tasks.map((t) => ({ key: t.id, icon: <WorkSymbol kind={workKind(t)} size={22} />, title: t.title, sub: `${s.due} ${fmtDate(t.day, lang)}`, to: "/tasks" })),
        ...found.history.map((h) => ({ key: h.id, icon: <WorkSymbol kind={workKind(h)} size={22} />, title: h.title, sub: fmtDate(h.day, lang), to: "/logs" })),
        ...found.people.map((p) => ({ key: p.id, icon: <Icon name="people" />, title: personName(p.name, lang, p.nickname), sub: "", to: "/people" })),
      ]
    : [];
  const go = (to: string) => {
    setOpen(false);
    setQ("");
    navigate(to);
  };
  return (
    <div className={`search${expanded ? " expanded" : ""}`} ref={box}>
      <button
        type="button"
        className="search-toggle"
        tabIndex={-1}
        aria-label={s.searchAll}
        onClick={() => {
          setExpanded(true);
          window.setTimeout(() => field.current?.focus(), 0);
        }}
      >
        <Icon name="search" />
      </button>
      <input
        ref={field}
        type="search"
        value={q}
        placeholder={s.searchAll}
        aria-label={s.searchAll}
        onFocus={() => setOpen(true)}
        onBlur={() => !q.trim() && setExpanded(false)}
        onChange={(e) => {
          setQ(e.target.value);
          setOpen(true);
        }}
        onKeyDown={(e) => {
          if (e.key === "Escape") setOpen(false);
          if (e.key === "Enter" && rows[0]) go(rows[0].to);
        }}
      />
      {open && q.trim() && (found || failed) && (
        <div className="search-drop ui-card">
          {failed && <p className="muted">{s.error}</p>}
          {found && rows.length === 0 && <p className="muted">{s.nothingFound}</p>}
          {rows.map((r) => (
            <button type="button" key={r.key} onClick={() => go(r.to)}>
              {r.icon}
              <span>{r.title}</span>
              <small>{r.sub}</small>
            </button>
          ))}
        </div>
      )}
    </div>
  );
}
