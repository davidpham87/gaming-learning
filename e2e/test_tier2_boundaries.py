"""Tier 2 E2E tests: boundary, edge-case, rotation, resilience, and mobile."""

from __future__ import annotations

from urllib.request import urlopen

from playwright.sync_api import Page

from expected_data import (
    ALL_PIECE_IDS,
    BOARD_HEIGHT,
    BOARD_WIDTH,
    DOCS_DIR,
    EXPECTED_LETTERS,
    QR_TEAR_EDGE_ID,
    SELECTORS,
    SHARED_VW_PIECE_ID,
    sel_action,
    sel_board_slot,
    sel_mode,
    sel_renderer,
    sel_svg_piece,
    sel_svg_slot,
)
from helpers import (
    capture_webgl_image,
    drag_svg_piece_to_point,
    find_unaligned_piece,
    measure_horizontal_overflow,
    measure_visible_buttons,
    open_puzzle_from_home,
    place_piece_accessible,
    place_pieces_batch,
    read_progress,
    rotate_and_place_piece,
    switch_mode,
    switch_renderer,
    try_place_and_check,
    wait_frames,
)
from manifest_utils import (
    adjacent_pieces_for_edge,
    outer_borders_flush,
    shared_edge_reversals_valid,
    signed_tab_protrusion,
)
from visual_utils import image_stats


# --- Group 1: Manifest & Geometric Edge Boundaries (5 tests) ---


def test_t2_vw_shared_piece_manifest_logical_sub_split(manifest: dict) -> None:
    """Verify p-4-1 is the sole 2-letter piece with vertical V/W sub-split."""
    by_pid = {p["piece/id"]: p for p in manifest["puzzle/pieces"]}
    vw = by_pid[SHARED_VW_PIECE_ID]
    assert vw["piece/letters"] == ["V", "W"]
    assert vw["piece/label"] == "V / W"
    assert vw["piece/sub-splits"] is not None
    for pid, piece in by_pid.items():
        if pid != SHARED_VW_PIECE_ID:
            assert piece.get("piece/sub-splits") is None
            assert len(piece["piece/letters"]) == 1
    by_lid = {item["letter/id"]: item for item in manifest["puzzle/letters"]}
    v_item, w_item = by_lid["V"], by_lid["W"]
    assert v_item["letter/lower"] is None and w_item["letter/lower"] is None
    vx0, vy0, vx1, vy1 = v_item["letter/sub-region"]
    wx0, wy0, wx1, wy1 = w_item["letter/sub-region"]
    assert vy1 <= wy0 + 2.0 and vy0 < wy0 and vx0 < vx1 and wx0 < wx1


def test_t2_qr_physical_tear_seam_and_shared_edge_reversal(
    manifest: dict,
) -> None:
    """Verify torn Q/R edge v-3-1 protrudes right and reverses cleanly."""
    by_eid = {e["edge/id"]: e for e in manifest["puzzle/edges"]}
    by_pid = {p["piece/id"]: p for p in manifest["puzzle/pieces"]}
    edge = by_eid[QR_TEAR_EDGE_ID]
    assert edge["edge/tab-dir"] == "right"
    assert signed_tab_protrusion(edge["edge/points"], "right") >= 35.0
    q_piece, r_piece = by_pid["p-3-1"], by_pid["p-3-2"]
    assert shared_edge_reversals_valid(
        q_piece["piece/contour"], r_piece["piece/contour"], edge["edge/points"]
    )


def test_t2_all_40_internal_edges_exact_shared_reversal(
    manifest: dict,
) -> None:
    """Verify all 40 internal edges appear forward/reversed in neighbors."""
    by_pid = {p["piece/id"]: p for p in manifest["puzzle/pieces"]}
    for edge in manifest["puzzle/edges"]:
        eid = edge["edge/id"]
        pid_a, pid_b = adjacent_pieces_for_edge(edge)
        pa, pb = by_pid[pid_a], by_pid[pid_b]
        assert eid in pa["piece/edges"].values()
        assert eid in pb["piece/edges"].values()
        assert shared_edge_reversals_valid(
            pa["piece/contour"], pb["piece/contour"], edge["edge/points"], 1.0
        ), f"Shared-edge reversal mismatch on {eid} ({pid_a} <-> {pid_b})"


def test_t2_piece_contours_within_board_and_outer_borders_flush(
    manifest: dict,
) -> None:
    """Verify all contour points lie in board bounds and outer edges flush."""
    pieces = manifest["puzzle/pieces"]
    for piece in pieces:
        for px, py in piece["piece/contour"]:
            assert -1.0 <= px <= BOARD_WIDTH + 1.0
            assert -1.0 <= py <= BOARD_HEIGHT + 1.0
    border_errors = outer_borders_flush(pieces, float(BOARD_WIDTH), tol=2.0)
    assert not border_errors, f"Outer borders not flush: {border_errors}"


def test_t2_letter_audio_ids_unique_and_well_formed(
    manifest: dict, base_url: str
) -> None:
    """Verify 26 unique audio IDs in A-Z order and served MP3 files 200 OK."""
    letters = manifest["puzzle/letters"]
    by_lid = {item["letter/id"]: item for item in letters}
    ids = [str(by_lid[lid]["letter/audio-id"]) for lid in EXPECTED_LETTERS]
    assert len(set(ids)) == 26
    for lid, aid in zip(EXPECTED_LETTERS, ids):
        assert aid.strip() != "" and aid.lower().endswith(f"-{lid.lower()}")
    mp3s = sorted((DOCS_DIR / "assets" / "audio" / "fr").glob("*.mp3"))[:5]
    assert mp3s, "Expected bundled French MP3 assets under docs/assets/audio/fr"
    for mp3 in mp3s:
        rel = mp3.relative_to(DOCS_DIR).as_posix()
        with urlopen(f"{base_url}/{rel}", timeout=5) as resp:
            assert resp.status == 200 and "audio/mpeg" in resp.headers[
                "Content-Type"
            ]


# --- Group 2: V/W Shared-Piece & Win-Condition Boundaries (3 tests) ---


def test_t2_placing_vw_piece_increments_letters_by_two(
    puzzle_page: Page,
) -> None:
    """Verify placing only p-4-1 (V,W) increments pieces by 1, letters by 2."""
    switch_renderer(puzzle_page, "svg")
    vw_svg = puzzle_page.locator(sel_svg_piece(SHARED_VW_PIECE_ID))
    assert vw_svg.get_attribute("data-letters") == "V,W"
    place_piece_accessible(puzzle_page, SHARED_VW_PIECE_ID)
    prog = read_progress(puzzle_page)
    assert prog["placed_pieces"] == 1
    assert prog["placed_letters"] == 2
    assert prog["status"] == "playing"


def test_t2_24_pieces_without_vw_is_24_letters_not_won(
    puzzle_page: Page,
) -> None:
    """Verify 24 single-letter pieces = 24/26 playing, then V/W wins 25/26."""
    others = [pid for pid in ALL_PIECE_IDS if pid != SHARED_VW_PIECE_ID]
    place_pieces_batch(puzzle_page, others)
    mid = read_progress(puzzle_page)
    assert mid["placed_pieces"] == 24 and mid["placed_letters"] == 24
    assert mid["status"] == "playing"
    victory = puzzle_page.locator(SELECTORS["victory"])
    assert victory.count() == 0 or not victory.first.is_visible()
    place_piece_accessible(puzzle_page, SHARED_VW_PIECE_ID)
    end = read_progress(puzzle_page)
    assert end["placed_pieces"] == 25 and end["placed_letters"] == 26
    assert end["status"] == "won"
    victory.wait_for(state="visible", timeout=5000)


def test_t2_24_pieces_including_vw_is_25_letters_not_won(
    puzzle_page: Page,
) -> None:
    """Verify 24 pieces incl. V/W = 25/26 playing, then p-4-4 Z wins 25/26."""
    others = [pid for pid in ALL_PIECE_IDS if pid != "p-4-4"]
    place_pieces_batch(puzzle_page, others)
    mid = read_progress(puzzle_page)
    assert mid["placed_pieces"] == 24 and mid["placed_letters"] == 25
    assert mid["status"] == "playing"
    victory = puzzle_page.locator(SELECTORS["victory"])
    assert victory.count() == 0 or not victory.first.is_visible()
    place_piece_accessible(puzzle_page, "p-4-4")
    end = read_progress(puzzle_page)
    assert end["placed_pieces"] == 25 and end["placed_letters"] == 26
    assert end["status"] == "won"
    victory.wait_for(state="visible", timeout=5000)


# --- Group 3: Invalid Drop, Wrong Slot & OOB Drag Boundaries (4 tests) ---


def test_t2_wrong_slot_drop_rejected_in_discovery(puzzle_page: Page) -> None:
    """Verify placing p-0-0 into slot p-4-4 is rejected with 0/0 progress."""
    switch_renderer(puzzle_page, "svg")
    place_piece_accessible(puzzle_page, "p-0-0", slot_id="p-4-4")
    prog = read_progress(puzzle_page)
    assert prog["placed_pieces"] == 0 and prog["placed_letters"] == 0
    assert (
        puzzle_page.locator(sel_svg_piece("p-0-0")).get_attribute("data-state")
        == "tray"
    )
    assert (
        puzzle_page.locator(sel_svg_slot("p-4-4")).get_attribute(
            "data-slot-filled"
        )
        == "false"
    )


def test_t2_clicking_slot_without_selected_piece_is_safe_noop(
    puzzle_page: Page,
) -> None:
    """Verify clicking a board slot with no selected piece is a safe no-op."""
    switch_renderer(puzzle_page, "svg")
    puzzle_page.locator(sel_board_slot("p-0-0")).click()
    wait_frames(puzzle_page, 2)
    prog = read_progress(puzzle_page)
    assert prog["placed_pieces"] == 0 and prog["placed_letters"] == 0
    assert (
        puzzle_page.locator(sel_svg_slot("p-0-0")).get_attribute(
            "data-slot-filled"
        )
        == "false"
    )


def test_t2_reclicking_occupied_slot_is_idempotent(puzzle_page: Page) -> None:
    """Verify attempting to place p-0-1 into occupied p-0-0 stays 1/1."""
    switch_renderer(puzzle_page, "svg")
    place_piece_accessible(puzzle_page, "p-0-0")
    place_piece_accessible(puzzle_page, "p-0-1", slot_id="p-0-0")
    prog = read_progress(puzzle_page)
    assert prog["placed_pieces"] == 1 and prog["placed_letters"] == 1
    assert (
        puzzle_page.locator(sel_svg_piece("p-0-0")).get_attribute("data-state")
        == "placed"
    )
    assert (
        puzzle_page.locator(sel_svg_piece("p-0-1")).get_attribute("data-state")
        == "tray"
    )


def test_t2_out_of_bounds_svg_drag_clamps_and_returns_to_tray(
    puzzle_page: Page,
) -> None:
    """Verify dragging p-0-0 outside viewport clamps and stays placeable."""
    switch_renderer(puzzle_page, "svg")
    drag_svg_piece_to_point(puzzle_page, "p-0-0", -80.0, -80.0)
    drag_svg_piece_to_point(puzzle_page, "p-0-0", 1600.0, 1200.0)
    piece = puzzle_page.locator(sel_svg_piece("p-0-0"))
    assert piece.get_attribute("data-state") == "tray"
    box = piece.bounding_box()
    assert box is not None and box["width"] > 0 and box["height"] > 0
    place_piece_accessible(puzzle_page, "p-0-0")
    assert read_progress(puzzle_page)["placed_pieces"] == 1


# --- Group 4: Challenge Mode 90-Degree Rotation Boundaries (3 tests) ---


def test_t2_challenge_mode_rejects_unaligned_piece_placement(
    puzzle_page: Page,
) -> None:
    """Verify Challenge mode rejects an unaligned piece placed at its slot."""
    switch_renderer(puzzle_page, "svg")
    switch_mode(puzzle_page, "challenge")
    unaligned = find_unaligned_piece(puzzle_page)
    before = int(read_progress(puzzle_page)["placed_pieces"])
    assert not try_place_and_check(puzzle_page, unaligned)
    assert int(read_progress(puzzle_page)["placed_pieces"]) == before
    assert (
        puzzle_page.locator(sel_svg_piece(unaligned)).get_attribute(
            "data-state"
        )
        == "tray"
    )


def test_t2_challenge_mode_rotate_wraps_mod_4_and_enables_placement(
    puzzle_page: Page,
) -> None:
    """Verify 4 rotations wrap mod 4 (still rejected) and 1..3 align piece."""
    switch_mode(puzzle_page, "challenge")
    pid = find_unaligned_piece(puzzle_page)
    for _ in range(4):
        puzzle_page.locator(f'[data-tray-piece="{pid}"]').click()
        puzzle_page.locator(sel_action("rotate")).click()
        wait_frames(puzzle_page, 1)
    assert not try_place_and_check(puzzle_page, pid)
    rots = rotate_and_place_piece(puzzle_page, pid)
    assert 1 <= rots <= 3


def test_t2_challenge_mode_rotate_without_selection_is_safe_noop(
    puzzle_page: Page,
) -> None:
    """Verify clicking rotate 4x with no piece selected is a safe no-op."""
    switch_mode(puzzle_page, "challenge")
    rot_btn = puzzle_page.locator(sel_action("rotate"))
    for _ in range(4):
        rot_btn.click()
        wait_frames(puzzle_page, 1)
    prog = read_progress(puzzle_page)
    assert prog["placed_pieces"] == 0 and prog["placed_letters"] == 0


# --- Group 5: Renderer Resilience, Context Loss & Lifecycle (4 tests) ---


def test_t2_rapid_renderer_toggling_webgl_svg_split_webgl(
    puzzle_page: Page,
) -> None:
    """Verify rapid renderer cycling leaves 1 ready non-blank WebGL canvas."""
    for rnd in ("webgl", "svg", "split", "webgl", "split", "svg", "webgl"):
        switch_renderer(puzzle_page, rnd)
    canvases = puzzle_page.locator(SELECTORS["webgl_canvas"])
    assert canvases.count() == 1
    assert canvases.first.get_attribute("data-webgl-ready") == "true"
    stats = image_stats(capture_webgl_image(puzzle_page))
    assert stats["non_blank_ratio"] > 0.5 and stats["rgb_std"] > 10.0


def _dispatch_context_lost(page: Page) -> str | None:
    """Dispatch synthetic webglcontextlost and return data-webgl-ready."""
    canvas = page.locator(SELECTORS["webgl_canvas"])
    canvas.evaluate(
        "el => el.dispatchEvent(new Event('webglcontextlost',"
        " {cancelable: true}))"
    )
    wait_frames(page, 3)
    if canvas.count() == 0:
        return None
    return canvas.first.get_attribute("data-webgl-ready")


def test_t2_webgl_context_lost_graceful_fallback(
    puzzle_page: Page, page_errors: dict
) -> None:
    """Verify webglcontextlost degrades cleanly without uncaught pageerror."""
    switch_renderer(puzzle_page, "webgl")
    page_errors["allow_console_errors"] = True
    ready = _dispatch_context_lost(puzzle_page)
    svg = puzzle_page.locator(SELECTORS["svg_root"])
    svg_shown = svg.count() > 0 and svg.first.is_visible()
    assert svg_shown or ready == "false"
    if not svg_shown:
        switch_renderer(puzzle_page, "svg")
    place_piece_accessible(puzzle_page, "p-0-0")
    assert read_progress(puzzle_page)["placed_pieces"] == 1


def test_t2_repeated_home_puzzle_navigation_disposes_cleanly(
    home_page: Page, base_url: str
) -> None:
    """Verify 3 consecutive Home -> Puzzle (WebGL) -> Back cycles stay clean."""
    for _ in range(3):
        open_puzzle_from_home(home_page, base_url)
        switch_renderer(home_page, "webgl")
        stats = image_stats(capture_webgl_image(home_page))
        assert stats["non_blank_ratio"] > 0.5 and stats["rgb_std"] > 10.0
        home_page.locator(sel_action("back")).click()
        home_page.locator(SELECTORS["open_puzzle"]).wait_for(
            state="visible", timeout=10000
        )


def test_t2_hint_on_last_piece_and_completed_board_is_safe(
    puzzle_page: Page,
) -> None:
    """Verify hint works on last piece and is a safe no-op on won board."""
    place_pieces_batch(puzzle_page, ALL_PIECE_IDS[:-1])
    puzzle_page.locator(sel_action("hint")).click()
    wait_frames(puzzle_page, 2)
    if read_progress(puzzle_page)["placed_pieces"] < 25:
        place_piece_accessible(puzzle_page, ALL_PIECE_IDS[-1])
    assert read_progress(puzzle_page)["status"] == "won"
    puzzle_page.locator(sel_action("hint")).click()
    wait_frames(puzzle_page, 2)
    end = read_progress(puzzle_page)
    assert end["placed_pieces"] == 25 and end["placed_letters"] == 26
    assert end["status"] == "won"


# --- Group 6: Mobile Responsive & Post-Victory Reset Boundaries (3 tests) ---


def test_t2_mobile_375x812_zero_horizontal_overflow(
    mobile_page: Page, base_url: str
) -> None:
    """Verify 375x812 mobile viewport has zero horizontal overflow."""
    open_puzzle_from_home(mobile_page, base_url)
    for rnd in ("svg", "webgl"):
        switch_renderer(mobile_page, rnd)
        assert mobile_page.locator(SELECTORS["puzzle_view"]).is_visible()
        ov = measure_horizontal_overflow(mobile_page)
        assert ov["overflow"] <= 0, f"Overflow in {rnd}: {ov}"


def test_t2_mobile_375x812_touch_targets_at_least_44px(
    mobile_page: Page, base_url: str
) -> None:
    """Verify primary puzzle controls meet >= 44x44 px touch target size."""
    open_puzzle_from_home(mobile_page, base_url)
    controls = [
        *[sel_renderer(r) for r in ("webgl", "svg", "split")],
        *[sel_mode(m) for m in ("discovery", "intermediate", "challenge")],
        *[sel_action(a) for a in ("shuffle", "hint", "back")],
    ]
    boxes = measure_visible_buttons(mobile_page, controls)
    assert len(boxes) == len(controls)
    for item in boxes:
        assert item["width"] >= 44.0 and item["height"] >= 44.0, (
            f"Touch target < 44px: {item}"
        )


def test_t2_victory_banner_clears_on_shuffle(puzzle_page: Page) -> None:
    """Verify shuffling after Victory clears banner and resets to 0/0."""
    place_pieces_batch(puzzle_page, ALL_PIECE_IDS)
    victory = puzzle_page.locator(SELECTORS["victory"])
    victory.wait_for(state="visible", timeout=5000)
    puzzle_page.locator(sel_action("shuffle")).click()
    wait_frames(puzzle_page, 2)
    assert victory.count() == 0 or not victory.first.is_visible()
    prog = read_progress(puzzle_page)
    assert prog["placed_pieces"] == 0 and prog["placed_letters"] == 0
    assert prog["status"] == "playing"
