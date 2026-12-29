"""Jekyll-free static HTTP server for gaming-learning docs/."""

from __future__ import annotations

import argparse
from html import escape as html_escape
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import mimetypes
from pathlib import Path
import re
import tempfile
import threading
from urllib.error import HTTPError
from urllib.parse import unquote, urlsplit
from urllib.request import Request, urlopen

MIME_TYPES = {
    ".html": "text/html; charset=utf-8",
    ".css": "text/css; charset=utf-8",
    ".js": "text/javascript; charset=utf-8",
    ".mjs": "text/javascript; charset=utf-8",
    ".wasm": "application/wasm",
    ".edn": "text/plain; charset=utf-8",
    ".webp": "image/webp",
    ".svg": "image/svg+xml",
    ".png": "image/png",
    ".json": "application/json; charset=utf-8",
    ".webmanifest": "application/manifest+json; charset=utf-8",
    ".mp3": "audio/mpeg",
    ".woff2": "font/woff2",
    ".woff": "font/woff",
    ".ttf": "font/ttf",
    ".txt": "text/plain; charset=utf-8",
    ".md": "text/markdown; charset=utf-8",
}

LIQUID_TAG_RE = re.compile(r"\{\{\s*(.*?)\s*\}\}")
DEFAULT_FILTER_RE = re.compile(r"^([\w.]+)\s*\|\s*default:\s*(.+)$")
REL_URL_RE = re.compile(r"^(['\"])(.*?)\1\s*\|\s*relative_url$")
VAR_PATH_RE = re.compile(r"^([\w.]+)$")


def normalize_baseurl(baseurl: str) -> str:
    """Normalize baseurl to '' or '/prefix' with no trailing slash."""
    cleaned = baseurl.strip().rstrip("/")
    if not cleaned:
        return ""
    if not cleaned.startswith("/"):
        return f"/{cleaned}"
    return cleaned


def strip_quotes(value: str) -> str:
    """Strip matching single or double quotes around a scalar."""
    text = value.strip()
    if len(text) >= 2 and text[0] == text[-1] and text[0] in ("'", '"'):
        return text[1:-1]
    return text


def parse_simple_yaml(text: str) -> dict[str, str]:
    """Parse flat top-level key: value lines from front matter or config."""
    data: dict[str, str] = {}
    for line in text.splitlines():
        if not line or line[0].isspace() or line.lstrip().startswith("#"):
            continue
        if ":" not in line:
            continue
        key, raw_val = line.split(":", 1)
        val = raw_val.strip()
        if val:
            data[key.strip()] = strip_quotes(val)
    return data


def split_front_matter(text: str) -> tuple[dict[str, str], str]:
    """Extract optional YAML front matter and body from a document."""
    lines = text.splitlines(keepends=True)
    if not lines or lines[0].strip() != "---":
        return {}, text
    for idx in range(1, len(lines)):
        if lines[idx].strip() == "---":
            meta = parse_simple_yaml("".join(lines[1:idx]))
            body = "".join(lines[idx + 1 :])
            return meta, body
    return {}, text


def lookup_context(expr: str, ctx: dict[str, dict[str, str]]) -> str | None:
    """Resolve a dotted key like 'page.title' or quoted literal."""
    trimmed = expr.strip()
    if len(trimmed) >= 2 and trimmed[0] == trimmed[-1]:
        if trimmed[0] in ("'", '"'):
            return trimmed[1:-1]
    parts = trimmed.split(".", 1)
    if len(parts) != 2:
        return None
    val = ctx.get(parts[0], {}).get(parts[1])
    return val if val else None


def resolve_liquid_expr(
    expr: str, ctx: dict[str, dict[str, str]], body: str, baseurl: str
) -> str:
    """Evaluate one of the 4 supported Liquid {{ ... }} expressions."""
    if expr == "content":
        return body
    rel_match = REL_URL_RE.match(expr)
    if rel_match:
        rel_path = "/" + rel_match.group(2).lstrip("/")
        return f"{baseurl}{rel_path}" if baseurl else rel_path
    def_match = DEFAULT_FILTER_RE.match(expr)
    if def_match:
        primary = lookup_context(def_match.group(1), ctx)
        fallback = lookup_context(def_match.group(2), ctx) or ""
        return html_escape(primary if primary else fallback, quote=True)
    var_match = VAR_PATH_RE.match(expr)
    if var_match:
        val = lookup_context(var_match.group(1), ctx) or ""
        return html_escape(val, quote=True)
    return ""


def load_site_config(docs_dir: Path) -> dict[str, str]:
    """Load flat keys from docs/_config.yml if present."""
    cfg_path = docs_dir / "_config.yml"
    if not cfg_path.exists():
        return {}
    return parse_simple_yaml(cfg_path.read_text("utf-8"))


def render_index_html(docs_dir: Path, baseurl: str = "") -> bytes:
    """Render docs/index.html through its configured Jekyll layout."""
    norm_base = normalize_baseurl(baseurl)
    site = load_site_config(docs_dir)
    page, body = split_front_matter(
        (docs_dir / "index.html").read_text("utf-8")
    )
    layout_name = page.get("layout")
    if not layout_name:
        return body.encode("utf-8")
    template = (docs_dir / "_layouts" / f"{layout_name}.html").read_text(
        "utf-8"
    )
    ctx = {"page": page, "site": site}
    rendered = LIQUID_TAG_RE.sub(
        lambda m: resolve_liquid_expr(m.group(1), ctx, body, norm_base),
        template,
    )
    return rendered.encode("utf-8")


def guess_mime_type(path: Path) -> str:
    """Return explicit deterministic Content-Type for a static asset."""
    suffix = path.suffix.lower()
    if suffix in MIME_TYPES:
        return MIME_TYPES[suffix]
    guessed, _ = mimetypes.guess_type(str(path))
    return guessed or "application/octet-stream"


def strip_baseurl_prefix(req_path: str, baseurl: str) -> str | None:
    """Strip configured baseurl prefix; return None if outside prefix."""
    if not baseurl:
        return req_path
    if req_path == baseurl:
        return "/"
    prefix = f"{baseurl}/"
    if req_path.startswith(prefix):
        return req_path[len(baseurl) :]
    return None


def is_blocked_internal_path(rel_path: str) -> bool:
    """Block Jekyll internal files (_config.yml, _layouts/*) and traversal."""
    parts = [seg for seg in rel_path.split("/") if seg]
    for seg in parts:
        if seg in ("..", ".") or seg.startswith("_"):
            return True
    return False


def resolve_static_file(docs_dir: Path, rel_path: str) -> Path | None:
    """Safely resolve a static path inside docs_dir, or None."""
    if is_blocked_internal_path(rel_path):
        return None
    root = docs_dir.resolve()
    candidate = (root / rel_path.lstrip("/")).resolve()
    if root != candidate and root not in candidate.parents:
        return None
    if candidate.is_file():
        return candidate
    return None


class DocsHandler(BaseHTTPRequestHandler):
    """HTTP handler serving rendered docs/index.html and static assets."""

    docs_dir: Path = Path(".")
    baseurl: str = ""

    def log_message(self, format: str, *args) -> None:
        return None

    def _write_response(
        self, status: int, content_type: str, body: bytes, head_only: bool
    ) -> None:
        self.send_response(status)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(body)))
        self.send_header(
            "Cache-Control", "no-store, no-cache, must-revalidate"
        )
        self.send_header("Pragma", "no-cache")
        self.end_headers()
        if not head_only:
            self.wfile.write(body)

    def _send_not_found(self, head_only: bool) -> None:
        self._write_response(
            404, "text/plain; charset=utf-8", b"Not Found", head_only
        )

    def _dispatch(self, head_only: bool) -> None:
        raw_path = unquote(urlsplit(self.path).path)
        rel_path = strip_baseurl_prefix(raw_path, self.baseurl)
        if rel_path is None:
            self._send_not_found(head_only)
            return
        index_file = self.docs_dir / "index.html"
        if rel_path in ("/", "/index.html") and index_file.is_file():
            body = render_index_html(self.docs_dir, self.baseurl)
            self._write_response(200, MIME_TYPES[".html"], body, head_only)
            return
        target = resolve_static_file(self.docs_dir, rel_path)
        if target is None:
            self._send_not_found(head_only)
            return
        body = target.read_bytes()
        self._write_response(200, guess_mime_type(target), body, head_only)

    def do_GET(self) -> None:
        self._dispatch(head_only=False)

    def do_HEAD(self) -> None:
        self._dispatch(head_only=True)


def make_handler(docs_dir: Path, baseurl: str) -> type[DocsHandler]:
    """Create a DocsHandler subclass bound to docs_dir and baseurl."""
    attrs = {
        "docs_dir": docs_dir.resolve(),
        "baseurl": normalize_baseurl(baseurl),
    }
    return type("BoundDocsHandler", (DocsHandler,), attrs)


class DocsServer:
    """Reusable ThreadingHTTPServer context manager for docs/."""

    def __init__(
        self,
        docs_dir: str | Path,
        host: str = "127.0.0.1",
        port: int = 0,
        baseurl: str = "",
    ) -> None:
        self.docs_dir = Path(docs_dir).resolve()
        self.host = host
        self.requested_port = port
        self.baseurl = normalize_baseurl(baseurl)
        self._httpd: ThreadingHTTPServer | None = None
        self._thread: threading.Thread | None = None

    @property
    def port(self) -> int:
        if self._httpd is None:
            raise RuntimeError("DocsServer is not started")
        return int(self._httpd.server_address[1])

    @property
    def base_url(self) -> str:
        return f"http://{self.host}:{self.port}{self.baseurl}"

    def start(self) -> DocsServer:
        handler_cls = make_handler(self.docs_dir, self.baseurl)
        self._httpd = ThreadingHTTPServer(
            (self.host, self.requested_port), handler_cls
        )
        self._thread = threading.Thread(
            target=self._httpd.serve_forever, daemon=True
        )
        self._thread.start()
        return self

    def stop(self) -> None:
        if self._httpd is not None:
            self._httpd.shutdown()
            self._httpd.server_close()
            self._httpd = None
        if self._thread is not None:
            self._thread.join(timeout=5.0)
            self._thread = None

    def __enter__(self) -> DocsServer:
        return self.start()

    def __exit__(self, exc_type, exc_val, exc_tb) -> None:
        self.stop()


def _http_fetch(
    url: str, method: str = "GET"
) -> tuple[int, dict[str, str], bytes]:
    """Perform a stdlib HTTP request returning (status, headers, body)."""
    req = Request(url, method=method)
    try:
        with urlopen(req, timeout=5) as resp:
            headers = {k.lower(): v for k, v in resp.headers.items()}
            return resp.status, headers, resp.read()
    except HTTPError as err:
        headers = {k.lower(): v for k, v in err.headers.items()}
        return err.code, headers, err.read()


def _check_real_docs_root(docs_dir: Path) -> None:
    """Self-test rendered index, headers, Liquid expansion, and HEAD."""
    with DocsServer(docs_dir) as srv:
        st, hdrs, body = _http_fetch(f"{srv.base_url}/?cachebust=1")
        assert st == 200 and "text/html" in hdrs["content-type"]
        assert "no-store" in hdrs["cache-control"]
        assert hdrs.get("pragma") == "no-cache"
        html = body.decode("utf-8")
        assert "<!doctype html>" in html
        assert "<title>Gaming Learning</title>" in html
        assert '<div id="app"><main id="main-content"' in html
        assert '<script src="/assets/js/main.js" defer></script>' in html
        assert "{{" not in html and "}}" not in html
        assert not html.lstrip().startswith("---")
        h_st, h_hdrs, h_body = _http_fetch(f"{srv.base_url}/", "HEAD")
        assert h_st == 200 and h_body == b""
        assert int(h_hdrs["content-length"]) == len(body)


def _check_real_docs_assets(docs_dir: Path) -> None:
    """Self-test MIME types on real docs/ assets and 404 internal paths."""
    first_svg = next(docs_dir.glob("assets/animations/fr/*.svg"))
    first_mp3 = next(docs_dir.glob("assets/audio/fr/*.mp3"))
    checks = [
        ("/manifest.webmanifest", "application/manifest+json"),
        ("/sw.js", "text/javascript"),
        ("/assets/app.css", "text/css"),
        ("/packs/french-foundations.edn", "text/plain"),
        (f"/{first_svg.relative_to(docs_dir).as_posix()}", "image/svg+xml"),
        (f"/{first_mp3.relative_to(docs_dir).as_posix()}", "audio/mpeg"),
    ]
    blocked = ("/does-not-exist", "/_config.yml", "/_layouts/webapp.html")
    with DocsServer(docs_dir) as srv:
        for rel_url, mime in checks:
            st, hdrs, body = _http_fetch(f"{srv.base_url}{rel_url}")
            assert st == 200 and mime in hdrs["content-type"] and body
        for bad_url in blocked:
            st, _, _ = _http_fetch(f"{srv.base_url}{bad_url}")
            assert st == 404, f"Expected 404 for {bad_url}, got {st}"


def _check_baseurl_prefix(docs_dir: Path) -> None:
    """Self-test --baseurl subpath prefix rendering and routing."""
    with DocsServer(docs_dir, baseurl="/gaming-learning") as srv:
        st, _, body = _http_fetch(f"{srv.base_url}/")
        assert st == 200
        assert "/gaming-learning/assets/js/main.js" in body.decode("utf-8")
        st_css, hdrs, _ = _http_fetch(f"{srv.base_url}/assets/app.css")
        assert st_css == 200 and "text/css" in hdrs["content-type"]
        st_root, _, _ = _http_fetch(f"http://{srv.host}:{srv.port}/")
        assert st_root == 404


def _check_synthetic_mimes() -> None:
    """Self-test MIME types for .wasm/.mjs/.webp/.png/.json in temp dir."""
    samples = {
        "mod.wasm": (b"\x00asm", "application/wasm"),
        "boot.mjs": (b"export {};", "text/javascript"),
        "board.webp": (b"RIFF", "image/webp"),
        "shot.png": (b"\x89PNG", "image/png"),
        "data.json": (b"{}", "application/json"),
    }
    with tempfile.TemporaryDirectory() as tmp:
        tmp_dir = Path(tmp)
        for name, (payload, _) in samples.items():
            (tmp_dir / name).write_bytes(payload)
        with DocsServer(tmp_dir) as srv:
            for name, (_, mime) in samples.items():
                st, hdrs, _ = _http_fetch(f"{srv.base_url}/{name}")
                assert st == 200 and mime in hdrs["content-type"]


def run_self_test(docs_dir: Path) -> int:
    """Run all serve_docs verification checks."""
    _check_real_docs_root(docs_dir)
    _check_real_docs_assets(docs_dir)
    _check_baseurl_prefix(docs_dir)
    _check_synthetic_mimes()
    print(f"serve_docs self-test PASSED ({docs_dir})")
    return 0


def parse_args(argv: list[str] | None = None) -> argparse.Namespace:
    """Parse CLI arguments for serve_docs."""
    default_docs = Path(__file__).resolve().parent.parent / "docs"
    parser = argparse.ArgumentParser(description="Serve docs/ without Jekyll.")
    parser.add_argument("--port", type=int, default=0)
    parser.add_argument("--docs-dir", type=Path, default=default_docs)
    parser.add_argument("--baseurl", type=str, default="")
    parser.add_argument("--self-test", action="store_true")
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    """CLI entrypoint for serve_docs."""
    args = parse_args(argv)
    if args.self_test:
        return run_self_test(args.docs_dir)
    with DocsServer(args.docs_dir, port=args.port, baseurl=args.baseurl) as srv:
        print(f"Serving {srv.docs_dir} at {srv.base_url}/", flush=True)
        try:
            threading.Event().wait()
        except KeyboardInterrupt:
            return 0
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
