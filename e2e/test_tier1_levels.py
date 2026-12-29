"""Tier 1 E2E tests: 3-level Intermediate mode feature contracts."""

from __future__ import annotations

from playwright.sync_api import Page

from expected_data import (
    MODE_CHALLENGE,
    MODE_DISCOVERY,
    MODE_INTERMEDIATE,
    SELECTORS,
    sel_action,
    sel_board_slot,
    sel_svg_piece,
    sel_tray_piece,
)
from helpers import (
    capture_locator_image,
    drag_svg_piece_to_slot,
    ghost_guide_visible,
    is_pressed,
    place_piece_accessible,
    read_progress,
    switch_mode,
    switch_renderer,
    unplaced_rotations,
    wait_frames,
)
from visual_utils import frame_diff_ratio


def test_t1_intermediate_mode_button_exists_and_activates(
    puzzle_page: Page,
) -> None:
    """Verify Intermediate button is visible and activates cleanly."""
    btn = puzzle_page.locator(MODE_INTERMEDIATE)
    assert btn.is_visible()
    assert is_pressed(puzzle_page, MODE_DISCOVERY)
    assert not is_pressed(puzzle_page, MODE_INTERMEDIATE)
    switch_mode(puzzle_page, "intermediate")
    assert is_pressed(puzzle_page, MODE_INTERMEDIATE)
    assert not is_pressed(puzzle_page, MODE_DISCOVERY)
    assert not is_pressed(puzzle_page, MODE_CHALLENGE)
    cls = btn.get_attribute("class") or ""
    assert "is-active" in cls.split()


def test_t1_intermediate_upright_zero_rotation_direct_placement(
    puzzle_page: Page,
) -> None:
    """Verify Intermediate pieces start at 0 deg and place without rotate."""
    switch_renderer(puzzle_page, "svg")
    switch_mode(puzzle_page, "intermediate")
    rots = unplaced_rotations(puzzle_page)
    assert len(rots) == 25 and set(rots.values()) == {0}
    assert puzzle_page.locator(".puzzle-rot-badge").count() == 0
    place_piece_accessible(puzzle_page, "p-0-0")
    drag_svg_piece_to_slot(puzzle_page, "p-0-1")
    prog = read_progress(puzzle_page)
    assert prog["placed_pieces"] == 2 and prog["placed_letters"] == 2
    for pid in ("p-0-0", "p-0-1"):
        assert puzzle_page.locator(sel_svg_piece(pid)).get_attribute(
            "data-state"
        ) == "placed"


def test_t1_intermediate_blank_board_ghost_hints_off_by_default(
    puzzle_page: Page,
) -> None:
    """Verify Intermediate defaults to blank wood board with hints OFF."""
    switch_renderer(puzzle_page, "svg")
    svg = puzzle_page.locator(SELECTORS["svg_root"])
    slot0 = puzzle_page.locator(sel_board_slot("p-0-0"))
    assert ghost_guide_visible(puzzle_page)
    assert is_pressed(puzzle_page, sel_action("toggle-hints"))
    assert slot0.inner_text().strip() == "A"
    disc_img = capture_locator_image(svg)
    switch_mode(puzzle_page, "intermediate")
    assert not is_pressed(puzzle_page, sel_action("toggle-hints"))
    assert not ghost_guide_visible(puzzle_page)
    assert svg.locator(SELECTORS["ghost_guide"]).count() == 0
    assert slot0.inner_text().strip() == "1·1"
    assert frame_diff_ratio(disc_img, capture_locator_image(svg)) > 0.005


def _assert_hints_state(page: Page, expected_on: bool, slot_text: str) -> None:
    """Assert toggle-hints aria-pressed, ghost guide, and slot-0 label."""
    assert is_pressed(page, sel_action("toggle-hints")) is expected_on
    assert ghost_guide_visible(page) is expected_on
    assert page.locator(sel_board_slot("p-0-0")).inner_text().strip() == (
        slot_text
    )


def test_t1_intermediate_ghost_hints_toggleable_on_and_off(
    puzzle_page: Page,
) -> None:
    """Verify ghost guide hints can be toggled ON and OFF in Intermediate."""
    switch_renderer(puzzle_page, "svg")
    switch_mode(puzzle_page, "intermediate")
    svg = puzzle_page.locator(SELECTORS["svg_root"])
    hints_btn = puzzle_page.locator(sel_action("toggle-hints"))
    _assert_hints_state(puzzle_page, False, "1·1")
    blank_img = capture_locator_image(svg)
    hints_btn.click()
    wait_frames(puzzle_page, 2)
    _assert_hints_state(puzzle_page, True, "A")
    assert frame_diff_ratio(blank_img, capture_locator_image(svg)) > 0.005
    hints_btn.click()
    wait_frames(puzzle_page, 2)
    _assert_hints_state(puzzle_page, False, "1·1")


def test_t1_intermediate_rotate_control_absent_and_key_r_noop(
    puzzle_page: Page,
) -> None:
    """Verify rotate button is absent and key r/R is a no-op in Intermediate."""
    switch_mode(puzzle_page, "intermediate")
    assert puzzle_page.locator(sel_action("rotate")).count() == 0
    tray0 = puzzle_page.locator(sel_tray_piece("p-0-0"))
    tray0.click()
    puzzle_page.keyboard.press("r")
    puzzle_page.keyboard.press("R")
    wait_frames(puzzle_page, 2)
    assert tray0.get_attribute("data-rotation") == "0"
    puzzle_page.locator(sel_board_slot("p-0-0")).click()
    wait_frames(puzzle_page, 1)
    assert read_progress(puzzle_page)["placed_pieces"] == 1
