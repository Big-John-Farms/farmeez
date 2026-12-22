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

    mqtt_host: str = "mqtt"
    mqtt_port: int = 1883
    mqtt_user: str = "farmeez-api"
    mqtt_client_id: str = "farmeez-api"  # must be unique per Hub sharing one broker
    mqtt_password: str = ""
    mqtt_topic_root: str = "farm"
    mqtt_enabled: bool = True
    ha_discovery: bool = True

    ingest_key: str = ""  # shared key for HTTP sensor ingest (X-Ingest-Key header)

    data_dir: str = "/data"  # photos live here
    backup_dir: str = "/backups"  # mount point for backups (local disk or network share)

    # HC1 test mode: open the console as owner with no sign-in on the test Hubs.
    test_no_login: bool = Field(
        default=False, validation_alias=AliasChoices("FARMEEZ_TEST_NO_LOGIN", "TEST_NO_LOGIN")
    )

    timezone: str = "Asia/Bangkok"
    scheduler_enabled: bool = True
    version: str = "0.1.0-beta"


@lru_cache
def get_settings() -> Settings:
    return Settings()
