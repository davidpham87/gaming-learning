"""Tier 4 E2E tests: full real-world scenarios and visual faithfulness audit."""

from __future__ import annotations

from pathlib import Path

from PIL import Image
from playwright.sync_api import Page

from expected_data import (
    ALL_PIECE_IDS,
    BOARD_WEBP_PATH,
    MODE_INTERMEDIATE,
    PAPER_RGB,
    PRINT_RGB,
    SELECTORS,
    SHARED_VW_PIECE_ID,
    TABLE_RGB,
    sel_action,
    sel_svg_slot,
)
from helpers import (
    capture_locator_image,
    capture_webgl_image,
    drag_svg_piece_to_slot,
    ghost_guide_visible,
    is_piece_unplaced,
    is_pressed,
    measure_horizontal_overflow,
    open_puzzle_from_home,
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
from visual_utils import (
    frame_diff_ratio,
    image_stats,
    palette_presence,
    rgb_histogram_similarity,
    save_png_artifact,
)

AUDIT_PALETTE = {
    "paper": PAPER_RGB,
    "print": PRINT_RGB,
    "table": TABLE_RGB,
    "red_ink": (178, 27, 0),
    "green_ink": (88, 117, 14),
}


def _assert_victory_state(page: Page) -> None:
    """Assert 25/25 pieces, 26/26 letters, won status, and visible banner."""
    prog = read_progress(page)
    assert prog["placed_pieces"] == 25 and prog["total_pieces"] == 25
    assert prog["placed_letters"] == 26 and prog["total_letters"] == 26
    assert prog["status"] == "won"
    page.locator(SELECTORS["victory"]).wait_for(state="visible", timeout=5000)


def _capture_webgl_presets(
    page: Page,
) -> tuple[Image.Image, Image.Image]:
    """Capture both WebGL 'top' and 'angled' preset images cleanly."""
    switch_renderer(page, "webgl")
    canvas = page.locator(SELECTORS["webgl_canvas"])
    first_preset = canvas.get_attribute("data-camera-preset")
    first_img = capture_webgl_image(page)
    page.locator(sel_action("toggle-camera")).click()
    wait_frames(page, 4)
    second_preset = canvas.get_attribute("data-camera-preset")
    second_img = capture_webgl_image(page)
    assert {first_preset, second_preset} == {"angled", "top"}
    if first_preset == "top":
        return first_img, second_img
    return second_img, first_img


def _assert_faithful_render(
    img: Image.Image, ref_img: Image.Image, label: str
) -> None:
    """Assert non-blank coverage, palette richness, and histogram fidelity."""
    stats = image_stats(img)
    assert stats["non_blank_ratio"] > 0.6, f"{label} blank: {stats}"
    assert stats["rgb_std"] > 15.0, f"{label} low variance: {stats}"
    assert stats["unique_colors"] > 200, f"{label} low color count: {stats}"
    pal = palette_presence(img, AUDIT_PALETTE, tol=75.0)
    assert pal["paper"] > 0.05, f"{label} missing cream paper: {pal}"
    assert pal["print"] + pal["red_ink"] + pal["green_ink"] > 0.01, (
        f"{label} missing letter/art ink hues: {pal}"
    )
    sim = rgb_histogram_similarity(img, ref_img)
    assert sim > 0.45, f"{label} histogram similarity too low ({sim:.3f})"


def test_t4_full_25_piece_svg_victory_playthrough(
    home_page: Page, base_url: str
) -> None:
    """Play a full 25-piece / 26-letter Discovery SVG game to Victory."""
    open_puzzle_from_home(home_page, base_url)
    switch_renderer(home_page, "svg")
    drag_svg_piece_to_slot(home_page, "p-0-0")
    drag_svg_piece_to_slot(home_page, "p-0-1")
    before_vw = int(read_progress(home_page)["placed_letters"])
    place_piece_accessible(home_page, SHARED_VW_PIECE_ID)
    assert int(read_progress(home_page)["placed_letters"]) == before_vw + 2
    done = {"p-0-0", "p-0-1", SHARED_VW_PIECE_ID}
    place_pieces_batch(home_page, [p for p in ALL_PIECE_IDS if p not in done])
    _assert_victory_state(home_page)
    slot_sel = f'{SELECTORS["svg_slots"]}[data-slot-filled="true"]'
    assert home_page.locator(slot_sel).count() == 25
    svg_img = capture_locator_image(home_page.locator(SELECTORS["svg_root"]))
    stats = image_stats(svg_img)
    assert stats["non_blank_ratio"] > 0.6 and stats["unique_colors"] > 200


def test_t4_full_25_piece_webgl_victory_playthrough_with_pixel_diff(
    puzzle_page: Page,
) -> None:
    """Play a full 25-piece WebGL 3D game verifying pixel diffs per wave."""
    switch_renderer(puzzle_page, "webgl")
    img_0 = capture_webgl_image(puzzle_page)
    place_pieces_batch(puzzle_page, ALL_PIECE_IDS[:5])
    img_5 = capture_webgl_image(puzzle_page)
    assert frame_diff_ratio(img_0, img_5) > 0.005
    place_pieces_batch(puzzle_page, ALL_PIECE_IDS[5:15])
    img_15 = capture_webgl_image(puzzle_page)
    assert frame_diff_ratio(img_5, img_15) > 0.005
    place_pieces_batch(puzzle_page, ALL_PIECE_IDS[15:])
    img_25 = capture_webgl_image(puzzle_page)
    assert frame_diff_ratio(img_15, img_25) > 0.005
    _assert_victory_state(puzzle_page)


def test_t4_mixed_webgl_svg_split_dc_inspection_session(
    puzzle_page: Page,
) -> None:
    """Simulate educator session across WebGL, Split+D&C overlay, and SVG."""
    switch_renderer(puzzle_page, "webgl")
    puzzle_page.locator(sel_action("toggle-camera")).click()
    place_pieces_batch(puzzle_page, ALL_PIECE_IDS[:5])
    switch_renderer(puzzle_page, "split")
    puzzle_page.locator(sel_action("toggle-split-tree")).click()
    puzzle_page.locator(SELECTORS["split_overlay"]).wait_for(state="visible")
    mid_wave = ("p-3-1", "p-3-2", SHARED_VW_PIECE_ID, "p-1-0", "p-1-1")
    place_pieces_batch(puzzle_page, mid_wave)
    switch_renderer(puzzle_page, "svg")
    puzzle_page.locator(sel_action("toggle-hints")).click()
    placed = set(ALL_PIECE_IDS[:5]) | set(mid_wave)
    rest = [pid for pid in ALL_PIECE_IDS if pid not in placed]
    place_pieces_batch(puzzle_page, rest)
    _assert_victory_state(puzzle_page)
    puzzle_page.locator(sel_action("back")).click()
    puzzle_page.locator(SELECTORS["open_puzzle"]).wait_for(state="visible")


def test_t4_mobile_390x844_child_discovery_session(
    mobile_page: Page, base_url: str
) -> None:
    """Simulate child Discovery session on 390x844 touch mobile viewport."""
    mobile_page.set_viewport_size({"width": 390, "height": 844})
    open_puzzle_from_home(mobile_page, base_url)
    switch_renderer(mobile_page, "svg")
    assert measure_horizontal_overflow(mobile_page)["overflow"] <= 0
    mobile_page.locator(sel_action("hint")).click()
    wait_frames(mobile_page, 2)
    wave = ("p-0-0", SHARED_VW_PIECE_ID, "p-0-1", "p-1-0", "p-2-0", "p-4-4")
    todo = [pid for pid in wave if is_piece_unplaced(mobile_page, pid)]
    place_pieces_batch(mobile_page, todo)
    wait_frames(mobile_page, 3)
    prog = read_progress(mobile_page)
    assert int(prog["placed_pieces"]) >= 6 and int(prog["placed_letters"]) >= 7
    assert read_audio_spy(mobile_page)["total"] > 0
    switch_renderer(mobile_page, "webgl")
    assert measure_horizontal_overflow(mobile_page)["overflow"] <= 0


def test_t4_challenge_mode_full_25_piece_victory_with_rotations(
    puzzle_page: Page,
) -> None:
    """Complete all 25 pieces in Challenge mode using 90-degree rotations."""
    switch_mode(puzzle_page, "challenge")
    total_rotations = 0
    for pid in ALL_PIECE_IDS:
        total_rotations += rotate_and_place_piece(puzzle_page, pid)
    assert total_rotations > 0, "Expected non-zero rotations in Challenge mode"
    _assert_victory_state(puzzle_page)


def _save_audit_proofs(
    artifact_dir: Path,
    svg_img: Image.Image,
    gl_top: Image.Image,
    gl_angled: Image.Image,
    ref_img: Image.Image,
) -> None:
    """Persist visual faithfulness audit PNGs to artifact_dir."""
    save_png_artifact(svg_img, artifact_dir, "assembled_svg.png")
    save_png_artifact(gl_top, artifact_dir, "assembled_webgl_top.png")
    save_png_artifact(gl_angled, artifact_dir, "assembled_webgl_angled.png")
    save_png_artifact(ref_img, artifact_dir, "reference_board.png")


def test_t4_visual_faithfulness_audit_against_reference_webp(
    puzzle_page: Page, artifact_dir: Path
) -> None:
    """Audit assembled SVG and WebGL renders vs alphabet-board.webp."""
    place_pieces_batch(puzzle_page, ALL_PIECE_IDS)
    _assert_victory_state(puzzle_page)
    switch_renderer(puzzle_page, "svg")
    svg_img = capture_locator_image(puzzle_page.locator(SELECTORS["svg_root"]))
    gl_top, gl_angled = _capture_webgl_presets(puzzle_page)
    with Image.open(BOARD_WEBP_PATH) as ref:
        ref.load()
        ref_img = ref.copy()
    _save_audit_proofs(artifact_dir, svg_img, gl_top, gl_angled, ref_img)
    _assert_faithful_render(svg_img, ref_img, "SVG")
    _assert_faithful_render(gl_top, ref_img, "WebGL top")
    ang = image_stats(gl_angled)
    assert ang["non_blank_ratio"] > 0.6 and ang["unique_colors"] > 200


def _assert_intermediate_blank_start(page: Page) -> None:
    """Assert Intermediate starts blank with 0-deg pieces and no rotate."""
    assert is_pressed(page, MODE_INTERMEDIATE)
    assert not ghost_guide_visible(page)
    assert not is_pressed(page, sel_action("toggle-hints"))
    assert page.locator(sel_action("rotate")).count() == 0
    rots = unplaced_rotations(page)
    assert len(rots) == 25 and set(rots.values()) == {0}


def _assert_intermediate_victory(page: Page) -> None:
    """Assert Intermediate mode victory, 25 filled slots, and non-blank SVG."""
    _assert_victory_state(page)
    assert is_pressed(page, MODE_INTERMEDIATE)
    slot_sel = f'{SELECTORS["svg_slots"]}[data-slot-filled="true"]'
    assert page.locator(slot_sel).count() == 25
    svg_img = capture_locator_image(page.locator(SELECTORS["svg_root"]))
    assert image_stats(svg_img)["non_blank_ratio"] > 0.6


def _play_intermediate_webgl_wave(
    page: Page, wave: tuple[str, ...]
) -> None:
    """Switch to WebGL, place a wave of pieces, and assert pixel diff."""
    switch_renderer(page, "webgl")
    gl_before = capture_webgl_image(page)
    place_pieces_batch(page, wave)
    assert frame_diff_ratio(gl_before, capture_webgl_image(page)) > 0.005


def test_t4_intermediate_mode_full_25_piece_blank_board_victory(
    home_page: Page, base_url: str
) -> None:
    """Play full 25-piece Intermediate blank-board session to Victory."""
    open_puzzle_from_home(home_page, base_url)
    switch_renderer(home_page, "svg")
    switch_mode(home_page, "intermediate")
    _assert_intermediate_blank_start(home_page)
    drag_svg_piece_to_slot(home_page, "p-0-0")
    drag_svg_piece_to_slot(home_page, "p-0-1")
    place_piece_accessible(home_page, SHARED_VW_PIECE_ID)
    prog = read_progress(home_page)
    assert prog["placed_pieces"] == 3 and prog["placed_letters"] == 4
    mid_wave = ALL_PIECE_IDS[5:10]
    _play_intermediate_webgl_wave(home_page, mid_wave)
    switch_renderer(home_page, "svg")
    assert not ghost_guide_visible(home_page)
    done = {"p-0-0", "p-0-1", SHARED_VW_PIECE_ID, *mid_wave}
    place_pieces_batch(home_page, [p for p in ALL_PIECE_IDS if p not in done])
    _assert_intermediate_victory(home_page)

