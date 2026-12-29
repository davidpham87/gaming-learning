"""Tier 5 E2E adversarial tests: network/asset failures & a11y/keyboard."""

from __future__ import annotations

from playwright.sync_api import Browser, Page, Route

from expected_data import (
    ALL_PIECE_IDS,
    SELECTORS,
    SHARED_VW_PIECE_ID,
    sel_action,
    sel_board_slot,
    sel_svg_piece,
    sel_tray_piece,
)
from helpers import (
    assert_no_runtime_errors,
    attach_error_collector,
    create_clean_context,
    install_audio_spy,
    is_pressed,
    open_puzzle_from_home,
    place_piece_accessible,
    place_pieces_batch,
    read_audio_spy,
    read_progress,
    switch_mode,
    switch_renderer,
    unplaced_rotations,
    wait_frames,
)

FALLBACK_SEL = '[data-webgl-fallback="true"]'
ALERT_SEL = '.puzzle-status-box[role="alert"]'
MANIFEST_GLOB = "**/alphabet-puzzle.edn*"

STALE_RACE_FETCH_JS = """
(() => {
  const origFetch = window.fetch.bind(window);
  let manifestCalls = 0;
  window.__rejectStale = null;
  window.fetch = function (input, init) {
    const url = typeof input === "string" ? input : (input && input.url) || "";
    if (!url.includes("alphabet-puzzle.edn")) {
      return origFetch(input, init);
    }
    manifestCalls += 1;
    if (manifestCalls === 1) {
      return Promise.resolve(new Response("err", { status: 500 }));
    }
    if (manifestCalls === 2) {
      return new Promise((_, reject) => {
        window.__rejectStale = () => reject(new Error("stale-timeout"));
      });
    }
    return origFetch(input, init);
  };
})();
"""


def _open_expecting_alert(page: Page, base_url: str) -> None:
    """Navigate from Home to Puzzle and wait for the error alert box."""
    page.goto(f"{base_url}/", wait_until="domcontentloaded")
    page.locator(SELECTORS["open_puzzle"]).click()
    page.locator(ALERT_SEL).wait_for(state="visible", timeout=10000)


def _wait_progress(page: Page) -> None:
    """Wait for the puzzle progress bar to become visible."""
    page.locator(SELECTORS["progress"]).wait_for(
        state="visible", timeout=10000
    )


def _fresh_page(
    browser: Browser, init_script: str | None = None
) -> tuple[object, Page, dict]:
    """Create a fresh desktop context, page, and error collector."""
    ctx = create_clean_context(browser, viewport={"width": 1280, "height": 900})
    if init_script:
        ctx.add_init_script(init_script)
    install_audio_spy(ctx)
    page = ctx.new_page()
    errs = attach_error_collector(page)
    errs["allow_console_errors"] = True
    return ctx, page, errs


def _verify_http_404_back_reopen(browser: Browser, base_url: str) -> None:
    """Verify HTTP 404 -> Back -> unblock -> Re-open auto-recovers."""
    ctx, page, errs = _fresh_page(browser)
    try:
        page.route(
            MANIFEST_GLOB, lambda r: r.fulfill(status=404, body="not found")
        )
        _open_expecting_alert(page, base_url)
        page.locator(sel_action("back")).click()
        page.locator(SELECTORS["open_puzzle"]).wait_for(
            state="visible", timeout=10000
        )
        page.unroute(MANIFEST_GLOB)
        page.locator(SELECTORS["open_puzzle"]).click()
        _wait_progress(page)
        assert read_progress(page)["placed_pieces"] == 0
    finally:
        ctx.close()
    assert_no_runtime_errors(errs)


def _verify_stale_double_retry_race(browser: Browser, base_url: str) -> None:
    """Verify stale fetch rejection cannot clobber a newer ready load."""
    ctx, page, errs = _fresh_page(browser, init_script=STALE_RACE_FETCH_JS)
    try:
        _open_expecting_alert(page, base_url)
        page.evaluate(
            "() => { const b = document.querySelector("
            "'.puzzle-status-box[role=\"alert\"] button');"
            " b.click(); b.click(); }"
        )
        _wait_progress(page)
        page.evaluate("() => window.__rejectStale && window.__rejectStale()")
        wait_frames(page, 4)
        assert page.locator(SELECTORS["progress"]).is_visible()
        assert page.locator(ALERT_SEL).count() == 0
    finally:
        ctx.close()
    assert_no_runtime_errors(errs)


# --- Domain 1: Network & Asset Failure / Recovery (4 tests) ---


def test_t5_manifest_http_500_404_error_retry_and_reopen_recovery(
    browser: Browser, home_page: Page, base_url: str, page_errors: dict
) -> None:
    """Verify HTTP 500 retry, HTTP 404 Back->Re-open, and stale-fetch race."""
    page_errors["allow_console_errors"] = True
    home_page.route(
        MANIFEST_GLOB, lambda r: r.fulfill(status=500, body="server error")
    )
    _open_expecting_alert(home_page, base_url)
    alert_text = home_page.locator(ALERT_SEL).inner_text()
    assert "Impossible de charger" in alert_text
    assert "Réessayer" in alert_text
    home_page.unroute(MANIFEST_GLOB)
    home_page.locator(ALERT_SEL).locator("button").click()
    _wait_progress(home_page)
    assert read_progress(home_page)["placed_pieces"] == 0
    place_piece_accessible(home_page, "p-0-0")
    assert read_progress(home_page)["placed_pieces"] == 1
    _verify_http_404_back_reopen(browser, base_url)
    _verify_stale_double_retry_race(browser, base_url)


def _make_sequence_route(payloads: list[str]):
    """Build a Playwright route handler serving payloads sequentially."""
    idx = {"n": 0}

    def _serve(route: Route) -> None:
        body = payloads[min(idx["n"], len(payloads) - 1)]
        idx["n"] += 1
        route.fulfill(status=200, content_type="text/plain", body=body)

    return _serve


def test_t5_manifest_corrupt_truncated_empty_invalid_schema_recovery(
    home_page: Page, base_url: str, page_errors: dict
) -> None:
    """Verify corrupt, empty, truncated, and schema-invalid EDN recover."""
    page_errors["allow_console_errors"] = True
    payloads = [
        "{:puzzle/version 1",
        "",
        "{:puzzle/version 99}",
        "<<<not edn>>>",
    ]
    home_page.route(MANIFEST_GLOB, _make_sequence_route(payloads))
    _open_expecting_alert(home_page, base_url)
    for _ in range(len(payloads) - 1):
        home_page.locator(ALERT_SEL).locator("button").click()
        home_page.locator(ALERT_SEL).wait_for(state="visible", timeout=10000)
    home_page.unroute(MANIFEST_GLOB)
    home_page.locator(ALERT_SEL).locator("button").click()
    _wait_progress(home_page)
    assert home_page.locator(SELECTORS["tray_pieces"]).count() == 25


def test_t5_board_webp_404_degrades_gracefully_without_crash(
    home_page: Page, base_url: str, page_errors: dict
) -> None:
    """Verify board WebP 404 leaves app interactive across WebGL and SVG."""
    page_errors["allow_console_errors"] = True
    home_page.route(
        "**/alphabet-board.webp*",
        lambda r: r.fulfill(status=404, body="missing webp"),
    )
    open_puzzle_from_home(home_page, base_url)
    wait_frames(home_page, 4)
    canvas = home_page.locator(SELECTORS["webgl_canvas"])
    assert canvas.get_attribute("data-webgl-ready") == "false"
    place_piece_accessible(home_page, "p-0-0")
    assert read_progress(home_page)["placed_pieces"] == 1
    switch_renderer(home_page, "svg")
    place_piece_accessible(home_page, "p-0-1")
    assert read_progress(home_page)["placed_pieces"] == 2


def test_t5_missing_audio_mp3_404_places_single_and_vw_without_crash(
    home_page: Page, base_url: str, page_errors: dict
) -> None:
    """Verify missing MP3 files degrade gracefully for single & V/W pieces."""
    page_errors["allow_console_errors"] = True
    home_page.route(
        "**/*.mp3*",
        lambda r: r.fulfill(status=404, body="missing mp3"),
    )
    open_puzzle_from_home(home_page, base_url)
    place_piece_accessible(home_page, "p-0-0")
    place_piece_accessible(home_page, SHARED_VW_PIECE_ID)
    prog = read_progress(home_page)
    assert prog["placed_pieces"] == 2
    assert prog["placed_letters"] == 3


# --- Domain 3: Accessibility, Keyboard & Post-Victory (3 tests) ---


def _assert_challenge_r_cycle(page: Page) -> None:
    """Verify r, R, Alt+r (ignored), r, r complete a mod-4 rotation cycle."""
    switch_mode(page, "challenge")
    page.locator(sel_tray_piece("p-0-0")).click()
    r0 = unplaced_rotations(page)["p-0-0"]
    page.keyboard.press("r")
    wait_frames(page, 1)
    assert unplaced_rotations(page)["p-0-0"] == (r0 + 1) % 4
    page.keyboard.press("R")
    wait_frames(page, 1)
    assert unplaced_rotations(page)["p-0-0"] == (r0 + 2) % 4
    page.keyboard.press("Alt+r")
    wait_frames(page, 1)
    assert unplaced_rotations(page)["p-0-0"] == (r0 + 2) % 4
    page.keyboard.press("r")
    page.keyboard.press("r")
    wait_frames(page, 1)
    assert unplaced_rotations(page)["p-0-0"] == r0


def _assert_escape_and_discovery_r_noop(page: Page) -> None:
    """Verify Escape clears selection and r/R is a no-op in discovery."""
    page.locator(sel_tray_piece("p-0-0")).click()
    wait_frames(page, 1)
    assert is_pressed(page, sel_tray_piece("p-0-0"))
    page.keyboard.press("Escape")
    wait_frames(page, 1)
    assert not is_pressed(page, sel_tray_piece("p-0-0"))
    page.locator(sel_board_slot("p-0-0")).click()
    assert read_progress(page)["placed_pieces"] == 0
    page.locator(sel_tray_piece("p-0-0")).click()
    wait_frames(page, 1)
    page.keyboard.press("r")
    page.keyboard.press("R")
    wait_frames(page, 1)
    assert unplaced_rotations(page)["p-0-0"] == 0


def test_t5_keyboard_escape_challenge_r_modifiers_and_enter_space_place(
    puzzle_page: Page,
) -> None:
    """Verify Escape deselect, r/R/Alt+r guards, and Enter/Space placement."""
    _assert_escape_and_discovery_r_noop(puzzle_page)
    _assert_challenge_r_cycle(puzzle_page)
    switch_mode(puzzle_page, "discovery")
    puzzle_page.locator(sel_tray_piece("p-0-0")).focus()
    puzzle_page.keyboard.press("Enter")
    puzzle_page.locator(sel_board_slot("p-0-0")).focus()
    puzzle_page.keyboard.press("Space")
    wait_frames(puzzle_page, 2)
    assert read_progress(puzzle_page)["placed_pieces"] == 1


def _assert_vw_pills_and_hint_spam(page: Page) -> None:
    """Verify V/W 2-pill strip, aria-live, and 10 distinct hint clicks."""
    prog = page.locator(SELECTORS["progress"])
    assert prog.get_attribute("aria-live") == "polite"
    page.locator(sel_tray_piece(SHARED_VW_PIECE_ID)).click()
    wait_frames(page, 1)
    pills = page.locator(".puzzle-letter-pill")
    assert pills.count() == 2
    before = read_audio_spy(page)["total"]
    pills.nth(0).click()
    pills.nth(1).click()
    wait_frames(page, 2)
    assert read_audio_spy(page)["total"] - before >= 2
    hinted: set[str] = set()
    for _ in range(10):
        page.locator(sel_action("hint")).click()
        wait_frames(page, 1)
        pressed = page.locator('[data-tray-piece][aria-pressed="true"]')
        hinted.add(pressed.first.get_attribute("data-tray-piece") or "")
    assert len(hinted) == 10


def test_t5_letter_detail_pills_aria_live_and_spam_clicks(
    puzzle_page: Page,
) -> None:
    """Verify V/W pills, aria-live, hint/shuffle/camera spam, & dblclick."""
    _assert_vw_pills_and_hint_spam(puzzle_page)
    for _ in range(4):
        puzzle_page.locator(sel_action("shuffle")).click()
    for _ in range(5):
        puzzle_page.locator(sel_action("toggle-camera")).click()
    wait_frames(puzzle_page, 2)
    assert read_progress(puzzle_page)["placed_pieces"] == 0
    puzzle_page.locator(sel_tray_piece("p-0-0")).click()
    wait_frames(puzzle_page, 1)
    osc_before = read_audio_spy(puzzle_page)["oscStart"]
    puzzle_page.locator(sel_board_slot("p-0-0")).dblclick()
    wait_frames(puzzle_page, 2)
    assert read_progress(puzzle_page)["placed_pieces"] == 1
    assert read_audio_spy(puzzle_page)["oscStart"] - osc_before == 2


def _exercise_post_victory_controls(page: Page) -> None:
    """Exercise challenge, rotate, hint, split-tree, and svg after winning."""
    switch_mode(page, "challenge")
    page.locator(sel_action("rotate")).click()
    page.locator(sel_action("hint")).click()
    page.locator(sel_action("toggle-split-tree")).click()
    switch_renderer(page, "svg")
    prog = read_progress(page)
    assert prog["status"] == "won"
    assert prog["placed_pieces"] == 25 and prog["placed_letters"] == 26
    assert page.locator(sel_svg_piece("p-0-0")).is_visible()


def test_t5_post_victory_control_interactions_and_rejouer_banner_reset(
    puzzle_page: Page,
) -> None:
    """Verify post-victory controls stay won and Rejouer resets cleanly."""
    place_pieces_batch(puzzle_page, ALL_PIECE_IDS)
    victory = puzzle_page.locator(SELECTORS["victory"])
    victory.wait_for(state="visible", timeout=10000)
    _exercise_post_victory_controls(puzzle_page)
    assert victory.is_visible()
    victory.locator("button").click()
    wait_frames(puzzle_page, 2)
    assert victory.count() == 0
    reset_prog = read_progress(puzzle_page)
    assert reset_prog["status"] == "playing"
    assert reset_prog["placed_pieces"] == 0
    assert reset_prog["placed_letters"] == 0
