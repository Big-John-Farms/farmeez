// One person's phone: tap, show the code, scan, done. Used next to each person, never on its own page.
import { useEffect, useRef, useState } from "react";
import { api, type User } from "../lib/api";
import { fmtDateTime, personName } from "../lib/app";
import { useT } from "../lib/i18n";
import { SidePanel } from "./index";
import { phonesOf, wantsFirstCode } from "./phonePanelModel";

export interface SyncDevice {
  id: string; user_id: string; name: string | null; platform: string | null; app_version: string | null;
  paired_at: string; last_seen_at: string | null; revoked_at: string | null;
}
interface PairCode { code: string; expires_at: string; qr_svg: string }

/** One connected phone or TV, with a disconnect that asks for a second tap. */
export function DeviceRow({ device: d, onChanged }: { device: SyncDevice; onChanged: () => void }) {
  const { s, lang } = useT();
  const [asking, setAsking] = useState(false);
  const [sending, setSending] = useState(false);
  const [err, setErr] = useState<string>();
  return (
    <div className="phone-row">
      <span><b>{d.platform === "tv" ? s.boardTv : d.name || d.platform || s.phone}</b><small>{d.last_seen_at ? `${s.lastSeen}: ${fmtDateTime(d.last_seen_at, lang)}` : `${s.paired}: ${fmtDateTime(d.paired_at, lang)}`}</small>{err && <small className="error">{err}</small>}</span>
      <button type="button" disabled={sending} className={`btn small${asking ? " danger" : " secondary"}`} onClick={async () => {
        if (!asking) return setAsking(true);
        setSending(true);
        try { await api(`/api/pair/devices/${d.id}/revoke`, { body: {} }); onChanged(); } catch (x) { setErr((x as Error).message); } finally { setSending(false); }
      }}>{asking ? s.phoneOffSure : s.phoneOff}</button>
    </div>
  );
}

export function PhonePanel({ person, devices, devicesLoaded, onClose, onChanged }: {
  person: User; devices: SyncDevice[]; devicesLoaded: boolean; onClose: () => void; onChanged: () => void;
}) {
  const { s, lang } = useT();
  const mine = phonesOf(devices, person.id);
  const [pair, setPair] = useState<PairCode | null>(null);
  const [making, setMaking] = useState(false);
  const [err, setErr] = useState<string>();
  // The phones there were when the code was shown: one more means the scan worked.
  const [before, setBefore] = useState(0);
  // A ref, not the state: two taps in one tick would both read the old state.
  const busy = useRef(false);
  const asked = useRef(false);
  const makeCode = async () => {
    if (busy.current) return; // one code at a time: a second tap must not replace a shown code
    busy.current = true;
    setMaking(true);
    setErr(undefined);
    try {
      setPair(await api<PairCode>("/api/pair/codes", { body: { for_user_id: person.id } }));
      setBefore(mine.length);
    } catch (x) { setErr((x as Error).message); } finally { busy.current = false; setMaking(false); }
  };
  useEffect(() => {
    // No phone yet: the code is what they came for - but only once the list is really loaded,
    // or a code is made for a person who already has a phone and then disappears.
    if (asked.current || !wantsFirstCode(devicesLoaded, mine.length)) return;
    asked.current = true;
    void makeCode();
  }, [devicesLoaded, mine.length]);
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
          <button type="button" className="btn secondary" disabled={making} onClick={makeCode}>{s.pairNewCode}</button>
        </div>
      ) : (
        <button type="button" className="btn wide" disabled={making || !devicesLoaded} onClick={makeCode}>+ {s.addPhone}</button>
      )}
      {err && <p className="error">{err}</p>}
      <details className="more"><summary>{s.phoneBrowser}</summary>
        <p className="small">{s.certHint}</p>
        <a className="btn secondary" href="/ca.crt" download="farmeez-ca.crt">{s.downloadCert}</a>
      </details>
    </SidePanel>
  );
}
