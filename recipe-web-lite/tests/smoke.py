"""Read-only and HTTP method rejection checks against a fresh Stage 00 demo."""

import json
import re
import sys
from urllib.error import HTTPError
from urllib.parse import urlencode
from urllib.request import Request, urlopen


def require(condition, message):
    if not condition:
        raise AssertionError(message)


def request(base, path, expected=200, method="GET"):
    try:
        response = urlopen(Request(base + path, method=method), timeout=10)
    except HTTPError as exc:
        response = exc
    with response:
        require(response.status == expected, f"{method} {path}: expected {expected}, got {response.status}")
        require(re.fullmatch(r"[0-9a-f-]{36}", response.headers.get("X-Request-Id", "")),
                f"{path}: request ID missing")
        return response.read()


def query(base, **params):
    return json.loads(request(base, "/api/recipes?" + urlencode(params)))


def main():
    base = (sys.argv[1] if len(sys.argv) > 1 else "http://127.0.0.1:8080").rstrip("/")
    require(b'id="root"' in request(base, "/"), "UI index missing")
    request(base, "/health/live")
    request(base, "/health/ready")
    require(json.loads(request(base, "/api/version")).get("version"), "release missing")
    first, second = query(base, page=1), query(base, page=2)
    require(first["total"] == second["total"] == 8, "unexpected demo count")
    require(len(first["items"]) == 6 and len(second["items"]) == 2, "page size mismatch")
    require(not ({row["id"] for row in first["items"]} & {row["id"] for row in second["items"]}),
            "pages overlap")
    require([row["id"] for row in query(base, q="生姜", category="rice")["items"]] == ["mushroom-rice"],
            "keyword + category filter mismatch")
    for literal in ("%", "_", "!", "'"):
        require(query(base, q=literal)["total"] == 0, "keyword must be literal")
    detail = json.loads(request(base, "/api/recipes/miso-chicken"))
    require(detail["ingredients"] and detail["steps"], "detail is incomplete")
    require(not detail["recipe"]["hasImage"], "S3 must be disabled for the Stage 00 smoke test")
    request(base, "/api/recipes/miso-chicken/image", 404)
    request(base, "/api/recipes/draft-demo", 404)
    request(base, "/api/recipes/missing", 404)
    request(base, "/api/recipes?page=0", 400)
    for method in ("POST", "PUT", "PATCH", "DELETE"):
        request(base, "/api/recipes/miso-chicken", 405, method)
    print("PASS: UI entry, health, release, pagination, search, literal filters, detail, draft, and write rejection")


if __name__ == "__main__":
    main()
