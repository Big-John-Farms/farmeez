import { test } from "node:test";
import assert from "node:assert/strict";
import { jobWords } from "../src/lib/speak.ts";

test("jobWords builds an English sentence with due date and time", () => {
  const words = jobWords(
    { title: "Feed fish", notes: "2 scoops", due_date: "2026-12-24", due_time: "08:00:00" },
    "en",
    "24 Dec 2026",
  );
  assert.equal(words, "Feed fish. 2 scoops. Due 24 Dec 2026 08:00");
});

test("jobWords builds a Thai sentence and skips empty parts", () => {
  const words = jobWords(
    { title: "ให้อาหารปลา", notes: "", due_date: "2026-12-24", due_time: null },
    "th",
    "24 ธ.ค. 2026",
  );
  assert.equal(words, "ให้อาหารปลา. กำหนด 24 ธ.ค. 2026");
});

test("jobWords handles missing date/time", () => {
  assert.equal(jobWords({ title: "Check pond" }, "en", ""), "Check pond");
});
