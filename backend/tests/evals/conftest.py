"""Put <repo>/evals on sys.path so eval tests can `import metrics`, `import generate`,
`import run_evals` as top-level modules (backend-design §10)."""

import sys
from pathlib import Path

REPO_DIR = Path(__file__).resolve().parents[3]
EVALS_DIR = REPO_DIR / "evals"
if str(EVALS_DIR) not in sys.path:
    sys.path.insert(0, str(EVALS_DIR))
