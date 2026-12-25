/** A kept record whose money waits for the owner or a manager. */
export interface ReviewRow {
  log_id: string;
  reason: string;
  state: string;
  type: string;
  title: string;
  notes: string | null;
  timestamp: string;
  amount: string;
  direction: string;
  asset_id: string | null;
  asset_name: string | null;
  asset_name_th: string | null;
  recorded_by: string | null;
  other_amount: string | null;
}
