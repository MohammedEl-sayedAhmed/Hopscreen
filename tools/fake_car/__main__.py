"""Entry point: `python3 tools/fake_car <scenario>` or, from tools/, `python3 -m fake_car <scenario>`."""
import sys
from pathlib import Path

if not __package__:
    # Run as a folder: put tools/ on the path, so the package imports work.
    sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from fake_car.cli import main  # noqa: E402

if __name__ == "__main__":
    sys.exit(main())
