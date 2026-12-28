from pathlib import Path

import pytest

from scripts.local_ai import save_facility


def test_switch_facility(tmp_path: Path) -> None:
    path = tmp_path / ".env"
    original = b"CAMERA_RELAY_FACILITY_ID=10 # test\r\nCAMERA_RELAY_CAMERA_ID=1\r\nOTHER=demo"
    path.write_bytes(original)
    save_facility(path, "3585")
    save_facility(path, "1521")
    assert path.read_bytes() == original.replace(b"=10", b"=1521")


def test_current_key_has_priority(tmp_path: Path) -> None:
    path = tmp_path / ".env"
    path.write_text("CAMERA_RELAY_FACILITY_ID=10\nCAMERA_FACILITY_ID=20\n")
    save_facility(path, "1521")
    assert path.read_text() == "CAMERA_RELAY_FACILITY_ID=10\nCAMERA_FACILITY_ID=1521\n"


@pytest.mark.parametrize("value", ["123", "", "-1", "0", "1\nOTHER=2", "9223372036854775808"])
def test_invalid_id_preserves_file(tmp_path: Path, value: str) -> None:
    path = tmp_path / ".env"
    path.write_bytes(b"OTHER=demo")
    with pytest.raises(ValueError):
        save_facility(path, value)
    assert path.read_bytes() == b"OTHER=demo"
