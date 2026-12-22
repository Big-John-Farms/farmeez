import { useState } from "react";
import { api } from "../lib/api";
import { fmtDateTime, useLoad } from "../lib/app";
import { useT } from "../lib/i18n";

type Conflict = {
  id: string;
  entity: string | null;
  record_id: string | null;
  device_id: string | null;
  client_data: Record<string, unknown> | null;
  server_data: Record<string, unknown> | null;
  fields: string[] | null;
  created_at: string | null;
  resolved_by: string | null;
  resolved_at: string | null;
  resolution: string | null;
};

const show = (value: unknown) => {
  if (value === undefined) return "";
  if (typeof value === "string") return value;
  const text = JSON.stringify(value);
  return text.length > 120 ? `${text.slice(0, 117)}…` : text;
};

// L1 H6: review sync conflicts and pick the server or phone value.
export function Conflicts() {
  const { s, lang } = useT();
  const { data, error, reload } = useLoad(() => api<Conflict[]>("/api/sync/conflicts?open=true"), [], []);
  const [busy, setBusy] = useState<string>();
  const [err, setErr] = useState<string>();

  const resolve = async (id: string, resolution: "keep_server" | "use_client") => {
    setBusy(id);
    try {
      await api(`/api/sync/conflicts/${id}/resolve`, { method: "POST", body: { resolution } });
      setErr(undefined);
      reload();
    } catch (x) {
      setErr((x as Error).message);
    }
    setBusy(undefined);
  };

  return (
    <section>
      <h1>{s.conflicts}</h1>
      {error && <p className="error">{error}</p>}
      {data && data.length === 0 && <p className="muted">{s.noConflicts}</p>}
      {(data ?? []).map((c) => (
        <article key={c.id} className="card">
          <div>
            <strong>{c.entity}</strong>
            <span className="muted small">
              {c.created_at ? ` · ${fmtDateTime(c.created_at, lang)}` : ""}
              {c.record_id ? ` · ${c.record_id.slice(0, 8)}` : ""}
            </span>
          </div>
          <div style={{ overflowX: "auto", marginTop: 8 }}>
            <table>
              <thead>
                <tr>
                  <th>{s.conflictField}</th>
                  <th>{s.serverValue}</th>
                  <th>{s.clientValue}</th>
                </tr>
              </thead>
              <tbody>
                {(c.fields ?? []).map((f) => (
                  <tr key={f}>
                    <td>{f}</td>
                    <td>
                      {show(
                        (c.server_data ?? {})[f] !== undefined
                          ? (c.server_data ?? {})[f]
                          : (c.server_data as Record<string, unknown> | null)?.[`details.${f}`],
                      )}
                    </td>
                    <td>
                      {show(
                        (c.client_data ?? {})[f] !== undefined
                          ? (c.client_data ?? {})[f]
                          : (c.client_data as Record<string, unknown> | null)?.[`details.${f}`],
                      )}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          <div className="actions">
            <button
              className="btn secondary"
              disabled={busy === c.id}
              onClick={() => resolve(c.id, "keep_server")}
            >
              {s.resolveKeepServer}
            </button>
            <button className="btn" disabled={busy === c.id} onClick={() => resolve(c.id, "use_client")}>
              {s.resolveUseClient}
            </button>
          </div>
        </article>
      ))}
      {err && <p className="error">{err}</p>}
    </section>
  );
}
