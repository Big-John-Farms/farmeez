"""Runtime configuration. Everything site-specific comes from environment
variables (see .env.example) or from the settings table in the database."""

from functools import lru_cache

from pydantic import AliasChoices, Field
from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    model_config = SettingsConfigDict(env_file=".env", extra="ignore")

    database_url: str = "postgresql+asyncpg://farmeez:farmeez@localhost:5432/farmeez"
    secret_key: str = "change-me"
    token_days: int = 30
    device_token_days: int = 365
    caddy_root_ca: str = "/caddy/caddy/pki/authorities/local/root.crt"
    farmeez_hosts: str = "localhost"
    # Reverse proxies whose X-Forwarded-For is trusted (comma-separated IPs/CIDRs).
    # Empty by default: trust nothing, so the direct TCP peer is used (H47 P3-4).
    trusted_proxies: str = Field(
        default="",
        validation_alias=AliasChoices("TRUSTED_PROXIES", "FARMEEZ_TRUSTED_PROXIES"),
    )

    mqtt_host: str = "mqtt"
    mqtt_port: int = 1883
    mqtt_user: str = "farmeez-api"
    mqtt_client_id: str = "farmeez-api"  # must be unique per Hub sharing one broker
    mqtt_password: str = ""
    mqtt_topic_root: str = "farm"
    # Shared volume with the Mosquitto container for per-sensor password/ACL fragments (H41).
    mqtt_auth_dir: str = "/mqtt-auth"
    mqtt_enabled: bool = True
    ha_discovery: bool = True

    ingest_key: str = ""  # shared key for HTTP sensor ingest (X-Ingest-Key header)

    data_dir: str = "/data"  # photos live here
    backup_dir: str = "/backups"  # mount point for backups (local disk or network share)

    # HC1 test mode: open the console as owner with no sign-in on the test Hubs.
    test_no_login: bool = Field(
        default=False, validation_alias=AliasChoices("FARMEEZ_TEST_NO_LOGIN", "TEST_NO_LOGIN")
    )
    # Explicit opt-in for a throwaway run with the public default SECRET_KEY (H47 P3-5).
    allow_insecure_secret: bool = Field(
        default=False, validation_alias=AliasChoices("FARMEEZ_ALLOW_INSECURE_SECRET", "ALLOW_INSECURE_SECRET")
    )

    timezone: str = "Asia/Bangkok"
    scheduler_enabled: bool = True
    version: str = "0.1.0-beta"


@lru_cache
def get_settings() -> Settings:
    return Settings()


def check_secret_key(s: Settings) -> None:
    """Refuse to start with the public default SECRET_KEY (H47 P3-5).

    A throwaway test run can opt in with FARMEEZ_ALLOW_INSECURE_SECRET=1; the
    caller logs a loud warning in that case.
    """
    if s.secret_key.strip() in ("", "change-me") and not s.allow_insecure_secret:
        raise RuntimeError(
            "SECRET_KEY is missing or still the public default 'change-me'; "
            "set a private SECRET_KEY, or FARMEEZ_ALLOW_INSECURE_SECRET=1 for a throwaway test run"
        )
