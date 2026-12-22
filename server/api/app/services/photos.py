"""Photo storage: originals are re-encoded (max 2048 px) with a 400 px thumbnail.
Files live under DATA_DIR/photos/YYYY/MM/."""

import io
import uuid
from datetime import UTC, datetime
from pathlib import Path

from PIL import Image, ImageOps

from ..config import get_settings

MAX_SIDE = 2048
THUMB_SIDE = 400
MAX_BYTES = 25 * 1024 * 1024


class PhotoError(ValueError):
    pass


def save_photo(raw: bytes, photo_id: uuid.UUID | None = None) -> dict:
    if len(raw) > MAX_BYTES:
        raise PhotoError("photo too large")
    try:
        img = Image.open(io.BytesIO(raw))
        img = ImageOps.exif_transpose(img)
    except Exception as exc:  # noqa: BLE001 - any decode failure is a bad upload
        raise PhotoError("not an image") from exc
    img = img.convert("RGB")
    img.thumbnail((MAX_SIDE, MAX_SIDE))
    photo_id = photo_id or uuid.uuid4()
    now = datetime.now(UTC)
    rel_dir = Path("photos") / f"{now:%Y}" / f"{now:%m}"
    base = Path(get_settings().data_dir)
    (base / rel_dir).mkdir(parents=True, exist_ok=True)
    rel = rel_dir / f"{photo_id}.jpg"
    rel_thumb = rel_dir / f"{photo_id}_t.jpg"
    img.save(base / rel, "JPEG", quality=85, optimize=True)
    thumb = img.copy()
    thumb.thumbnail((THUMB_SIDE, THUMB_SIDE))
    thumb.save(base / rel_thumb, "JPEG", quality=80)
    return {
        "id": photo_id,
        "path": str(rel),
        "thumb_path": str(rel_thumb),
        "width": img.width,
        "height": img.height,
    }


def photo_file(rel: str) -> Path:
    base = Path(get_settings().data_dir).resolve()
    path = (base / rel).resolve()
    if base not in path.parents:
        raise PhotoError("bad path")
    return path
