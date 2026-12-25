// W43: offline help pages, one for each of the ten farm jobs.
// No Hub calls and no network requests: the text is bundled here and the
// pictures are local files under web/public/help/, so the pages open offline.
import { Link, useParams } from "react-router";
import { useT } from "../lib/i18n";
import { HELP_JOBS, helpJob, helpText, type HelpJob } from "../lib/help";
import { Card, PageHeader } from "../ui";

export function HelpPage() {
  const { s } = useT();
  const jobId = useParams().job;
  if (!jobId) return <HelpIndex />;
  const job = helpJob(jobId);
  if (!job) {
    return (
      <section className="help-page">
        <PageHeader title={s.helpNotFound} actions={<Link className="btn secondary small" to="/help">{s.helpAllJobs}</Link>} />
      </section>
    );
  }
  return <HelpArticle job={job} />;
}

function HelpIndex() {
  const { s, lang } = useT();
  return (
    <section className="help-page">
      <PageHeader title={s.help} sub={s.helpIntro} />
      <div className="help-grid">
        {HELP_JOBS.map((job) => (
          <Link key={job.id} to={`/help/${job.id}`} className="help-card">
            <span className="help-card-num">{job.number}</span>
            <span className="help-card-title">{helpText(job.title, lang)}</span>
            <span className="help-card-goal">{helpText(job.goal, lang)}</span>
          </Link>
        ))}
      </div>
    </section>
  );
}

function HelpArticle({ job }: { job: HelpJob }) {
  const { s, lang } = useT();
  const prev = HELP_JOBS.find((x) => x.number === job.number - 1);
  const next = HELP_JOBS.find((x) => x.number === job.number + 1);
  const alt = helpText(job.image.alt, lang);
  return (
    <section className="help-page">
      <PageHeader
        title={`${job.number}. ${helpText(job.title, lang)}`}
        sub={helpText(job.goal, lang)}
        actions={<Link className="btn secondary small" to="/help">{s.helpAllJobs}</Link>}
      />
      <figure className="help-figure">
        <img src={job.image[lang]} alt={alt} />
        <figcaption>{alt}</figcaption>
      </figure>
      <Card title={s.helpSteps}>
        <ol className="help-steps">
          {job.steps[lang].map((line) => <li key={line}>{line}</li>)}
        </ol>
        {job.note && <p className="help-note">{helpText(job.note, lang)}</p>}
      </Card>
      <div className="help-nav">
        {prev ? <Link className="btn secondary small" to={`/help/${prev.id}`}>← {helpText(prev.title, lang)}</Link> : <span />}
        <Link className="btn secondary small" to={job.screen}>{s.helpOpenScreen}: {helpText(job.screenLabel, lang)}</Link>
        {next ? <Link className="btn secondary small" to={`/help/${next.id}`}>{helpText(next.title, lang)} →</Link> : <span />}
      </div>
    </section>
  );
}
