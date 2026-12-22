// The language button: both languages always shown, the active one lit, one tap to switch.
// Built from LANGS in lib/i18n.tsx, so a third language is one new entry and one flag below.
import type { ReactNode } from "react";
import { LANGS, useT, type Lang } from "../lib/i18n";

/** Small flags drawn as inline SVG (no emoji, no package). Keyed by language code. */
const FLAGS: Record<Lang, ReactNode> = {
  th: (
    <svg viewBox="0 0 30 20" width="26" height="17" aria-hidden focusable="false">
      <rect width="30" height="20" fill="#a51931" />
      <rect y="3.33" width="30" height="13.34" fill="#f4f5f8" />
      <rect y="6.67" width="30" height="6.66" fill="#2d2a4a" />
    </svg>
  ),
  en: (
    <svg viewBox="0 0 30 20" width="26" height="17" aria-hidden focusable="false">
      <rect width="30" height="20" fill="#f4f5f8" />
      {[0, 2, 4, 6, 8, 10, 12].map((i) => (
        <rect key={i} y={(i * 20) / 13} width="30" height={20 / 13} fill="#b22234" />
      ))}
      <rect width="13" height="10.77" fill="#3c3b6e" />
      {[2, 5, 8, 11].flatMap((x) => [2.2, 5, 7.8].map((y) => <circle key={`${x}-${y}`} cx={x} cy={y} r="0.7" fill="#fff" />))}
    </svg>
  ),
};

export function LangSwitch({ className = "" }: { className?: string }) {
  const { lang, setLang } = useT();
  return (
    <div className={`lang-switch ${className}`} role="group" aria-label="Language / ภาษา">
      {LANGS.map((l) => (
        <button
          key={l.code}
          type="button"
          className={lang === l.code ? "on" : ""}
          aria-pressed={lang === l.code}
          lang={l.code}
          title={l.name}
          onClick={() => lang !== l.code && setLang(l.code)}
        >
          {FLAGS[l.code]}
          <span>{l.label}</span>
        </button>
      ))}
    </div>
  );
}
