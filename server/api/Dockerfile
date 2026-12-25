# pg_dump must match the database's major version (PostgreSQL 16). Take it from the
# official postgres image instead of an OS package repo, so the build only needs
# Docker Hub and PyPI.
FROM postgres:16-bookworm@sha256:13549a9e842d6c688c77087e518976f54fa998fb961eeb642e9f86ff0af27caa AS pg
RUN mkdir -p /out/bin /out/lib \
 && cp /usr/lib/postgresql/16/bin/pg_dump /usr/lib/postgresql/16/bin/pg_restore /out/bin/ \
 && for lib in libpq.so.5 libldap-2.5.so.0 liblber-2.5.so.0 libsasl2.so.2; do \
      cp -L "$(ldd /usr/lib/postgresql/16/bin/pg_dump | awk -v l="$lib" '$1==l {print $3}')" /out/lib/; \
    done

FROM python:3.12-slim-bookworm@sha256:632b142d1919e68b62ff253ce73cec78dc0ea7ae7809f096f50e36311ac3d0b2
COPY --from=pg /out/bin/ /usr/local/bin/
COPY --from=pg /out/lib/ /usr/local/lib/
RUN ldconfig && pg_dump --version

WORKDIR /app
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt
COPY alembic.ini .
COPY migrations migrations
COPY app app

ENV PYTHONUNBUFFERED=1
EXPOSE 8000
CMD ["sh", "-c", "alembic upgrade head && exec uvicorn app.main:app --host 0.0.0.0 --port 8000 --no-proxy-headers"]
