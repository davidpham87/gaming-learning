"""Tier 3 E2E tests: pairwise cross-feature combinations and synchronization."""

from __future__ import annotations

from playwright.sync_api import Page

from expected_data import (
    ALL_PIECE_IDS,
    MODE_INTERMEDIATE,
    SELECTORS,
    SHARED_VW_PIECE_ID,
    sel_action,
    sel_svg_piece,
    sel_svg_slot,
)
from helpers import (
    capture_locator_image,
    capture_webgl_image,
    drag_svg_piece_to_slot,
    find_unaligned_piece,
    ghost_guide_visible,
    is_pressed,
    place_piece_accessible,
    place_pieces_batch,
    read_audio_spy,
    read_progress,
    rotate_and_place_piece,
    switch_mode,
    switch_renderer,
    unplaced_rotations,
    wait_frames,
)
from visual_utils import frame_diff_ratio


def test_t3_webgl_svg_split_midgame_state_sync(puzzle_page: Page) -> None:
    """Verify placed pieces sync across webgl -> svg -> split -> webgl."""
    switch_renderer(puzzle_page, "webgl")
    first_three = ("p-0-0", "p-0-1", SHARED_VW_PIECE_ID)
    place_pieces_batch(puzzle_page, first_three)
    prog = read_progress(puzzle_page)
    assert prog["placed_pieces"] == 3 and prog["placed_letters"] == 4
    switch_renderer(puzzle_page, "svg")
    for pid in first_three:
        el = puzzle_page.locator(sel_svg_piece(pid))
        assert el.get_attribute("data-state") == "placed"
    place_pieces_batch(puzzle_page, ("p-1-0", "p-1-1"))
    switch_renderer(puzzle_page, "split")
    prog = read_progress(puzzle_page)
    assert prog["placed_pieces"] == 5 and prog["placed_letters"] == 6
    slot = puzzle_page.locator(sel_svg_slot("p-1-1"))
    assert slot.get_attribute("data-slot-filled") == "true"
    switch_renderer(puzzle_page, "webgl")
    assert read_progress(puzzle_page)["placed_pieces"] == 5


def test_t3_split_mode_placement_updates_svg_and_webgl_live(
    puzzle_page: Page,
) -> None:
    """Verify placements in split view update SVG state and WebGL pixels."""
    switch_renderer(puzzle_page, "split")
    before_gl = capture_webgl_image(puzzle_page)
    place_pieces_batch(puzzle_page, ("p-0-0", "p-2-2"))
    for pid in ("p-0-0", "p-2-2"):
        assert puzzle_page.locator(sel_svg_piece(pid)).get_attribute(
            "data-state"
        ) == "placed"
    after_gl = capture_webgl_image(puzzle_page)
    assert frame_diff_ratio(before_gl, after_gl) > 0.004
    assert read_progress(puzzle_page)["placed_pieces"] == 2


def test_t3_dc_split_tree_overlay_plus_placement_plus_mode_switch(
    puzzle_page: Page,
) -> None:
    """Verify D&C overlay never blocks placement or split/challenge switches."""
    switch_renderer(puzzle_page, "svg")
    puzzle_page.locator(sel_action("toggle-split-tree")).click()
    overlay = puzzle_page.locator(SELECTORS["split_overlay"])
    overlay.wait_for(state="visible", timeout=5000)
    place_pieces_batch(puzzle_page, ("p-0-0", "p-0-1"))
    assert read_progress(puzzle_page)["placed_pieces"] == 2
    switch_renderer(puzzle_page, "split")
    assert overlay.is_visible()
    switch_mode(puzzle_page, "challenge")
    assert puzzle_page.locator(sel_action("rotate")).is_visible()


def test_t3_discovery_challenge_switch_with_ghost_hints(
    puzzle_page: Page,
) -> None:
    """Verify ghost hints work across Discovery -> Challenge -> Discovery."""
    switch_renderer(puzzle_page, "svg")
    place_pieces_batch(puzzle_page, ("p-0-0", "p-0-1", "p-0-2"))
    puzzle_page.locator(sel_action("toggle-hints")).click()
    wait_frames(puzzle_page, 2)
    switch_mode(puzzle_page, "challenge")
    candidates = tuple(ALL_PIECE_IDS[10:])
    unaligned = find_unaligned_piece(puzzle_page, candidates)
    before_ch = int(read_progress(puzzle_page)["placed_pieces"])
    assert 1 <= rotate_and_place_piece(puzzle_page, unaligned) <= 3
    assert int(read_progress(puzzle_page)["placed_pieces"]) == before_ch + 1
    puzzle_page.locator(sel_action("toggle-hints")).click()
    switch_mode(puzzle_page, "discovery")
    before_disc = int(read_progress(puzzle_page)["placed_pieces"])
    place_piece_accessible(puzzle_page, "p-1-0")
    assert int(read_progress(puzzle_page)["placed_pieces"]) == before_disc + 1


def test_t3_keyboard_isolation_in_puzzle_does_not_mutate_learning(
    puzzle_page: Page,
) -> None:
    """Verify game hotkeys in puzzle view do not leak or unmount puzzle."""
    keys = ("Space", "1", "2", "3", "4", "ArrowLeft", "ArrowRight", "Enter")
    for key in keys:
        puzzle_page.keyboard.press(key)
    wait_frames(puzzle_page, 2)
    assert puzzle_page.locator(SELECTORS["puzzle_view"]).is_visible()
    assert read_progress(puzzle_page)["total_pieces"] == 25
    puzzle_page.locator(sel_action("back")).click()
    puzzle_page.locator(SELECTORS["open_puzzle"]).wait_for(
        state="visible", timeout=10000
    )


def test_t3_hint_shuffle_partial_progress_and_audio_combo(
    puzzle_page: Page,
) -> None:
    """Verify partial progress -> hint -> shuffle -> V/W + Q audio combo."""
    mp3s: list[int] = []
    puzzle_page.on(
        "response", lambda r: mp3s.append(r.status) if ".mp3" in r.url else None
    )
    place_pieces_batch(puzzle_page, ("p-0-0", "p-0-1"))
    puzzle_page.locator(sel_action("hint")).click()
    puzzle_page.locator(sel_action("shuffle")).click()
    wait_frames(puzzle_page, 2)
    place_pieces_batch(puzzle_page, (SHARED_VW_PIECE_ID, "p-3-1"))
    wait_frames(puzzle_page, 3)
    prog = read_progress(puzzle_page)
    assert prog["placed_pieces"] == 2 and prog["placed_letters"] == 3
    assert all(st < 400 for st in mp3s)
    assert read_audio_spy(puzzle_page)["total"] > 0 or 200 in mp3s


def test_t3_camera_preset_plus_placement_plus_renderer_switch(
    puzzle_page: Page,
) -> None:
    """Verify WebGL camera toggle survives placement and SVG round-trip."""
    switch_renderer(puzzle_page, "webgl")
    puzzle_page.locator(sel_action("toggle-camera")).click()
    wait_frames(puzzle_page, 3)
    place_pieces_batch(puzzle_page, ("p-0-0", "p-0-1"))
    switch_renderer(puzzle_page, "svg")
    place_piece_accessible(puzzle_page, "p-0-2")
    switch_renderer(puzzle_page, "webgl")
    assert read_progress(puzzle_page)["placed_pieces"] == 3
    img_a = capture_webgl_image(puzzle_page)
    puzzle_page.locator(sel_action("toggle-camera")).click()
    wait_frames(puzzle_page, 4)
    img_b = capture_webgl_image(puzzle_page)
    assert frame_diff_ratio(img_a, img_b) > 0.02


def test_t3_svg_pointer_drag_mixed_with_accessible_slot_placement(
    puzzle_page: Page,
) -> None:
    """Verify mixing real SVG mouse drag with accessible tray/slot clicks."""
    switch_renderer(puzzle_page, "svg")
    drag_svg_piece_to_slot(puzzle_page, "p-0-0")
    drag_svg_piece_to_slot(puzzle_page, "p-0-1")
    place_pieces_batch(puzzle_page, (SHARED_VW_PIECE_ID, "p-1-0"))
    prog = read_progress(puzzle_page)
    assert prog["placed_pieces"] == 4 and prog["placed_letters"] == 5
    for pid in ("p-0-0", "p-0-1", SHARED_VW_PIECE_ID, "p-1-0"):
        assert puzzle_page.locator(sel_svg_slot(pid)).get_attribute(
            "data-slot-filled"
        ) == "true"


def test_t3_ghost_hints_and_dc_split_tree_overlay_concurrent(
    puzzle_page: Page,
) -> None:
    """Verify ghost hints and D&C split overlay coexist and toggle cleanly."""
    switch_renderer(puzzle_page, "svg")
    svg = puzzle_page.locator(SELECTORS["svg_root"])
    base_img = capture_locator_image(svg)
    puzzle_page.locator(sel_action("toggle-hints")).click()
    puzzle_page.locator(sel_action("toggle-split-tree")).click()
    overlay = puzzle_page.locator(SELECTORS["split_overlay"])
    overlay.wait_for(state="visible", timeout=5000)
    both_img = capture_locator_image(svg)
    assert frame_diff_ratio(base_img, both_img) > 0.001
    place_piece_accessible(puzzle_page, "p-0-0")
    assert read_progress(puzzle_page)["placed_pieces"] == 1
    puzzle_page.locator(sel_action("toggle-split-tree")).click()
    wait_frames(puzzle_page, 2)
    assert overlay.count() == 0 or not overlay.first.is_visible()
    puzzle_page.locator(sel_action("toggle-hints")).click()


def test_t3_challenge_mode_in_split_view_rotate_and_place(
    puzzle_page: Page,
) -> None:
    """Verify rotating & placing in split+challenge updates SVG and WebGL."""
    switch_renderer(puzzle_page, "split")
    switch_mode(puzzle_page, "challenge")
    pid = find_unaligned_piece(puzzle_page)
    before_gl = capture_webgl_image(puzzle_page)
    rots = rotate_and_place_piece(puzzle_page, pid)
    assert 1 <= rots <= 3
    assert puzzle_page.locator(sel_svg_piece(pid)).get_attribute(
        "data-state"
    ) == "placed"
    after_gl = capture_webgl_image(puzzle_page)
    assert frame_diff_ratio(before_gl, after_gl) > 0.002


def _click_action_and_wait(page: Page, action: str) -> None:
    """Click a puzzle control action button and wait two frames."""
    page.locator(sel_action(action)).click()
    wait_frames(page, 2)


def _assert_svg_placed(page: Page, piece_ids: tuple[str, ...]) -> None:
    """Assert each SVG piece in piece_ids has data-state='placed'."""
    for pid in piece_ids:
        state = page.locator(sel_svg_piece(pid)).get_attribute("data-state")
        assert state == "placed"


def _open_intermediate_split_overlay(page: Page) -> None:
    """Switch to SVG + Intermediate and enable the visible D&C overlay."""
    switch_renderer(page, "svg")
    switch_mode(page, "intermediate")
    _click_action_and_wait(page, "toggle-split-tree")
    page.locator(SELECTORS["split_overlay"]).wait_for(
        state="visible", timeout=5000
    )


def test_t3_intermediate_hints_toggle_plus_dc_split_tree_overlay(
    puzzle_page: Page,
) -> None:
    """Verify Intermediate ghost hints toggle coexists with D&C overlay."""
    _open_intermediate_split_overlay(puzzle_page)
    svg = puzzle_page.locator(SELECTORS["svg_root"])
    overlay = puzzle_page.locator(SELECTORS["split_overlay"])
    place_piece_accessible(puzzle_page, "p-0-0")
    assert read_progress(puzzle_page)["placed_pieces"] == 1
    before_img = capture_locator_image(svg)
    _click_action_and_wait(puzzle_page, "toggle-hints")
    assert ghost_guide_visible(puzzle_page) and overlay.is_visible()
    assert frame_diff_ratio(before_img, capture_locator_image(svg)) > 0.001
    place_piece_accessible(puzzle_page, "p-0-1")
    assert read_progress(puzzle_page)["placed_pieces"] == 2
    _click_action_and_wait(puzzle_page, "toggle-hints")
    assert not ghost_guide_visible(puzzle_page) and overlay.is_visible()
    _click_action_and_wait(puzzle_page, "toggle-split-tree")
    assert overlay.count() == 0 or not overlay.first.is_visible()


def _verify_split_and_webgl_sync(page: Page) -> None:
    """Toggle hints ON, verify split live placement, and return to WebGL."""
    _click_action_and_wait(page, "toggle-hints")
    switch_renderer(page, "split")
    assert ghost_guide_visible(page)
    gl_s0 = capture_webgl_image(page)
    place_piece_accessible(page, "p-2-2")
    _assert_svg_placed(page, ("p-2-2",))
    assert frame_diff_ratio(gl_s0, capture_webgl_image(page)) > 0.002
    switch_renderer(page, "webgl")
    assert read_progress(page)["placed_pieces"] == 3
    assert is_pressed(page, MODE_INTERMEDIATE)
    assert is_pressed(page, sel_action("toggle-hints"))


def test_t3_intermediate_renderer_sync_webgl_svg_split_with_hints(
    puzzle_page: Page,
) -> None:
    """Verify Intermediate state and hints sync across webgl/svg/split."""
    switch_renderer(puzzle_page, "webgl")
    switch_mode(puzzle_page, "intermediate")
    gl_0 = capture_webgl_image(puzzle_page)
    place_pieces_batch(puzzle_page, ("p-0-0", SHARED_VW_PIECE_ID))
    prog = read_progress(puzzle_page)
    assert prog["placed_pieces"] == 2 and prog["placed_letters"] == 3
    assert frame_diff_ratio(gl_0, capture_webgl_image(puzzle_page)) > 0.004
    switch_renderer(puzzle_page, "svg")
    assert is_pressed(puzzle_page, MODE_INTERMEDIATE)
    assert not ghost_guide_visible(puzzle_page)
    _assert_svg_placed(puzzle_page, ("p-0-0", SHARED_VW_PIECE_ID))
    _verify_split_and_webgl_sync(puzzle_page)


def _place_unaligned_in_challenge(
    page: Page, candidates: tuple[str, ...]
) -> int:
    """Find, rotate, and place one unaligned Challenge piece; return count."""
    unaligned = find_unaligned_piece(page, candidates)
    before_ch = int(read_progress(page)["placed_pieces"])
    assert 1 <= rotate_and_place_piece(page, unaligned) <= 3
    after_ch = before_ch + 1
    assert int(read_progress(page)["placed_pieces"]) == after_ch
    return after_ch


def test_t3_three_level_progression_in_split_view_live_sync(
    puzzle_page: Page,
) -> None:
    """Verify live split-view sync across Discovery->Intermediate->Challenge."""
    switch_renderer(puzzle_page, "split")
    assert ghost_guide_visible(puzzle_page)
    place_piece_accessible(puzzle_page, "p-0-0")
    switch_mode(puzzle_page, "intermediate")
    assert not ghost_guide_visible(puzzle_page)
    place_piece_accessible(puzzle_page, "p-0-1")
    switch_mode(puzzle_page, "challenge")
    after_ch = _place_unaligned_in_challenge(puzzle_page, ALL_PIECE_IDS[10:])
    switch_mode(puzzle_page, "intermediate")
    rots = unplaced_rotations(puzzle_page)
    assert len(rots) == 25 - after_ch and set(rots.values()) == {0}
    assert puzzle_page.locator(sel_action("rotate")).count() == 0
    place_piece_accessible(puzzle_page, "p-1-0")
    assert int(read_progress(puzzle_page)["placed_pieces"]) == after_ch + 1

