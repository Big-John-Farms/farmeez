import { test } from "node:test";
import assert from "node:assert/strict";
import { personGivenName, personInitial, personName } from "../src/lib/person.ts";

test("personGivenName prefers nickname and falls back to first token", () => {
  assert.equal(personGivenName("Somchai Prasert", "Lek"), "Lek");
  assert.equal(personGivenName("Somchai Prasert"), "Somchai");
  assert.equal(personGivenName("  Khun Somchai Prasert  "), "Somchai");
  assert.equal(personGivenName("คุณสมชาย ประเสริฐ"), "สมชาย");
  assert.equal(personGivenName(""), "");
  assert.equal(personGivenName("", "  Bee  "), "Bee");
});

test("personName uses Khun/default title and keeps existing titles", () => {
  assert.equal(personName("Somchai Prasert", "en"), "Khun Somchai");
  assert.equal(personName("Somchai Prasert", "th"), "คุณSomchai");
  assert.equal(personName("Nang Sao Mali Dee", "en"), "Nang Sao Mali");
  assert.equal(personName("คุณสมชาย ประเสริฐ", "th"), "คุณสมชาย");
  assert.equal(personName("Somchai Prasert", "en", "Lek"), "Khun Lek");
  assert.equal(personName("", "en"), "");
});

test("personInitial comes from given name/nickname, never title", () => {
  assert.equal(personInitial("Somchai Prasert"), "S");
  assert.equal(personInitial("คุณสมชาย ประเสริฐ"), "ส");
  assert.equal(personInitial("Somchai Prasert", "lek"), "L");
  assert.equal(personInitial(""), "?");
});
