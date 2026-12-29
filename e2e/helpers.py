"""Shared Playwright, WebGL, SVG, audio spy, and gameplay E2E helpers."""

from __future__ import annotations

from typing import Iterable

from PIL import Image
from playwright.sync_api import Browser, BrowserContext, Locator, Page

from expected_data import (
    ALL_PIECE_IDS,
    SELECTORS,
    sel_action,
    sel_board_slot,
    sel_mode,
    sel_renderer,
    sel_svg_piece,
    sel_svg_slot,
    sel_tray_piece,
)
from visual_utils import decode_data_url_png, decode_png_bytes

CHROMIUM_ARGS = [
    "--use-gl=angle",
    "--use-angle=swiftshader",
    "--enable-unsafe-swiftshader",
    "--ignore-gpu-blocklist",
]

AUDIO_SPY_INIT_JS = """
(() => {
  const spy = { mediaPlay: 0, oscStart: 0, speechSpeak: 0, total: 0 };
  window.__e2eAudioSpy = spy;
  const bump = (k) => { spy[k] += 1; spy.total += 1; };
  if (window.HTMLMediaElement && HTMLMediaElement.prototype.play) {
    const origPlay = HTMLMediaElement.prototype.play;
    HTMLMediaElement.prototype.play = function () {
      bump("mediaPlay");
      return origPlay.apply(this, arguments);
    };
  }
  if (window.OscillatorNode && OscillatorNode.prototype.start) {
    const origStart = OscillatorNode.prototype.start;
    OscillatorNode.prototype.start = function () {
      bump("oscStart");
      return origStart.apply(this, arguments);
    };
  }
  if (window.AudioBufferSourceNode && AudioBufferSourceNode.prototype.start) {
    const origBuf = AudioBufferSourceNode.prototype.start;
    AudioBufferSourceNode.prototype.start = function () {
      bump("oscStart");
      return origBuf.apply(this, arguments);
    };
  }
  if (window.speechSynthesis && window.speechSynthesis.speak) {
    const origSpeak = window.speechSynthesis.speak.bind(
      window.speechSynthesis
    );
    window.speechSynthesis.speak = function () {
      bump("speechSpeak");
      return origSpeak.apply(null, arguments);
    };
  }
})();
"""


def create_clean_context(
    browser: Browser,
    viewport: dict[str, int] | None = None,
    has_touch: bool = False,
) -> BrowserContext:
    """Create a Playwright context with service workers blocked."""
    vp = viewport or {"width": 1280, "height": 900}
    return browser.new_context(
        viewport=vp,
        service_workers="block",
        has_touch=has_touch,
    )


def attach_error_collector(page: Page) -> dict:
    """Attach console error and uncaught pageerror listeners to a page."""
    collector: dict = {
        "console": [],
        "pageerror": [],
        "allow_console_errors": False,
    }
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
    return collector


def assert_no_runtime_errors(collector: dict) -> None:
    """Fail if any uncaught pageerror or console.error was captured."""
    assert not collector["pageerror"], (
        f"Uncaught pageerror(s): {collector['pageerror']}"
    )
    if not collector.get("allow_console_errors", False):
        assert not collector["console"], (
            f"Console error(s): {collector['console']}"
        )


def install_audio_spy(target: Page | BrowserContext) -> None:
    """Install W3C audio/WebAudio/SpeechSynthesis spy via add_init_script."""
    target.add_init_script(AUDIO_SPY_INIT_JS)


def read_audio_spy(page: Page) -> dict[str, int]:
    """Read current W3C audio spy counters from page window."""
    return page.evaluate(
        "() => window.__e2eAudioSpy || "
        "{mediaPlay: 0, oscStart: 0, speechSpeak: 0, total: 0}"
    )


def wait_frames(page: Page, count: int = 2) -> None:
    """Wait for N requestAnimationFrame ticks on the page."""
    page.evaluate(
        "(n) => new Promise((res) => {"
        "  let i = 0;"
        "  const step = () => (++i >= n ? res() : requestAnimationFrame(step));"
        "  requestAnimationFrame(step);"
        "})",
        count,
    )


def open_puzzle_from_home(page: Page, base_url: str) -> None:
    """Load Home page and open the Alphabet Puzzle view."""
    page.goto(f"{base_url}/", wait_until="domcontentloaded")
    btn = page.locator(SELECTORS["open_puzzle"])
    btn.wait_for(state="visible", timeout=15000)
    btn.click()
    page.locator(SELECTORS["puzzle_view"]).wait_for(
        state="visible", timeout=15000
    )
    page.locator(SELECTORS["progress"]).wait_for(
        state="visible", timeout=15000
    )
    wait_frames(page, 2)


def switch_renderer(page: Page, renderer: str) -> None:
    """Switch puzzle renderer ('webgl', 'svg', or 'split') and wait ready."""
    page.locator(sel_renderer(renderer)).click()
    if renderer in ("svg", "split"):
        page.locator(SELECTORS["svg_root"]).wait_for(
            state="visible", timeout=10000
        )
    if renderer in ("webgl", "split"):
        canvas = page.locator(
            f'{SELECTORS["webgl_canvas"]}[data-webgl-ready="true"]'
        )
        canvas.wait_for(state="visible", timeout=15000)
    wait_frames(page, 2)


def switch_mode(page: Page, mode: str) -> None:
    """Switch difficulty mode ('discovery', 'intermediate', 'challenge')."""
    page.locator(sel_mode(mode)).click()
    wait_frames(page, 2)


def is_pressed(page: Page, selector: str) -> bool:
    """Return True if control matching selector has aria-pressed='true'."""
    return page.locator(selector).get_attribute("aria-pressed") == "true"


def ghost_guide_visible(page: Page) -> bool:
    """Return True if SVG ghost guide image layer is mounted and visible."""
    loc = page.locator(SELECTORS["svg_root"]).locator(SELECTORS["ghost_guide"])
    return loc.count() == 1 and loc.first.is_visible()


def unplaced_rotations(page: Page) -> dict[str, int]:
    """Return {piece_id: rotation} for every enabled tray piece button."""
    return page.evaluate(
        "() => Object.fromEntries("
        "  Array.from("
        "    document.querySelectorAll('[data-tray-piece]:not([disabled])')"
        "  ).map((el) => ["
        "    el.getAttribute('data-tray-piece'),"
        "    Number(el.getAttribute('data-rotation') || '0')"
        "  ])"
        ")"
    )


def read_progress(page: Page) -> dict[str, int | str]:
    """Read contracted progress attributes from [data-puzzle-progress]."""
    prog = page.locator(SELECTORS["progress"])
    return {
        "placed_pieces": int(prog.get_attribute("data-placed-pieces") or "0"),
        "total_pieces": int(prog.get_attribute("data-total-pieces") or "0"),
        "placed_letters": int(
            prog.get_attribute("data-placed-letters") or "0"
        ),
        "total_letters": int(prog.get_attribute("data-total-letters") or "0"),
        "status": prog.get_attribute("data-status") or "",
    }


def place_piece_accessible(
    page: Page, piece_id: str, slot_id: str | None = None
) -> None:
    """Select a tray piece and click a board slot via accessible controls."""
    target_slot = slot_id or piece_id
    page.locator(sel_tray_piece(piece_id)).click()
    page.locator(sel_board_slot(target_slot)).click()
    wait_frames(page, 1)


def place_pieces_batch(page: Page, piece_ids: Iterable[str]) -> None:
    """Place multiple pieces sequentially via accessible tray/slot clicks."""
    for pid in piece_ids:
        place_piece_accessible(page, pid)


def locator_center(locator: Locator) -> tuple[float, float]:
    """Return viewport center (x, y) of a visible Playwright locator."""
    box = locator.bounding_box()
    assert box is not None, "Expected visible bounding box for locator"
    return (box["x"] + box["width"] / 2.0, box["y"] + box["height"] / 2.0)


def drag_svg_piece_to_slot(
    page: Page,
    piece_id: str,
    slot_id: str | None = None,
    steps: int = 12,
) -> None:
    """Perform a real pointer drag from an SVG piece to a target SVG slot."""
    src_x, src_y = locator_center(page.locator(sel_svg_piece(piece_id)))
    dst_x, dst_y = locator_center(
        page.locator(sel_svg_slot(slot_id or piece_id))
    )
    page.mouse.move(src_x, src_y)
    page.mouse.down()
    page.mouse.move(dst_x, dst_y, steps=steps)
    page.mouse.up()
    wait_frames(page, 2)


def drag_svg_piece_to_point(
    page: Page, piece_id: str, dst_x: float, dst_y: float, steps: int = 8
) -> None:
    """Drag an SVG piece to arbitrary viewport coordinates and release."""
    src_x, src_y = locator_center(page.locator(sel_svg_piece(piece_id)))
    page.mouse.move(src_x, src_y)
    page.mouse.down()
    page.mouse.move(dst_x, dst_y, steps=steps)
    page.mouse.up()
    wait_frames(page, 2)


def try_place_and_check(page: Page, piece_id: str) -> bool:
    """Try placing piece_id at its own slot; return True iff placed."""
    before = int(read_progress(page)["placed_pieces"])
    place_piece_accessible(page, piece_id)
    after = int(read_progress(page)["placed_pieces"])
    return after > before


def is_piece_unplaced(page: Page, piece_id: str) -> bool:
    """Return True if piece_id is still available in tray (not placed)."""
    svg_piece = page.locator(sel_svg_piece(piece_id))
    if svg_piece.count() > 0:
        return svg_piece.first.get_attribute("data-state") != "placed"
    tray_btn = page.locator(sel_tray_piece(piece_id))
    if tray_btn.count() == 0:
        return False
    return tray_btn.first.is_visible() and tray_btn.first.is_enabled()


def find_unaligned_piece(
    page: Page, candidates: Iterable[str] = ALL_PIECE_IDS
) -> str:
    """Behaviorally locate a Challenge-mode piece rejected at current angle."""
    for pid in candidates:
        if not is_piece_unplaced(page, pid):
            continue
        if not try_place_and_check(page, pid):
            return pid
    raise AssertionError("All unplaced candidate pieces were already aligned")


def rotate_and_place_piece(page: Page, piece_id: str) -> int:
    """Behaviorally align piece_id with 0..3 quarter-turns and place it."""
    if not is_piece_unplaced(page, piece_id):
        return 0
    if try_place_and_check(page, piece_id):
        return 0
    for rot in range(1, 4):
        before = int(read_progress(page)["placed_pieces"])
        page.locator(sel_tray_piece(piece_id)).click()
        page.locator(sel_action("rotate")).click()
        page.locator(sel_board_slot(piece_id)).click()
        wait_frames(page, 1)
        if int(read_progress(page)["placed_pieces"]) > before:
            return rot
    raise AssertionError(
        f"Piece {piece_id} failed to place across all 4 rotations"
    )


def capture_webgl_image(page: Page) -> Image.Image:
    """Capture WebGL canvas pixels via toDataURL('image/png')."""
    wait_frames(page, 2)
    canvas = page.locator(SELECTORS["webgl_canvas"])
    canvas.wait_for(state="visible", timeout=10000)
    data_url = canvas.evaluate("el => el.toDataURL('image/png')")
    return decode_data_url_png(data_url)


def capture_locator_image(locator: Locator) -> Image.Image:
    """Capture a Playwright element screenshot as a Pillow Image."""
    locator.wait_for(state="visible", timeout=10000)
    return decode_png_bytes(locator.screenshot(type="png"))


def measure_horizontal_overflow(page: Page) -> dict[str, int]:
    """Measure document scrollWidth vs viewport innerWidth."""
    return page.evaluate(
        "() => ({"
        "  scroll_width: document.documentElement.scrollWidth,"
        "  inner_width: window.innerWidth,"
        "  overflow: document.documentElement.scrollWidth - window.innerWidth"
        "})"
    )


def measure_visible_buttons(
    page: Page, selectors: Iterable[str]
) -> list[dict[str, float | str]]:
    """Measure bounding boxes for visible controls matching selectors."""
    results: list[dict[str, float | str]] = []
    for selector in selectors:
        loc = page.locator(selector)
        if loc.count() > 0 and loc.first.is_visible():
            box = loc.first.bounding_box()
            assert box is not None
            results.append(
                {
                    "selector": selector,
                    "width": float(box["width"]),
                    "height": float(box["height"]),
                }
            )
    return results
