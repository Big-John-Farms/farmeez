// Pest and disease cards on an item page: what you see, where to look, what to do first,
// when to ask for help, and the sources each card was written from. Works offline.
import raw from "../data/pests.json?raw";
import { useT } from "../lib/i18n";
import { cardsForCrop, inSeason, isKnownKind, type PestCard, type PestKind } from "../lib/pests";
import { Icon } from "./icons";

const CARDS = JSON.parse(raw) as PestCard[];

const KIND_ICON: Record<PestKind, string> = { insect: "plant", disease: "alert", other: "care" };

export function PestCards({ speciesKey }: { speciesKey: string }) {
  const { s, lang } = useT();
  const month = new Date().getMonth() + 1;
  const cards = cardsForCrop(CARDS, speciesKey, month);
  if (cards.length === 0) return null;
  const word = (en: string, th: string) => (lang === "th" ? th : en);
  const kindWord = (kind: PestKind) =>
    kind === "insect" ? s.pestKindInsect : kind === "disease" ? s.pestKindDisease : s.pestKindOther;
  return (
    <section className="ui-card pest-cards" aria-labelledby="pests-title">
      <h2 id="pests-title">{s.pestsTitle}</h2>
      {cards.map((c) => {
        const kind = isKnownKind(c.kind) ? c.kind : "other";
        return (
          <details key={c.key} className="pest-card">
            <summary className="pest-head" style={{ minHeight: 44 }}>
              <Icon name={KIND_ICON[kind]} size={22} />
              <b>{word(c.name_en, c.name_th)}</b>
              <span className="chip">{kindWord(kind)}</span>
              {inSeason(c, month) && <span className="chip">{s.pestInSeason}</span>}
            </summary>
            <dl className="pest-body">
              <dt>{s.pestLook}</dt><dd>{word(c.look_en, c.look_th)}</dd>
              <dt>{s.pestCheck}</dt><dd>{word(c.check_en, c.check_th)}</dd>
              <dt>{s.pestFirstSteps}</dt><dd>{word(c.first_steps_en, c.first_steps_th)}</dd>
              <dt>{s.pestAskHelp}</dt><dd>{word(c.ask_help_en, c.ask_help_th)}</dd>
            </dl>
            <p className="muted small">{s.pestSources}:</p>
            <ul className="pest-sources">
              {c.sources.map((src) => (
                <li key={src.url}>
                  <a href={src.url} target="_blank" rel="noopener noreferrer" className="btn small secondary" style={{ minHeight: 44 }}>
                    {src.title}
                  </a>{" "}
                  <span className="muted small">{src.read_on}</span>
                </li>
              ))}
            </ul>
            {c.review === "draft" && <p className="muted small">{s.pestsDraft}</p>}
          </details>
        );
      })}
    </section>
  );
}
