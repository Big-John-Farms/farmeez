/**
 * How a person is shown on Hub screens: first name, or the
 * nickname when one is set — never the full name on screen (records and exports
 * keep the full name). Khun is the default title; a name that already carries a
 * title keeps it. Thai writes no space after the title.
 */
const EN_TITLES = ["Khun", "Nai", "Nang Sao", "Nang"];
const TH_TITLES = ["คุณ", "นางสาว", "นาย", "นาง"];

function splitTitle(raw: string): { title: string; rest: string } {
  const lower = raw.toLowerCase();
  for (const t of EN_TITLES) {
    if (lower.startsWith(t.toLowerCase() + " ")) return { title: raw.slice(0, t.length), rest: raw.slice(t.length).trim() };
  }
  for (const t of TH_TITLES) {
    if (raw.startsWith(t)) return { title: raw.slice(0, t.length), rest: raw.slice(t.length).trim() };
  }
  return { title: "", rest: raw };
}

export function personGivenName(name: string, nickname?: string | null): string {
  const nick = String(nickname ?? "").trim();
  if (nick) return nick;
  const raw = String(name ?? "").trim();
  if (!raw) return "";
  const { rest } = splitTitle(raw);
  return rest.split(/\s+/)[0] || rest;
}

export function personName(name: string, lang: string, nickname?: string | null) {
  const raw = String(name ?? "").trim();
  if (!raw) return "";
  const { title, rest } = splitTitle(raw);
  const nick = String(nickname ?? "").trim();
  const given = nick || rest.split(/\s+/)[0] || rest;
  const t = title || (lang === "th" ? "คุณ" : "Khun");
  const thaiTitle = TH_TITLES.includes(t);
  return thaiTitle ? `${t}${given}` : `${t} ${given}`;
}

/** Initial for an avatar: from the nickname or given name, never from the title. */
export function personInitial(name: string, nickname?: string | null) {
  const given = personGivenName(name, nickname);
  return (given.charAt(0) || "?").toUpperCase();
}
