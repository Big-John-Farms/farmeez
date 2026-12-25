// W43: the "?" button on a farm screen opens its offline help page.
import { Link } from "react-router";
import { helpJob, helpText } from "../lib/help";
import { useT } from "../lib/i18n";

export function HelpButton({ job }: { job: string }) {
  const { s, lang } = useT();
  const page = helpJob(job);
  const title = page ? helpText(page.title, lang) : s.help;
  const label = `${s.help}: ${title}`;
  return (
    <Link to={`/help/${job}`} className="btn secondary small help-btn" aria-label={label} title={label}>
      <span aria-hidden="true">?</span>
    </Link>
  );
}
