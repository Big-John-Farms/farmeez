// W43 Help pages: one short offline page per farm job (SRP section 10), EN + TH
// draft, local pictures, a "?" button on the matching screen and no network calls.
import { test } from "node:test";
import assert from "node:assert/strict";
import { existsSync, readFileSync, statSync } from "node:fs";
import { join } from "node:path";
import { HELP_JOBS, helpJob, helpText } from "../src/lib/help.ts";

const read = (p) => readFileSync(join(process.cwd(), p), "utf8");
const THAI = /[\u0E00-\u0E7F]/;

// The ten jobs from SRP section 10, in order, with the screen that opens "?".
const MATCHING_SCREEN = [
  ["morning-check", 1, "Overview.tsx", "/"],
  ["feed-pond", 2, "Tasks.tsx", "/tasks"],
  ["treat-goat", 3, "Holds.tsx", "/holds"],
  ["weigh-batch", 4, "ItemDetail.tsx", "/items"],
  ["start-plan", 5, "CropPlan.tsx", "/crop-plan"],
  ["harvest-sell", 6, "Sales.tsx", "/sales"],
  ["buy-feed", 7, "Stock.tsx", "/stock"],
  ["pay-day", 8, "People.tsx", "/people"],
  ["made-money", 9, "Money.tsx", "/money"],
  ["hub-died", 10, "Settings.tsx", "/settings"],
];

test("ten help pages exist, numbered 1 to 10, with EN and TH draft text and steps", () => {
  assert.equal(HELP_JOBS.length, 10);
  assert.deepEqual(HELP_JOBS.map((j) => j.number), [1, 2, 3, 4, 5, 6, 7, 8, 9, 10]);
  assert.deepEqual(HELP_JOBS.map((j) => j.id), MATCHING_SCREEN.map(([id]) => id));
  for (const job of HELP_JOBS) {
    assert.equal(helpJob(job.id), job);
    assert.equal(helpText(job.title, "en"), job.title.en);
    assert.equal(helpText(job.title, "th"), job.title.th);
    for (const lang of ["en", "th"]) {
      for (const field of ["title", "goal", "screenLabel"]) {
        assert.ok(job[field][lang].trim().length > 0, `${job.id} ${field} ${lang}`);
      }
      assert.ok(job.steps[lang].length >= 3, `${job.id} has steps in ${lang}`);
      for (const step of job.steps[lang]) assert.ok(step.trim().length > 0, `${job.id} empty step`);
      assert.ok(job.image[lang].startsWith("/help/"), `${job.id} local image in ${lang}`);
      assert.ok(!/^https?:/.test(job.image[lang]), `${job.id} image is not remote`);
      assert.ok(job.image.alt[lang].trim().length > 0, `${job.id} alt ${lang}`);
    }
    assert.ok(THAI.test(job.title.th), `${job.id} Thai title`);
    assert.ok(THAI.test(job.goal.th), `${job.id} Thai goal`);
    assert.ok(job.steps.th.some((line) => THAI.test(line)), `${job.id} Thai steps`);
  }
  // Screens in the list match the SRP job list.
  for (const [id, number, , screen] of MATCHING_SCREEN) {
    const job = helpJob(id);
    assert.equal(job.number, number);
    assert.equal(job.screen, screen);
  }
});

test("every new Thai line is marked TH-REVIEW", () => {
  const source = read("src/lib/help.ts");
  const lines = source.split("\n").filter((line) => THAI.test(line));
  assert.ok(lines.length >= 80, `expected many Thai lines, got ${lines.length}`);
  const unmarked = lines.filter((line) => !line.includes("// TH-REVIEW"));
  assert.deepEqual(unmarked, []);
  const i18n = read("src/lib/i18n.tsx");
  const th = i18n.slice(i18n.indexOf("const th: Dict"));
  for (const key of ["help", "helpIntro", "helpAllJobs", "helpOpenScreen", "helpNotFound", "helpSteps"]) {
    assert.match(i18n.slice(0, i18n.indexOf("const th: Dict")), new RegExp(`^\\s{2}${key}:`, "m"), `en ${key}`);
    assert.match(th, new RegExp(`^\\s{2}${key}: .+, // TH-REVIEW$`, "m"), `th ${key}`);
  }
});

test("pictures are bundled locally and present for EN and TH", () => {
  for (const job of HELP_JOBS) {
    for (const lang of ["en", "th"]) {
      const file = join(process.cwd(), "public", job.image[lang].replace(/^\//, ""));
      assert.ok(existsSync(file), `missing ${job.image[lang]}`);
      assert.ok(statSync(file).size > 0, `empty ${job.image[lang]}`);
    }
  }
  // Job 8 uses a local diagram.
  assert.equal(helpJob("pay-day").image.en, "/help/08-pay-day.svg");
  assert.equal(helpJob("pay-day").image.th, "/help/08-pay-day.svg");
  const svg = read("public/help/08-pay-day.svg");
  assert.ok(svg.includes("<svg") && svg.includes("</svg>"), "diagram is a local SVG");
  assert.ok(!/\b(?:href|src)\s*=\s*["']https?:/.test(svg) && !/<script/.test(svg), "diagram loads nothing remote");
});

test("each matching screen has a ? button that opens its help page", () => {
  const button = read("src/ui/HelpButton.tsx");
  assert.match(button, /to=\{`\/help\/\$\{job\}`\}/, "HelpButton links to the job page");
  assert.match(button, /aria-hidden="true">\?<\/span>/, "HelpButton shows ?");
  assert.ok(button.includes("s.help"), "HelpButton has a translated label");
  for (const [id, , screen] of MATCHING_SCREEN) {
    const page = read(`src/pages/${screen}`);
    assert.ok(page.includes('import { HelpButton } from "../ui/HelpButton"'), `${screen} imports HelpButton`);
    assert.ok(page.includes(`<HelpButton job="${id}" />`), `${screen} opens help ${id}`);
  }
});

test("help routes are core routes and the pages make no network calls", () => {
  const consoleSrc = read("src/Console.tsx");
  assert.match(consoleSrc, /<Route path="\/help" element=\{<LazyHelp \/>\} \/>/);
  assert.match(consoleSrc, /<Route path="\/help\/:job" element=\{<LazyHelp \/>\} \/>/);
  assert.match(read("src/lazyPages.ts"), /LazyHelp = lazy\(\(\) => import\("\.\/pages\/Help"\)/);

  const page = read("src/pages/Help.tsx");
  const data = read("src/lib/help.ts");
  const button = read("src/ui/HelpButton.tsx");
  const all = page + data + button;
  assert.doesNotMatch(all, /\bfetch\s*\(|\bapi\s*\(|XMLHttpRequest|WebSocket|sendBeacon/, "no network or Hub calls");
  assert.match(page, /<img src=\{job\.image\[lang\]\} alt=\{alt\} \/>/, "picture uses the bundled path");
  assert.match(page, /job\.steps\[lang\]\.map/, "steps read in the current language");
  assert.match(page, /HELP_JOBS\.map/, "help index lists the jobs");
});
