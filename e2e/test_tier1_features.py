"""Tier 1 E2E tests: focused coverage of all core Alphabet Puzzle features."""

from __future__ import annotations

import re

from PIL import Image
from playwright.sync_api import Page

from expected_data import (
    ALL_PIECE_IDS,
    BOARD_AREA,
    BOARD_HEIGHT,
    BOARD_WEBP_PATH,
    BOARD_WIDTH,
    EXPECTED_BOARD,
    EXPECTED_EDGES,
    EXPECTED_LETTERS,
    NOMINAL_PIECE_AREA,
    PAPER_RGB,
    PIECE_EXPECTED_LABEL,
    PIECE_EXPECTED_LETTERS,
    PRINT_RGB,
    PUZZLE_COLS,
    PUZZLE_ID,
    PUZZLE_ROWS,
    PUZZLE_VERSION,
    SELECTORS,
    TABLE_RGB,
    TOP_LEVEL_KEYS,
    sel_action,
    sel_mode,
    sel_renderer,
    sel_svg_piece,
    sel_svg_slot,
)
from helpers import (
    capture_locator_image,
    capture_webgl_image,
    drag_svg_piece_to_slot,
    open_puzzle_from_home,
    place_piece_accessible,
    place_pieces_batch,
    read_audio_spy,
    read_progress,
    switch_mode,
    switch_renderer,
    wait_frames,
)
from manifest_utils import (
    assert_letter_record_valid,
    assert_piece_record_valid,
    signed_tab_protrusion,
    validate_split_tree,
)
from visual_utils import (
    frame_diff_ratio,
    image_stats,
    is_srgb_not_display_p3,
    median_rgb,
    palette_presence,
    right_border_wood_ratio,
)

NUM_RE = re.compile(r"-?\d+(?:\.\d+)?")


# --- Group A: D&C Manifest & Asset Completeness (6 tests) ---


def test_t1_manifest_top_level_and_board_contract(manifest: dict) -> None:
    """Verify all 9 top-level manifest keys and 8 board metadata values."""
    for key in TOP_LEVEL_KEYS:
        assert key in manifest, f"Missing top-level key: {key}"
    assert manifest["puzzle/version"] == PUZZLE_VERSION
    assert manifest["puzzle/id"] == PUZZLE_ID
    assert manifest["puzzle/rows"] == PUZZLE_ROWS
    assert manifest["puzzle/cols"] == PUZZLE_COLS
    board = manifest["puzzle/board"]
    for bkey, expected in EXPECTED_BOARD.items():
        actual = board.get(bkey)
        if isinstance(expected, str) and expected.startswith("#"):
            assert str(actual).lower() == expected
        else:
            assert actual == expected, f"{bkey}: {actual} != {expected}"


def test_t1_manifest_25_pieces_and_area_conservation(manifest: dict) -> None:
    """Verify 25 pieces, bboxes, shoelace area, uniform winding, and sum."""
    pieces = manifest["puzzle/pieces"]
    assert len(pieces) == 25
    assert {p["piece/id"] for p in pieces} == set(ALL_PIECE_IDS)
    areas: list[float] = []
    signs: set[int] = set()
    for piece in pieces:
        pid = piece["piece/id"]
        area, s_area = assert_piece_record_valid(
            piece,
            PIECE_EXPECTED_LETTERS[pid],
            PIECE_EXPECTED_LABEL[pid],
            float(BOARD_WIDTH),
            NOMINAL_PIECE_AREA,
        )
        areas.append(area)
        signs.add(1 if s_area > 0 else -1)
    assert len(signs) == 1, "Piece contours must share uniform winding"
    assert abs(sum(areas) - BOARD_AREA) / BOARD_AREA < 0.001


def test_t1_manifest_26_letters_colors_and_words(manifest: dict) -> None:
    """Verify all 26 letters A-Z, cursive hexes, V/W lower=nil, and words."""
    letters = manifest["puzzle/letters"]
    assert len(letters) == 26
    assert {item["letter/id"] for item in letters} == set(EXPECTED_LETTERS)
    audio_ids = [
        assert_letter_record_valid(
            item, EXPECTED_LETTERS[item["letter/id"]], float(BOARD_WIDTH)
        )
        for item in letters
    ]
    assert len(set(audio_ids)) == 26


def test_t1_manifest_40_edges_truth_table(manifest: dict) -> None:
    """Verify 40 internal edges match tab directions, order, and protrusion."""
    edges = manifest["puzzle/edges"]
    assert len(edges) == 40
    assert {e["edge/id"] for e in edges} == set(EXPECTED_EDGES)
    for edge in edges:
        eid = edge["edge/id"]
        tab_dir = edge["edge/tab-dir"]
        pts = edge["edge/points"]
        assert tab_dir == EXPECTED_EDGES[eid], f"{eid} tab-dir {tab_dir}"
        orient = edge["edge/orientation"]
        if eid.startswith("h-"):
            assert orient == "horizontal" and pts[-1][0] > pts[0][0]
        else:
            assert orient == "vertical" and pts[-1][1] > pts[0][1]
        protrusion = signed_tab_protrusion(pts, tab_dir)
        assert 35.0 <= protrusion <= 165.0, f"{eid} protrusion {protrusion:.1f}"


def test_t1_manifest_split_tree_dc_structure(manifest: dict) -> None:
    """Verify recursive Grid-BSP split tree has 24 splits and 25 leaves."""
    result = validate_split_tree(manifest["puzzle/split-tree"])
    assert not result["errors"], f"Split tree errors: {result['errors']}"
    assert result["internal_count"] == 24
    assert result["leaf_ids"] == set(ALL_PIECE_IDS)


def test_t1_board_webp_asset_srgb_dimensions_and_palette() -> None:
    """Verify alphabet-board.webp is 2048x2048 sRGB with trimmed wood edge."""
    assert BOARD_WEBP_PATH.is_file(), f"Missing {BOARD_WEBP_PATH}"
    with Image.open(BOARD_WEBP_PATH) as img:
        img.load()
        assert img.format == "WEBP"
        assert img.size == (BOARD_WIDTH, BOARD_HEIGHT)
        assert img.mode in ("RGB", "RGBA")
        assert is_srgb_not_display_p3(img), "Board WebP still Display P3"
        med = median_rgb(img)
        for ch, ref in zip(med, PAPER_RGB):
            assert abs(ch - ref) <= 35, f"Median {med} too far from paper"
        stats = image_stats(img)
        assert stats["rgb_std"] > 25.0 and stats["unique_colors"] > 500
        assert right_border_wood_ratio(img) < 0.25


# --- Group B: Navigation & View Lifecycle (5 tests) ---


def test_t1_home_has_puzzle_shortcut_and_opens_view(
    home_page: Page, base_url: str
) -> None:
    """Verify Home displays [data-open-puzzle] and opens [data-puzzle-view]."""
    open_puzzle_from_home(home_page, base_url)
    assert home_page.locator(SELECTORS["puzzle_view"]).is_visible()


def test_t1_puzzle_loads_manifest_and_webp_over_http(
    home_page: Page, base_url: str
) -> None:
    """Verify EDN manifest and board WebP load 200 OK with zero 4xx/5xx."""
    seen: list[tuple[str, int]] = []
    home_page.on("response", lambda r: seen.append((r.url, r.status)))
    open_puzzle_from_home(home_page, base_url)
    switch_renderer(home_page, "svg")
    bad = [(u, s) for u, s in seen if s >= 400]
    assert not bad, f"HTTP asset failure(s): {bad}"
    assert any("alphabet-puzzle.edn" in u and s == 200 for u, s in seen)
    assert any("alphabet-board.webp" in u and s == 200 for u, s in seen)


def test_t1_initial_progress_readout_contract(puzzle_page: Page) -> None:
    """Verify initial progress is 0/25 pieces, 0/26 letters, playing."""
    prog = read_progress(puzzle_page)
    assert prog == {
        "placed_pieces": 0,
        "total_pieces": 25,
        "placed_letters": 0,
        "total_letters": 26,
        "status": "playing",
    }
    victory = puzzle_page.locator(SELECTORS["victory"])
    assert victory.count() == 0 or not victory.first.is_visible()


def test_t1_all_contracted_controls_present_and_accessible(
    puzzle_page: Page,
) -> None:
    """Verify renderer, mode, action controls, 25 tray pieces, and 25 slots."""
    for rnd in ("webgl", "svg", "split"):
        assert puzzle_page.locator(sel_renderer(rnd)).is_visible()
    for mode in ("discovery", "intermediate", "challenge"):
        assert puzzle_page.locator(sel_mode(mode)).is_visible()
    for act in ("shuffle", "hint", "toggle-hints", "toggle-split-tree", "back"):
        assert puzzle_page.locator(sel_action(act)).is_visible()
    assert puzzle_page.locator(SELECTORS["tray_pieces"]).count() == 25
    assert puzzle_page.locator(SELECTORS["board_slots"]).count() == 25


def test_t1_back_navigation_returns_to_home_cleanly(puzzle_page: Page) -> None:
    """Verify clicking back returns from puzzle view to Home cleanly."""
    puzzle_page.locator(sel_action("back")).click()
    puzzle_page.locator(SELECTORS["open_puzzle"]).wait_for(
        state="visible", timeout=10000
    )
    assert puzzle_page.locator(SELECTORS["puzzle_view"]).count() == 0 or (
        not puzzle_page.locator(SELECTORS["puzzle_view"]).first.is_visible()
    )


# --- Group C: SVG Renderer Fidelity (5 tests) ---


def test_t1_svg_renderer_renders_25_clipped_pieces_and_slots(
    puzzle_page: Page,
) -> None:
    """Verify SVG board renders 25 pieces, 25 slots, clipPaths, and WebP."""
    switch_renderer(puzzle_page, "svg")
    svg = puzzle_page.locator(SELECTORS["svg_root"])
    tray_sel = f'{SELECTORS["svg_pieces"]}[data-state="tray"]'
    slot_sel = f'{SELECTORS["svg_slots"]}[data-slot-filled="false"]'
    assert svg.locator(tray_sel).count() == 25
    assert svg.locator(slot_sel).count() == 25
    assert svg.locator("clipPath").count() >= 25
    hrefs = svg.locator("image").evaluate_all(
        "els => els.map(e => e.getAttribute('href') || "
        "e.getAttribute('xlink:href') || '')"
    )
    assert any("alphabet-board.webp" in h for h in hrefs)


def test_t1_svg_piece_clip_paths_have_non_rectangular_jigsaw_tabs(
    puzzle_page: Page,
) -> None:
    """Verify SVG clipPaths use non-rectangular interlocking tabs and rims."""
    switch_renderer(puzzle_page, "svg")
    svg = puzzle_page.locator(SELECTORS["svg_root"])
    shapes = svg.locator("clipPath path, clipPath polygon").evaluate_all(
        "els => els.map(e => e.getAttribute('d') || "
        "e.getAttribute('points') || '')"
    )
    rich = [s for s in shapes if len(NUM_RE.findall(s)) >= 24]
    assert len(rich) >= 20, f"Expected interlocking clipPaths, got {len(rich)}"
    strokes = svg.locator(
        f'{SELECTORS["svg_pieces"]} path, {SELECTORS["svg_pieces"]} polygon'
    ).count()
    assert strokes >= 25


def test_t1_svg_accessible_click_placement_updates_dom_and_progress(
    puzzle_page: Page,
) -> None:
    """Verify accessible tray+slot click places p-0-0 in SVG and progress."""
    switch_renderer(puzzle_page, "svg")
    place_piece_accessible(puzzle_page, "p-0-0")
    piece = puzzle_page.locator(sel_svg_piece("p-0-0"))
    slot = puzzle_page.locator(sel_svg_slot("p-0-0"))
    assert piece.get_attribute("data-state") == "placed"
    assert piece.get_attribute("data-letters") == "A"
    assert slot.get_attribute("data-slot-filled") == "true"
    prog = read_progress(puzzle_page)
    assert prog["placed_pieces"] == 1 and prog["placed_letters"] == 1


def test_t1_svg_pointer_drag_and_drop_places_piece(puzzle_page: Page) -> None:
    """Verify real Playwright mouse drag-and-drop snaps p-0-1 into its slot."""
    switch_renderer(puzzle_page, "svg")
    drag_svg_piece_to_slot(puzzle_page, "p-0-1")
    piece = puzzle_page.locator(sel_svg_piece("p-0-1"))
    slot = puzzle_page.locator(sel_svg_slot("p-0-1"))
    assert piece.get_attribute("data-state") == "placed"
    assert slot.get_attribute("data-slot-filled") == "true"
    assert read_progress(puzzle_page)["placed_pieces"] == 1


def test_t1_svg_screenshot_renders_non_blank_faithful_colors(
    puzzle_page: Page,
) -> None:
    """Verify rendered SVG screenshot has photo colors, not blank/wireframe."""
    switch_renderer(puzzle_page, "svg")
    img = capture_locator_image(puzzle_page.locator(SELECTORS["svg_root"]))
    stats = image_stats(img)
    assert stats["non_blank_ratio"] > 0.5
    assert stats["rgb_std"] > 15.0 and stats["unique_colors"] > 150
    pal = palette_presence(
        img, {"paper": PAPER_RGB, "table": TABLE_RGB, "print": PRINT_RGB}
    )
    assert pal["paper"] + pal["table"] > 0.15


# --- Group D: WebGL 3D Renderer Fidelity (5 tests) ---


def test_t1_webgl_canvas_mounts_ready_with_drawing_buffer(
    puzzle_page: Page,
) -> None:
    """Verify WebGL canvas mounts visible, ready, and with valid preset."""
    switch_renderer(puzzle_page, "webgl")
    canvas = puzzle_page.locator(SELECTORS["webgl_canvas"])
    box = canvas.bounding_box()
    assert box is not None and box["width"] > 100 and box["height"] > 100
    assert canvas.get_attribute("data-webgl-ready") == "true"
    assert canvas.get_attribute("data-camera-preset") in {"angled", "top"}


def test_t1_webgl_renders_non_blank_3d_scene_pixels(puzzle_page: Page) -> None:
    """Verify preserveDrawingBuffer toDataURL yields rich 3D WebGL pixels."""
    switch_renderer(puzzle_page, "webgl")
    img = capture_webgl_image(puzzle_page)
    stats = image_stats(img)
    assert stats["opaque_ratio"] > 0.8
    assert stats["non_blank_ratio"] > 0.5
    assert stats["rgb_std"] > 12.0 and stats["unique_colors"] > 100


def test_t1_webgl_camera_preset_toggle_changes_3d_projection(
    puzzle_page: Page,
) -> None:
    """Verify toggle-camera flips preset and changes rendered WebGL frame."""
    switch_renderer(puzzle_page, "webgl")
    canvas = puzzle_page.locator(SELECTORS["webgl_canvas"])
    preset_before = canvas.get_attribute("data-camera-preset")
    img_before = capture_webgl_image(puzzle_page)
    puzzle_page.locator(sel_action("toggle-camera")).click()
    wait_frames(puzzle_page, 4)
    preset_after = canvas.get_attribute("data-camera-preset")
    assert preset_after != preset_before
    assert preset_after in {"angled", "top"}
    img_after = capture_webgl_image(puzzle_page)
    assert frame_diff_ratio(img_before, img_after) > 0.02
    puzzle_page.locator(sel_action("toggle-camera")).click()
    wait_frames(puzzle_page, 3)
    assert canvas.get_attribute("data-camera-preset") == preset_before


def test_t1_webgl_piece_placement_updates_3d_frame_and_progress(
    puzzle_page: Page,
) -> None:
    """Verify placing 3 pieces in WebGL updates progress and 3D canvas."""
    switch_renderer(puzzle_page, "webgl")
    baseline = capture_webgl_image(puzzle_page)
    place_pieces_batch(puzzle_page, ("p-0-0", "p-0-1", "p-0-2"))
    prog = read_progress(puzzle_page)
    assert prog["placed_pieces"] == 3 and prog["placed_letters"] == 3
    updated = capture_webgl_image(puzzle_page)
    assert frame_diff_ratio(baseline, updated) > 0.005


def test_t1_split_view_renders_webgl_and_svg_simultaneously(
    puzzle_page: Page,
) -> None:
    """Verify split renderer shows both WebGL canvas and SVG board at once."""
    switch_renderer(puzzle_page, "split")
    canvas_box = puzzle_page.locator(SELECTORS["webgl_canvas"]).bounding_box()
    svg_box = puzzle_page.locator(SELECTORS["svg_root"]).bounding_box()
    assert canvas_box is not None and canvas_box["width"] > 80
    assert svg_box is not None and svg_box["width"] > 80


# --- Group E: Gameplay Controls, Modes, D&C Overlay & Audio (6 tests) ---


def test_t1_shuffle_resets_progress_and_returns_pieces_to_tray(
    puzzle_page: Page,
) -> None:
    """Verify shuffle resets placed pieces back to tray and 0/0 progress."""
    switch_renderer(puzzle_page, "svg")
    place_pieces_batch(puzzle_page, ("p-0-0", "p-0-1"))
    assert read_progress(puzzle_page)["placed_pieces"] == 2
    puzzle_page.locator(sel_action("shuffle")).click()
    wait_frames(puzzle_page, 2)
    prog = read_progress(puzzle_page)
    assert prog["placed_pieces"] == 0 and prog["placed_letters"] == 0
    assert prog["status"] == "playing"
    assert puzzle_page.locator(sel_svg_piece("p-0-0")).get_attribute(
        "data-state"
    ) == "tray"


def test_t1_hint_action_produces_observable_guidance_or_placement(
    puzzle_page: Page,
) -> None:
    """Verify clicking hint either places 1 piece or visibly updates board."""
    switch_renderer(puzzle_page, "svg")
    svg = puzzle_page.locator(SELECTORS["svg_root"])
    before_p = int(read_progress(puzzle_page)["placed_pieces"])
    before_html = svg.inner_html()
    before_img = capture_locator_image(svg)
    puzzle_page.locator(sel_action("hint")).click()
    wait_frames(puzzle_page, 3)
    delta = int(read_progress(puzzle_page)["placed_pieces"]) - before_p
    diff = frame_diff_ratio(before_img, capture_locator_image(svg))
    assert delta == 1 or svg.inner_html() != before_html or diff > 0.001


def test_t1_toggle_hints_reversibly_toggles_ghost_guides(
    puzzle_page: Page,
) -> None:
    """Verify toggle-hints changes SVG ghost guides and toggles back."""
    switch_renderer(puzzle_page, "svg")
    svg = puzzle_page.locator(SELECTORS["svg_root"])
    base_html, base_img = svg.inner_html(), capture_locator_image(svg)
    btn = puzzle_page.locator(sel_action("toggle-hints"))
    btn.click()
    wait_frames(puzzle_page, 2)
    tog_html, tog_img = svg.inner_html(), capture_locator_image(svg)
    tog_diff = frame_diff_ratio(base_img, tog_img)
    assert tog_html != base_html or tog_diff > 0.001
    btn.click()
    wait_frames(puzzle_page, 2)
    rest_diff = frame_diff_ratio(base_img, capture_locator_image(svg))
    assert svg.inner_html() == base_html or rest_diff < tog_diff


def test_t1_dc_split_tree_overlay_toggle_displays_cut_lines(
    puzzle_page: Page,
) -> None:
    """Verify D&C split-tree overlay toggles on with cut lines and off."""
    switch_renderer(puzzle_page, "svg")
    overlay = puzzle_page.locator(SELECTORS["split_overlay"])
    assert overlay.count() == 0 or not overlay.first.is_visible()
    btn = puzzle_page.locator(sel_action("toggle-split-tree"))
    btn.click()
    overlay.wait_for(state="visible", timeout=5000)
    assert overlay.locator("path, polyline, line").count() >= 1
    btn.click()
    wait_frames(puzzle_page, 2)
    assert overlay.count() == 0 or not overlay.first.is_visible()


def test_t1_difficulty_mode_switch_discovery_and_challenge(
    puzzle_page: Page,
) -> None:
    """Verify switching to challenge exposes rotate control and returns."""
    switch_mode(puzzle_page, "challenge")
    rot_btn = puzzle_page.locator(sel_action("rotate"))
    rot_btn.wait_for(state="visible", timeout=5000)
    assert rot_btn.is_enabled()
    switch_mode(puzzle_page, "discovery")
    place_piece_accessible(puzzle_page, "p-0-0")
    assert read_progress(puzzle_page)["placed_pieces"] == 1


def test_t1_audio_and_sfx_trigger_without_errors_on_placement(
    puzzle_page: Page,
) -> None:
    """Verify placing p-0-0 triggers W3C audio/SFX or MP3 with zero 404s."""
    mp3_statuses: list[int] = []
    puzzle_page.on(
        "response",
        lambda r: mp3_statuses.append(r.status) if ".mp3" in r.url else None,
    )
    place_piece_accessible(puzzle_page, "p-0-0")
    wait_frames(puzzle_page, 4)
    spy = read_audio_spy(puzzle_page)
    assert all(st < 400 for st in mp3_statuses), f"Audio fail: {mp3_statuses}"
    assert spy["total"] > 0 or any(st == 200 for st in mp3_statuses)
