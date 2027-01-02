"""Playwright E2E tests for Fullscreen SVG/WebGL mode & interactive 3D drag."""

from __future__ import annotations

import math
import os
from pathlib import Path

from playwright.sync_api import Page

from expected_data import SELECTORS, sel_action, sel_board_slot
from helpers import (
    capture_webgl_image,
    drag_svg_piece_to_slot,
    read_progress,
    switch_renderer,
    wait_frames,
)
from visual_utils import frame_diff_ratio

TRAY_Z5 = (-4.28, -2.14, 0.0, 2.14, 4.28)
TRAY_Z4 = (-3.90, -1.30, 1.30, 3.90)


def _tray_world_xz(idx: int) -> tuple[float, float]:
    if idx < 5:
        return (-6.36, TRAY_Z5[idx])
    if idx < 9:
        return (-8.50, TRAY_Z4[idx - 5])
    if idx < 13:
        return (-10.64, TRAY_Z4[idx - 9])
    if idx < 17:
        return (6.36, TRAY_Z4[idx - 13])
    if idx < 21:
        return (8.50, TRAY_Z4[idx - 17])
    return (10.64, TRAY_Z4[idx - 21])


def _slot_world_xz(piece_id: str) -> tuple[float, float]:
    _, rs, cs = piece_id.split("-")
    r, c = int(rs), int(cs)
    return (-4.0 + c * 2.0, -4.0 + r * 2.0)


def _project_top_px(
    box: dict[str, float], wx: float, wz: float, wy: float = 0.02
) -> tuple[float, float]:
    w, h = box["width"], box["height"]
    aspect = max(0.25, min(3.0, w / max(1.0, h)))
    cam_y = max(14.3, 31.3 / aspect)
    half_h = (cam_y - wy) * math.tan(math.radians(21.0))
    half_w = half_h * aspect
    sx = box["x"] + w * 0.5 * (1.0 + wx / half_w)
    sy = box["y"] + h * 0.5 * (1.0 + wz / half_h)
    return (sx, sy)


def _maybe_save(page: Page, name: str) -> None:
    out_dir = os.environ.get("SAVE_FS_PROOFS")
    if out_dir:
        Path(out_dir).mkdir(parents=True, exist_ok=True)
        page.screenshot(path=str(Path(out_dir) / name))


def _assert_chrome_hidden(page: Page) -> None:
    for sel in (
        SELECTORS["progress"],
        "#puzzle-title",
        ".puzzle-toolbar",
        ".puzzle-accessible-panel",
        ".puzzle-drag-hint",
    ):
        assert page.locator(sel).count() == 0, f"Expected {sel} hidden"
    btn = page.locator(sel_action("exit-fullscreen"))
    btn.wait_for(state="visible", timeout=5000)
    box = btn.bounding_box()
    assert box is not None and box["width"] >= 44 and box["height"] >= 44


def _toggle_fs_roundtrip(page: Page) -> None:
    page.keyboard.press("Escape")
    wait_frames(page, 3)
    page.locator(SELECTORS["progress"]).wait_for(state="visible")
    page.keyboard.press("f")
    wait_frames(page, 3)
    _assert_chrome_hidden(page)
    page.locator(sel_action("exit-fullscreen")).click()
    wait_frames(page, 3)
    page.locator(SELECTORS["progress"]).wait_for(state="visible")


def test_fullscreen_webgl_hides_chrome_and_fills_viewport(
    puzzle_page: Page,
) -> None:
    """Verify WebGL fullscreen fills viewport, hides chrome, exits cleanly."""
    switch_renderer(puzzle_page, "webgl")
    puzzle_page.locator(sel_action("fullscreen")).click()
    wait_frames(puzzle_page, 4)
    _assert_chrome_hidden(puzzle_page)
    canvas = puzzle_page.locator(SELECTORS["webgl_canvas"])
    assert canvas.get_attribute("data-webgl-ready") == "true"
    box = canvas.bounding_box()
    assert box is not None and box["width"] >= 1270 and box["height"] >= 890
    _maybe_save(puzzle_page, "fullscreen_webgl_angled.png")
    _toggle_fs_roundtrip(puzzle_page)


def _drag_webgl_piece_to_slot(
    page: Page, box: dict[str, float], pid: str
) -> None:
    sx, sy = _project_top_px(box, *_tray_world_xz(0), wy=0.10)
    tx, ty = _project_top_px(box, *_slot_world_xz(pid), wy=0.54)
    cx, cy = box["x"] + box["width"] * 0.5, box["y"] + box["height"] * 0.5
    before = capture_webgl_image(page)
    page.mouse.move(sx, sy)
    page.mouse.down()
    page.mouse.move(cx, cy, steps=8)
    wait_frames(page, 3)
    mid = capture_webgl_image(page)
    _maybe_save(page, "fullscreen_webgl_mid_drag.png")
    assert frame_diff_ratio(before, mid) > 0.005, "Expected 3D piece movement"
    page.mouse.move(tx, ty, steps=10)
    wait_frames(page, 2)
    page.mouse.up()
    wait_frames(page, 4)
    _maybe_save(page, "fullscreen_webgl_after_drop.png")


def test_fullscreen_webgl_interactive_drag_moves_and_places_piece(
    puzzle_page: Page,
) -> None:
    """Verify real 3D WebGL pointer drag moves and places a piece in FS."""
    switch_renderer(puzzle_page, "webgl")
    puzzle_page.locator(sel_action("toggle-camera")).click()
    wait_frames(puzzle_page, 3)
    pid = puzzle_page.locator("[data-tray-piece]").first.get_attribute("data-tray-piece")
    assert pid is not None
    puzzle_page.locator(sel_action("fullscreen")).click()
    wait_frames(puzzle_page, 4)
    box = puzzle_page.locator(SELECTORS["webgl_canvas"]).bounding_box()
    assert box is not None and box["width"] >= 1270 and box["height"] >= 890
    _drag_webgl_piece_to_slot(puzzle_page, box, pid)
    puzzle_page.locator(sel_action("exit-fullscreen")).click()
    wait_frames(puzzle_page, 3)
    assert read_progress(puzzle_page)["placed_pieces"] == 1
    assert puzzle_page.locator(sel_board_slot(pid)).get_attribute("data-slot-filled") == "true"


def test_fullscreen_svg_fills_viewport_and_drag_places_piece(
    puzzle_page: Page,
) -> None:
    """Verify SVG fullscreen hides chrome, maximizes size, and drags cleanly."""
    switch_renderer(puzzle_page, "svg")
    puzzle_page.locator(sel_action("fullscreen")).click()
    wait_frames(puzzle_page, 4)
    _assert_chrome_hidden(puzzle_page)
    svg = puzzle_page.locator(SELECTORS["svg_root"])
    box = svg.bounding_box()
    assert box is not None and box["width"] >= 1270 and box["height"] >= 890
    _maybe_save(puzzle_page, "fullscreen_svg.png")
    drag_svg_piece_to_slot(puzzle_page, "p-0-0")
    _maybe_save(puzzle_page, "fullscreen_svg_after_drop.png")
    puzzle_page.locator(sel_action("exit-fullscreen")).click()
    wait_frames(puzzle_page, 3)
    assert read_progress(puzzle_page)["placed_pieces"] == 1


def _drag_xy(page: Page, x0: float, y0: float, x1: float, y1: float) -> None:
    page.mouse.move(x0, y0)
    page.mouse.down()
    page.mouse.move(x1, y1, steps=8)
    wait_frames(page, 2)
    page.mouse.up()
    wait_frames(page, 3)


def test_free_board_sorting_in_svg_and_resnap(puzzle_page: Page) -> None:
    """Verify pieces stay freely placed on board for sorting, then snap."""
    switch_renderer(puzzle_page, "svg")
    slot_center = puzzle_page.locator('[data-slot-id="p-2-2"]').bounding_box()
    p0_box = puzzle_page.locator('[data-piece-id="p-0-0"]').bounding_box()
    assert slot_center is not None and p0_box is not None
    _drag_xy(
        puzzle_page,
        p0_box["x"] + p0_box["width"] * 0.5,
        p0_box["y"] + p0_box["height"] * 0.5,
        slot_center["x"] + slot_center["width"] * 0.5,
        slot_center["y"] + slot_center["height"] * 0.5,
    )
    p0 = puzzle_page.locator('[data-piece-id="p-0-0"]')
    assert p0.get_attribute("data-state") == "free"
    assert read_progress(puzzle_page)["placed_pieces"] == 0
    _maybe_save(puzzle_page, "svg_free_sorted_on_board.png")
    drag_svg_piece_to_slot(puzzle_page, "p-0-0")
    assert p0.get_attribute("data-state") == "placed"
    assert read_progress(puzzle_page)["placed_pieces"] == 1


def _enter_top_fullscreen(page: Page) -> tuple[str, dict[str, float]]:
    switch_renderer(page, "webgl")
    page.locator(sel_action("toggle-camera")).click()
    wait_frames(page, 3)
    pid = page.locator("[data-tray-piece]").first.get_attribute("data-tray-piece")
    assert pid is not None
    page.locator(sel_action("fullscreen")).click()
    wait_frames(page, 4)
    box = page.locator(SELECTORS["webgl_canvas"]).bounding_box()
    assert box is not None
    return pid, box


def test_free_board_sorting_in_fullscreen_webgl(puzzle_page: Page) -> None:
    """Verify a 3D piece dropped anywhere on board stays there for sorting."""
    pid, box = _enter_top_fullscreen(puzzle_page)
    sx, sy = _project_top_px(box, *_tray_world_xz(0), wy=0.10)
    wx, wz = (3.0, 3.0) if pid != "p-4-4" else (-3.0, -3.0)
    fx, fy = _project_top_px(box, wx, wz, wy=0.54)
    before = capture_webgl_image(puzzle_page)
    _drag_xy(puzzle_page, sx, sy, fx, fy)
    after = capture_webgl_image(puzzle_page)
    _maybe_save(puzzle_page, "fullscreen_webgl_free_sorted.png")
    assert frame_diff_ratio(before, after) > 0.005
    puzzle_page.locator(sel_action("exit-fullscreen")).click()
    wait_frames(puzzle_page, 3)
    assert read_progress(puzzle_page)["placed_pieces"] == 0


def test_shuffle_tray_button_permutes_letters_and_keeps_placed(
    puzzle_page: Page,
) -> None:
    """Verify shuffle-tray rearranges tray letters without losing progress."""
    switch_renderer(puzzle_page, "svg")
    drag_svg_piece_to_slot(puzzle_page, "p-0-0")
    before = puzzle_page.locator('[data-tray-piece]').evaluate_all(
        "els => els.map(e => e.getAttribute('data-tray-piece'))"
    )
    puzzle_page.locator(sel_action("shuffle-tray")).click()
    wait_frames(puzzle_page, 3)
    after = puzzle_page.locator('[data-tray-piece]').evaluate_all(
        "els => els.map(e => e.getAttribute('data-tray-piece'))"
    )
    assert before != after
    assert read_progress(puzzle_page)["placed_pieces"] == 1
    assert puzzle_page.locator(sel_board_slot("p-0-0")).get_attribute(
        "data-slot-filled"
    ) == "true"
