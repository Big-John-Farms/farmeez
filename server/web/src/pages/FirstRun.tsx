// First run wizard (W28a): language, farm name and owner account, what you farm,
// people, backup place, connect a phone. Every step except the owner account can
// be skipped and is found again in Settings: species and backup folder are Hub
// settings, people are Hub accounts. Nothing is written to the Hub until the last
// button. Skipping a step discards what was typed there. A small draft keeps the
// typed fields (never passwords or PINs) so a reload does not start over.
import { useEffect, useState } from "react";

import { ApiError, api, setToken, type User } from "../lib/api";
import { useCapabilities, useLoad } from "../lib/app";
import { extUserRoles } from "../lib/extensions";
import { useT } from "../lib/i18n";
import { SelectField, TextField } from "../ui";
import { LangSwitch } from "../ui/LangSwitch";
import { Icon } from "../ui/icons";

type CareRow = { key: string; species_en: string; species_th: string };

type StepKey = "language" | "farm" | "what" | "people" | "backup" | "phone" | "example";
type Role = "manager" | "worker";
type Person = { username: string; display_name: string; nickname: string; role: Role; uses_pin: boolean; secret: string };
type Session = { token: string; user: User };

const STEP_KEYS: StepKey[] = ["language", "farm", "what", "people", "backup", "phone", "example"];
const DRAFT_KEY = "farmeez.firstRunDraft";

type Draft = {
  stepIndex: number;
  farmName: string;
  owner: { display_name: string; username: string };
  speciesKeys: string[];
  people: Person[];
  backupPath: string;
  skipped: StepKey[];
};

function loadDraft(): Draft | null {
  try {
    const raw = localStorage.getItem(DRAFT_KEY);
    if (!raw) return null;
    const d = JSON.parse(raw) as Partial<Draft>;
    const steps = STEP_KEYS;
    const stepIndex =
      typeof d.stepIndex === "number" && d.stepIndex >= 0 && d.stepIndex < steps.length
        ? Math.floor(d.stepIndex)
        : 0;
    const people: Person[] = Array.isArray(d.people)
      ? d.people
          .filter((p): p is Person => !!p && typeof p === "object")
          .map((p) => ({
            username: typeof p.username === "string" ? p.username : "",
            display_name: typeof p.display_name === "string" ? p.display_name : "",
            nickname: typeof p.nickname === "string" ? p.nickname : "",
            role: p.role === "manager" ? "manager" : "worker",
            uses_pin: p.uses_pin !== false,
            secret: "",
          }))
      : [];
    return {
      stepIndex,
      farmName: typeof d.farmName === "string" ? d.farmName : "",
      owner: {
        display_name: typeof d.owner?.display_name === "string" ? d.owner.display_name : "",
        username: typeof d.owner?.username === "string" ? d.owner.username : "",
      },
      speciesKeys: Array.isArray(d.speciesKeys)
        ? d.speciesKeys.filter((x): x is string => typeof x === "string")
        : [],
      people,
      backupPath: typeof d.backupPath === "string" ? d.backupPath : "",
      skipped: Array.isArray(d.skipped)
        ? d.skipped.filter((x): x is StepKey => steps.includes(x as StepKey))
        : [],
    };
  } catch {
    return null;
  }
}

export function FirstRun({ onDone }: { onDone: (u: User) => void }) {
  const { s, lang } = useT();
  const [draft] = useState(loadDraft);
  const capabilities = useCapabilities();
  const [stepIndex, setStepIndex] = useState(draft?.stepIndex ?? 0);
  const [farmName, setFarmName] = useState(draft?.farmName ?? "");
  const [owner, setOwner] = useState({
    display_name: draft?.owner.display_name ?? "",
    username: draft?.owner.username ?? "",
    password: "",
  });
  const [speciesKeys, setSpeciesKeys] = useState<string[]>(draft?.speciesKeys ?? []);
  const [people, setPeople] = useState<Person[]>(draft?.people ?? []);
  const [backupPath, setBackupPath] = useState(draft?.backupPath ?? "");
  const [wantsExample, setWantsExample] = useState(true);
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState<string>();
  const [problems, setProblems] = useState<string[]>([]);
  const [skipped, setSkipped] = useState<StepKey[]>(draft?.skipped ?? []);
  const [doneUser, setDoneUser] = useState<User | null>(null);
  const [pair, setPair] = useState<{ code: string; qr_svg: string } | null>(null);
  const [session, setSession] = useState<Session | null>(null);
  const [mustSignIn, setMustSignIn] = useState(false);

  // The core species list is readable before setup, so this step works on a fresh Hub.
  const care = useLoad(() => api<CareRow[]>("/api/setup/species"), [], []);

  // Keep a local draft (no secrets) until setup finishes, so a reload resumes the step.
  useEffect(() => {
    try {
      if (doneUser) {
        localStorage.removeItem(DRAFT_KEY);
        return;
      }
      const d: Draft = {
        stepIndex,
        farmName,
        owner: { display_name: owner.display_name, username: owner.username },
        speciesKeys,
        people: people.map((p) => ({ ...p, secret: "" })),
        backupPath,
        skipped,
      };
      localStorage.setItem(DRAFT_KEY, JSON.stringify(d));
    } catch {
      /* private mode: the wizard still works without a draft */
    }
  }, [doneUser, stepIndex, farmName, owner, speciesKeys, people, backupPath, skipped]);

  const step = STEP_KEYS[stepIndex];
  const titles: Record<StepKey, string> = {
    language: s.firstRunLanguage,
    farm: s.firstRunFarm,
    what: s.firstRunWhat,
    people: s.firstRunPeople,
    backup: s.firstRunBackup,
    phone: s.firstRunPhone,
    example: s.firstRunExample,
  };
  const isSkipped = (key: StepKey) => skipped.includes(key);

  // The owner account is the one step that cannot be skipped: the Hub needs it.
  const canSkip = step !== "farm";

  // Extensions may add roles; without them only the worker role is offered.
  const extraRoles = extUserRoles(capabilities).filter((r): r is "manager" => r === "manager");
  const roleOptions: Role[] = ["worker", ...extraRoles];

  const validateFarm = () => {
    const { display_name: ownerName, username: ownerUsername } = owner;
    const name = farmName.trim();
    const display = ownerName.trim();
    const username = ownerUsername.trim();
    if (!name || !display || !username || !owner.password) return s.firstRunRequired;
    if (!/^[a-zA-Z0-9_.-]{2,64}$/.test(username)) return s.firstRunUsernameInvalid;
    return undefined;
  };

  const validateBackup = () => {
    const value = backupPath.trim();
    if (!value) return undefined;
    if (
      value.startsWith("/") ||
      value.startsWith("\\") ||
      value.split(/[\\/]/).some((part) => !part || part === "..")
    ) {
      return s.firstRunBackupInvalid;
    }
    return undefined;
  };

  const next = () => {
    if (step === "farm") {
      const bad = validateFarm();
      if (bad) {
        setErr(bad);
        return;
      }
    }
    if (step === "backup") {
      const bad = validateBackup();
      if (bad) {
        setErr(bad);
        return;
      }
    }
    setMustSignIn(false);
    setErr(undefined);
    setSkipped((old) => old.filter((x) => x !== step));
    setStepIndex((i) => Math.min(i + 1, STEP_KEYS.length - 1));
  };
  const clearStep = (key: StepKey) => {
    if (key === "what") setSpeciesKeys([]);
    else if (key === "people") setPeople([]);
    else if (key === "backup") setBackupPath("");
    else if (key === "example") setWantsExample(false);
  };
  const skip = () => {
    setSkipped((old) => (old.includes(step) ? old : [...old, step]));
    clearStep(step);
    setErr(undefined);
    setMustSignIn(false);
    setStepIndex((i) => Math.min(i + 1, STEP_KEYS.length - 1));
  };
  const prev = () => {
    setErr(undefined);
    setMustSignIn(false);
    setStepIndex((i) => Math.max(i - 1, 0));
  };

  const finish = async () => {
    setBusy(true);
    setErr(undefined);
    setProblems([]);
    try {
      const badFarm = validateFarm();
      if (badFarm) {
        setStepIndex(STEP_KEYS.indexOf("farm"));
        setErr(badFarm);
        return;
      }
      const badBackup = validateBackup();
      if (badBackup) {
        setStepIndex(STEP_KEYS.indexOf("backup"));
        setErr(badBackup);
        return;
      }
      // The account first; the rest needs its token.
      let current = session;
      if (!current) {
        try {
          const r = await api<{ token: string; user: User }>("/api/setup", {
            body: {
              farm_name: farmName.trim(),
              display_name: owner.display_name.trim(),
              username: owner.username.trim(),
              password: owner.password,
              lang,
            },
          });
          setToken(r.token);
          setSession(r);
          current = r;
        } catch (x) {
          if (x instanceof ApiError && x.status === 409) {
            // The owner already exists (another tab or an earlier attempt): sign in with the
            // typed account and reach the ready screen instead of looping on /api/setup.
            try {
              const r = await api<{ token: string; user: User }>("/api/auth/login", {
                body: { username: owner.username.trim(), password: owner.password },
              });
              setToken(r.token);
              setSession(r);
              setDoneUser(r.user);
              return;
            } catch {
              setMustSignIn(true);
              setErr(s.firstRunAlreadySetUp);
              return;
            }
          }
          throw x;
        }
      }
      const me = current!.user;
      const found: string[] = [];
      if (!isSkipped("people")) {
        for (const p of people) {
          const username = p.username.trim();
          const { display_name: rawDisplay } = p;
          const personDisplay = rawDisplay.trim();
          if (!username && !personDisplay && !p.secret) continue;
          if (!username || !personDisplay || !p.secret) {
            found.push(`${s.firstRunPeople}: ${username || personDisplay || "?"} - ${s.firstRunRequired}`);
            continue;
          }
          const body: Record<string, unknown> = {
            username,
            display_name: personDisplay,
            nickname: p.nickname.trim() || undefined,
            role: p.role,
          };
          if (p.uses_pin) body.pin = p.secret;
          else body.password = p.secret;
          try {
            await api("/api/users", { body });
          } catch (x) {
            found.push(`${username}: ${(x as Error).message}`);
          }
        }
      }
      if (!isSkipped("what") && speciesKeys.length) {
        try {
          await api("/api/settings", { method: "PUT", body: { species_kept: speciesKeys } });
        } catch (x) {
          found.push(`${s.firstRunWhat}: ${(x as Error).message}`);
        }
      }
      if (!isSkipped("backup") && backupPath.trim()) {
        try {
          await api("/api/settings", { method: "PUT", body: { backup_subdir: backupPath.trim() } });
        } catch (x) {
          found.push(`${s.backupPath}: ${(x as Error).message}`);
        }
      }
      if (wantsExample && !isSkipped("example")) {
        try {
          await api("/api/example-farm", { method: "POST", body: {} });
        } catch (x) {
          found.push(`${s.exampleFarm}: ${(x as Error).message}`);
        }
      }
      if (found.length) setProblems(found);
      setDoneUser(me);
    } catch (x) {
      setErr((x as Error).message);
    } finally {
      setBusy(false);
    }
  };

  if (doneUser) {
    return (
      <div className="auth">
        <h1>{s.firstRunDone}</h1>
        <p>{s.firstRunDoneHint}</p>
        {problems.length > 0 && (
          <div className="error" role="alert">
            <p>{s.firstRunFixLater}</p>
            <p>{problems.join(" · ")}</p>
          </div>
        )}
        {pair ? (
          <div className="phone-code">
            <img src={pair.qr_svg} alt={s.pairCode} width={260} height={260} />
            <p>{s.pairCodeOr} <b>{pair.code}</b></p>
          </div>
        ) : (
          <button
            type="button"
            className="btn secondary"
            onClick={async () => {
              try {
                setPair(await api<{ code: string; qr_svg: string }>("/api/pair/codes", { body: {} }));
              } catch (x) {
                setErr((x as Error).message);
              }
            }}
          >
            {s.generateQR}
          </button>
        )}
        {err && <p className="error">{err}</p>}
        <button type="button" className="btn primary" onClick={() => onDone(doneUser)}>
          {s.firstRunStart}
        </button>
      </div>
    );
  }

  const stepBody = () => {
    switch (step) {
      case "language":
        return (
          <>
            <p className="muted">{s.firstRunLanguageHint}</p>
            <LangSwitch />
          </>
        );
      case "farm":
        return (
          <>
            <p className="muted">{s.setupIntro}</p>
            <TextField
              label={s.farmName}
              value={farmName}
              onChange={setFarmName}
              required
              maxLength={128}
              placeholder={s.firstRunFarmPlaceholder}
            />
            <TextField
              label={s.displayName}
              value={owner.display_name}
              onChange={(v) => setOwner({ ...owner, display_name: v })}
              required
              maxLength={128}
            />
            <TextField
              label={s.username}
              value={owner.username}
              onChange={(v) => setOwner({ ...owner, username: v })}
              required
              minLength={2}
              maxLength={64}
              pattern="[a-zA-Z0-9_.\-]{2,64}"
              autoCapitalize="none"
            />
            <TextField
              label={s.password}
              value={owner.password}
              onChange={(v) => setOwner({ ...owner, password: v })}
              required
              maxLength={128}
              type="password"
              autoComplete="new-password"
            />
          </>
        );
      case "what":
        return (
          <>
            <p className="muted">{s.firstRunWhatHint}</p>
            {care.error ? (
              <div className="error" role="alert">
                <p>{s.firstRunWhatError} {care.error}</p>
                <button type="button" className="btn secondary" onClick={care.reload}>
                  {s.retry}
                </button>
              </div>
            ) : !care.data ? (
              <p className="muted">…</p>
            ) : (
              care.data.map((opt) => (
                <label key={opt.key} className="inline">
                  <input
                    type="checkbox"
                    checked={speciesKeys.includes(opt.key)}
                    onChange={(e) =>
                      setSpeciesKeys((old) => (e.target.checked ? [...old, opt.key] : old.filter((v) => v !== opt.key)))
                    }
                  />
                  {lang === "th" ? opt.species_th : opt.species_en}
                </label>
              ))
            )}
          </>
        );
      case "people":
        return (
          <>
            <p className="muted">{s.firstRunPeopleHint}</p>
            {people.map((p, i) => (
              <div key={i} className="ui-form">
                <TextField
                  label={s.username}
                  value={p.username}
                  required
                  minLength={2}
                  maxLength={64}
                  pattern="[a-zA-Z0-9_.\-]{2,64}"
                  autoCapitalize="none"
                  onChange={(v) => setPeople((old) => old.map((q, j) => (j === i ? { ...q, username: v } : q)))}
                />
                <TextField
                  label={s.displayName}
                  value={p.display_name}
                  required
                  maxLength={128}
                  onChange={(v) => setPeople((old) => old.map((q, j) => (j === i ? { ...q, display_name: v } : q)))}
                />
                <TextField
                  label={s.nickname}
                  value={p.nickname}
                  maxLength={64}
                  onChange={(v) => setPeople((old) => old.map((q, j) => (j === i ? { ...q, nickname: v } : q)))}
                />
                <SelectField
                  label={s.role}
                  value={p.role}
                  options={roleOptions.map((value) => ({
                    value,
                    label: value === "manager" ? s.roleManager : s.roleWorker,
                  }))}
                  onChange={(v) => setPeople((old) => old.map((q, j) => (j === i ? { ...q, role: v, uses_pin: v === "worker" } : q)))}
                />
                <label className="inline">
                  <input
                    type="checkbox"
                    checked={p.uses_pin}
                    onChange={(e) => setPeople((old) => old.map((q, j) => (j === i ? { ...q, uses_pin: e.target.checked } : q)))}
                  />
                  {s.usesPin}
                </label>
                <TextField
                  label={p.uses_pin ? s.pin : s.password}
                  value={p.secret}
                  required
                  onChange={(v) =>
                    setPeople((old) => old.map((q, j) => (j === i ? { ...q, secret: p.uses_pin ? v.replace(/\D/g, "") : v } : q)))
                  }
                  type={p.uses_pin ? "text" : "password"}
                  inputMode={p.uses_pin ? "numeric" : undefined}
                  minLength={p.uses_pin ? 6 : 1}
                  maxLength={p.uses_pin ? 6 : 128}
                  pattern={p.uses_pin ? "\\d{6}" : undefined}
                  autoComplete={p.uses_pin ? undefined : "new-password"}
                />
                <button type="button" className="icon-btn" onClick={() => setPeople((old) => old.filter((_, j) => j !== i))}>
                  <Icon name="trash" />
                </button>
              </div>
            ))}
            <button
              type="button"
              className="btn secondary"
              onClick={() => setPeople((old) => [...old, { username: "", display_name: "", nickname: "", role: roleOptions[0], uses_pin: roleOptions[0] === "worker", secret: "" }])}
            >
              + {s.addPerson}
            </button>
          </>
        );
      case "backup":
        return (
          <>
            <p className="muted">{s.firstRunBackupHint}</p>
            <TextField
              label={s.backupPath}
              value={backupPath}
              onChange={setBackupPath}
              placeholder="farmeez"
              maxLength={255}
            />
          </>
        );
      case "phone":
        return (
          <>
            <p className="muted">{s.firstRunPhoneHint}</p>
            <p className="muted small">{s.firstRunPhoneQRNote}</p>
          </>
        );
      case "example":
        return (
          <>
            <p className="muted">{s.firstRunExampleHint}</p>
            <label className="inline">
              <input type="checkbox" checked={wantsExample} onChange={(e) => setWantsExample(e.target.checked)} />
              {s.addExampleFarm}
            </label>
            {wantsExample && <p className="muted small">{s.exampleFarmNote}</p>}
          </>
        );
    }
  };

  const lastStep = stepIndex === STEP_KEYS.length - 1;
  return (
    <div className="auth">
      <h1>{titles[step]}</h1>
      <div className="people">
        {STEP_KEYS.map((key, i) => (
          <span key={key} className={`chip${i === stepIndex ? " active" : ""}`}>
            {titles[key]}
            {isSkipped(key) && ` · ${s.skipped}`}
          </span>
        ))}
      </div>
      {stepBody()}
      {err && <p className="error">{err}</p>}
      <div className="actions">
        {stepIndex > 0 && (
          <button type="button" className="btn secondary" onClick={prev}>
            {s.firstRunBack}
          </button>
        )}
        {canSkip && !lastStep && (
          <button type="button" className="btn secondary" onClick={skip}>
            {s.firstRunSkip}
          </button>
        )}
        {lastStep ? (
          mustSignIn ? (
            <button type="button" className="btn primary" onClick={() => window.location.reload()}>
              {s.firstRunSignIn}
            </button>
          ) : (
            <button type="button" className="btn primary" onClick={finish} disabled={busy}>
              {busy ? s.firstRunCreating : s.firstRunStart}
            </button>
          )
        ) : (
          <button type="button" className="btn primary" onClick={next}>
            {s.firstRunNext}
          </button>
        )}
        {canSkip && <span className="muted small">{s.firstRunSkipHint}</span>}
      </div>
    </div>
  );
}
