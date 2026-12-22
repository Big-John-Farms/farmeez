// One person's phone: tap, show the code, scan, done. Used next to each person, never on its own page.
import { useEffect, useState } from "react";
import { api, type User } from "../lib/api";
import { fmtDateTime, personName } from "../lib/app";
import { useT } from "../lib/i18n";
import { SidePanel } from "./index";

export interface SyncDevice {
  id: string; user_id: string; name: string | null; platform: string | null; app_version: string | null;
  paired_at: string; last_seen_at: string | null; revoked_at: string | null;
}
interface PairCode { code: string; expires_at: string; qr_svg: string }

/** One connected phone or TV, with a disconnect that asks for a second tap. */
export function DeviceRow({ device: d, onChanged }: { device: SyncDevice; onChanged: () => void }) {
  const { s, lang } = useT();
  const [asking, setAsking] = useState(false);
  const [err, setErr] = useState<string>();
  return (
    <div className="phone-row">
      <span><b>{d.platform === "tv" ? s.boardTv : d.name || d.platform || s.phone}</b><small>{d.last_seen_at ? `${s.lastSeen}: ${fmtDateTime(d.last_seen_at, lang)}` : `${s.paired}: ${fmtDateTime(d.paired_at, lang)}`}</small>{err && <small className="error">{err}</small>}</span>
      <button type="button" className={`btn small${asking ? " danger" : " secondary"}`} onClick={async () => {
        if (!asking) return setAsking(true);
        try { await api(`/api/pair/devices/${d.id}/revoke`, { body: {} }); onChanged(); } catch (x) { setErr((x as Error).message); }
      }}>{asking ? s.phoneOffSure : s.phoneOff}</button>
    </div>
  );
}

export function PhonePanel({ person, devices, onClose, onChanged }: { person: User; devices: SyncDevice[]; onClose: () => void; onChanged: () => void }) {
  const { s, lang } = useT();
  const mine = devices.filter((d) => d.user_id === person.id && !d.revoked_at && d.platform !== "tv");
  const [pair, setPair] = useState<PairCode | null>(null);
  const [err, setErr] = useState<string>();
  // The phones there were when the code was shown: one more means the scan worked.
  const [before, setBefore] = useState(0);
  const makeCode = async () => {
    setErr(undefined);
    try {
      setPair(await api<PairCode>("/api/pair/codes", { body: { for_user_id: person.id } }));
      setBefore(mine.length);
    } catch (x) { setErr((x as Error).message); }
  };
  useEffect(() => { if (mine.length === 0) void makeCode(); }, []); // no phone yet: the code is what they came for
  useEffect(() => {
    if (!pair) return;
    const t = window.setInterval(onChanged, 3000);
    return () => window.clearInterval(t);
  }, [pair]);
  useEffect(() => { if (pair && mine.length > before) setPair(null); }, [mine.length]);

  return (
    <SidePanel title={`${s.phones}: ${personName(person.display_name, lang, person.nickname)}`} onClose={onClose}>
      {mine.map((d) => <DeviceRow key={d.id} device={d} onChanged={onChanged} />)}
      {pair ? (
        <div className="phone-code">
          <ol><li>{s.phoneStep1}</li><li>{s.phoneStep2}</li></ol>
          <img src={pair.qr_svg} alt={s.pairCode} width={260} height={260} />
          <p>{s.pairCodeOr} <b>{pair.code}</b></p>
          <p className="muted small">{s.pairExpires}: {fmtDateTime(pair.expires_at, lang)}</p>
          <button type="button" className="btn secondary" onClick={makeCode}>{s.pairNewCode}</button>
        </div>
      ) : (
        <button type="button" className="btn wide" onClick={makeCode}>+ {s.addPhone}</button>
      )}
      {err && <p className="error">{err}</p>}
      <details className="more"><summary>{s.phoneBrowser}</summary>
        <p className="small">{s.certHint}</p>
        <a className="btn secondary" href="/ca.crt" download="farmeez-ca.crt">{s.downloadCert}</a>
      </details>
    </SidePanel>
  );
}
