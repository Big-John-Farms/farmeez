// People: the farm's accounts. A helper is a worker who signs in with a 6-digit
// PIN.
import { useState } from "react";
import { api, type Role, type User } from "../lib/api";
import { isManager, personName, useCapabilities, useLoad, useUser } from "../lib/app";
import { extUserRoles } from "../lib/extensions";
import { useT, type Lang } from "../lib/i18n";
import {
  Card, CheckField, EmptyState, FormActions, PageHeader, SelectField,
  SidePanel, TextField,
} from "../ui";
import { PeopleCards } from "../ui/PeopleCards";
import { HelpButton } from "../ui/HelpButton";

type Panel = { kind: "add" } | { kind: "pin"; person: User } | { kind: "edit"; person: User } | null;

export function PeoplePage() {
  const { user } = useUser();
  if (!user) return <p className="loading">…</p>;
  return isManager(user) ? <PeopleAdmin /> : <MyAccount user={user} />;
}

/** Workers see only their own account: no list, no buttons. */
function MyAccount({ user }: { user: User }) {
  const { s, lang } = useT();
  return (
    <section>
      <PageHeader title={s.myAccount} actions={<HelpButton job="pay-day" />} />
      <Card title={s.account}>
        <p><strong>{personName(user.display_name, lang, user.nickname)}</strong></p>
        <p className="muted small">{s.role}: {s[user.role]}</p>
      </Card>
    </section>
  );
}

/** Everyone, their work and their phones, with add and edit. The People page and Settings show the same one. */
export function PeopleAdmin({ inSettings = false }: { inSettings?: boolean }) {
  const { s } = useT();
  const owner = useUser().user?.role === "owner";
  const { user } = useUser();
  const people = useLoad(() => api<User[]>("/api/users"), [], ["user"]);
  const [panel, setPanel] = useState<Panel>(null);
  const [msg, setMsg] = useState("");
  const rows = people.data ?? [];
  const canManage = (p: User) => p.id !== user?.id && p.role !== "owner";
  const open = (next: Panel) => { setMsg(""); setPanel(next); };

  return (
    <section>
      {inSettings ? (
        <header className="section-head"><h2>{s.people} <span className="muted count">{rows.length}</span></h2>
          <button type="button" className="btn" onClick={() => open({ kind: "add" })}>+ {s.addPerson}</button></header>
      ) : (
        <PageHeader
          title={<>{s.people} <span className="muted count">{rows.length}</span></>}
          actions={<>
            <HelpButton job="pay-day" />
            <button type="button" className="btn" onClick={() => open({ kind: "add" })}>+ {s.addPerson}</button>
          </>}
        />
      )}
      {msg && <p className="muted small" role="status">{msg}</p>}
      {rows.length === 0 ? (
        <EmptyState icon="people" text={s.noHelpers} action={<button type="button" className="btn" onClick={() => open({ kind: "add" })}>+ {s.addPerson}</button>} />
      ) : (
        <PeopleCards people={rows} actions={(p) => canManage(p) && (
          <span className="person-actions">
            <button type="button" className="btn secondary small" onClick={() => open({ kind: "pin", person: p })}>{p.role === "worker" ? s.resetPin : s.password}</button>
            <button type="button" className="btn secondary small" onClick={() => open({ kind: "edit", person: p })}>{s.edit}</button>
          </span>
        )} />
      )}

      {panel?.kind === "add" && (
        <AddHelper owner={owner}
          onClose={() => setPanel(null)}
          onAdded={() => { setPanel(null); setMsg(s.saved); people.reload(); }}
        />
      )}
      {panel?.kind === "pin" && (
        <ResetPin
          person={panel.person}
          onClose={() => setPanel(null)}
          onSaved={() => { setPanel(null); setMsg(s.pinChanged); people.reload(); }}
        />
      )}
      {panel?.kind === "edit" && (
        <EditPerson
          person={panel.person}
          onClose={() => setPanel(null)}
          onSaved={() => { setPanel(null); setMsg(s.saved); people.reload(); }}
        />
      )}
    </section>
  );
}

function AddHelper({ owner, onClose, onAdded }: { owner: boolean; onClose: () => void; onAdded: () => void }) {
  const { s } = useT();
  const [f, setF] = useState({ display_name: "", nickname: "", username: "", role: "worker" as Role, pin: "", password: "", lang: "th" as Lang });
  // Helpers sign in with a PIN; owners and managers with a password. An extension may offer more roles.
  const more = extUserRoles(useCapabilities());
  const roles: Role[] = !owner ? ["worker"] : ["worker", ...more, "owner"];
  const [err, setErr] = useState<string>();
  return (
    <SidePanel title={s.addPerson} onClose={onClose}>
      <form className="ui-form" onSubmit={async (e) => {
        e.preventDefault();
        setErr(undefined);
        try {
          await api("/api/users", {
            body: { display_name: f.display_name, nickname: f.nickname.trim() || null, username: f.username, role: f.role, lang: f.lang, ...(f.role === "worker" ? { pin: f.pin } : { password: f.password }) },
          });
          onAdded();
        } catch (x) { setErr((x as Error).message); }
      }}>
        <TextField label={s.fullNameRecords} value={f.display_name} required onChange={(v) => setF({ ...f, display_name: v })} />
        <TextField label={s.nickname} value={f.nickname} hint={s.nicknameHint} onChange={(v) => setF({ ...f, nickname: v })} />
        <TextField label={s.username} value={f.username} required pattern="[a-zA-Z0-9_.\-]{2,64}"
          autoCapitalize="none" onChange={(v) => setF({ ...f, username: v })} />
        {roles.length > 1 && <SelectField label={s.role} value={f.role} onChange={(v) => setF({ ...f, role: v as Role })} options={roles.map((x) => ({ value: x, label: s[x] }))} />}
        {f.role === "worker" ? (
          <TextField label={s.pin} value={f.pin} inputMode="numeric" pattern="\d{6}" maxLength={6}
            required hint={s.pinHint} onChange={(v) => setF({ ...f, pin: v.replace(/\D/g, "") })} />
        ) : (
          <TextField label={s.password} type="password" value={f.password} required autoComplete="new-password" onChange={(v) => setF({ ...f, password: v })} />
        )}
        <SelectField label={s.language} value={f.lang} onChange={(v) => setF({ ...f, lang: v as Lang })}
          options={[{ value: "th", label: "ไทย" }, { value: "en", label: "English" }]} />
        {err && <p className="error">{err}</p>}
        <FormActions onCancel={onClose} />
      </form>
    </SidePanel>
  );
}

function ResetPin({ person, onClose, onSaved }: { person: User; onClose: () => void; onSaved: () => void }) {
  const { s, lang } = useT();
  const usesPin = person.role === "worker";
  const [pin, setPin] = useState("");
  const [err, setErr] = useState<string>();
  return (
    <SidePanel title={`${usesPin ? s.resetPin : s.password}: ${personName(person.display_name, lang, person.nickname)}`} onClose={onClose}>
      <form className="ui-form" onSubmit={async (e) => {
        e.preventDefault();
        setErr(undefined);
        try {
          await api(`/api/users/${person.id}`, { method: "PATCH", body: usesPin ? { pin } : { password: pin } });
          onSaved();
        } catch (x) { setErr((x as Error).message); }
      }}>
        {usesPin ? (
          <TextField label={s.newPin} value={pin} inputMode="numeric" pattern="\d{6}" maxLength={6}
            required hint={s.pinHint} onChange={(v) => setPin(v.replace(/\D/g, ""))} />
        ) : (
          <TextField label={s.password} type="password" value={pin} required autoComplete="new-password" onChange={setPin} />
        )}
        {err && <p className="error">{err}</p>}
        <FormActions onCancel={onClose} saveLabel={s.save} />
      </form>
    </SidePanel>
  );
}

function EditPerson({ person, onClose, onSaved }: { person: User; onClose: () => void; onSaved: () => void }) {
  const { s } = useT();
  const [f, setF] = useState({ display_name: person.display_name, nickname: person.nickname ?? "", active: person.active });
  const [err, setErr] = useState<string>();
  return (
    <SidePanel title={s.edit} onClose={onClose}>
      <form className="ui-form" onSubmit={async (e) => {
        e.preventDefault();
        setErr(undefined);
        try {
          await api(`/api/users/${person.id}`, { method: "PATCH", body: { display_name: f.display_name, nickname: f.nickname.trim() || null, active: f.active } });
          onSaved();
        } catch (x) { setErr((x as Error).message); }
      }}>
        <TextField label={s.fullNameRecords} value={f.display_name} required onChange={(v) => setF({ ...f, display_name: v })} />
        <TextField label={s.nickname} value={f.nickname} hint={s.nicknameHint} onChange={(v) => setF({ ...f, nickname: v })} />
        <CheckField label={s.active} checked={f.active} onChange={(v) => setF({ ...f, active: v })} />
        {err && <p className="error">{err}</p>}
        <FormActions onCancel={onClose} saveLabel={s.save} />
      </form>
    </SidePanel>
  );
}
