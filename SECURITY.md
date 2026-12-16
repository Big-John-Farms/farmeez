# Security & privacy

## Reporting

Please report vulnerabilities privately via GitHub's private
vulnerability reporting ("Report a vulnerability" under the Security tab).
Do not open public issues for security problems, and never include real
secrets, tokens, or personal data in an issue or PR.

## Privacy model

- The server is designed to run on your farm LAN with no cloud account.
  Ingest endpoints are keyed (`X-Ingest-Key`, per-role MQTT credentials);
  `install.sh` generates fresh secrets into a local `.env` that is never
  committed.
- The Android app stores everything on-device (Room database, photos,
  backups). Worker records can hold phone numbers, personal-data notes and
  pay rates — treat backup ZIP exports as sensitive and store them somewhere
  safe. Nothing is uploaded anywhere by the app today.
- The weather feature calls the public Open-Meteo API with only coarse
  latitude/longitude and no identifier.

## Hardening checklist for installers

- Keep the server on a private network/VLAN; do not port-forward it.
- Use a fixed DHCP reservation for the server; keep the CA certificate
  installation step for HTTPS on phones.
- Rotate the MQTT device password and ingest key if a device is sold or lost.
- Test a restore from a nightly backup before you depend on it.
