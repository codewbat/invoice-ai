import io
import sys
from datetime import date
from pathlib import Path

import pytest
from PIL import Image

from app.core.config import Settings

sys.path.insert(0, str(Path(__file__).parent))  # make `providers` importable


@pytest.fixture
def b2_settings(tmp_path) -> Settings:
    return Settings(
        _env_file=None,
        llm_provider="fake",
        evals_dir=tmp_path / "evals",
        fake_latency_ms=0,
        llm_backoff_base_s=0,
        llm_max_attempts=3,
    )


@pytest.fixture
def today() -> date:
    return date(2026, 12, 22)


@pytest.fixture
def png() -> bytes:
    buf = io.BytesIO()
    Image.new("RGB", (120, 80), "white").save(buf, "PNG")
    return buf.getvalue()
