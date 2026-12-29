"""CLI runner for the 5-tier Alphabet Jigsaw Puzzle E2E test suite."""

from __future__ import annotations

import argparse
import importlib.util
import os
from pathlib import Path
import subprocess
import sys

E2E_DIR = Path(__file__).resolve().parent

TIER_FILES: dict[str, tuple[str, ...]] = {
    "1": ("test_tier1_features.py", "test_tier1_levels.py"),
    "2": ("test_tier2_boundaries.py", "test_tier2_levels.py"),
    "3": ("test_tier3_combinations.py",),
    "4": ("test_tier4_scenarios.py",),
    "5": ("test_tier5_adversarial.py", "test_tier5_lifecycle.py"),
}
TIER_FILES["all"] = (
    *TIER_FILES["1"],
    *TIER_FILES["2"],
    *TIER_FILES["3"],
    *TIER_FILES["4"],
    *TIER_FILES["5"],
)


def discover_pipx_pytest_site_packages() -> list[str]:
    """Locate pure-Python pipx pytest site-packages directories if installed."""
    roots: list[Path] = []
    pipx_home = os.environ.get("PIPX_HOME")
    if pipx_home:
        roots.append(Path(pipx_home) / "venvs" / "pytest")
    roots.append(Path("/opt/pipx/venvs/pytest"))
    roots.append(Path.home() / ".local" / "pipx" / "venvs" / "pytest")
    found: list[str] = []
    for venv_root in roots:
        for sp in sorted(venv_root.glob("lib/python*/site-packages")):
            sp_str = str(sp)
            if sp.is_dir() and sp_str not in found:
                found.append(sp_str)
    return found


def build_pytest_env(artifact_dir: Path | None = None) -> dict[str, str]:
    """Build subprocess environment with pipx pytest and artifact dir wired."""
    env = dict(os.environ)
    extra_paths = [str(E2E_DIR)]
    if importlib.util.find_spec("pytest") is None:
        extra_paths.extend(discover_pipx_pytest_site_packages())
    existing = env.get("PYTHONPATH", "")
    parts = [p for p in extra_paths if p]
    if existing:
        parts.append(existing)
    env["PYTHONPATH"] = os.pathsep.join(parts)
    if artifact_dir is not None:
        resolved = artifact_dir.resolve()
        resolved.mkdir(parents=True, exist_ok=True)
        env["E2E_ARTIFACT_DIR"] = str(resolved)
    return env


def resolve_tier_targets(tier: str) -> list[str]:
    """Resolve tier key ('1'|'2'|'3'|'4'|'5'|'all') to test file paths."""
    return [str(E2E_DIR / name) for name in TIER_FILES[tier]]


def parse_args(
    argv: list[str] | None = None,
) -> tuple[argparse.Namespace, list[str]]:
    """Parse CLI runner options and pass-through pytest flags."""
    parser = argparse.ArgumentParser(
        description="Run Alphabet Jigsaw Puzzle 5-tier E2E suite."
    )
    parser.add_argument(
        "--tier", choices=("1", "2", "3", "4", "5", "all"), default="all"
    )
    parser.add_argument("--collect-only", action="store_true")
    parser.add_argument("--artifact-dir", type=Path, default=None)
    return parser.parse_known_args(argv)


def main(argv: list[str] | None = None) -> int:
    """Execute selected E2E tiers with pytest and return exact exit code."""
    args, passthrough = parse_args(argv)
    targets = resolve_tier_targets(args.tier)
    cmd = [sys.executable, "-m", "pytest", *targets]
    if args.collect_only:
        cmd.append("--collect-only")
    cmd.extend(passthrough)
    env = build_pytest_env(args.artifact_dir)
    print(f"[run_e2e] tier={args.tier} cmd={' '.join(cmd)}", flush=True)
    proc = subprocess.run(cmd, env=env, check=False)
    status = "PASS" if proc.returncode == 0 else f"FAIL ({proc.returncode})"
    print(f"[run_e2e] tier={args.tier} result={status}", flush=True)
    return proc.returncode


if __name__ == "__main__":
    raise SystemExit(main())
