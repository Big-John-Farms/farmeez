// Read a job aloud with the browser's own voice (no network, works offline).
// The words come from one pure function so they can be tested.

type Job = { title: string; notes?: string | null; due_date?: string | null; due_time?: string | null };

/** What a worker hears for a job: its words first, the day last. */
export function jobWords(job: Job, lang: "en" | "th", dateText: string): string {
  const due = [dateText, job.due_time?.slice(0, 5)].filter(Boolean).join(" ");
  const parts = [
    job.title,
    job.notes ?? "",
    due ? (lang === "th" ? `กำหนด ${due}` : `Due ${due}`) : "",
  ];
  return parts.map((p) => String(p).trim()).filter(Boolean).join(". ");
}

/** Speak the words; returns false when the browser has no voice. */
export function speak(text: string, lang: "en" | "th"): boolean {
  if (typeof window === "undefined" || !window.speechSynthesis || typeof SpeechSynthesisUtterance === "undefined") {
    return false;
  }
  window.speechSynthesis.cancel();
  const utterance = new SpeechSynthesisUtterance(text);
  utterance.lang = lang === "th" ? "th-TH" : "en-US";
  window.speechSynthesis.speak(utterance);
  return true;
}
