// C3: one short card per matched species. Facts are the care text's own lines.
import { useT } from "../lib/i18n";
import type { CareLine, CareLineKey, SpeciesCare } from "../lib/care";
import { Icon } from "./icons";

const ICON: Record<CareLineKey, string> = {
  feed: "plant",
  water: "water",
  space: "land",
  temp: "sun",
  warn: "alert",
  days_harvest: "calendar",
  days_birth: "calendar",
};

function lineLabel(key: CareLineKey, s: ReturnType<typeof useT>["s"]): string {
  switch (key) {
    case "feed":
      return s.careFeed;
    case "water":
      return s.careWater;
    case "space":
      return s.careSpace;
    case "temp":
      return s.careTemp;
    case "warn":
      return s.careWarnings;
    case "days_harvest":
      return s.careDaysHarvest;
    case "days_birth":
      return s.careDaysBirth;
  }
}

export function CareCard({ care, lines }: { care: SpeciesCare; lines: CareLine[] }) {
  const { s, lang } = useT();
  const species = lang === "th" ? care.species_th : care.species_en;
  return (
    <section className="care-card" aria-labelledby="care-title">
      <header className="care-head">
        <div className="care-heading">
          <span className="care-badge" aria-hidden>
            <Icon name="plant" size={20} />
          </span>
          <div>
            <h2 id="care-title">{s.careTitle}</h2>
            <p className="care-species">{species}</p>
          </div>
        </div>
        <span className="care-draft">{s.careDraft}</span>
      </header>
      {lines.length > 0 ? (
        <div className="care-grid">
          {lines.map((line) => (
            <div key={line.key} className={`care-line care-${line.key}`}>
              <span className="care-ic" aria-hidden>
                <Icon name={ICON[line.key]} size={18} />
              </span>
              <div className="care-copy">
                <b>{lineLabel(line.key, s)}</b>
                <span>{line.text}</span>
              </div>
            </div>
          ))}
        </div>
      ) : (
        <p className="muted">{s.careNoInfo}</p>
      )}
      <footer className="care-foot">
        <span>{s.careSource}</span>
        <span>{s.careMedicine}</span>
      </footer>
    </section>
  );
}
