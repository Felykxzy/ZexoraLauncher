#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""Resolve reviewed Modrinth projects; optionally ask an installed local model for suggestions."""
import argparse
import json
from functools import lru_cache
import os
import sys
from pathlib import Path
import re
import urllib.error
import urllib.parse
import urllib.request
import zipfile

LOADERS = {"fabric": "fabric-loader", "forge": "forge",
           "neoforge": "neoforge", "quilt": "quilt-loader"}
TOKEN = re.compile(r"[A-Za-z0-9][A-Za-z0-9_.+-]{0,127}\Z")
HEX = re.compile(r"[0-9a-f]{128}\Z")
SHA1 = re.compile(r"[0-9a-f]{40}\Z")

# When several loaders support the entire pack, prefer this order.
AUTO_ORDER = ("neoforge", "forge", "fabric", "quilt")
LOADER_UID = {"neoforge": "net.neoforged", "forge": "net.minecraftforge",
              "fabric": "net.fabricmc.fabric-loader", "quilt": "org.quiltmc.quilt-loader"}
LOADER_NAME = {"neoforge": "NeoForge", "forge": "Forge", "fabric": "Fabric", "quilt": "Quilt"}


class IncompatiblePack(ValueError):
    pass


def read_json(url):
    req = urllib.request.Request(url, headers={"User-Agent": "Felykxzy/ZexoraLauncher (GitHub)"})
    with urllib.request.urlopen(req, timeout=25) as response:
        data = response.read(8 * 1024 * 1024 + 1)
    if len(data) > 8 * 1024 * 1024:
        raise ValueError("API response too large")
    return json.loads(data)

def api(path, query=None):
    url = "https://api.modrinth.com/v2/" + path
    if query:
        url += "?" + urllib.parse.urlencode(query)
    return read_json(url)


def component_versions(uid):
    return read_json(f"https://meta.prismlauncher.org/v1/{uid}/index.json")["versions"]


def choose_version(mc, loader, versions):
    mappings = "net.fabricmc.intermediary"
    if loader in ("fabric", "quilt"):
        if not any(v["version"] == mc for v in versions(mappings)):
            raise IncompatiblePack(f"No mappings for Minecraft {mc}")
    def supports(v):
        if v.get("type", "release") != "release":
            return False
        deps = v.get("requires", [])
        return any(d.get("uid") == "net.minecraft" and d.get("equals") == mc for d in deps) or (
            loader in ("fabric", "quilt") and deps == [{"uid": mappings}])
    candidates = (v for v in versions(LOADER_UID[loader]) if supports(v))
    best = max(candidates, key=lambda v: (v.get("recommended", False), v["releaseTime"]), default=None)
    if best is None:
        raise IncompatiblePack(f"No compatible loader release for Minecraft {mc}")
    return token(best["version"])


def token(value):
    if not isinstance(value, str) or not TOKEN.fullmatch(value):
        raise ValueError("Invalid identifier")
    return value

def resolve(projects, mc, loader, loader_version, request=api):
    token(mc)
    token(loader_version)
    if loader not in LOADERS or not projects or len(projects) > 100:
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
                raise IncompatiblePack(f"No compatible release of {p.get('slug', project)} for Minecraft {mc} ({loader})")
            v = candidates[0]
        project = token(v["project_id"])
        vid = token(v["id"])
        if mc not in v.get("game_versions", []) or loader not in v.get("loaders", []):
            raise IncompatiblePack("Incompatible Minecraft version or loader: " + project)
        if project in selected:
            if selected[project] != vid:
                raise IncompatiblePack("Conflicting required versions: " + project)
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
        sha1 = f["hashes"]["sha1"]
        if not HEX.fullmatch(sha) or not SHA1.fullmatch(sha1) or type(f["size"]) is not int or not 0 < f["size"] <= 512 * 1024 * 1024:
            raise ValueError("Invalid file metadata")
        path = "mods/" + filename
        if path.casefold() in files:
            raise IncompatiblePack("Duplicate mod file: " + filename)
        files[path.casefold()] = {"path": path, "hashes": {"sha512": sha, "sha1": sha1},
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
            raise IncompatiblePack("Declared incompatible dependency")
    return {"formatVersion": 1, "game": "minecraft", "versionId": "1.0.0",
            "name": "Zexora Builder", "files": list(files.values()),
            "dependencies": {"minecraft": mc, LOADERS[loader]: loader_version}}


def build_manifest(projects, mc, loader, loader_version=None, request=api, versions=component_versions):
    token(mc)
    versions = lru_cache(maxsize=None)(versions)
    @lru_cache(maxsize=512)
    def get(path, query_items):
        return request(path, dict(query_items)) if query_items else request(path)

    def cached_request(path, query=None):
        return get(path, tuple(sorted((query or {}).items())))

    failures = []
    for candidate in AUTO_ORDER if loader == "auto" else (loader,):
        try:
            number = loader_version or choose_version(mc, candidate, versions)
            pack = resolve(projects, mc, candidate, number, cached_request)
        except IncompatiblePack as exc:
            failures.append(f"{LOADER_NAME[candidate]}: {exc}")
            continue
        pack["name"] = f"Zexora Builder ({LOADER_NAME[candidate]} {number})"
        return pack
    raise IncompatiblePack("\n".join(failures))


def local_plan(wish, mc, loader, model, request=api, local_request=None):
    token(mc)
    if (loader != "auto" and loader not in LOADERS) or not (1 <= len(wish.strip()) <= 1500):
        raise ValueError("Invalid local model request")
    if not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9_.:-]{0,127}", model) or "cloud" in model.casefold():
        raise ValueError("Choose an installed local model (cloud models are not supported)")
    class NoRedirect(urllib.request.HTTPRedirectHandler):
        def redirect_request(self, *args, **kwargs):
            return None
    def call(path, payload=None):
        data = None if payload is None else json.dumps(payload).encode("utf-8")
        req = urllib.request.Request("http://127.0.0.1:11434/api/" + path, data=data,
                                     headers={"Content-Type": "application/json"})
        with urllib.request.build_opener(urllib.request.ProxyHandler({}), NoRedirect()).open(req, timeout=100) as response:
            raw = response.read(1024 * 1024 + 1)
        if len(raw) > 1024 * 1024:
            raise ValueError("Local response too large")
        return json.loads(raw)
    call = local_request or call
    tags = call("tags")
    # Require a model listed as downloaded with nonzero local size. No model downloads, remote provider or credentials.
    models = [m for m in tags.get("models", []) if isinstance(m, dict) and m.get("name") == model
              and isinstance(m.get("size"), int) and m["size"] > 0 and m.get("digest")
              and not m.get("remote_host") and not m.get("remote_model")]
    if not models:
        raise ValueError("Model is not listed as installed locally")
    result = call("chat", {"model": model, "stream": False, "format": "json",
        "messages": [{"role": "system", "content": "Suggest up to 20 Minecraft Java mod project names. Return only JSON with a mods array of names. Do not suggest commands, URLs, executables or credentials."},
                     {"role": "user", "content": f"Minecraft {mc}; loader {loader}; requested pack: {wish}"}],
        "options": {"temperature": 0.2, "num_predict": 700}})
    return catalog_matches(json.loads(result["message"]["content"])["mods"], mc, loader, request)


def cloud_plan(wish, mc, loader, request=api):
    token(mc)
    if (loader != "auto" and loader not in LOADERS) or not 1 <= len(wish.strip()) <= 1500:
        raise ValueError("Invalid cloud model request")
    data = json.dumps({"wish": wish, "minecraft": mc, "loader": loader, "want": 8}).encode()
    req = urllib.request.Request("https://zexora-shared-ai.stasikyarosh2000.workers.dev/v1/mods",
                                 data=data, headers={"Content-Type": "application/json", "User-Agent": "Zexora Builder"})
    try:
        with urllib.request.urlopen(req, timeout=75) as response:
            raw = response.read(32769)
    except urllib.error.HTTPError as exc:
        if exc.code == 429:
            raise ValueError("Cloud AI request limit reached. Try later or enter mods manually.") from exc
        if 500 <= exc.code < 600:
            raise ValueError("Cloud AI temporarily unavailable. Try later or enter mods manually.") from exc
        raise
    if len(raw) > 32768:
        raise ValueError("Model response too large")
    ideas = json.loads(json.loads(raw)["choices"][0]["message"]["content"])["mods"]
    return catalog_matches(ideas, mc, loader, request)


def catalog_matches(ideas, mc, loader, request=api):
    if not isinstance(ideas, list) or len(ideas) > 20:
        raise ValueError("Invalid AI project list")
    result = []
    facets = json.dumps([["project_type:mod"], ["versions:" + mc], ["categories:" + name for name in (AUTO_ORDER if loader == "auto" else (loader,))]])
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
                           "hashes": {"sha512": "a"*128, "sha1": "b"*40},
                           "url": "https://cdn.modrinth.com/"+p+".jar"}],
                "dependencies": list(deps)}
    a = version("a", [{"dependency_type": "required", "project_id": "b"}])
    b = version("b")
    table = {"project/a": {"id": "a"}, "project/b": {"id": "b"},
             "project/a/version": [a], "project/b/version": [b]}
    request = lambda path, query=None: table[path]
    pack = resolve(["a", "b"], "1.21.1", "fabric", "0.16.14", request)
    assert len(pack["files"]) == 2
    dependencies = [{"uid": "net.minecraft", "equals": "1.21.1"}]
    recommended = {"version": "1.2", "recommended": True, "releaseTime": "2026-01-01", "requires": dependencies}
    newer = dict(recommended, version="1.3", recommended=False, releaseTime="2026-02-01")
    catalogs = {uid: [newer, recommended] for uid in LOADER_UID.values()}
    catalogs["net.fabricmc.intermediary"] = [{"version": "1.21.1"}]
    catalogs[LOADER_UID["fabric"]] = [dict(recommended, requires=[{"uid": "net.fabricmc.intermediary"}])]
    # The root supports both loaders but its required dependency only supports Fabric.
    a["loaders"].append("neoforge")
    auto = build_manifest(["a"], "1.21.1", "auto", request=request, versions=catalogs.__getitem__)
    assert auto["dependencies"] == {"minecraft": "1.21.1", "fabric-loader": "1.2"}
    b["loaders"].append("neoforge")
    assert build_manifest(["a"], "1.21.1", "auto", request=request, versions=catalogs.__getitem__)["dependencies"]["neoforge"] == "1.2"
    assert build_manifest(["a"], "1.21.1", "fabric", "0.16.14", request=request)["dependencies"]["fabric-loader"] == "0.16.14"
    a["loaders"].remove("neoforge")
    b["loaders"].remove("neoforge")
    try:
        build_manifest(["a"], "1.21.1", "forge", request=request, versions=catalogs.__getitem__)
    except IncompatiblePack as exc:
        assert "Forge" in str(exc)
    else:
        raise AssertionError("Manual loader changed silently")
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
    def local_fixture(path, payload=None):
        if path == "tags":
            return {"models": [{"name": "test:local", "size": 123, "digest": "fixture"}]}
        assert path == "chat" and payload["stream"] is False and payload["model"] == "test:local"
        return {"message": {"content": json.dumps({"mods": ["Example Mod"]})}}
    search = lambda path, query: {"hits": [{"title": "Example Mod", "slug": "example-mod"}]}
    assert local_plan("test pack", "1.21.1", "fabric", "test:local", search, local_fixture) == ["example-mod"]
    for name in ("test:cloud", "not-installed"):
        try:
            local_plan("test pack", "1.21.1", "fabric", name, search, local_fixture)
        except ValueError:
            pass
        else:
            raise AssertionError("Unavailable/cloud model accepted")
    print("Builder dependency, local model protocol and catalog fixtures PASS")

if __name__ == "__main__":
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--mc")
    p.add_argument("--loader", choices=["auto", *LOADERS])
    p.add_argument("--loader-version")
    p.add_argument("--output", type=Path)
    p.add_argument("--self-test", action="store_true")
    p.add_argument("--cloud-plan", action="store_true")
    p.add_argument("--local-plan", metavar="MODEL")
    p.add_argument("projects", nargs="*")
    a = p.parse_args()
    if a.self_test:
        self_test()
    elif a.cloud_plan and a.mc and a.loader:
        try:
            print(" ".join(cloud_plan(sys.stdin.read(1501), a.mc, a.loader)))
        except (ValueError, OSError, KeyError, IndexError, TypeError) as exc:
            sys.exit(str(exc))
    elif a.local_plan and a.mc and a.loader:
        print(" ".join(local_plan(sys.stdin.read(1501), a.mc, a.loader, a.local_plan)))
    elif a.mc and a.loader and a.output and a.projects:
        if a.loader == "auto" and a.loader_version:
            p.error("An exact loader version requires a specific loader")
        try:
            write_pack(a.output, build_manifest(a.projects, a.mc, a.loader, a.loader_version))
        except (ValueError, OSError) as exc:
            sys.exit(str(exc))
        print("Import the mrpack in Zexora; review all mods before launching.")
    else:
        p.error("Specify Minecraft version, loader, output and projects")
