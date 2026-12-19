# Third-party notices

Farmeez' own code is MIT-licensed (see LICENSE). The components below are
bundled or depended on under their own licenses, which remain in effect:

- **Gradle wrapper** (`android/gradlew`, `gradle-wrapper.jar`) — Apache
  License 2.0, Copyright Gradle. License text is in the file headers.
- **Python dependencies** (`server/api/requirements.txt`) — FastAPI,
  SQLAlchemy, Pydantic, asyncpg, Alembic, Mosquitto client libraries, etc.,
  each under its own open-source license (mostly MIT/BSD/Apache-2.0).
  See https://pypi.org for each package.
- **Web dependencies** (`server/web/package.json`) — React and related
  packages under MIT/BSD-style licenses.
- **Android dependencies** (`android/app/build.gradle.kts`, version
  catalog) — AndroidX/Jetpack (Apache-2.0), Kotlin (Apache-2.0), ML Kit,
  ZXing, Coil and others under their own licenses. Play Services Location
  components are subject to Google's terms.
- **Weather data** — Open-Meteo (CC BY 4.0), called at runtime; no data is
  bundled.

All other code and assets in this repository are original Farmeez code.
