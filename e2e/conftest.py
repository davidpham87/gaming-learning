"""Pytest fixtures for the Alphabet Jigsaw Puzzle opaque-box E2E suite."""

from __future__ import annotations

import os
from pathlib import Path
import sys

E2E_DIR = Path(__file__).resolve().parent
if str(E2E_DIR) not in sys.path:
    sys.path.insert(0, str(E2E_DIR))

from playwright.sync_api import Browser, Page, sync_playwright
import pytest

from expected_data import DOCS_DIR, MANIFEST_PATH
from helpers import (
    CHROMIUM_ARGS,
    assert_no_runtime_errors,
    create_clean_context,
    install_audio_spy,
    open_puzzle_from_home,
)
from manifest_utils import load_edn_manifest
from serve_docs import DocsServer


def _wire_page_errors(page: Page, collector: dict) -> None:
    """Attach console.error and pageerror listeners to collector dict."""
    page.on(
        "console",
        lambda msg: collector["console"].append(msg.text)
        if msg.type == "error"
        else None,
    )
    page.on(
        "pageerror",
        lambda err: collector["pageerror"].append(str(err)),
    )


@pytest.fixture(scope="session")
def docs_server():
    """Serve docs/ over local HTTP without Jekyll for the test session."""
    with DocsServer(DOCS_DIR) as srv:
        yield srv


@pytest.fixture(scope="session")
def base_url(docs_server: DocsServer) -> str:
    """Base URL of the local docs/ HTTP server."""
    return docs_server.base_url


@pytest.fixture(scope="session")
def browser():
    """Session-scoped headless Chromium with SwiftShader WebGL2 enabled."""
    with sync_playwright() as pw:
        br = pw.chromium.launch(headless=True, args=CHROMIUM_ARGS)
        yield br
        br.close()


@pytest.fixture(scope="session")
def manifest() -> dict:
    """Parsed EDN manifest from docs/assets/puzzles/alphabet-puzzle.edn."""
    return load_edn_manifest(MANIFEST_PATH)


@pytest.fixture
def page_errors() -> dict:
    """Per-test console/pageerror collector checked automatically on exit."""
    return {
        "console": [],
        "pageerror": [],
        "allow_console_errors": False,
    }


@pytest.fixture
def home_page(browser: Browser, page_errors: dict):
    """Fresh desktop page with audio spy and zero-error teardown check."""
    ctx = create_clean_context(browser, viewport={"width": 1280, "height": 900})
    install_audio_spy(ctx)
    page = ctx.new_page()
    _wire_page_errors(page, page_errors)
    try:
        yield page
    finally:
        ctx.close()
    assert_no_runtime_errors(page_errors)


@pytest.fixture
def puzzle_page(home_page: Page, base_url: str) -> Page:
    """Desktop page navigated from Home into the active Alphabet Puzzle."""
    open_puzzle_from_home(home_page, base_url)
    return home_page


@pytest.fixture
def mobile_page(browser: Browser, page_errors: dict):
    """Fresh touch mobile page (375x812) with audio spy and error check."""
    ctx = create_clean_context(
        browser,
        viewport={"width": 375, "height": 812},
        has_touch=True,
    )
    install_audio_spy(ctx)
    page = ctx.new_page()
    _wire_page_errors(page, page_errors)
    try:
        yield page
    finally:
        ctx.close()
    assert_no_runtime_errors(page_errors)


@pytest.fixture
def artifact_dir(tmp_path: Path) -> Path:
    """Directory for saving visual audit PNG proof artifacts."""
    env_dir = os.environ.get("E2E_ARTIFACT_DIR")
    if env_dir:
        out = Path(env_dir).resolve()
        out.mkdir(parents=True, exist_ok=True)
        return out
    return tmp_path
