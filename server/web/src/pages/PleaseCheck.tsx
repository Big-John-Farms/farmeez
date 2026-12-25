// Please check: records that are kept, but whose money does not count until the
// owner or a manager decides. Says who, what, how much and why; two buttons.
import { useState } from "react";
import { Link } from "react-router";
import { api } from "../lib/api";
import { fmtDateTime, isManager, itemName, useLoad, useUser } from "../lib/app";
import { formatMoney } from "../lib/money";
import type { ReviewRow } from "../lib/reviews";
import { useT } from "../lib/i18n";
import { Card, Chip, PageHeader } from "../ui";

export function PleaseCheckPage() {
  const { s, lang } = useT();
  const { user } = useUser();
  const manager = isManager(user);
  const reviews = useLoad(
    () => (manager ? api<ReviewRow[]>("/api/reviews") : Promise.resolve([] as ReviewRow[])), [manager], ["log"],
  );
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState<string>();
  const [msg, setMsg] = useState<string>();

  const why: Record<string, string> = {
    held: s.reviewHeld, helper: s.reviewHelper, already_sold: s.reviewAlreadySold,
    second_correction: s.reviewSecond, owner_edited: s.reviewOwnerEdited,
  };

  const decide = async (row: ReviewRow, action: "approve" | "reject") => {
    setBusy(true); setErr(undefined); setMsg(undefined);
    try {
      await api(`/api/reviews/${row.log_id}/${action}`, { method: "POST" });
      setMsg(action === "approve" ? s.reviewApproved : s.reviewRejected);
    } catch (x) { setErr((x as Error).message); }
    // Someone else may have decided first, so the list is read again either way.
    reviews.reload();
    setBusy(false);
  };

  if (!manager) return <section><PageHeader title={s.pleaseCheck} /><p className="muted">{s.reviewManagersOnly}</p></section>;
  return (
    <section>
      <PageHeader title={s.pleaseCheck} sub={s.reviewIntro} />
      {reviews.error && <p className="error" role="alert">{reviews.error}</p>}
      {err && <p className="error" role="alert">{err}</p>}
      {msg && <p className="muted" role="status">{msg}</p>}
      {!reviews.data && !reviews.error && <p className="muted">{s.checking}</p>}
      {!reviews.error && reviews.data?.length === 0 && <Card><p className="muted">{s.reviewNone}</p></Card>}
      {(reviews.data ?? []).map((r) => {
        const item = r.asset_name ? itemName({ name: r.asset_name, name_th: r.asset_name_th }, lang) : null;
        return (
          <Card key={r.log_id} title={r.title}
            action={<Chip tone="warn">{r.direction === "out" ? s.reviewMoneyOut : s.reviewMoneyIn} {formatMoney(r.amount)}</Chip>}>
            <p>{why[r.reason] ?? s.reviewHeld}</p>
            {r.other_amount != null && <p>{s.reviewCountsNow.replace("{amount}", formatMoney(r.other_amount))}</p>}
            <p className="muted small">
              {s.reviewRecordedBy.replace("{name}", r.recorded_by || s.reviewUnknownPerson)} · {fmtDateTime(r.timestamp, lang)}
              {item && r.asset_id && <> · <Link to={`/items/${r.asset_id}`}>{item}</Link></>}
            </p>
            {r.notes && <p className="muted small">{r.notes}</p>}
            <div className="row" style={{ gap: 8, flexWrap: "wrap" }}>
              <button type="button" className="btn small" disabled={busy} onClick={() => void decide(r, "approve")}>{s.reviewApprove}</button>
              <button type="button" className="btn small secondary" disabled={busy} onClick={() => void decide(r, "reject")}>{s.reviewReject}</button>
            </div>
          </Card>
        );
      })}
    </section>
  );
}
