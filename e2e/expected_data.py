"""Pure ground-truth constants and selector contracts for Puzzle E2E."""

from __future__ import annotations

from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parent.parent
DOCS_DIR = REPO_ROOT / "docs"
MANIFEST_PATH = DOCS_DIR / "assets" / "puzzles" / "alphabet-puzzle.edn"
BOARD_WEBP_PATH = DOCS_DIR / "assets" / "puzzles" / "alphabet-board.webp"

PUZZLE_VERSION = 1
PUZZLE_ID = "french-alphabet-5x5"
PUZZLE_ROWS = 5
PUZZLE_COLS = 5
BOARD_WIDTH = 2048
BOARD_HEIGHT = 2048
BOARD_AREA = float(BOARD_WIDTH * BOARD_HEIGHT)
NOMINAL_PIECE_AREA = BOARD_AREA / 25.0
NOMINAL_CELL_SIZE = BOARD_WIDTH / 5.0

TOP_LEVEL_KEYS = (
    "puzzle/version",
    "puzzle/id",
    "puzzle/rows",
    "puzzle/cols",
    "puzzle/board",
    "puzzle/split-tree",
    "puzzle/edges",
    "puzzle/pieces",
    "puzzle/letters",
)

EXPECTED_BOARD = {
    "board/width": BOARD_WIDTH,
    "board/height": BOARD_HEIGHT,
    "board/image-url": "./assets/puzzles/alphabet-board.webp",
    "board/source-crop": [4, 0, 3972, 3964],
    "board/paper-hex": "#d6cdc1",
    "board/cardboard-hex": "#8d7b60",
    "board/table-hex": "#9e6f41",
    "board/print-hex": "#225786",
}

PAPER_RGB = (214, 205, 193)
CARDBOARD_RGB = (141, 123, 96)
TABLE_RGB = (158, 111, 65)
PRINT_RGB = (34, 87, 134)

HORIZONTAL_EDGES: dict[str, str] = {
    "h-0-0": "up",
    "h-0-1": "down",
    "h-0-2": "up",
    "h-0-3": "down",
    "h-0-4": "down",
    "h-1-0": "up",
    "h-1-1": "down",
    "h-1-2": "down",
    "h-1-3": "down",
    "h-1-4": "down",
    "h-2-0": "down",
    "h-2-1": "down",
    "h-2-2": "down",
    "h-2-3": "up",
    "h-2-4": "up",
    "h-3-0": "down",
    "h-3-1": "up",
    "h-3-2": "down",
    "h-3-3": "down",
    "h-3-4": "down",
}

VERTICAL_EDGES: dict[str, str] = {
    "v-0-0": "right",
    "v-0-1": "left",
    "v-0-2": "left",
    "v-0-3": "right",
    "v-1-0": "right",
    "v-1-1": "right",
    "v-1-2": "right",
    "v-1-3": "left",
    "v-2-0": "right",
    "v-2-1": "left",
    "v-2-2": "right",
    "v-2-3": "left",
    "v-3-0": "right",
    "v-3-1": "right",
    "v-3-2": "right",
    "v-3-3": "left",
    "v-4-0": "left",
    "v-4-1": "right",
    "v-4-2": "left",
    "v-4-3": "left",
}

EXPECTED_EDGES: dict[str, str] = {**HORIZONTAL_EDGES, **VERTICAL_EDGES}

ALL_PIECE_IDS: tuple[str, ...] = tuple(
    f"p-{r}-{c}" for r in range(PUZZLE_ROWS) for c in range(PUZZLE_COLS)
)

SHARED_VW_PIECE_ID = "p-4-1"
QR_TEAR_EDGE_ID = "v-3-1"

# (id, piece_id, lower, cursive_hex, anchor_words, audio_id)
_LETTER_SPECS: tuple[
    tuple[str, str, str | None, str, tuple[str, ...], str], ...
] = (
    ("A", "p-0-0", "a", "#a32c15",
     ("abeille", "avion", "arbre"), "ex-fr-alphabet-01-a"),
    ("B", "p-0-1", "b", "#116797",
     ("botte", "baleine"), "ex-fr-alphabet-02-b"),
    ("C", "p-0-2", "c", "#be5b14",
     ("canard", "carotte"), "ex-fr-alphabet-03-c"),
    ("D", "p-0-3", "d", "#5e7425",
     ("dé", "dauphin"), "ex-fr-alphabet-04-d"),
    ("E", "p-0-4", "e", "#ba4221",
     ("escargot", "éléphant"), "ex-fr-alphabet-05-e"),
    ("F", "p-1-0", "f", "#b33359",
     ("feuille", "fromage", "faon"), "ex-fr-alphabet-06-f"),
    ("G", "p-1-1", "g", "#b73617",
     ("girafe", "grenouille"), "ex-fr-alphabet-07-g"),
    ("H", "p-1-2", "h", "#b72e17",
     ("hélicoptère", "hippopotame"), "ex-fr-alphabet-08-h"),
    ("I", "p-1-3", "i", "#1e70a1",
     ("iris", "igloo"), "ex-fr-alphabet-09-i"),
    ("J", "p-1-4", "j", "#bc3521",
     ("jambon", "jockey"), "ex-fr-alphabet-10-j"),
    ("K", "p-2-0", "k", "#b43619",
     ("kart", "koala"), "ex-fr-alphabet-11-k"),
    ("L", "p-2-1", "l", "#3a5b23",
     ("lapin", "lune", "lion"), "ex-fr-alphabet-12-l"),
    ("M", "p-2-2", "m", "#bd3218",
     ("mouton", "marin"), "ex-fr-alphabet-13-m"),
    ("N", "p-2-3", "n", "#637b26",
     ("navet", "nuage"), "ex-fr-alphabet-14-n"),
    ("O", "p-2-4", "o", "#2f5b35",
     ("ours", "orange"), "ex-fr-alphabet-15-o"),
    ("P", "p-3-0", "p", "#b4496a",
     ("papillon", "poire"), "ex-fr-alphabet-16-p"),
    ("Q", "p-3-1", "q", "#932b53",
     ("queue", "quai"), "ex-fr-alphabet-17-q"),
    ("R", "p-3-2", "r", "#3e715d",
     ("raisin", "rat"), "ex-fr-alphabet-18-r"),
    ("S", "p-3-3", "s", "#76381f",
     ("salade", "soleil"), "ex-fr-alphabet-19-s"),
    ("T", "p-3-4", "t", "#c6506b",
     ("train", "tambour"), "ex-fr-alphabet-20-t"),
    ("U", "p-4-0", "u", "#0d5b54",
     ("uniforme", "usine"), "ex-fr-alphabet-21-u"),
    ("V", "p-4-1", None, "#8e3c62",
     ("vache",), "ex-fr-alphabet-22-v"),
    ("W", "p-4-1", None, "#b63f1c",
     ("wagon",), "ex-fr-alphabet-23-w"),
    ("X", "p-4-2", "x", "#346a9d",
     ("xylophone",), "ex-fr-alphabet-24-x"),
    ("Y", "p-4-3", "y", "#b92d1e",
     ("yacht",), "ex-fr-alphabet-25-y"),
    ("Z", "p-4-4", "z", "#ce781d",
     ("zèbre",), "ex-fr-alphabet-26-z"),
)

EXPECTED_LETTERS: dict[str, dict[str, object]] = {
    lid: {
        "piece_id": pid,
        "upper": lid,
        "lower": lower,
        "cursive": lid.lower(),
        "cursive_hex": hex_code,
        "anchor_words": anchors,
        "audio_id": audio_id,
    }
    for lid, pid, lower, hex_code, anchors, audio_id in _LETTER_SPECS
}

PIECE_EXPECTED_LETTERS: dict[str, tuple[str, ...]] = {
    pid: tuple(
        lid for lid, p, *_ in _LETTER_SPECS if p == pid
    )
    for pid in ALL_PIECE_IDS
}

PIECE_EXPECTED_LABEL: dict[str, str] = {
    pid: ("V / W" if pid == SHARED_VW_PIECE_ID else letters[0])
    for pid, letters in PIECE_EXPECTED_LETTERS.items()
}

SELECTORS = {
    "open_puzzle": '[data-open-puzzle="true"]',
    "puzzle_view": '[data-puzzle-view="true"]',
    "progress": "[data-puzzle-progress]",
    "svg_root": 'svg[data-puzzle-svg="true"]',
    "svg_pieces": "g[data-piece-id]",
    "svg_slots": "g[data-slot-id]",
    "split_overlay": 'g[data-split-tree-overlay="true"]',
    "webgl_canvas": 'canvas[data-puzzle-webgl="true"]',
    "tray_pieces": "[data-tray-piece]",
    "board_slots": "[data-board-slot]",
    "victory": '[data-puzzle-victory="true"]',
}


def sel_renderer(renderer: str) -> str:
    """Return CSS selector for a renderer mode toggle button."""
    return f'[data-puzzle-renderer="{renderer}"]'


def sel_mode(mode: str) -> str:
    """Return CSS selector for a difficulty mode toggle button."""
    return f'[data-puzzle-mode="{mode}"]'


def sel_action(action: str) -> str:
    """Return CSS selector for a puzzle control action button."""
    return f'[data-puzzle-action="{action}"]'


def sel_svg_piece(piece_id: str) -> str:
    """Return CSS selector for a specific SVG piece group."""
    return f'g[data-piece-id="{piece_id}"]'


def sel_svg_slot(piece_id: str) -> str:
    """Return CSS selector for a specific SVG slot group."""
    return f'g[data-slot-id="{piece_id}"]'


def sel_tray_piece(piece_id: str) -> str:
    """Return CSS selector for an accessible tray piece control."""
    return f'[data-tray-piece="{piece_id}"]'


def sel_board_slot(piece_id: str) -> str:
    """Return CSS selector for an accessible board slot control."""
    return f'[data-board-slot="{piece_id}"]'
