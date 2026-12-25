// H47b fix guard: public HTML pages run under CSP script-src 'self', so they
// must not contain inline scripts or inline event handlers, and every external
// script must be a local same-origin file. The backup recovery sheet is the one
// allowed inline handler: its exact hash must stay in both Caddyfile CSPs.
import { test } from "node:test";
import assert from "node:assert/strict";
import { createHash } from "node:crypto";
import { existsSync, readFileSync, readdirSync, statSync } from "node:fs";
import { join } from "node:path";

const webDir = process.cwd();
const repo = join(webDir, "..");
const pub = join(webDir, "public");

function htmlFiles(dir) {
  return readdirSync(dir).flatMap((name) => {
    const p = join(dir, name);
    return statSync(p).isDirectory() ? htmlFiles(p) : name.endsWith(".html") ? [p] : [];
  });
}

test("public HTML pages have no inline script or inline event handlers", () => {
  const files = htmlFiles(pub);
  assert.ok(files.length >= 2, "public HTML pages found");
  for (const file of files) {
    const html = readFileSync(file, "utf8");
    assert.ok(!/<script\b(?![^>]*\bsrc\s*=)[^>]*>/i.test(html), `${file}: inline <script>`);
    for (const tag of html.match(/<[a-z][^>]*>/gi) ?? []) {
      assert.ok(!/\son[a-z]+\s*=/i.test(tag), `${file}: inline event handler ${tag.slice(0, 80)}`);
      assert.ok(!/\b(href|src)\s*=\s*["']\s*javascript:/i.test(tag), `${file}: javascript: URL`);
    }
    for (const m of html.matchAll(/<script\b[^>]*\bsrc\s*=\s*["']([^"']+)["'][^>]*>/gi)) {
      const src = m[1];
      assert.ok(src.startsWith("/") && !src.startsWith("//"), `${file}: script src must be same-origin root path: ${src}`);
      assert.ok(existsSync(join(pub, src.slice(1))), `${file}: missing local script ${src}`);
    }
    assert.ok(!/<script\b[^>]*\bsrc\s*=\s*["'][^"']*["'][^>]*>\s*[^<\s]/i.test(html), `${file}: script with src must be empty`);
  }
});

test("recovery sheet print handler hash matches both Caddyfile CSPs", () => {
  const hash = "sha256-" + createHash("sha256").update("window.print()").digest("base64");
  const backups = readFileSync(join(repo, "api/app/services/backups.py"), "utf8");
  assert.ok(backups.includes('onclick="window.print()"'), "recovery sheet keeps the exact inline handler");
  for (const file of ["web/Caddyfile"]) {
    const caddy = readFileSync(join(repo, file), "utf8");
    const csp = caddy.match(/Content-Security-Policy "([^"]+)"/)?.[1] ?? "";
    assert.ok(csp.includes("script-src 'self' 'unsafe-hashes'"), `${file}: script-src with unsafe-hashes`);
    assert.ok(csp.includes(`'${hash}'`), `${file}: CSP missing recovery sheet hash ${hash}`);
    assert.ok(csp.includes("frame-ancestors 'none'"), `${file}: frame-ancestors 'none'`);
    assert.ok(caddy.includes('X-Frame-Options "DENY"'), `${file}: X-Frame-Options DENY`);
    assert.ok(!/Strict-Transport-Security/i.test(caddy), `${file}: HSTS intentionally omitted`);
  }
});
