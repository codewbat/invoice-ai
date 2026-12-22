"""Provider factory (backend-design §5.9)."""

from app.core.config import Settings
from app.llm.base import LLMProvider


def make_provider(settings: Settings) -> LLMProvider:
    if settings.resolved_provider == "gemini":
        if settings.gemini_api_key is None:
            raise ValueError("LLM_PROVIDER=gemini requires GEMINI_API_KEY")
        from app.llm.gemini import GeminiProvider  # imported lazily: demo mode needs no SDK client

        return GeminiProvider(
            settings.gemini_api_key.get_secret_value(),
            settings.gemini_model,
            settings.llm_timeout_s,
            settings.gemini_thinking_level,
        )
    from app.llm.fake import FakeProvider

    return FakeProvider(settings.evals_dir / "data", settings.fake_latency_ms)
