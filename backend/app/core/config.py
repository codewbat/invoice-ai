"""Application settings (backend-design §4.1). Frozen interface."""

from functools import lru_cache
from pathlib import Path
from typing import Literal

from pydantic import Field, SecretStr, field_validator
from pydantic_settings import BaseSettings, SettingsConfigDict

BACKEND_DIR = Path(__file__).resolve().parents[2]  # .../invoice-ai/backend
REPO_DIR = BACKEND_DIR.parent  # .../invoice-ai
API_VERSION = "1.1.0"  # == contract info.version


class Settings(BaseSettings):
    model_config = SettingsConfigDict(
        env_file=BACKEND_DIR / ".env", env_file_encoding="utf-8", extra="ignore"
    )

    llm_provider: Literal["auto", "fake", "gemini"] = "auto"
    gemini_api_key: SecretStr | None = None
    gemini_model: str = "gemini-3.5-flash-lite"
    llm_max_attempts: int = Field(3, ge=1, le=5)
    llm_backoff_base_s: float = 1.0  # sleep base * 2**(attempt-1) before retry
    llm_timeout_s: float = 25.0  # per call; worst case 3x25 + 1 + 2 ~ 78 s
    gemini_thinking_level: str = "low"  # "" = send no thinking config (see §5.8)
    fake_latency_ms: int = 50

    db_url: str = "sqlite:///data/invoiceai.db"  # relative sqlite path -> BACKEND_DIR
    upload_dir: Path = Path("data/uploads")
    evals_dir: Path = REPO_DIR / "evals"
    cors_origins: str = "http://localhost:8080,http://127.0.0.1:8080"
    max_upload_mb: int = 10
    confidence_threshold: float = 0.7
    pdf_render_scale: float = 2.0
    max_image_side: int = 2048

    @field_validator("upload_dir", "evals_dir")
    @classmethod
    def _abs(cls, v: Path) -> Path:
        return v if v.is_absolute() else (BACKEND_DIR / v).resolve()

    @property
    def max_upload_bytes(self) -> int:
        return self.max_upload_mb * 1024 * 1024

    @property
    def cors_origin_list(self) -> list[str]:
        return [o.strip() for o in self.cors_origins.split(",") if o.strip()]

    @property
    def resolved_provider(self) -> Literal["fake", "gemini"]:
        if self.llm_provider == "auto":
            return "gemini" if self.gemini_api_key else "fake"
        return self.llm_provider

    @property
    def sqlalchemy_url(self) -> str:
        # make "sqlite:///relative.db" relative to BACKEND_DIR; leave absolute/":memory:" alone
        prefix = "sqlite:///"
        if self.db_url.startswith(prefix):
            p = self.db_url[len(prefix):]
            if p and p != ":memory:" and not Path(p).is_absolute():
                return prefix + (BACKEND_DIR / p).resolve().as_posix()
        return self.db_url


@lru_cache
def get_settings() -> Settings:
    return Settings()
