"""Tier 5 E2E adversarial tests: mid-drag, WebGL context loss & lifecycle."""

from __future__ import annotations

from playwright.sync_api import Browser, Page

from expected_data import (
    SELECTORS,
    sel_action,
    sel_svg_piece,
    sel_svg_slot,
    sel_tray_piece,
)
from helpers import (
    assert_no_runtime_errors,
    attach_error_collector,
    capture_webgl_image,
    create_clean_context,
    install_audio_spy,
    is_pressed,
    locator_center,
    measure_horizontal_overflow,
    open_puzzle_from_home,
    place_piece_accessible,
    read_progress,
    switch_renderer,
    wait_frames,
)
from visual_utils import image_stats

FALLBACK_SEL = '[data-webgl-fallback="true"]'

NULL_WEBGL_INIT_JS = """
(() => {
  const orig = HTMLCanvasElement.prototype.getContext;
  HTMLCanvasElement.prototype.getContext = function (type, attrs) {
    if (type === "webgl" || type === "webgl2" ||
        type === "experimental-webgl") {
      return null;
    }
    return orig.call(this, type, attrs);
  };
})();
"""

DELAY_MANIFEST_JS = """
(() => {
  const origFetch = window.fetch.bind(window);
  window.fetch = function (input, init) {
    const url = typeof input === "string" ? input : (input && input.url) || "";
    if (!url.includes("alphabet-puzzle.edn")) {
      return origFetch(input, init);
    }
    return new Promise((res, rej) => {
      setTimeout(() => origFetch(input, init).then(res, rej), 300);
    });
  };
})();
"""


def _svg_state(page: Page, piece_id: str) -> str:
    """Return data-state attribute for SVG piece_id."""
    return (
        page.locator(sel_svg_piece(piece_id)).get_attribute("data-state") or ""
    )


def _start_svg_drag(page: Page, piece_id: str, over_slot: bool = False) -> None:
    """Press down on an SVG piece and optionally move it over its target."""
    src_x, src_y = locator_center(page.locator(sel_svg_piece(piece_id)))
    page.mouse.move(src_x, src_y)
    page.mouse.down()
    if over_slot:
        dst_x, dst_y = locator_center(page.locator(sel_svg_slot(piece_id)))
        page.mouse.move(dst_x, dst_y, steps=6)
    wait_frames(page, 2)
    assert _svg_state(page, piece_id) == "dragging"


def _dragging_svg_piece_id(page: Page) -> str | None:
    """Return piece_id of any currently dragging SVG piece, or None."""
    loc = page.locator('g[data-piece-id][data-state="dragging"]')
    if loc.count() == 0:
        return None
    return loc.first.get_attribute("data-piece-id")


def _probe_webgl_tray_points(page: Page) -> list[tuple[float, float]]:
    """Generate viewport sample coordinates over the WebGL 3D tray area."""
    box = page.locator(SELECTORS["webgl_canvas"]).bounding_box()
    assert box is not None
    pts: list[tuple[float, float]] = []
    for fy in (0.25, 0.4, 0.55, 0.7, 0.82):
        for fx in (0.68, 0.76, 0.84, 0.92):
            pts.append(
                (box["x"] + box["width"] * fx, box["y"] + box["height"] * fy)
            )
    return pts


def _pick_webgl_tray_piece(page: Page) -> str:
    """Raycast-pick an unplaced 3D tray piece in split mode (leaves down)."""
    for x, y in _probe_webgl_tray_points(page):
        page.mouse.move(x, y)
        page.mouse.down()
        wait_frames(page, 2)
        pid = _dragging_svg_piece_id(page)
        if pid is not None:
            return pid
        page.mouse.up()
    raise AssertionError("Failed to raycast-pick any 3D WebGL tray piece")


# --- Domain 2: Mid-Drag Interruptions, Context Loss & Lifecycle (9 tests) ---


def _interrupt_svg_drag(page: Page, js_event: str, over_slot: bool) -> None:
    """Start SVG drag, dispatch js_event, release, and assert tray return."""
    _start_svg_drag(page, "p-0-0", over_slot=over_slot)
    page.evaluate(js_event)
    page.mouse.up()
    wait_frames(page, 2)
    assert _svg_state(page, "p-0-0") == "tray"
    assert read_progress(page)["placed_pieces"] == 0


def test_t5_svg_mid_drag_pointercancel_and_blur_return_piece_to_tray(
    puzzle_page: Page,
) -> None:
    """Verify SVG pointercancel (even over slot) and window blur cancel."""
    switch_renderer(puzzle_page, "svg")
    _interrupt_svg_drag(
        puzzle_page,
        "() => window.dispatchEvent("
        "new PointerEvent('pointercancel', {pointerId: 1}))",
        over_slot=True,
    )
    _interrupt_svg_drag(
        puzzle_page,
        "() => window.dispatchEvent(new Event('blur'))",
        over_slot=False,
    )


def test_t5_svg_mid_drag_escape_cancels_drag_and_selection(
    puzzle_page: Page,
) -> None:
    """Verify Escape mid-drag cancels both drag and selection cleanly."""
    switch_renderer(puzzle_page, "svg")
    _start_svg_drag(puzzle_page, "p-0-0", over_slot=False)
    puzzle_page.keyboard.press("Escape")
    wait_frames(puzzle_page, 2)
    assert _svg_state(puzzle_page, "p-0-0") == "tray"
    assert not is_pressed(puzzle_page, sel_tray_piece("p-0-0"))
    dst_x, dst_y = locator_center(puzzle_page.locator(sel_svg_slot("p-0-0")))
    puzzle_page.mouse.move(dst_x, dst_y, steps=6)
    puzzle_page.mouse.up()
    wait_frames(puzzle_page, 2)
    assert read_progress(puzzle_page)["placed_pieces"] == 0


def _click_dom_mid_drag(page: Page, selector: str) -> None:
    """Click a DOM control via JS while pointer is held down, then release."""
    page.evaluate(
        "(sel) => document.querySelector(sel).click()",
        selector,
    )
    page.mouse.up()
    wait_frames(page, 2)


def test_t5_svg_mid_drag_renderer_switch_and_back_reopen_cancel_drag(
    puzzle_page: Page,
) -> None:
    """Verify renderer switch and Back->Re-open mid-drag never strand."""
    switch_renderer(puzzle_page, "svg")
    _start_svg_drag(puzzle_page, "p-0-0")
    _click_dom_mid_drag(puzzle_page, '[data-puzzle-renderer="webgl"]')
    switch_renderer(puzzle_page, "svg")
    assert _svg_state(puzzle_page, "p-0-0") == "tray"
    _start_svg_drag(puzzle_page, "p-0-0")
    _click_dom_mid_drag(puzzle_page, '[data-puzzle-action="back"]')
    puzzle_page.locator(SELECTORS["open_puzzle"]).click()
    puzzle_page.locator(SELECTORS["svg_root"]).wait_for(
        state="visible", timeout=10000
    )
    assert _svg_state(puzzle_page, "p-0-0") == "tray"


def _assert_webgl_capture_throw_release_outside(page: Page) -> None:
    """Verify release outside canvas cancels/drops when capture throws."""
    page.evaluate(
        "() => { const c = document.querySelector("
        "'canvas[data-puzzle-webgl=\"true\"]');"
        " c.__origCap = c.setPointerCapture;"
        " c.setPointerCapture = () => { throw new Error('NotFoundError'); }; }"
    )
    pid = _pick_webgl_tray_piece(page)
    page.mouse.move(5, 5)
    page.mouse.up()
    wait_frames(page, 2)
    assert _svg_state(page, pid) == "tray"
    page.evaluate(
        "() => { const c = document.querySelector("
        "'canvas[data-puzzle-webgl=\"true\"]');"
        " if (c && c.__origCap) c.setPointerCapture = c.__origCap; }"
    )


def _interrupt_webgl_drag(page: Page, mode: str) -> str:
    """Pick 3D piece, fire blur/lostpointercapture/contextlost, & check."""
    pid = _pick_webgl_tray_piece(page)
    if mode == "blur":
        page.evaluate("() => window.dispatchEvent(new Event('blur'))")
    else:
        page.locator(SELECTORS["webgl_canvas"]).dispatch_event(mode)
    page.mouse.up()
    wait_frames(page, 2)
    return pid


def test_t5_webgl_mid_drag_context_lost_blur_and_lostpointercapture(
    puzzle_page: Page,
) -> None:
    """Verify WebGL blur, lostpointercapture, outside-up & contextlost."""
    switch_renderer(puzzle_page, "split")
    pid1 = _interrupt_webgl_drag(puzzle_page, "blur")
    assert _svg_state(puzzle_page, pid1) == "tray"
    pid2 = _interrupt_webgl_drag(puzzle_page, "lostpointercapture")
    assert _svg_state(puzzle_page, pid2) == "tray"
    _assert_webgl_capture_throw_release_outside(puzzle_page)
    pid3 = _interrupt_webgl_drag(puzzle_page, "webglcontextlost")
    puzzle_page.locator(FALLBACK_SEL).wait_for(state="visible", timeout=10000)
    assert _svg_state(puzzle_page, pid3) == "tray"


def test_t5_webgl_right_click_does_not_pick_or_strand_piece(
    puzzle_page: Page,
) -> None:
    """Verify right-click across WebGL 3D tray area never picks a piece."""
    switch_renderer(puzzle_page, "split")
    for x, y in _probe_webgl_tray_points(puzzle_page):
        puzzle_page.mouse.move(x, y)
        puzzle_page.mouse.down(button="right")
        wait_frames(puzzle_page, 1)
        assert _dragging_svg_piece_id(puzzle_page) is None
        puzzle_page.mouse.up(button="right")


def _new_scripted_page(
    browser: Browser, init_js: str, allow_console: bool = False
) -> tuple[object, Page, dict]:
    """Create a fresh desktop context/page with an injected init script."""
    ctx = create_clean_context(browser, viewport={"width": 1280, "height": 900})
    ctx.add_init_script(init_js)
    install_audio_spy(ctx)
    page = ctx.new_page()
    errs = attach_error_collector(page)
    errs["allow_console_errors"] = allow_console
    return ctx, page, errs


def test_t5_webgl_context_creation_failure_auto_falls_back_to_svg(
    browser: Browser, base_url: str
) -> None:
    """Verify null WebGL getContext falls back to playable SVG cleanly."""
    ctx, page, errs = _new_scripted_page(
        browser, NULL_WEBGL_INIT_JS, allow_console=True
    )
    try:
        open_puzzle_from_home(page, base_url)
        page.locator(SELECTORS["svg_root"]).wait_for(
            state="visible", timeout=10000
        )
        page.locator(FALLBACK_SEL).wait_for(state="visible", timeout=10000)
        place_piece_accessible(page, "p-0-0")
        assert read_progress(page)["placed_pieces"] == 1
    finally:
        ctx.close()
    assert_no_runtime_errors(errs)


def test_t5_webgl_context_lost_recover_by_switching_back_to_webgl(
    puzzle_page: Page,
) -> None:
    """Verify webglcontextlost -> SVG -> switch back to WebGL recovers."""
    canvas = puzzle_page.locator(
        f'{SELECTORS["webgl_canvas"]}[data-webgl-ready="true"]'
    )
    canvas.wait_for(state="visible", timeout=15000)
    canvas.dispatch_event("webglcontextlost")
    puzzle_page.locator(FALLBACK_SEL).wait_for(state="visible", timeout=10000)
    place_piece_accessible(puzzle_page, "p-0-0")
    assert read_progress(puzzle_page)["placed_pieces"] == 1
    switch_renderer(puzzle_page, "webgl")
    assert puzzle_page.locator(FALLBACK_SEL).count() == 0
    img = capture_webgl_image(puzzle_page)
    assert image_stats(img)["non_blank_ratio"] > 0.5
    assert read_progress(puzzle_page)["placed_pieces"] == 1


def _cycle_home_puzzle_and_reload(page: Page, base_url: str) -> None:
    """Rapidly cycle Home<->Puzzle 3x during delayed fetch, place, & reload."""
    page.goto(f"{base_url}/", wait_until="domcontentloaded")
    for _ in range(3):
        page.locator(SELECTORS["open_puzzle"]).click()
        page.locator(sel_action("back")).click()
    page.locator(SELECTORS["open_puzzle"]).click()
    page.locator(SELECTORS["progress"]).wait_for(state="visible", timeout=15000)
    assert read_progress(page)["placed_pieces"] == 0
    place_piece_accessible(page, "p-0-0")
    assert read_progress(page)["placed_pieces"] == 1
    page.reload(wait_until="domcontentloaded")
    page.locator(SELECTORS["open_puzzle"]).click()
    page.locator(SELECTORS["progress"]).wait_for(state="visible", timeout=15000)
    assert read_progress(page)["placed_pieces"] == 0


def test_t5_rapid_home_puzzle_inflight_manifest_and_midgame_reload(
    browser: Browser, base_url: str
) -> None:
    """Verify rapid Home<->Puzzle during delayed fetch and mid-game reload."""
    ctx, page, errs = _new_scripted_page(browser, DELAY_MANIFEST_JS)
    try:
        _cycle_home_puzzle_and_reload(page, base_url)
    finally:
        ctx.close()
    assert_no_runtime_errors(errs)


def test_t5_dynamic_viewport_resize_desktop_portrait_landscape_all_renderers(
    puzzle_page: Page,
) -> None:
    """Verify dynamic viewport resizes keep zero overflow & live WebGL."""
    place_piece_accessible(puzzle_page, "p-0-0")
    viewports = (
        {"width": 375, "height": 812},
        {"width": 844, "height": 390},
        {"width": 1280, "height": 900},
    )
    for renderer in ("webgl", "svg", "split"):
        switch_renderer(puzzle_page, renderer)
        for vp in viewports:
            puzzle_page.set_viewport_size(vp)
            wait_frames(puzzle_page, 3)
            assert measure_horizontal_overflow(puzzle_page)["overflow"] <= 0
            if renderer in ("webgl", "split"):
                img = capture_webgl_image(puzzle_page)
                assert image_stats(img)["non_blank_ratio"] > 0.5
