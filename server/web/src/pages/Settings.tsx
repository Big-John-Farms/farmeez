import { useEffect, useState } from "react";
import { api, setToken, type Area, type Role, type User } from "../lib/api";
import { fmtDateTime, isManager, useLoad, useUser } from "../lib/app";
import { useT, type Lang } from "../lib/i18n";
import { enablePush, pushEnabled, pushSupported } from "../lib/push";

type Settings = {
  farm_name: string;
  default_lang: Lang;
  backup_enabled: boolean;
  backup_subdir: string;
  backup_hour: number;
  backup_keep: number;
  last_backup?: { at: string; ok: boolean; file?: string; error?: string } | null;
};

export function SettingsPage() {
  const { s, lang, setLang } = useT();
  const { user, setUser } = useUser();
  const owner = user?.role === "owner";
  return (
    <section>
      <h1>{s.settings}</h1>
      <div className="card">
        <label>
          {s.language}
          <div className="segmented">
            {(["th", "en"] as Lang[]).map((l) => (
              <button key={l} className={lang === l ? "on" : ""} onClick={() => setLang(l)}>
                {l === "th" ? "ไทย" : "English"}
              </button>
            ))}
          </div>
        </label>
      </div>
      <Notifications />
      {isManager(user) && <People />}
      {isManager(user) && <Areas />}
      {owner && <FarmAndBackups />}
      <div className="card">
        <h2>{s.certificate}</h2>
        <p className="muted small">{s.certHint}</p>
        <a className="btn secondary" href="/ca.crt" download="farmeez-ca.crt">
          {s.downloadCert}
        </a>
      </div>
      <button
        className="btn secondary wide"
        onClick={() => {
          setToken(null);
          setUser(null);
          location.href = "/login";
        }}
      >
        {s.signOut}
      </button>
    </section>
  );
}

function Notifications() {
  const { s } = useT();
  const [on, setOn] = useState(false);
  const [msg, setMsg] = useState<string>();
  useEffect(() => {
    pushEnabled().then(setOn);
  }, []);
  const ios = /iPhone|iPad/.test(navigator.userAgent) && !matchMedia("(display-mode: standalone)").matches;
  return (
    <div className="card">
      <h2>{s.notifications}</h2>
      {ios && <p className="muted small">{s.installHint}</p>}
      {on ? <p>✓ {s.notifOn}</p> : null}
      <div className="actions">
        {!on && pushSupported() && (
          <button
            className="btn"
            onClick={() =>
              enablePush()
                .then(() => setOn(true))
                .catch((e) => setMsg((e as Error).message))
            }
          >
            {s.enableNotifications}
          </button>
        )}
        {on && (
          <button className="btn secondary" onClick={() => api("/api/push/test", { body: {} }).catch((e) => setMsg((e as Error).message))}>
            {s.testNotification}
          </button>
        )}
      </div>
      {msg && <p className="error">{msg}</p>}
    </div>
  );
}

function People() {
  const { s } = useT();
  const { user } = useUser();
  const { data, reload } = useLoad(() => api<User[]>("/api/users"), [], []);
  const [adding, setAdding] = useState(false);
  const [f, setF] = useState({ display_name: "", username: "", role: "worker" as Role, pin: "", password: "", lang: "th" as Lang });
  // Workers sign in with a PIN; owners and managers with a password (8+ characters).
  const usesPin = (r: Role) => r === "worker";
  const [err, setErr] = useState<string>();
  const roles: Role[] = user?.role === "owner" ? ["worker", "manager", "owner"] : ["worker"];

  return (
    <div className="card">
      <h2>{s.users}</h2>
      <ul className="list">
        {(data ?? []).map((u) => (
          <li key={u.id} className="row">
            <span className={u.active ? "" : "muted"}>
              {u.display_name} <span className="muted small">· {s[u.role]}</span>
            </span>
            {u.id !== user?.id && u.role !== "owner" && (
              <button
                className="btn secondary small"
                onClick={async () => {
                  const pin = usesPin(u.role);
                  const value = prompt(pin ? s.pin + " (6)" : s.password + " (8+)");
                  if (value)
                    await api(`/api/users/${u.id}`, { method: "PATCH", body: pin ? { pin: value } : { password: value } }).catch(
                      (e) => setErr(e.message),
                    );
                  reload();
                }}
              >
                {usesPin(u.role) ? s.pin : s.password}
              </button>
            )}
          </li>
        ))}
      </ul>
      {!adding ? (
        <button className="btn secondary" onClick={() => setAdding(true)}>
          + {s.addPerson}
        </button>
      ) : (
        <form
          onSubmit={async (e) => {
            e.preventDefault();
            try {
              const { pin, password, ...rest } = f;
              await api("/api/users", {
                body: usesPin(f.role) ? { ...rest, pin: pin || null } : { ...rest, password },
              });
              setAdding(false);
              setF({ ...f, display_name: "", username: "", pin: "", password: "" });
              setErr(undefined);
              reload();
            } catch (x) {
              setErr((x as Error).message);
            }
          }}
        >
          <label>
            {s.name}
            <input required value={f.display_name} onChange={(e) => setF({ ...f, display_name: e.target.value })} />
          </label>
          <label>
            {s.username}
            <input
              required
              pattern="[a-zA-Z0-9_.\-]{2,64}"
              autoCapitalize="none"
              value={f.username}
              onChange={(e) => setF({ ...f, username: e.target.value })}
            />
          </label>
          <div className="row">
            <label>
              {s.role}
              <select value={f.role} onChange={(e) => setF({ ...f, role: e.target.value as Role })}>
                {roles.map((r) => (
                  <option key={r} value={r}>
                    {s[r]}
                  </option>
                ))}
              </select>
            </label>
            {usesPin(f.role) ? (
              <label>
                {s.pin}
                <input inputMode="numeric" pattern="\d{6}" maxLength={6} value={f.pin} onChange={(e) => setF({ ...f, pin: e.target.value })} />
              </label>
            ) : (
              <label>
                {s.password}
                <input
                  required
                  type="password"
                  minLength={8}
                  autoComplete="new-password"
                  value={f.password}
                  onChange={(e) => setF({ ...f, password: e.target.value })}
                />
              </label>
            )}
            <label>
              {s.language}
              <select value={f.lang} onChange={(e) => setF({ ...f, lang: e.target.value as Lang })}>
                <option value="th">ไทย</option>
                <option value="en">English</option>
              </select>
            </label>
          </div>
          <div className="actions">
            <button type="button" className="btn secondary" onClick={() => setAdding(false)}>
              {s.cancel}
            </button>
            <button className="btn">{s.save}</button>
          </div>
        </form>
      )}
      {err && <p className="error">{err}</p>}
    </div>
  );
}

function Areas() {
  const { s } = useT();
  const { data, reload } = useLoad(() => api<Area[]>("/api/areas"), [], []);
  const [name, setName] = useState("");
  const [nameTh, setNameTh] = useState("");
  const [err, setErr] = useState<string>();
  return (
    <div className="card">
      <h2>{s.areas}</h2>
      <div className="chips">
        {(data ?? []).map((a) => (
          <span key={a.id} className="chip">
            {a.name}
            {a.name_th && ` · ${a.name_th}`}
          </span>
        ))}
      </div>
      <form
        className="row"
        onSubmit={async (e) => {
          e.preventDefault();
          try {
            await api("/api/areas", { body: { name, name_th: nameTh || null } });
            setName("");
            setNameTh("");
            reload();
          } catch (x) {
            setErr((x as Error).message);
          }
        }}
      >
        <input required placeholder={s.name} value={name} onChange={(e) => setName(e.target.value)} />
        <input placeholder={s.nameTh} value={nameTh} onChange={(e) => setNameTh(e.target.value)} />
        <button className="btn">+</button>
      </form>
      {err && <p className="error">{err}</p>}
    </div>
  );
}

function FarmAndBackups() {
  const { s, lang } = useT();
  const { data, reload } = useLoad(() => api<Settings>("/api/settings"), [], []);
  const [f, setF] = useState<Settings | null>(null);
  const [msg, setMsg] = useState<string>();
  const [busy, setBusy] = useState(false);
  useEffect(() => {
    if (data) setF(data);
  }, [data]);
  if (!f) return null;
  const last = data?.last_backup;

  return (
    <>
      <form
        className="card"
        onSubmit={async (e) => {
          e.preventDefault();
          try {
            await api("/api/settings", {
              method: "PUT",
              body: {
                farm_name: f.farm_name,
                default_lang: f.default_lang,
                backup_enabled: f.backup_enabled,
                backup_subdir: f.backup_subdir,
                backup_hour: Number(f.backup_hour),
                backup_keep: Number(f.backup_keep),
              },
            });
            setMsg(s.saved);
            reload();
          } catch (x) {
            setMsg((x as Error).message);
          }
        }}
      >
        <label>
          {s.farmName}
          <input value={f.farm_name} onChange={(e) => setF({ ...f, farm_name: e.target.value })} />
        </label>
        <h2>{s.backups}</h2>
        <label className="inline">
          <input type="checkbox" checked={f.backup_enabled} onChange={(e) => setF({ ...f, backup_enabled: e.target.checked })} /> {s.backups}
        </label>
        <label>
          {s.backupFolder}
          <input value={f.backup_subdir} onChange={(e) => setF({ ...f, backup_subdir: e.target.value })} />
        </label>
        <div className="row">
          <label>
            {s.backupHour}
            <input type="number" min={0} max={23} value={f.backup_hour} onChange={(e) => setF({ ...f, backup_hour: Number(e.target.value) })} />
          </label>
          <label>
            {s.backupKeep}
            <input type="number" min={1} max={365} value={f.backup_keep} onChange={(e) => setF({ ...f, backup_keep: Number(e.target.value) })} />
          </label>
        </div>
        {last && (
          <p className={last.ok ? "muted small" : "error"}>
            {s.lastBackup}: {fmtDateTime(last.at, lang)} {last.ok ? "✓" : `✗ ${last.error ?? ""}`}
          </p>
        )}
        <div className="actions">
          <button
            type="button"
            className="btn secondary"
            disabled={busy}
            onClick={async () => {
              setBusy(true);
              try {
                await api("/api/backups/run", { body: {} });
                reload();
              } catch (x) {
                setMsg((x as Error).message);
              }
              setBusy(false);
            }}
          >
            {busy ? "…" : s.backupNow}
          </button>
          <button className="btn">{s.save}</button>
        </div>
        {msg && <p className="muted">{msg}</p>}
      </form>
    </>
  );
}
