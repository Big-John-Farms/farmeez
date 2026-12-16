"""Runtime configuration. Everything site-specific comes from environment
variables (see .env.example) or from the settings table in the database."""

from functools import lru_cache

from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    model_config = SettingsConfigDict(env_file=".env", extra="ignore")

    database_url: str = "postgresql+asyncpg://farmeez:farmeez@localhost:5432/farmeez"
    secret_key: str = "change-me"
    token_days: int = 30

    mqtt_host: str = "mqtt"
    mqtt_port: int = 1883
    mqtt_user: str = "farmeez-api"
    mqtt_password: str = ""
    mqtt_topic_root: str = "farm"
    mqtt_enabled: bool = True
    ha_discovery: bool = True

    ingest_key: str = ""  # shared key for HTTP sensor ingest (X-Ingest-Key header)

    data_dir: str = "/data"  # photos live here
    backup_dir: str = "/backups"  # mount point for backups (local disk or network share)

    timezone: str = "Asia/Bangkok"
    scheduler_enabled: bool = True
    version: str = "0.1.0-beta"


@lru_cache
def get_settings() -> Settings:
    return Settings()
