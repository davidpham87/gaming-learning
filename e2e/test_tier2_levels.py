"""Tier 2 E2E tests: 3-level Intermediate boundaries and SVG click jitter."""

from __future__ import annotations

from playwright.sync_api import Page

from expected_data import (
    MODE_INTERMEDIATE,
    SHARED_VW_PIECE_ID,
    sel_action,
    sel_board_slot,
    sel_svg_piece,
    sel_svg_slot,
    sel_tray_piece,
)
from helpers import (
    ghost_guide_visible,
    is_pressed,
    locator_center,
    place_piece_accessible,
    read_audio_spy,
    read_progress,
    switch_mode,
    switch_renderer,
    unplaced_rotations,
    wait_frames,
)


def _assert_mode_flags(
    page: Page, hints_on: bool, rotated: bool, rotate_btn: bool
) -> None:
    """Assert hints, ghost guide, unplaced rotations, and rotate button."""
    assert is_pressed(page, sel_action("toggle-hints")) is hints_on
    assert ghost_guide_visible(page) is hints_on
    rots = unplaced_rotations(page)
    assert len(rots) == 25
    assert any(v != 0 for v in rots.values()) if rotated else (
        set(rots.values()) == {0}
    )
    rot_loc = page.locator(sel_action("rotate"))
    if rotate_btn:
        assert rot_loc.is_visible() and rot_loc.is_enabled()
    else:
        assert rot_loc.count() == 0


def test_t2_mode_transitions_update_hints_and_rotations(
    puzzle_page: Page,
) -> None:
    """Verify full 3-level cycle updates hints, rotations, and rotate btn."""
    switch_renderer(puzzle_page, "svg")
    _assert_mode_flags(puzzle_page, True, False, False)
    transitions = (
        ("intermediate", False, False, False),
        ("challenge", False, True, True),
        ("intermediate", False, False, False),
        ("discovery", True, False, False),
    )
    for mode, hints_on, rotated, rotate_btn in transitions:
        switch_mode(puzzle_page, mode)
        _assert_mode_flags(puzzle_page, hints_on, rotated, rotate_btn)


def test_t2_intermediate_mode_switches_preserve_placed_pieces(
    puzzle_page: Page,
) -> None:
    """Verify placed pieces survive Discovery -> Intermediate -> Challenge."""
    switch_renderer(puzzle_page, "svg")
    place_piece_accessible(puzzle_page, "p-0-0")
    switch_mode(puzzle_page, "intermediate")
    assert read_progress(puzzle_page)["placed_pieces"] == 1
    assert not is_pressed(puzzle_page, sel_action("toggle-hints"))
    place_piece_accessible(puzzle_page, "p-0-1")
    switch_mode(puzzle_page, "challenge")
    assert read_progress(puzzle_page)["placed_pieces"] == 2
    switch_mode(puzzle_page, "intermediate")
    assert read_progress(puzzle_page)["placed_pieces"] == 2
    rots = unplaced_rotations(puzzle_page)
    assert len(rots) == 23 and set(rots.values()) == {0}


def test_t2_intermediate_places_p00_and_vw_p41_at_zero_rotation(
    puzzle_page: Page,
) -> None:
    """Verify p-0-0 and shared V/W piece place at 0 deg with +2 letter jump."""
    switch_renderer(puzzle_page, "svg")
    switch_mode(puzzle_page, "intermediate")
    for pid in ("p-0-0", SHARED_VW_PIECE_ID):
        rot = puzzle_page.locator(sel_tray_piece(pid)).get_attribute(
            "data-rotation"
        )
        assert rot == "0"
    place_piece_accessible(puzzle_page, "p-0-0")
    p1 = read_progress(puzzle_page)
    assert p1["placed_pieces"] == 1 and p1["placed_letters"] == 1
    place_piece_accessible(puzzle_page, SHARED_VW_PIECE_ID)
    p2 = read_progress(puzzle_page)
    assert p2["placed_pieces"] == 2 and p2["placed_letters"] == 3
    vw_svg = puzzle_page.locator(sel_svg_piece(SHARED_VW_PIECE_ID))
    assert vw_svg.get_attribute("data-state") == "placed"
    assert vw_svg.get_attribute("data-letters") == "V,W"


def test_t2_intermediate_wrong_slot_rejected_preserving_blank_board(
    puzzle_page: Page,
) -> None:
    """Verify wrong-slot clicks are rejected and keep blank-board coords."""
    switch_renderer(puzzle_page, "svg")
    switch_mode(puzzle_page, "intermediate")
    place_piece_accessible(puzzle_page, "p-0-0", slot_id="p-4-4")
    place_piece_accessible(puzzle_page, SHARED_VW_PIECE_ID, slot_id="p-0-0")
    prog = read_progress(puzzle_page)
    assert prog["placed_pieces"] == 0 and prog["placed_letters"] == 0
    for pid in ("p-0-0", SHARED_VW_PIECE_ID):
        el = puzzle_page.locator(sel_svg_piece(pid))
        assert el.get_attribute("data-state") == "tray"
    for sid, label in (("p-4-4", "5·5"), ("p-0-0", "1·1")):
        slot = puzzle_page.locator(sel_svg_slot(sid))
        assert slot.get_attribute("data-slot-filled") == "false"
        btn = puzzle_page.locator(sel_board_slot(sid))
        assert btn.inner_text().strip() == label


def test_t2_intermediate_shuffle_resets_progress_and_restores_blank_board(
    puzzle_page: Page,
) -> None:
    """Verify shuffle keeps Intermediate active, clears board, resets hints."""
    switch_renderer(puzzle_page, "svg")
    switch_mode(puzzle_page, "intermediate")
    puzzle_page.locator(sel_action("toggle-hints")).click()
    wait_frames(puzzle_page, 2)
    assert ghost_guide_visible(puzzle_page)
    place_piece_accessible(puzzle_page, "p-0-0")
    place_piece_accessible(puzzle_page, SHARED_VW_PIECE_ID)
    assert read_progress(puzzle_page)["placed_letters"] == 3
    puzzle_page.locator(sel_action("shuffle")).click()
    wait_frames(puzzle_page, 2)
    assert is_pressed(puzzle_page, MODE_INTERMEDIATE)
    prog = read_progress(puzzle_page)
    assert prog["placed_pieces"] == 0 and prog["placed_letters"] == 0
    assert prog["status"] == "playing"
    _assert_mode_flags(puzzle_page, False, False, False)


def _micro_jitter_svg_click(
    page: Page, piece_id: str, dx: float = 1.0
) -> tuple[dict[str, int], dict[str, int], dict[str, int]]:
    """Press SVG tray piece, jitter pointer by dx px, release; return spy."""
    cx, cy = locator_center(page.locator(sel_svg_piece(piece_id)))
    before = read_audio_spy(page)
    page.mouse.move(cx, cy)
    page.mouse.down()
    wait_frames(page, 1)
    after_down = read_audio_spy(page)
    page.mouse.move(cx + dx, cy)
    page.mouse.up()
    wait_frames(page, 2)
    return before, after_down, read_audio_spy(page)


def test_t2_svg_tray_1px_micro_jitter_click_selects_without_wrong_sfx(
    puzzle_page: Page,
) -> None:
    """Verify 1px jitter click on SVG tray selects piece with zero wrong SFX."""
    switch_renderer(puzzle_page, "svg")
    before, after_down, after_up = _micro_jitter_svg_click(
        puzzle_page, "p-0-0", dx=1.0
    )
    assert after_down["oscStart"] == before["oscStart"] + 1
    assert after_up["oscStart"] == after_down["oscStart"]
    svg_p0 = puzzle_page.locator(sel_svg_piece("p-0-0"))
    assert svg_p0.get_attribute("data-state") == "tray"
    puzzle_page.locator(sel_board_slot("p-0-0")).click()
    wait_frames(puzzle_page, 1)
    assert read_progress(puzzle_page)["placed_pieces"] == 1
