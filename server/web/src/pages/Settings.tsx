import { useEffect, useState } from "react";
import { Link } from "react-router";
import { api, download, getToken, type Area } from "../lib/api";
import { fmtDateTime, isManager, useLoad, useUser } from "../lib/app";
import { asTheme, resolveMode, useT, type Lang, type ThemeName, type UiMode } from "../lib/i18n";
import { Card, EmptyState, FormActions, Icon, PageHeader, SelectField, SidePanel, TextField } from "../ui";
import { DeviceRow, type SyncDevice } from "../ui/PhonePanel";
import { BOARD_SCREEN_IDS, DEFAULT_BOARD_SCREENS } from "../lib/board";
import { PeopleAdmin } from "./People";
import { HelpButton } from "../ui/HelpButton";

type Settings = {
  farm_name: string;
  species_kept?: string[];
  farm_lat: number | null;
  farm_lng: number | null;
  default_lang: Lang;
  default_theme: ThemeName;
  default_ui_mode: UiMode;
  backup_enabled: boolean;
  work_by_person?: boolean;
  farm_logo?: boolean;
  board_screens?: string[];
  board_seconds?: number;
  board_hide_names?: boolean;
  board_night_dim?: boolean;
  board_sound?: boolean;
  backup_subdir: string;
  backup_hour: number;
  backup_keep: number;
  care_card_enabled: boolean;
  tree_finder_enabled: boolean;
  last_backup?: { at: string; ok: boolean; file?: string; error?: string } | null;
  extension_upgrade_failed?: boolean;
};

export function SettingsPage() {
  const { s } = useT();
  const { user } = useUser();
  const owner = user?.role === "owner";
  return (
    <section>
      <PageHeader title={s.settings} actions={<HelpButton job="hub-died" />} />
      <OpenConflicts />
      {isManager(user) && <UpgradeNotice />}
      {isManager(user) && <PeopleAdmin inSettings />}
      {isManager(user) && <Areas />}
      {owner ? <FarmAndBackups /> : isManager(user) && <Card title={s.data}><Downloads /></Card>}
      {isManager(user) && <ExampleFarm />}
      {isManager(user) && <SensorLoginsCard />}
      <Colors />
    </section>
  );
}

/** Shown to owner and manager when an add-on could not finish its database upgrade. */
function UpgradeNotice() {
  const { s } = useT();
  const { data } = useLoad(() => api<{ extension_upgrade_failed?: boolean }>("/api/settings"), [], []);
  if (!data?.extension_upgrade_failed) return null;
  return <p className="error" role="alert">{s.extensionUpgradeFailed}</p>;
}

/** Shown only when two people changed the same record and somebody has to choose. */
function OpenConflicts() {
  const { s } = useT();
  const { user } = useUser();
  const { data } = useLoad(() => (isManager(user) ? api<unknown[]>("/api/sync/conflicts?open=true") : Promise.resolve([])), [user?.id], []);
  if (!data?.length) return null;
  return (
    <Card title={`${s.toChoose}: ${data.length}`}>
      <p>{s.toChooseHint}</p>
      <Link className="btn" to="/conflicts">{s.chooseNow}</Link>
    </Card>
  );
}

// This user's display choice, saved on the server via PATCH /api/auth/me.
// Swatch cards, each painted in its own real colors. Light and dark is the small switch at the top right.
function Colors() {
  const { s, theme, uiMode, setTheme } = useT();
  const mode = resolveMode(uiMode);
  const themes: { id: ThemeName; label: string; note: string }[] = [
    { id: "farmeez", label: s.themeFarmeez, note: s.themeFarmeezNote },
    { id: "pond", label: s.themePond, note: s.themePondNote },
    { id: "mango", label: s.themeMango, note: s.themeMangoNote },
    { id: "orchid", label: s.themeOrchid, note: s.themeOrchidNote },
    { id: "chalk", label: s.themeChalk, note: s.themeChalkNote },
    { id: "fun", label: s.themeFun, note: s.themeFunNote },
    { id: "songkran", label: s.themeSongkran, note: s.themeSongkranNote },
    { id: "loykrathong", label: s.themeLoykrathong, note: s.themeLoykrathongNote },
    { id: "nightmarket", label: s.themeNightmarket, note: s.themeNightmarketNote },
    { id: "muaythai", label: s.themeMuaythai, note: s.themeMuaythaiNote },
  ];
  return (
    <Card title={s.theme}>
      <details className="more"><summary>{themes.find((t) => t.id === theme)?.label ?? theme}</summary>
      <div className="theme-grid">
        {themes.map((t) => (
          <button
            key={t.id}
            type="button"
            className={`theme-card theme-scope${theme === t.id ? " on" : ""}`}
            data-theme={t.id}
            data-mode={mode}
            aria-pressed={theme === t.id}
            onClick={() => setTheme(t.id)}
          >
            <span className="theme-band"><i /><i /><i /></span>
            <span className="theme-body">
              <span className="theme-name">{theme === t.id && <Icon name="check" size={22} />}{t.label}</span>
              <span className="theme-note">{t.note}</span>
              <span className="theme-demo"><b>{s.record}</b><em>Aa ก</em><u /></span>
            </span>
          </button>
        ))}
      </div>
      </details>
    </Card>
  );
}

type RestoreCheck = { id: string; ok: boolean | null; detail: string };

type RestoreResult = {
  at: string;
  checked_at?: string;
  ok: boolean;
  file?: string;
  counts?: Record<string, number>;
  total?: number;
  error?: string;
  job_id?: string | null;
  checks?: RestoreCheck[];
  archive?: { name: string; size: number; sha256: string };
  safety_copy?: { ok?: boolean; file?: string; at?: string };
  sign_in?: { ok: boolean; detail: string };
  manifest?: { format?: number; created_at?: string; app_version?: string; hub_id?: string };
};

type RestoreJob = {
  id: string;
  status: "prepared" | "activated" | "rolled_back" | "accepted";
  file: string;
  created_at: string;
  target_db?: string;
  activated_at?: string;
  old_db?: string;
  old_photos?: string;
  sync_epoch?: string;
  accepted_at?: string;
  rolled_back_at?: string;
  safety_copy?: { ok?: boolean; file?: string };
  counts?: Record<string, number>;
  total?: number;
};

type BackupStatus = {
  mount: string;
  folder: string;
  files: { name: string; size: number; encrypted?: boolean }[];
  last?: { at: string; ok: boolean; file?: string; error?: string } | null;
  last_good?: { at: string; ok: boolean; file?: string; error?: string } | null;
  age_hours: number | null;
  stale_after_48h: boolean;
  free_bytes: number;
  free_gb: number;
  last_restore?: RestoreResult | null;
  lock_warning?: { en: string; th: string };
};

function BoardLink() {
  const { s } = useT();
  const [link, setLink] = useState<string>();
  const [busy, setBusy] = useState(false);
  const [copied, setCopied] = useState(false);
  const tvs = useLoad(() => api<SyncDevice[]>("/api/pair/devices"), [], []);
  const [err, setErr] = useState<string>();
  return (
    <div className="board-link">
      <h3>{s.boardTv}</h3>
      <p className="muted small">{s.boardLinkHint}</p>
      {(tvs.data ?? []).filter((d) => d.platform === "tv" && !d.revoked_at).map((d) => <DeviceRow key={d.id} device={d} onChanged={tvs.reload} />)}
      <button type="button" className="btn secondary" disabled={busy} onClick={async () => {
        setBusy(true); setErr(undefined); setCopied(false);
        try {
          const r = await api<{ token: string }>("/api/board/token", { body: {} });
          setLink(`${window.location.origin}/board#t=${encodeURIComponent(r.token)}`);
          tvs.reload();
        } catch (x) { setErr((x as Error).message); }
        setBusy(false);
      }}>{s.makeBoardLink}</button>
      {link && (
        <div className="board-link-value">
          <code>{link}</code>
          <button type="button" className="btn small" onClick={async () => {
            try { await navigator.clipboard.writeText(link); setCopied(true); } catch { setCopied(false); }
          }}>{copied ? s.copied : s.copyLink}</button>
        </div>
      )}
      {err && <p className="error">{err}</p>}
    </div>
  );
}

function Areas() {
  const { s } = useT();
  const { data, reload } = useLoad(() => api<Area[]>("/api/areas"), [], []);
  const [open, setOpen] = useState(false);
  const [name, setName] = useState("");
  const [nameTh, setNameTh] = useState("");
  const [err, setErr] = useState<string>();
  return (
    <Card title={s.areas} action={<button type="button" className="btn secondary" onClick={() => { setErr(undefined); setOpen(true); }}>+ {s.addArea}</button>}>
      <div className="chips">
        {(data ?? []).map((a) => (
          <span key={a.id} className="chip">
            {a.name}
            {a.name_th && ` · ${a.name_th}`}
          </span>
        ))}
      </div>
      {(data ?? []).length === 0 && <EmptyState icon="land" text={s.noData ?? s.c2NothingHere} />}
      {open && (
        <SidePanel title={s.addArea} onClose={() => setOpen(false)}>
          <form className="ui-form" onSubmit={async (e) => {
            e.preventDefault();
            try {
              await api("/api/areas", { body: { name, name_th: nameTh || null } });
              setName(""); setNameTh(""); setOpen(false); reload();
            } catch (x) { setErr((x as Error).message); }
          }}>
            <TextField label={s.name} value={name} required onChange={setName} />
            <TextField label={s.nameTh} value={nameTh} onChange={setNameTh} />
            {err && <p className="error">{err}</p>}
            <FormActions onCancel={() => setOpen(false)} />
          </form>
        </SidePanel>
      )}
    </Card>
  );
}

function ExampleFarm() {
  const { s } = useT();
  const [busy, setBusy] = useState(false);
  const [msg, setMsg] = useState<string>();
  const [err, setErr] = useState<string>();
  const run = async (work: () => Promise<unknown>, done: string) => {
    setBusy(true); setMsg(undefined); setErr(undefined);
    try { await work(); setMsg(done); }
    catch (x) { setErr((x as Error).message); }
    setBusy(false);
  };
  return (
    <Card title={s.exampleFarm}>
      <p className="muted">{s.exampleFarmNote}</p>
      <div className="actions">
        <button type="button" className="btn" disabled={busy} onClick={() => run(
          () => api("/api/example-farm", { method: "POST", body: {} }),
          s.exampleFarmAdded,
        )}>{s.addExampleFarm}</button>
        <button type="button" className="btn secondary" disabled={busy} onClick={() => run(
          () => api("/api/example-farm", { method: "DELETE" }),
          s.exampleFarmRemoved,
        )}>{s.exampleFarmRemove}</button>
      </div>
      {msg && <p className="muted">{msg}</p>}
      {err && <p className="error">{err}</p>}
    </Card>
  );
}

/** Manager and owner shortcut to the per-sensor logins on the Sensors page. */
function SensorLoginsCard() {
  const { s } = useT();
  return (
    <Card title={s.sensorLogins}>
      <p className="muted">{s.sensorLoginsHint}</p>
      <p className="error" role="alert">{s.sensorLoginsWarning}</p>
      <div className="actions">
        <Link className="btn secondary" to="/sensors">{s.sensorLoginsOpen}</Link>
      </div>
    </Card>
  );
}

function Downloads() {
  const { s } = useT();
  const rows: [string, string][] = [["assets", s.items], ["logs", s.logs], ["tasks", s.tasks], ["areas", s.areas], ["users", s.users]];
  return (
    <div className="downloads">
      <button type="button" className="btn secondary" onClick={() => download("/api/export.zip", "farmeez-export.zip")}>{s.downloadAll}</button>
      <SelectField label={s.downloadOne} value="" onChange={(entity) => entity && download(`/api/export.csv?entity=${entity}`, `farmeez-${entity}.csv`)}
        options={[{ value: "", label: "–" }, ...rows.map(([value, label]) => ({ value, label }))]} />
    </div>
  );
}

function FarmAndBackups() {
  const { s, lang } = useT();
  const { data, reload } = useLoad(() => api<Settings>("/api/settings"), [], []);
  const care = useLoad(() => api<{ key: string; species_en: string; species_th: string }[]>("/api/care/species"), [], []);
  const status = useLoad(() => api<BackupStatus>("/api/backups"), [], []);
  const [f, setF] = useState<Settings | null>(null);
  const [msg, setMsg] = useState<string>();
  const [backupErr, setBackupErr] = useState<string>();
  const [busy, setBusy] = useState(false);
  const [restoring, setRestoring] = useState(false);
  const [editing, setEditing] = useState<"" | "farm" | "backup">("");
  const [backupPassword, setBackupPassword] = useState("");
  const [sheetBusy, setSheetBusy] = useState(false);
  const [sheetErr, setSheetErr] = useState<string>();
  const [sheetLink, setSheetLink] = useState<string>();
  useEffect(() => () => { if (sheetLink) URL.revokeObjectURL(sheetLink); }, [sheetLink]);
  useEffect(() => {
    if (data)
      setF({
        ...data,
        species_kept: data.species_kept ?? [],
        default_theme: asTheme(data.default_theme) ?? "farmeez",
        care_card_enabled: data.care_card_enabled !== false,
        tree_finder_enabled: data.tree_finder_enabled !== false,
      });
  }, [data]);
  if (!f) return null;
  const species = care.data ?? [];
  const kept = f.species_kept ?? [];
  const keptNames = species
    .filter((opt) => kept.includes(opt.key))
    .map((opt) => (lang === "th" ? opt.species_th : opt.species_en))
    .join(", ");
  const pickedScreens = f.board_screens ?? DEFAULT_BOARD_SCREENS;
  const last = data?.last_backup;
  const st = status.data;
  // The backup card may not say "safe" before /api/backups has answered.
  const backupState: "checking" | "unknown" | "none" | "failed" | "stale" | "good" =
    status.error ? "unknown" : !status.data ? "checking" : !last ? "none" : !last.ok ? "failed" : st?.stale_after_48h ? "stale" : "good";
  const backupWord = {
    checking: s.backupChecking, unknown: s.backupUnknown, none: s.noBackupYet,
    failed: s.backupFailed, stale: s.backupStale, good: s.backupGood,
  }[backupState];

  return (
    <>
      <Card
        title={s.farmSettings}
        action={<button type="button" className="btn secondary" onClick={() => { setEditing("farm"); setMsg(undefined); }}>{s.edit}</button>}
      >
        <div className="ui-summary-grid">
          <div className="ui-summary-item"><span>{s.farmName}</span><b>{f.farm_name}</b></div>
          <div className="ui-summary-item"><span>{s.firstRunWhat}</span><b>{keptNames || "–"}</b></div>
          <div className="ui-summary-item"><span>{s.farmLocation}</span><b>{f.farm_lat != null && f.farm_lng != null ? `${f.farm_lat.toFixed(5)}, ${f.farm_lng.toFixed(5)}` : "–"}</b></div>
          <div className="ui-summary-item"><span>{s.defaultTheme}</span><b>{s[("theme" + f.default_theme.charAt(0).toUpperCase() + f.default_theme.slice(1)) as keyof typeof s] as string}</b></div>
          <div className="ui-summary-item"><span>{s.defaultUiMode}</span><b>{f.default_ui_mode === "dark" ? s.modeDark : f.default_ui_mode === "light" ? s.modeLight : s.modeSystem}</b></div>
        </div>
        <BoardLink />
      </Card>
      <Card title={s.dataBackup} action={<button type="button" className="btn secondary" onClick={() => { setEditing("backup"); setMsg(undefined); }}>{s.edit}</button>}>
        <p className={`backup-state${backupState === "failed" || backupState === "stale" || backupState === "unknown" ? " bad" : ""}`}>
          <b>{backupWord}</b>
          {last && <span>{s.lastBackup}: {fmtDateTime(last.at, lang)}{last.ok ? "" : ` · ${last.error ?? ""}`}</span>}
          <span>{f.backup_enabled ? s.backupEvery.replace("{h}", `${String(f.backup_hour).padStart(2, "0")}:00`) : `${s.backups}: ${s.off}`}</span>
        </p>
        {msg && !editing && <p className="muted">{msg}</p>}
        {backupErr && <p className="error" role="alert">{backupErr}</p>}
        <div className="ui-form">
          <TextField label={s.backupLockPassword} value={backupPassword} onChange={setBackupPassword} type="password" autoComplete="new-password" />
          {backupPassword && <p className="error" role="alert">{st?.lock_warning?.[lang] ?? s.backupLockWarning}</p>}
        </div>
        <div className="actions">
          <button type="button" className="btn" disabled={busy} onClick={async () => {
            setBusy(true); setMsg(undefined); setBackupErr(undefined);
            try {
              const r = await api<{ ok: boolean; error?: string }>("/api/backups/run", { body: backupPassword ? { password: backupPassword } : {} });
              if (r.ok) { setMsg(s.saved); setBackupPassword(""); }
              else setBackupErr(r.error || s.backupFailed);
            } catch (x) { setBackupErr((x as Error).message); }
            reload(); status.reload();
            setBusy(false);
          }}>{busy ? "…" : s.backupNow}</button>
          <button type="button" className="btn secondary" onClick={() => setRestoring(true)}>{s.restore}</button>
        </div>
        <details className="more">
          <summary>{s.recoverySheet}</summary>
          <div className="restore-open">
            <p>{s.recoverySheetWhat}</p>
            <div className="actions">
              <button type="button" className="btn secondary" disabled={sheetBusy} onClick={async () => {
                setSheetErr(undefined); setSheetLink(undefined);
                const win = window.open("", "_blank");
                setSheetBusy(true);
                try {
                  const res = await fetch(`/api/backups/recovery-sheet?lang=${encodeURIComponent(lang)}`, {
                    headers: { Authorization: `Bearer ${getToken() ?? ""}` },
                  });
                  if (!res.ok) {
                    let detail = res.statusText;
                    try { const j = await res.json(); if (typeof j.detail === "string") detail = j.detail; } catch { /* not JSON */ }
                    throw new Error(detail);
                  }
                  const url = URL.createObjectURL(await res.blob());
                  if (win) {
                    win.location.href = url;
                    setTimeout(() => URL.revokeObjectURL(url), 60000);
                  } else {
                    setSheetLink(url);
                  }
                } catch (x) {
                  win?.close();
                  setSheetErr((x as Error).message);
                }
                setSheetBusy(false);
              }}>{sheetBusy ? "…" : s.recoverySheetPrint}</button>
              {sheetLink && <a className="btn" href={sheetLink} target="_blank" rel="noopener">{s.recoverySheetPrint}</a>}
            </div>
            {sheetErr && <p className="error">{sheetErr}</p>}
          </div>
        </details>
        <Downloads />
      </Card>
      {restoring && <RestorePanel files={st?.files ?? []} onClose={() => setRestoring(false)} onChanged={() => { status.reload(); reload(); }} />}
      {editing && (
      <SidePanel title={editing === "farm" ? s.farmSettings : s.backupSettings} onClose={() => { setEditing(""); reload(); }}>
      <form
        className="ui-form"
        onSubmit={async (e) => {
          e.preventDefault();
          try {
            await api("/api/settings", {
              method: "PUT",
              // Only the section being edited: the server takes a partial body, and sending
              // the other section's loaded fields would overwrite a change made meanwhile.
              body: editing === "farm" ? {
                farm_name: f.farm_name,
                species_kept: f.species_kept ?? [],
                farm_lat: f.farm_lat,
                farm_lng: f.farm_lng,
                default_theme: f.default_theme,
                default_ui_mode: f.default_ui_mode,
                work_by_person: f.work_by_person ?? true,
                board_screens: f.board_screens ?? DEFAULT_BOARD_SCREENS,
                board_seconds: Number(f.board_seconds ?? 20),
                board_hide_names: f.board_hide_names ?? false,
                board_night_dim: f.board_night_dim ?? true,
                board_sound: f.board_sound ?? false,
                care_card_enabled: f.care_card_enabled,
                tree_finder_enabled: f.tree_finder_enabled,
              } : {
                backup_enabled: f.backup_enabled,
                backup_subdir: f.backup_subdir,
                backup_hour: Number(f.backup_hour),
                backup_keep: Number(f.backup_keep),
              },
            });
            setMsg(s.saved);
            reload();
            status.reload();
            setEditing("");
          } catch (x) {
            setMsg((x as Error).message);
          }
        }}
      >
        {editing === "farm" && <>
        <label>
          {s.farmName}
          <input value={f.farm_name} onChange={(e) => setF({ ...f, farm_name: e.target.value })} />
        </label>
        <div className="row">
          <label>
            {s.farmLocation} · {s.latitude}
            <input type="number" step="any" min={-90} max={90} value={f.farm_lat ?? ""} onChange={(e) => setF({ ...f, farm_lat: e.target.value === "" ? null : Number(e.target.value) })} />
          </label>
          <label>
            {s.farmLocation} · {s.longitude}
            <input type="number" step="any" min={-180} max={180} value={f.farm_lng ?? ""} onChange={(e) => setF({ ...f, farm_lng: e.target.value === "" ? null : Number(e.target.value) })} />
          </label>
        </div>
        <div className="row">
          <label>
            {s.defaultTheme}
            <select value={f.default_theme} onChange={(e) => setF({ ...f, default_theme: e.target.value as ThemeName })}>
              <option value="farmeez">{s.themeFarmeez}</option>
              <option value="pond">{s.themePond}</option>
              <option value="mango">{s.themeMango}</option>
              <option value="orchid">{s.themeOrchid}</option>
              <option value="chalk">{s.themeChalk}</option>
              <option value="fun">{s.themeFun}</option>
              <option value="songkran">{s.themeSongkran}</option>
              <option value="loykrathong">{s.themeLoykrathong}</option>
              <option value="nightmarket">{s.themeNightmarket}</option>
              <option value="muaythai">{s.themeMuaythai}</option>
            </select>
          </label>
          <label>
            {s.defaultUiMode}
            <select value={f.default_ui_mode} onChange={(e) => setF({ ...f, default_ui_mode: e.target.value as UiMode })}>
              <option value="dark">{s.modeDark}</option>
              <option value="light">{s.modeLight}</option>
              <option value="system">{s.modeSystem}</option>
            </select>
          </label>
        </div>
        <h2>{s.firstRunWhat}</h2>
        {care.error ? (
          <p className="error">
            {s.firstRunWhatError}{" "}
            <button type="button" className="btn small" onClick={care.reload}>{s.retry}</button>
          </p>
        ) : (
          <div className="species-pick">
            {species.map((opt) => (
              <label key={opt.key} className="inline">
                <input
                  type="checkbox"
                  checked={kept.includes(opt.key)}
                  onChange={(e) =>
                    setF({
                      ...f,
                      species_kept: e.target.checked
                        ? [...kept, opt.key]
                        : kept.filter((key) => key !== opt.key),
                    })
                  }
                />{" "}
                {lang === "th" ? opt.species_th : opt.species_en}
              </label>
            ))}
          </div>
        )}
        <h2>{s.featureSwitches}</h2>
        <label className="inline">
          <input
            type="checkbox"
            checked={f.care_card_enabled}
            onChange={(e) => setF({ ...f, care_card_enabled: e.target.checked })}
          />{" "}
          {s.careCardSwitch}
        </label>
        <label className="inline">
          <input
            type="checkbox"
            checked={f.tree_finder_enabled}
            onChange={(e) => setF({ ...f, tree_finder_enabled: e.target.checked })}
          />{" "}
          {s.treeFinderSwitch}
        </label>
        <label className="inline">
          <input type="checkbox" checked={f.work_by_person ?? true} onChange={(e) => setF({ ...f, work_by_person: e.target.checked })} /> {s.workByPerson}
        </label>
        <p className="muted small">{s.featureHint}</p>
        <p className="muted small">{s.workByPersonHint}</p>
        <h2>{s.boardTv}</h2>
        <fieldset className="board-screen-pick">
          <legend>{s.boardScreens}</legend>
          {[...pickedScreens, ...BOARD_SCREEN_IDS.filter((id) => !pickedScreens.includes(id))].map((id) => {
            const at = pickedScreens.indexOf(id);
            const on = at >= 0;
            const label = {
              farm: s.boardScreenFarm, power: s.boardScreenPower, animals: s.boardScreenAnimals,
              cameras: s.boardScreenCameras, map: s.boardScreenMap, work: s.boardScreenWork, crops: s.boardScreenCrops,
            }[id];
            const move = (delta: number) => {
              const next = [...pickedScreens];
              const to = at + delta;
              if (at < 0 || to < 0 || to >= next.length) return;
              [next[at], next[to]] = [next[to], next[at]];
              setF({ ...f, board_screens: next });
            };
            return (
              <label key={id} className="inline">
                <input type="checkbox" checked={on} onChange={(e) => {
                  const next = e.target.checked
                    ? [...pickedScreens.filter((x) => x !== id), id]
                    : pickedScreens.filter((x) => x !== id);
                  setF({ ...f, board_screens: next.length ? next : ["farm"] });
                }} /> {label}
                {on && (
                  <span className="board-screen-move">
                    <button type="button" className="linklike" disabled={at === 0} aria-label={s.boardMoveUp}
                            onClick={(e) => { e.preventDefault(); e.stopPropagation(); move(-1); }}>↑</button>
                    <button type="button" className="linklike" disabled={at === pickedScreens.length - 1} aria-label={s.boardMoveDown}
                            onClick={(e) => { e.preventDefault(); e.stopPropagation(); move(1); }}>↓</button>
                  </span>
                )}
              </label>
            );
          })}
        </fieldset>
        <div className="row">
          <label>
            {s.boardSeconds}
            <input type="number" min={5} max={120} value={f.board_seconds ?? 20}
                   onChange={(e) => setF({ ...f, board_seconds: Number(e.target.value) })} />
          </label>
        </div>
        <label className="inline">
          <input type="checkbox" checked={f.board_hide_names ?? false} onChange={(e) => setF({ ...f, board_hide_names: e.target.checked })} /> {s.boardHideNames}
        </label>
        <label className="inline">
          <input type="checkbox" checked={f.board_night_dim ?? true} onChange={(e) => setF({ ...f, board_night_dim: e.target.checked })} /> {s.boardNightDim}
        </label>
        <label className="inline">
          <input type="checkbox" checked={f.board_sound ?? false} onChange={(e) => setF({ ...f, board_sound: e.target.checked })} /> {s.boardSound}
        </label>
        <label>
          {s.farmLogo}
          <input type="file" accept="image/png,image/jpeg" onChange={async (e) => {
            const file = e.target.files?.[0];
            e.target.value = "";
            if (!file) return;
            setMsg(undefined);
            try {
              const fd = new FormData();
              fd.append("file", file);
              await api("/api/settings/logo", { form: fd });
              setMsg(s.saved);
              reload();
            } catch (x) { setMsg((x as Error).message); }
          }} />
        </label>
        <p className="muted small">{s.farmLogoHint}</p>
        {f.farm_logo && (
          <button type="button" className="btn secondary" onClick={async () => {
            try { await api("/api/settings/logo", { method: "DELETE" }); reload(); setMsg(s.saved); }
            catch (x) { setMsg((x as Error).message); }
          }}>{s.removeFarmLogo}</button>
        )}
        </>}
        {editing === "backup" && <>
        <label className="inline">
          <input type="checkbox" checked={f.backup_enabled} onChange={(e) => setF({ ...f, backup_enabled: e.target.checked })} /> {s.backups}
        </label>
        <label>
          {s.backupFolder}
          <input value={f.backup_subdir} onChange={(e) => setF({ ...f, backup_subdir: e.target.value })} />
        </label>
        {st && (
          <p className="muted small">
            {s.backupMount}: {st.mount}/{st.folder} · {s.freeSpace}: {st.free_gb} GB
          </p>
        )}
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
        {st && st.age_hours != null && (
          <p className="muted small">
            {s.lastBackup}: {st.age_hours} h
          </p>
        )}
        {st?.stale_after_48h && <p className="error">{s.backupStale}</p>}
        </>}
        {msg && <p className="muted">{msg}</p>}
        <FormActions onCancel={() => { setEditing(""); reload(); }} />
      </form>
      </SidePanel>
      )}
    </>
  );
}

/** When a backup was made, from its name (UTC): 20261221-203000-123.tar.gz */
function backupTime(name: string): string | null {
  const m = name.match(/(\d{4})(\d{2})(\d{2})-(\d{2})(\d{2})(\d{2})/);
  return m ? `${m[1]}-${m[2]}-${m[3]}T${m[4]}:${m[5]}:${m[6]}Z` : null;
}

/** Restore in one go: pick a day, prove you are the owner, confirm. The Hub checks the copy first and keeps today's data. */
function RestorePanel({ files, onClose, onChanged }: { files: { name: string; size: number; encrypted?: boolean }[]; onClose: () => void; onChanged: () => void }) {
  const { s, lang } = useT();
  const { user } = useUser();
  const jobs = useLoad(() => api<RestoreJob[]>("/api/backups/restore-jobs"), [], []);
  const [file, setFile] = useState("");
  const [username, setUsername] = useState(user?.username ?? "");
  const [secret, setSecret] = useState("");
  const [backupPassword, setBackupPassword] = useState("");
  const [busy, setBusy] = useState(false);
  const [report, setReport] = useState<RestoreResult | null>(null);
  const [err, setErr] = useState<string>();
  const [action, setAction] = useState<{ kind: "activate" | "rollback" | "accept"; jobId: string } | null>(null);
  const [confirmText, setConfirmText] = useState("");
  const [notice, setNotice] = useState<string>();
  const chosen = file || files[0]?.name || "";
  const when = (name: string) => { const t = backupTime(name); return t ? fmtDateTime(t, lang) : name; };
  // A restore that is in use but not yet kept or undone.
  const waiting = (jobs.data ?? []).filter((j) => j.status === "activated");
  const expected = action?.kind === "activate" ? "RESTORE" : action?.kind === "rollback" ? "ROLLBACK" : "ACCEPT";
  const ask = (kind: "activate" | "rollback" | "accept", jobId: string) => { setAction({ kind, jobId }); setConfirmText(""); setErr(undefined); };
  const run = async (work: () => Promise<void>) => {
    setBusy(true); setErr(undefined);
    try { await work(); } catch (x) { setErr((x as Error).message); }
    setBusy(false);
  };
  return (
    <SidePanel title={s.restore} onClose={onClose}>
      <div className="ui-form">
        {notice && (
          <div className="notice"><p>{notice}</p><button type="button" className="btn" onClick={() => window.location.reload()}>{s.reloadHub}</button></div>
        )}
        {waiting.map((job) => (
          <div key={job.id} className="restore-open">
            <p><b>{s.restoredTo.replace("{day}", when(job.file))}</b><br />{s.keepOrUndo}</p>
            <div className="actions">
              <button type="button" className="btn" onClick={() => ask("accept", job.id)}>{s.keepRestore}</button>
              <button type="button" className="btn secondary" onClick={() => ask("rollback", job.id)}>{s.undoRestore}</button>
            </div>
          </div>
        ))}
        {!notice && waiting.length === 0 && !action && (
          <>
            {files.length === 0 ? <p>{s.noBackupYet}</p> : (
              <>
                <p>{s.restoreHint}</p>
                <SelectField label={s.restoreFrom} value={chosen} onChange={(v) => { setFile(v); setReport(null); }}
                  options={files.map((x) => ({ value: x.name, label: `${when(x.name)} · ${Math.max(1, Math.round(x.size / 1e6))} MB${x.encrypted ? ` · ${s.backupLocked}` : ""}` }))} />
                <TextField label={s.ownerUsername} value={username} onChange={setUsername} autoComplete="username" />
                <TextField label={s.ownerPassword} value={secret} onChange={setSecret} type="password" autoComplete="current-password" />
                <TextField label={s.backupLockPassword} value={backupPassword} onChange={setBackupPassword} type="password" autoComplete="off" />
                <p className="muted small">{s.backupLockedHint}</p>
                <button type="button" className="btn" disabled={busy || !chosen || !username || !secret} onClick={() => run(async () => {
                  setReport(null);
                  const r = await api<RestoreResult>("/api/backups/restore-prepare", { body: { file: chosen, username, secret, ...(backupPassword ? { backup_password: backupPassword } : {}) } });
                  setReport(r);
                  if (r.ok && r.job_id) ask("activate", r.job_id);
                })}>{busy ? s.checkingRestore : s.restoreNext}</button>
              </>
            )}
          </>
        )}
        {report && !report.ok && (
          <div className="error" role="alert">
            <p>{s.restoreNotSafe}</p>
            <ul>{(report.checks ?? []).filter((c) => c.ok === false).map((c) => <li key={c.id}>{c.detail}</li>)}{report.error && <li>{report.error}</li>}</ul>
          </div>
        )}
        {action && (
          <>
            {action.kind === "activate" && <p><b>{s.restoreReady.replace("{day}", when(chosen))}</b></p>}
            <TextField label={action.kind === "activate" ? s.typeRestoreConfirm : action.kind === "rollback" ? s.typeRollbackConfirm : s.typeAcceptConfirm}
              value={confirmText} onChange={setConfirmText} autoCapitalize="characters" />
            <div className="actions">
              <button type="button" className="btn" disabled={busy || confirmText !== expected} onClick={() => run(async () => {
                if (action.kind === "activate") {
                  await api("/api/backups/restore-activate", { body: { job_id: action.jobId, confirm: confirmText, username, secret } });
                  setSecret(""); setNotice(s.restoreActivated);
                } else if (action.kind === "rollback") {
                  await api("/api/backups/restore-rollback", { body: { job_id: action.jobId, confirm: confirmText } });
                  setNotice(s.restoreRolledBack);
                } else {
                  await api("/api/backups/restore-accept", { body: { job_id: action.jobId, confirm: confirmText } });
                  setNotice(s.restoreAccepted);
                }
                setAction(null); setReport(null); jobs.reload(); onChanged();
              })}>{busy ? "…" : action.kind === "activate" ? s.restore : action.kind === "rollback" ? s.undoRestore : s.keepRestore}</button>
              <button type="button" className="btn secondary" disabled={busy} onClick={() => setAction(null)}>{s.cancel}</button>
            </div>
          </>
        )}
        {err && <p className="error">{err}</p>}
      </div>
    </SidePanel>
  );
}
