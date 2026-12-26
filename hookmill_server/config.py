import os
from dataclasses import dataclass
from pathlib import Path


@dataclass
class Settings:
    data: Path = Path("/data")
    bind: str = "0.0.0.0"
    port: int = 8930
    registration: str = "closed"
    session_days: int = 30
    ai: bool = True
    ollama: str = "http://127.0.0.1:11434"
    model: str = "qwen2.5:7b"
    max_upload_mb: int = 300
    run_background: bool = True
    demo: bool = False
    notify_url: str = ""
    notify_key: str = ""

    @classmethod
    def from_env(cls):
        st = cls(notify_url=os.getenv("NOTIFY_URL", ""), notify_key=os.getenv("NOTIFY_KEY", ""))
        for name in (
            "data",
            "bind",
            "port",
            "registration",
            "session_days",
            "ai",
            "ollama",
            "model",
            "max_upload_mb",
        ):
            raw = os.getenv("HOOKMILL_" + name.upper())
            if raw is not None:
                old = getattr(st, name)
                setattr(
                    st,
                    name,
                    raw.lower() in ("true", "1", "on", "yes") if isinstance(old, bool) else type(old)(raw),
                )
        return st
