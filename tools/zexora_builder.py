#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""Build a Modrinth import archive from explicit project names, not an AI model."""
import argparse
import json
import os
import sys
from pathlib import Path
import re
import urllib.parse
import urllib.request
import zipfile

LOADERS = {"fabric": "fabric-loader", "forge": "forge",
           "neoforge": "neoforge", "quilt": "quilt-loader"}
TOKEN = re.compile(r"[A-Za-z0-9][A-Za-z0-9_.+-]{0,127}\Z")
HEX = re.compile(r"[0-9a-f]{128}\Z")

def api(path, query=None):
    url = "https://api.modrinth.com/v2/" + path
    if query:
        url += "?" + urllib.parse.urlencode(query)
    req = urllib.request.Request(url, headers={"User-Agent": "Felykxzy/ZexoraLauncher (GitHub)"})
    with urllib.request.urlopen(req, timeout=25) as response:
        data = response.read(8 * 1024 * 1024 + 1)
    if len(data) > 8 * 1024 * 1024:
        raise ValueError("API response too large")
    return json.loads(data)

def token(value):
    if not isinstance(value, str) or not TOKEN.fullmatch(value):
        raise ValueError("Invalid identifier")
    return value

def resolve(projects, mc, loader, loader_version, request=api):
    token(mc)
    token(loader_version)
    if loader not in LOADERS or not projects:
        raise ValueError("Select a supported loader and at least one project")
    selected = {}
    blocked = []
    files = {}
    query = {"game_versions": json.dumps([mc]), "loaders": json.dumps([loader])}

    def select(project=None, version=None):
        if project in selected and not version:
            return
        if version:
            v = request("version/" + token(version))
            if v.get("id") != version or (project and v.get("project_id") != project):
                raise ValueError("Version/project mismatch")
        else:
            p = request("project/" + token(project))
            project = token(p["id"])
            if project in selected:
                return
            candidates = request("project/" + project + "/version", query)
            candidates = [v for v in candidates if v.get("version_type") == "release"
                          and mc in v.get("game_versions", []) and loader in v.get("loaders", [])]
            if not candidates:
                raise ValueError("No compatible stable version: " + project)
            v = candidates[0]
        project = token(v["project_id"])
        vid = token(v["id"])
        if mc not in v.get("game_versions", []) or loader not in v.get("loaders", []):
            raise ValueError("Incompatible Minecraft version or loader: " + project)
        if project in selected:
            if selected[project] != vid:
                raise ValueError("Conflicting required versions: " + project)
            return
        if len(selected) >= 100:
            raise ValueError("Dependency limit exceeded")
        selected[project] = vid
        available = v.get("files", [])
        primary = [f for f in available if f.get("primary")]
        if not primary and len(available) == 1:
            primary = available
        if len(primary) != 1:
            raise ValueError("Ambiguous mod file: " + project)
        f = primary[0]
        filename = f["filename"]
        if not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9_.+-]{0,199}\.jar", filename, re.I):
            raise ValueError("Unsafe or unsupported mod filename")
        url = urllib.parse.urlsplit(f["url"])
        if url.scheme != "https" or url.netloc != "cdn.modrinth.com":
            raise ValueError("Unexpected download host")
        sha = f["hashes"]["sha512"]
        if not HEX.fullmatch(sha) or not isinstance(f["size"], int) or f["size"] <= 0:
            raise ValueError("Invalid file metadata")
        path = "mods/" + filename
        if path.casefold() in files:
            raise ValueError("Duplicate mod file: " + filename)
        files[path.casefold()] = {"path": path, "hashes": {"sha512": sha},
                                  "downloads": [f["url"]], "fileSize": f["size"]}
        for dep in v.get("dependencies", []):
            kind = dep.get("dependency_type")
            p, ver = dep.get("project_id"), dep.get("version_id")
            if kind == "required":
                if not p and not ver:
                    raise ValueError("Unresolved external dependency")
                select(p, ver)
            elif kind == "incompatible":
                if not p and not ver:
                    raise ValueError("Unresolved incompatibility")
                blocked.append((p, ver))

    for project in projects:
        select(project)
    for p, v in blocked:
        if (v and v in selected.values()) or (p and not v and p in selected):
            raise ValueError("Declared incompatible dependency")
    return {"formatVersion": 1, "game": "minecraft", "versionId": "1.0.0",
            "name": "Zexora Builder", "files": list(files.values()),
            "dependencies": {"minecraft": mc, LOADERS[loader]: loader_version}}


def ai_plan(wish, mc, loader, endpoint, request=api):
    token(mc)
    if loader not in LOADERS or not (1 <= len(wish.strip()) <= 1500):
        raise ValueError("Invalid AI request")
    u = urllib.parse.urlsplit(endpoint)
    if (u.scheme != "https" or not u.hostname or u.username or u.password or
            u.port or u.path != "/v1/mods" or u.query or u.fragment):
        raise ValueError("Invalid shared AI endpoint")
    class NoRedirect(urllib.request.HTTPRedirectHandler):
        def redirect_request(self, *args, **kwargs):
            return None
    req = urllib.request.Request(endpoint, method="POST",
        data=json.dumps({"wish": wish, "minecraft": mc, "loader": loader, "want": 20}).encode(),
        headers={"Content-Type": "application/json", "User-Agent": "ZexoraLauncher"})
    with urllib.request.build_opener(NoRedirect()).open(req, timeout=85) as response:
        data = response.read(32769)
    if len(data) > 32768:
        raise ValueError("AI response too large")
    content = json.loads(data)["choices"][0]["message"]["content"]
    return catalog_matches(json.loads(content)["mods"], mc, loader, request)

def catalog_matches(ideas, mc, loader, request=api):
    if not isinstance(ideas, list) or len(ideas) > 20:
        raise ValueError("Invalid AI project list")
    result = []
    facets = json.dumps([["project_type:mod"], ["versions:" + mc], ["categories:" + loader]])
    for idea in ideas:
        if not isinstance(idea, str) or not (1 <= len(idea.strip()) <= 60):
            continue
        matches = request("search", {"query": idea, "facets": facets, "limit": 10}).get("hits", [])
        exact = [hit for hit in matches if idea.strip().casefold() in
                 (str(hit.get("title", "")).casefold(), str(hit.get("slug", "")).casefold())]
        if len(exact) == 1:
            slug = token(exact[0]["slug"])
            if slug not in result:
                result.append(slug)
    if not result:
        raise ValueError("AI returned no exact compatible catalog matches")
    return result


def write_pack(output, manifest):
    with output.open("xb") as raw:
        try:
            with zipfile.ZipFile(raw, "w", zipfile.ZIP_DEFLATED) as z:
                z.writestr("modrinth.index.json", json.dumps(manifest, indent=2))
        except BaseException:
            raw.close()
            output.unlink(missing_ok=True)
            raise

def self_test():
    def version(p, deps=()):
        return {"id": p+"1", "project_id": p, "version_type": "release",
                "game_versions": ["1.21.1"], "loaders": ["fabric"],
                "files": [{"filename": p+".jar", "primary": True, "size": 10,
                           "hashes": {"sha512": "a"*128},
                           "url": "https://cdn.modrinth.com/"+p+".jar"}],
                "dependencies": list(deps)}
    a = version("a", [{"dependency_type": "required", "project_id": "b"}])
    b = version("b")
    table = {"project/a": {"id": "a"}, "project/b": {"id": "b"},
             "project/a/version": [a], "project/b/version": [b]}
    request = lambda path, query=None: table[path]
    pack = resolve(["a", "b"], "1.21.1", "fabric", "0.16.14", request)
    assert len(pack["files"]) == 2
    a["dependencies"].append({"dependency_type": "incompatible", "project_id": "b"})
    try:
        resolve(["a"], "1.21.1", "fabric", "0.16.14", request)
    except ValueError as exc:
        assert "incompatible" in str(exc)
    else:
        raise AssertionError("Conflict was accepted")
    a["dependencies"].pop()
    b["files"][0]["filename"] = "../unsafe.jar"
    try:
        resolve(["a"], "1.21.1", "fabric", "0.16.14", request)
    except ValueError as exc:
        assert "filename" in str(exc)
    else:
        raise AssertionError("Unsafe path was accepted")
    assert catalog_matches(["Sodium", "unknown"], "1.21.1", "fabric",
        lambda path, query: {"hits": [{"title": "Sodium", "slug": "sodium"}]} if query["query"] == "Sodium" else {"hits": []}) == ["sodium"]
    print("Builder dependency and AI catalog fixtures PASS")

if __name__ == "__main__":
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--mc")
    p.add_argument("--loader", choices=LOADERS)
    p.add_argument("--loader-version")
    p.add_argument("--output", type=Path)
    p.add_argument("--self-test", action="store_true")
    p.add_argument("--ai-plan", action="store_true")
    p.add_argument("projects", nargs="*")
    a = p.parse_args()
    if a.self_test:
        self_test()
    elif a.ai_plan and a.mc and a.loader:
        endpoint = os.environ.get("ZEXORA_SHARED_AI_URL", "")
        if not endpoint:
            p.error("Shared AI is disabled; use manual project selection")
        print(" ".join(ai_plan(sys.stdin.read(1501), a.mc, a.loader, endpoint)))
    elif a.mc and a.loader and a.loader_version and a.output and a.projects:
        write_pack(a.output, resolve(a.projects, a.mc, a.loader, a.loader_version))
        print("Import the mrpack in Zexora; review all mods before launching.")
    else:
        p.error("Specify Minecraft version, loader, loader version, output and projects")
