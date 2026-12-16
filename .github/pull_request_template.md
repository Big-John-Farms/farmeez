## What changes and why

## Checklist
- [ ] Tests pass (server: `pytest` with PostgreSQL · Android:
      `./gradlew testDebugUnitTest assembleDebug`)
- [ ] No secrets, personal data, real IPs/place names or machine-local
      paths in the diff (demo data stays generic)
- [ ] Thai + English strings added in parity, where user-facing text changed
- [ ] Schema change includes migration (Alembic / Room + exported schema)
- [ ] Docs updated (`docs/` or component README) where behaviour changed
