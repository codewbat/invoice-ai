"""Magic-byte sniffing (backend-design §7.5). The declared Content-Type is ignored."""

ALLOWED_MIME = ("image/png", "image/jpeg", "image/webp", "application/pdf")


def sniff_mime(data: bytes) -> str | None:
    if data.startswith(b"\x89PNG\r\n\x1a\n"):
        return "image/png"
    if data.startswith(b"\xff\xd8\xff"):
        return "image/jpeg"
    if len(data) >= 12 and data[:4] == b"RIFF" and data[8:12] == b"WEBP":
        return "image/webp"
    if data[:1024].lstrip().startswith(b"%PDF-") or b"%PDF-" in data[:1024]:
        return "application/pdf"
    return None
