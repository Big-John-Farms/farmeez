import { test } from "node:test";
import assert from "node:assert/strict";
import { phonesOf, wantsFirstCode } from "../src/ui/phonePanelModel.ts";

const device = (id, user_id, extra = {}) => ({
  id, user_id, name: id, platform: "android", app_version: "1", paired_at: "2026-12-01T00:00:00Z",
  last_seen_at: null, revoked_at: null, ...extra,
});

test("phonesOf keeps one person's live phones and drops TVs and revoked ones", () => {
  const devices = [
    device("a", "u1"),
    device("b", "u1", { platform: "tv" }),
    device("c", "u1", { revoked_at: "2026-12-02T00:00:00Z" }),
    device("d", "u2"),
  ];
  assert.deepEqual(phonesOf(devices, "u1").map((d) => d.id), ["a"]);
  assert.deepEqual(phonesOf(devices, "u3"), []);
});

test("wantsFirstCode waits for the loaded list and only fires when it is empty", () => {
  assert.equal(wantsFirstCode(false, 0), false); // still loading: an empty list means nothing yet
  assert.equal(wantsFirstCode(true, 0), true);
  assert.equal(wantsFirstCode(true, 1), false);
  assert.equal(wantsFirstCode(false, 1), false);
});
