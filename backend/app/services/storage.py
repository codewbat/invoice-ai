"""File storage on local disk (backend-design §7.4)."""

import os
import re
from datetime import datetime
from pathlib import Path

EXT_BY_MIME = {
    "image/png": "png",
    "image/jpeg": "jpg",
    "image/webp": "webp",
    "application/pdf": "pdf",
}

_CONTROL = re.compile(r"[\x00-\x1f\x7f]")
_UNSAFE = re.compile(r"[^A-Za-z0-9._ -]")
_MULTI_US = re.compile(r"_+")


def sanitize_filename(name: str | None, ext: str) -> str:
    if name:
        base = re.split(r"[/\\]", name)[-1]
        base = _CONTROL.sub("", base)
        base = _UNSAFE.sub("_", base)
        base = _MULTI_US.sub("_", base)
        base = base.lstrip(". ")
        base = base[:200]
    else:
        base = ""
    return base or f"upload.{ext}"


class FileStore:
    def __init__(self, upload_dir: Path):
        self.root = Path(upload_dir).resolve()

    def save(self, id: str, mime: str, data: bytes, now: datetime) -> str:
        ext = EXT_BY_MIME[mime]
        rel = f"{now:%Y}/{now:%m}/{id}.{ext}"
        dest = self.root / rel
        dest.parent.mkdir(parents=True, exist_ok=True)
        tmp = dest.with_name(dest.name + ".tmp")
        tmp.write_bytes(data)
        os.replace(tmp, dest)
        return rel

    def path_for(self, rel: str) -> Path | None:
        """Absolute path for a stored file; None if it escapes UPLOAD_DIR."""
        try:
            p = (self.root / rel).resolve()
        except (OSError, ValueError):
            return None
        if p != self.root and self.root in p.parents:
            return p
        return None
