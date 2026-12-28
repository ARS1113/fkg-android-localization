"""Apply the Android localization hooks to a fresh Apktool decode of the game."""

import argparse
from datetime import datetime, timezone
import hashlib
import json
from pathlib import Path
import re
import shutil
import subprocess
import xml.etree.ElementTree as ET
from zipfile import ZipFile, ZIP_DEFLATED


PLUGIN = Path(__file__).resolve().parent
OLD_PACKAGE = "jp.co.dmm.games.flower"
PACKAGE = f"{OLD_PACKAGE}.test"
ANDROID = "{http://schemas.android.com/apk/res/android}"
LAUNCHER = "com.dmm.games.android.sdk.store.DmmGamesStoreSdkMainActivity"
SETUP = "fkg.localization.LocaleSetupActivity"
HOOK = "Lfkg/localization/GameLocalization;"
LAUNCHER_CATEGORY = "android.intent.category.LAUNCHER"

SCHEMA_VERSION = 2
STORY_SCHEMA_VERSION = 1
LOCALE_BUILD_VERSION = "0.7.0"
DEFAULT_TARGET_BYTES = 512 * 1024
DEFAULT_SOFT_MAX_BYTES = 1024 * 1024
DEFAULT_HARD_MAX_BYTES = 2 * 1024 * 1024
VOICE_RESOURCE_RE = re.compile(r"^[cf]/[1-9]\d*/[a-z0-9_]+$")
STORY_ID_RE = re.compile(r"^[a-f0-9]{32}$")
STORY_PATH_RE = re.compile(r"^assets/event/(?:[a-zA-Z0-9_-]+/)*[a-f0-9]{32}\.bin$")
STORY_SLUG_RE = re.compile(r"^[a-z0-9][a-z0-9_-]*$")
SHA256_FULL_RE = re.compile(r"^[a-f0-9]{64}$")
STORY_CATEGORIES = ("character", "main-and-event")
SHARED_PATH_ROOTS = ("assets/event/new/", "assets/event/story/")
COPY_JSON_FOLDERS = (
    "ui and others",
    "stages",
    "items",
    "equipment",
    "garden",
    "archive",
    "flower-memory",
    "skills",
)


def replace_once(path, original, replacement):
    text = path.read_text(encoding="utf-8")
    if text.count(original) != 1:
        raise ValueError(f"Expected exactly one patch point in {path}: {original}")
    path.write_text(text.replace(original, replacement, 1), encoding="utf-8")


def patch_manifest(path):
    ET.register_namespace("android", ANDROID[1:-1])
    tree = ET.parse(path)
    manifest = tree.getroot()
    if manifest.attrib["package"] != OLD_PACKAGE:
        raise ValueError("Expected the original package in a fresh decode")
    manifest.set("package", PACKAGE)
    for element in manifest.iter():
        for attribute in ("name", "authorities", "permission", "readPermission", "writePermission"):
            key = ANDROID + attribute
            value = element.get(key, "")
            if value.startswith(f"{OLD_PACKAGE}."):
                element.set(key, PACKAGE + value[len(OLD_PACKAGE):])
    app = manifest.find("application")
    original = next(activity for activity in app.findall("activity")
                    if activity.get(ANDROID + "name") == LAUNCHER)
    for intent_filter in original.findall("intent-filter"):
        for category in intent_filter.findall("category"):
            if category.get(ANDROID + "name") == LAUNCHER_CATEGORY:
                intent_filter.remove(category)
        if not intent_filter.findall("category"):
            original.remove(intent_filter)
    setup = ET.SubElement(app, "activity", {
        ANDROID + "name": SETUP,
        ANDROID + "exported": "true",
        ANDROID + "screenOrientation": "sensorLandscape",
        ANDROID + "configChanges": "orientation|screenSize",
        ANDROID + "theme": "@android:style/Theme.Material.Light.NoActionBar",
    })
    intent_filter = ET.SubElement(setup, "intent-filter")
    ET.SubElement(intent_filter, "action", {ANDROID + "name": "android.intent.action.MAIN"})
    ET.SubElement(intent_filter, "category", {ANDROID + "name": LAUNCHER_CATEGORY})
    ET.indent(tree, space="    ")
    tree.write(path, encoding="utf-8", xml_declaration=True)


def patch_game(decoded):
    patch_manifest(decoded / "AndroidManifest.xml")
    replace_once(decoded / "res/values/strings.xml",
                 '<string name="app_name">花騎士A</string>', '<string name="app_name">花騎士A test</string>')
    package = decoded / "smali/com/dmm/games/flower"
    replace_once(package / "BuildConfig.smali", f'"{OLD_PACKAGE}"', f'"{PACKAGE}"')

    load = "    invoke-virtual {v0, p0}, Landroid/webkit/WebView;->loadUrl(Ljava/lang/String;)V"
    replace_once(package / "GameActivityBase$3.smali", load,
                 f"    invoke-static {{v0, p0}}, {HOOK}->load(Landroid/webkit/WebView;Ljava/lang/String;)V")
    finished = ("    invoke-super {p0, p1, p2}, Lcom/dmm/games/flower/JsniWebViewClient;"
                "->onPageFinished(Landroid/webkit/WebView;Ljava/lang/String;)V")
    replace_once(package / "GameActivityBase$4.smali", finished, finished + "\n\n"
                 f"    invoke-static {{p1, p2}}, {HOOK}->pageFinished(Landroid/webkit/WebView;Ljava/lang/String;)V")
    destroy = "    invoke-virtual {v0}, Landroid/webkit/WebView;->destroy()V"
    replace_once(package / "GameActivityBase.smali", destroy,
                 f"    invoke-static {{v0}}, {HOOK}->destroy(Landroid/webkit/WebView;)V\n\n" + destroy)

    intercept = """    .line 68
    invoke-static {p1, p2}, Lcom/dmm/games/flower/CacheManager;->shouldInterceptRequest(Landroid/webkit/WebView;Landroid/webkit/WebResourceRequest;)Landroid/webkit/WebResourceResponse;
"""
    replacement = f"""    invoke-static {{p1, p2}}, {HOOK}->resource(Landroid/webkit/WebView;Landroid/webkit/WebResourceRequest;)Landroid/webkit/WebResourceResponse;

    move-result-object p0
    if-eqz p0, :fkg_original_request
    return-object p0

    :fkg_original_request
{intercept}"""
    replace_once(package / "JsniWebViewClient.smali", intercept, replacement)


def sha256_bytes(data):
    return hashlib.sha256(data).hexdigest()


def compact_json_bytes(value):
    return json.dumps(value, ensure_ascii=False, separators=(",", ":"), allow_nan=False).encode("utf-8")


def read_json(path):
    return json.loads(path.read_text(encoding="utf-8-sig"))


def is_non_empty_str(value):
    return isinstance(value, str) and bool(value.strip())


def is_valid_same_person_id(value):
    return value is None or (isinstance(value, int) and not isinstance(value, bool) and value > 0)


def list_json_recursive(directory):
    if not directory.is_dir():
        return []
    return sorted(
        (path.relative_to(directory).as_posix() for path in directory.rglob("*.json") if path.is_file())
    )


def get_git_head(repo_root):
    try:
        result = subprocess.run(
            ["git", "-c", f"safe.directory={repo_root.as_posix()}", "-C", str(repo_root), "rev-parse", "HEAD"],
            check=True,
            capture_output=True,
            text=True,
        )
        return result.stdout.strip() or "unknown"
    except Exception:
        return "unknown"


def detect_character_file_kind(doc):
    if not isinstance(doc, dict):
        return "invalid"
    has_bundle = "bundle" in doc
    has_characters = "characters" in doc
    has_variants = "variants" in doc
    has_schema = "schemaVersion" in doc
    if has_bundle or has_characters:
        if (doc.get("bundle") != "characters" or not isinstance(doc.get("characters"), list)
                or has_variants or "baseName" in doc):
            return "invalid"
        if has_schema and doc.get("schemaVersion") != SCHEMA_VERSION:
            return "invalid"
        return "bundle"
    if has_schema or has_variants:
        if (doc.get("schemaVersion") != SCHEMA_VERSION or not isinstance(doc.get("variants"), list)
                or not is_non_empty_str(doc.get("baseName"))):
            return "invalid"
        if not is_valid_same_person_id(doc.get("samePersonId")):
            return "invalid"
        return "v2"
    if (is_non_empty_str(doc.get("baseName")) and isinstance(doc.get("variant"), str)
            and is_non_empty_str(doc.get("displayName"))):
        return "v1"
    return "invalid"


def is_valid_character_record(record):
    return (isinstance(record, dict) and is_non_empty_str(record.get("baseName"))
            and isinstance(record.get("variant"), str) and is_non_empty_str(record.get("displayName")))


def strip_wrapper_meta(record):
    return {k: v for k, v in record.items() if k not in ("schemaVersion", "samePersonId", "loginBonusEntries", "loginBonusReview")}


def extract_character_records(char_dir, allow_v1=False):
    records = []
    seen_ids = {}
    for rel in list_json_recursive(char_dir):
        doc = read_json(char_dir / rel)
        kind = detect_character_file_kind(doc)
        if kind == "invalid":
            raise ValueError(f"Invalid character JSON: characters/{rel}")
        if not allow_v1 and kind != "v2":
            raise ValueError(f"Release bundle forbids non-v2 character file: characters/{rel} ({kind})")
        if kind == "v1":
            extracted = [(rel, doc)]
        elif kind == "v2":
            base_name = doc["baseName"]
            if not doc["variants"]:
                raise ValueError(f"Empty character variants: characters/{rel}")
            extracted = []
            for idx, raw in enumerate(doc["variants"]):
                if not isinstance(raw, dict):
                    raise ValueError(f"Invalid variant in characters/{rel}#v{idx}")
                if "baseName" in raw and raw["baseName"] != base_name:
                    raise ValueError(f"Mismatched baseName in characters/{rel}#v{idx}")
                record = {"baseName": base_name, **strip_wrapper_meta(raw)}
                if not is_valid_character_record(record):
                    raise ValueError(f"Invalid character record in characters/{rel}#v{idx}")
                extracted.append((f"{rel}#v{idx}", record))
        else:
            if not doc["characters"]:
                raise ValueError(f"Empty character bundle: characters/{rel}")
            extracted = []
            for idx, raw in enumerate(doc["characters"]):
                if not isinstance(raw, dict):
                    raise ValueError(f"Invalid bundle entry in characters/{rel}#{idx}")
                record = strip_wrapper_meta(raw)
                if not is_valid_character_record(record):
                    raise ValueError(f"Invalid character record in characters/{rel}#{idx}")
                extracted.append((f"{rel}#{idx}", record))
        for label, record in extracted:
            ids = record.get("masterCharacterIds")
            if isinstance(ids, list):
                for char_id in ids:
                    if char_id in seen_ids:
                        raise ValueError(f"Duplicate masterCharacterId {char_id}: {seen_ids[char_id]} / {label}")
                    seen_ids[char_id] = label
            records.append(record)
    return records, len(seen_ids)


def pack_characters(records, target_bytes, soft_max_bytes, hard_max_bytes):
    wrapper_overhead = len(b'{"schemaVersion":2,"bundle":"characters","characters":[]}')
    chunks = []
    current = []
    current_bytes = wrapper_overhead
    for record in records:
        encoded_len = len(compact_json_bytes(record))
        item_bytes = encoded_len + (1 if current else 0)
        if current and current_bytes + item_bytes > target_bytes:
            chunks.append(current)
            current = [record]
            current_bytes = wrapper_overhead + encoded_len
        else:
            current.append(record)
            current_bytes += item_bytes
    if current:
        chunks.append(current)

    bundles = []
    for index, items in enumerate(chunks, start=1):
        name = f"characters-{index:03d}.json"
        buf = compact_json_bytes({"schemaVersion": SCHEMA_VERSION, "bundle": "characters", "characters": items})
        if len(buf) >= hard_max_bytes:
            raise ValueError(f"Character bundle exceeds hard limit {hard_max_bytes} B: {name} ({len(buf)} B)")
        if len(buf) > soft_max_bytes:
            raise ValueError(f"Character bundle exceeds soft limit {soft_max_bytes} B: {name} ({len(buf)} B)")
        bundles.append((name, buf, len(items)))
    return bundles


def detect_voice_file_kind(doc):
    if not isinstance(doc, dict):
        return "invalid"
    has_bundle = "bundle" in doc
    has_variants = "variants" in doc
    has_schema = "schemaVersion" in doc
    has_voices = "voices" in doc
    if has_bundle:
        if doc.get("bundle") != "voice-subtitles" or not isinstance(doc.get("voices"), dict) or has_variants:
            return "invalid"
        if has_schema and doc.get("schemaVersion") != SCHEMA_VERSION:
            return "invalid"
        return "bundle"
    if has_schema or has_variants:
        if (doc.get("schemaVersion") != SCHEMA_VERSION or not isinstance(doc.get("variants"), list)
                or not is_non_empty_str(doc.get("baseName")) or has_voices):
            return "invalid"
        if not is_valid_same_person_id(doc.get("samePersonId")):
            return "invalid"
        return "v2"
    if isinstance(doc.get("voices"), dict):
        return "v1"
    return "invalid"


def extract_voice_map(voice_dir, allow_v1=False):
    voice_map = {}
    for rel in list_json_recursive(voice_dir):
        doc = read_json(voice_dir / rel)
        kind = detect_voice_file_kind(doc)
        if kind == "invalid":
            raise ValueError(f"Invalid voice-subtitles JSON: voice-subtitles/{rel}")
        if not allow_v1 and kind != "v2":
            raise ValueError(f"Release bundle forbids non-v2 voice file: voice-subtitles/{rel} ({kind})")
        if kind == "v2":
            if not doc["variants"]:
                raise ValueError(f"Empty voice variants: voice-subtitles/{rel}")
            blocks = doc["variants"]
            for idx, block in enumerate(blocks):
                if (not isinstance(block, dict) or not is_non_empty_str(block.get("characterVersion"))
                        or not isinstance(block.get("voices"), dict)):
                    raise ValueError(f"Invalid voice block in voice-subtitles/{rel}#v{idx}")
                for resource, line in block["voices"].items():
                    zh = line if isinstance(line, str) else (line.get("zhCN") if isinstance(line, dict) else None)
                    if not VOICE_RESOURCE_RE.match(resource):
                        raise ValueError(f"Invalid voice key: {resource} in voice-subtitles/{rel}#v{idx}")
                    if resource in voice_map:
                        raise ValueError(f"Duplicate voice key: {resource}")
                    if not is_non_empty_str(zh):
                        raise ValueError(f"Empty or invalid voice subtitle for {resource}")
                    voice_map[resource] = zh
        else:
            for resource, line in doc["voices"].items():
                zh = line if isinstance(line, str) else (line.get("zhCN") if isinstance(line, dict) else None)
                if not VOICE_RESOURCE_RE.match(resource):
                    raise ValueError(f"Invalid voice key: {resource} in voice-subtitles/{rel}")
                if resource in voice_map:
                    raise ValueError(f"Duplicate voice key: {resource}")
                if not is_non_empty_str(zh):
                    raise ValueError(f"Empty or invalid voice subtitle for {resource}")
                voice_map[resource] = zh
    return voice_map


def pack_voice_subtitles(voice_map, target_bytes, soft_max_bytes, hard_max_bytes):
    wrapper_overhead = len(b'{"schemaVersion":2,"bundle":"voice-subtitles","voices":{}}')
    chunks = []
    current = {}
    current_bytes = wrapper_overhead
    for key in sorted(voice_map.keys()):
        val = voice_map[key]
        pair_len = len(compact_json_bytes(key)) + 1 + len(compact_json_bytes(val))
        entry_bytes = pair_len + (1 if current else 0)
        if current and current_bytes + entry_bytes > target_bytes:
            chunks.append(current)
            current = {key: val}
            current_bytes = wrapper_overhead + pair_len
        else:
            current[key] = val
            current_bytes += entry_bytes
    if current:
        chunks.append(current)

    bundles = []
    for index, voices in enumerate(chunks, start=1):
        name = f"voices-{index:03d}.json"
        buf = compact_json_bytes({"schemaVersion": SCHEMA_VERSION, "bundle": "voice-subtitles", "voices": voices})
        if len(buf) >= hard_max_bytes:
            raise ValueError(f"Voice bundle exceeds hard limit {hard_max_bytes} B: {name} ({len(buf)} B)")
        if len(buf) > soft_max_bytes:
            raise ValueError(f"Voice bundle exceeds soft limit {soft_max_bytes} B: {name} ({len(buf)} B)")
        bundles.append((name, buf, len(voices)))
    return bundles


def extract_story_line_zh(line, label):
    if isinstance(line, str) and line.strip():
        return line
    if isinstance(line, dict) and is_non_empty_str(line.get("zh")):
        return line["zh"]
    raise ValueError(f"Invalid story line in {label}")


def extract_story_choices_zh(choices, label):
    if choices is None:
        return []
    if not isinstance(choices, list):
        raise ValueError(f"Invalid story choices in {label}")
    result = []
    for group_idx, group in enumerate(choices):
        if not isinstance(group, list) or not group:
            raise ValueError(f"Invalid story choice group #{group_idx} in {label}")
        options = []
        for opt_idx, opt in enumerate(group):
            if isinstance(opt, str) and opt.strip():
                options.append(opt)
            elif isinstance(opt, dict) and is_non_empty_str(opt.get("zh")):
                options.append(opt["zh"])
            else:
                raise ValueError(f"Invalid story choice option #{group_idx}.{opt_idx} in {label}")
        result.append(options)
    return result


def extract_story_full_skip_zh(full_skip, label):
    if full_skip is None:
        return None
    if isinstance(full_skip, str) and full_skip.strip():
        return full_skip
    if isinstance(full_skip, dict) and is_non_empty_str(full_skip.get("zh")):
        return full_skip["zh"]
    raise ValueError(f"Invalid story fullSkip in {label}")


def extract_story_short_fp(entry, label):
    fp = entry.get("sourceFingerprint")
    if fp is None:
        return None
    if not isinstance(fp, dict) or fp.get("version") != 1:
        raise ValueError(f"Invalid sourceFingerprint in {label}")
    text_sha = fp.get("textSha256")
    struct_sha = fp.get("structureSha256")
    if not isinstance(text_sha, str) or not SHA256_FULL_RE.match(text_sha):
        raise ValueError(f"Invalid textSha256 in {label}")
    if not isinstance(struct_sha, str) or not SHA256_FULL_RE.match(struct_sha):
        raise ValueError(f"Invalid structureSha256 in {label}")
    return [text_sha[:16], struct_sha[:16]]


def validate_speaker_map(speakers, label):
    if speakers is None:
        return {}
    if not isinstance(speakers, dict):
        raise ValueError(f"Invalid speakers map in {label}")
    clean = {}
    for k, v in speakers.items():
        if not is_non_empty_str(k) or not is_non_empty_str(v):
            raise ValueError(f"Invalid speaker entry {k!r} in {label}")
        clean[k] = v
    return clean


def pack_stories(story_dir, target_bytes, soft_max_bytes, hard_max_bytes):
    maint_files = [rel for rel in list_json_recursive(story_dir) if rel != "story-index.json"]
    if not maint_files:
        raise FileNotFoundError(f"Missing maintenance story JSON files in {story_dir}")

    seen_story_ids = {}
    seen_paths = {}
    items = []
    for rel in maint_files:
        doc = read_json(story_dir / rel)
        if not isinstance(doc, dict) or doc.get("schemaVersion") != STORY_SCHEMA_VERSION:
            raise ValueError(f"Invalid story schemaVersion: stories/{rel}")
        category = doc.get("category")
        slug = doc.get("slug")
        stories = doc.get("stories")
        if category not in STORY_CATEGORIES or not isinstance(slug, str) or not STORY_SLUG_RE.match(slug):
            raise ValueError(f"Invalid story category/slug: stories/{rel}")
        expected_rel = f"{category}/{slug}.json"
        if rel != expected_rel:
            raise ValueError(f"Story path mismatch: expected stories/{expected_rel}, got stories/{rel}")
        if not isinstance(stories, dict) or not stories:
            raise ValueError(f"Empty stories object: stories/{rel}")
        file_speakers = validate_speaker_map(doc.get("speakers"), f"stories/{rel}")

        for story_id in sorted(stories.keys()):
            if not STORY_ID_RE.match(story_id):
                raise ValueError(f"Invalid storyId {story_id!r} in stories/{rel}")
            if story_id in seen_story_ids:
                raise ValueError(f"Duplicate storyId {story_id}: {seen_story_ids[story_id]} / stories/{rel}")
            seen_story_ids[story_id] = f"stories/{rel}"

            entry = stories[story_id]
            label = f"stories/{rel}#{story_id}"
            if not isinstance(entry, dict):
                raise ValueError(f"Invalid story entry: {label}")
            paths = entry.get("paths")
            if not isinstance(paths, list) or not paths:
                raise ValueError(f"Missing paths in {label}")
            self_file = f"{story_id}.bin"
            shared_root = None
            file_paths = set()
            for p in paths:
                if not isinstance(p, str) or not STORY_PATH_RE.match(p):
                    raise ValueError(f"Invalid story path {p!r} in {label}")
                if p in seen_paths:
                    raise ValueError(f"Duplicate story path {p}: {seen_paths[p]} / {label}")
                seen_paths[p] = label
                file_paths.add(p)
                slash = p.rfind("/")
                remote = p[slash + 1:]
                if remote != self_file:
                    root_prefix = p[:slash + 1]
                    if category != "character" or root_prefix not in SHARED_PATH_ROOTS:
                        raise ValueError(f"Disallowed shared path {p} in {label}")
                    shared_root = root_prefix
            if shared_root is not None:
                for p in file_paths:
                    if p[:p.rfind("/") + 1] != shared_root:
                        raise ValueError(f"Mixed shared roots in {label}")
                if shared_root + self_file not in file_paths:
                    raise ValueError(f"Shared story missing self path in {label}")

            raw_lines = entry.get("lines")
            if not isinstance(raw_lines, list) or not raw_lines:
                raise ValueError(f"Missing lines in {label}")
            lines = [extract_story_line_zh(line, label) for line in raw_lines]
            choices = extract_story_choices_zh(entry.get("choices"), label)
            full_skip = extract_story_full_skip_zh(entry.get("fullSkip"), label)
            local_speakers = validate_speaker_map(entry.get("speakers"), label) if "speakers" in entry else None
            if local_speakers == {}:
                local_speakers = None
            fp = extract_story_short_fp(entry, label)
            items.append({
                "relPath": rel,
                "storyId": story_id,
                "paths": sorted(paths),
                "fileSpeakers": file_speakers,
                "localSpeakers": local_speakers,
                "fp": fp,
                "lines": lines,
                "choices": choices,
                "fullSkip": full_skip,
            })

    def canonical_speaker_key(speakers_map):
        sorted_map = {k: speakers_map[k] for k in sorted(speakers_map.keys())}
        return compact_json_bytes(sorted_map).decode("utf-8"), sorted_map

    def make_pack_doc(speakers, stories):
        return {
            "schemaVersion": STORY_SCHEMA_VERSION,
            "bundle": "stories",
            "speakers": speakers,
            "stories": stories,
        }

    def make_compact_story(item, group_id):
        compact = {}
        if group_id is not None:
            compact["s"] = group_id
        if item["fp"] is not None:
            compact["fp"] = item["fp"]
        if item["localSpeakers"]:
            compact["speakers"] = {k: item["localSpeakers"][k] for k in sorted(item["localSpeakers"].keys())}
        compact["lines"] = item["lines"]
        if item["choices"]:
            compact["choices"] = item["choices"]
        if item["fullSkip"] is not None:
            compact["fullSkip"] = item["fullSkip"]
        return compact

    packs = []
    pack_names = []
    pack_meta = {}
    by_path = {}
    pack_no = 1
    current_speakers = {}
    speaker_key_to_group = {}
    current_stories = {}
    current_story_count = 0

    def flush_pack():
        nonlocal pack_no, current_speakers, speaker_key_to_group, current_stories, current_story_count
        if not current_story_count:
            return
        pack_name = f"stories-{pack_no:03d}.json"
        doc = make_pack_doc(current_speakers, current_stories)
        buf = compact_json_bytes(doc)
        size = len(buf)
        if size >= hard_max_bytes:
            raise ValueError(f"Story bundle exceeds hard limit {hard_max_bytes} B: {pack_name} ({size} B)")
        if current_story_count > 1 and size > soft_max_bytes:
            raise ValueError(f"Story bundle exceeds soft limit {soft_max_bytes} B: {pack_name} ({size} B)")
        digest = sha256_bytes(buf)
        packs.append((pack_name, buf, digest, current_story_count))
        pack_names.append(pack_name)
        pack_meta[pack_name] = {"bytes": size, "sha256": digest, "stories": current_story_count}
        pack_no += 1
        current_speakers = {}
        speaker_key_to_group = {}
        current_stories = {}
        current_story_count = 0

    def ensure_speaker_group(speakers_map):
        if not speakers_map:
            return None
        key, sorted_map = canonical_speaker_key(speakers_map)
        if key in speaker_key_to_group:
            return speaker_key_to_group[key]
        group_id = f"g{len(speaker_key_to_group)}"
        speaker_key_to_group[key] = group_id
        current_speakers[group_id] = sorted_map
        return group_id

    for item in items:
        file_speakers = item["fileSpeakers"]
        if file_speakers:
            s_key, _ = canonical_speaker_key(file_speakers)
            preview_group = speaker_key_to_group.get(s_key, f"g{len(speaker_key_to_group)}")
        else:
            preview_group = None
        candidate_story = make_compact_story(item, preview_group)
        if current_story_count > 0:
            added_speakers_bytes = (
                len(compact_json_bytes(file_speakers)) + 16
                if preview_group is not None and preview_group not in current_speakers
                else 0
            )
            projected_bytes = (
                len(compact_json_bytes(make_pack_doc(current_speakers, current_stories)))
                + len(compact_json_bytes(candidate_story))
                + 48
                + added_speakers_bytes
            )
            if projected_bytes > target_bytes:
                flush_pack()

        group_id = ensure_speaker_group(file_speakers)
        current_stories[item["storyId"]] = make_compact_story(item, group_id)
        current_story_count += 1

        pack_idx = pack_no - 1
        self_file = f"{item['storyId']}.bin"
        for asset_path in item["paths"]:
            remote_file = asset_path[asset_path.rfind("/") + 1:]
            by_path[asset_path] = pack_idx if remote_file == self_file else [pack_idx, item["storyId"]]

    flush_pack()

    sorted_by_path = {k: by_path[k] for k in sorted(by_path.keys())}
    index_doc = {
        "schemaVersion": STORY_SCHEMA_VERSION,
        "kind": "story-index",
        "counts": {
            "stories": len(items),
            "paths": len(sorted_by_path),
            "packs": len(pack_names),
        },
        "packs": pack_names,
        "packMeta": pack_meta,
        "byPath": sorted_by_path,
    }
    index_buf = compact_json_bytes(index_doc)
    if len(index_buf) >= hard_max_bytes:
        raise ValueError(f"Story index exceeds hard limit {hard_max_bytes} B ({len(index_buf)} B)")
    return index_doc, index_buf, packs


def package_documents_zip(
    documents_zip,
    prebuilt_locales=None,
    target_bytes=DEFAULT_TARGET_BYTES,
    soft_max_bytes=DEFAULT_SOFT_MAX_BYTES,
    hard_max_bytes=DEFAULT_HARD_MAX_BYTES,
    allow_v1=False,
):
    documents_zip.parent.mkdir(parents=True, exist_ok=True)
    locales = PLUGIN / "Documents/locales"
    config_file = locales / "config.json"
    if not config_file.is_file():
        raise FileNotFoundError(f"Missing Android config.json: {config_file}")

    if prebuilt_locales is not None:
        manifest_path = prebuilt_locales / "catalog-manifest.json"
        zh_dir = prebuilt_locales / "zh-CN"
        if not manifest_path.is_file() or not zh_dir.is_dir():
            raise FileNotFoundError(f"Invalid prebuilt locales directory: {prebuilt_locales}")
        manifest = read_json(manifest_path)
        written = set()
        with ZipFile(documents_zip, "w", ZIP_DEFLATED) as output:
            for path in sorted(prebuilt_locales.rglob("*")):
                if path.is_file():
                    arcname = f"locales/{path.relative_to(prebuilt_locales).as_posix()}"
                    output.write(path, arcname)
                    written.add(arcname)
            if "locales/config.json" not in written:
                output.write(config_file, "locales/config.json")
        return manifest

    src_zh = locales / "zh-CN"
    if not src_zh.is_dir():
        raise FileNotFoundError(f"Missing locales/zh-CN: {src_zh}")

    file_entries = []
    total_json_bytes = 0
    other_json_files = 0
    zip_blobs = {}

    for folder in COPY_JSON_FOLDERS:
        folder_dir = src_zh / folder
        for rel in list_json_recursive(folder_dir):
            buf = compact_json_bytes(read_json(folder_dir / rel))
            if len(buf) >= hard_max_bytes:
                raise ValueError(f"JSON exceeds hard limit {hard_max_bytes} B: zh-CN/{folder}/{rel} ({len(buf)} B)")
            rel_path = f"zh-CN/{folder}/{rel}"
            zip_blobs[f"locales/{rel_path}"] = buf
            total_json_bytes += len(buf)
            other_json_files += 1
            file_entries.append({"path": rel_path, "bytes": len(buf), "sha256": sha256_bytes(buf)})

    character_records, unique_master_ids = extract_character_records(src_zh / "characters", allow_v1=allow_v1)
    char_bundles = pack_characters(character_records, target_bytes, soft_max_bytes, hard_max_bytes)
    char_bundle_manifest = []
    character_bundle_bytes = 0
    for name, buf, variants in char_bundles:
        rel_path = f"zh-CN/characters/{name}"
        digest = sha256_bytes(buf)
        zip_blobs[f"locales/{rel_path}"] = buf
        total_json_bytes += len(buf)
        character_bundle_bytes += len(buf)
        char_bundle_manifest.append({"path": rel_path, "bytes": len(buf), "sha256": digest, "variants": variants})
        file_entries.append({"path": rel_path, "bytes": len(buf), "sha256": digest})

    voice_map = extract_voice_map(src_zh / "voice-subtitles", allow_v1=allow_v1)
    voice_bundles = pack_voice_subtitles(voice_map, target_bytes, soft_max_bytes, hard_max_bytes)
    voice_bundle_manifest = []
    voice_bundle_bytes = 0
    for name, buf, keys in voice_bundles:
        rel_path = f"zh-CN/voice-subtitles/{name}"
        digest = sha256_bytes(buf)
        zip_blobs[f"locales/{rel_path}"] = buf
        total_json_bytes += len(buf)
        voice_bundle_bytes += len(buf)
        voice_bundle_manifest.append({"path": rel_path, "bytes": len(buf), "sha256": digest, "keys": keys})
        file_entries.append({"path": rel_path, "bytes": len(buf), "sha256": digest})

    story_index_doc, story_index_buf, story_packs = pack_stories(
        src_zh / "stories", target_bytes, soft_max_bytes, hard_max_bytes
    )
    story_bundle_manifest = []
    story_bundle_bytes = 0
    for pack_name, buf, digest, story_count in story_packs:
        rel_path = f"zh-CN/stories/{pack_name}"
        zip_blobs[f"locales/{rel_path}"] = buf
        total_json_bytes += len(buf)
        story_bundle_bytes += len(buf)
        story_bundle_manifest.append({"path": rel_path, "bytes": len(buf), "sha256": digest, "stories": story_count})
        file_entries.append({"path": rel_path, "bytes": len(buf), "sha256": digest})
    index_rel = "zh-CN/stories/story-index.json"
    index_digest = sha256_bytes(story_index_buf)
    zip_blobs[f"locales/{index_rel}"] = story_index_buf
    total_json_bytes += len(story_index_buf)
    story_index_bytes = len(story_index_buf)
    file_entries.append({"path": index_rel, "bytes": story_index_bytes, "sha256": index_digest})

    file_entries.sort(key=lambda item: item["path"])
    manifest = {
        "schemaVersion": SCHEMA_VERSION,
        "buildVersion": LOCALE_BUILD_VERSION,
        "sourceCommit": get_git_head(PLUGIN),
        "generatedAt": datetime.now(timezone.utc).isoformat(timespec="milliseconds").replace("+00:00", "Z"),
        "limits": {
            "targetBytes": target_bytes,
            "softMaxBytes": soft_max_bytes,
            "hardMaxBytes": hard_max_bytes,
        },
        "counts": {
            "jsonFiles": len(file_entries),
            "characterBundles": len(char_bundle_manifest),
            "voiceBundles": len(voice_bundle_manifest),
            "storyBundles": len(story_bundle_manifest),
            "otherJsonFiles": other_json_files,
            "storyBins": 0,
            "stories": story_index_doc["counts"]["stories"],
            "storyPaths": story_index_doc["counts"]["paths"],
            "characterVariants": len(character_records),
            "uniqueMasterCharacterIds": unique_master_ids,
            "voiceKeys": len(voice_map),
        },
        "totals": {
            "jsonBytes": total_json_bytes,
            "characterBundleBytes": character_bundle_bytes,
            "voiceBundleBytes": voice_bundle_bytes,
            "storyBundleBytes": story_bundle_bytes,
            "storyIndexBytes": story_index_bytes,
        },
        "bundles": {
            "characters": char_bundle_manifest,
            "voice-subtitles": voice_bundle_manifest,
            "stories": story_bundle_manifest,
        },
        "files": file_entries,
    }
    manifest_bytes = (json.dumps(manifest, ensure_ascii=False, indent=2) + "\n").encode("utf-8")
    zip_blobs["locales/catalog-manifest.json"] = manifest_bytes

    all_entries = [("locales/config.json", config_file)]
    all_entries.extend((name, None) for name in zip_blobs)
    all_entries.sort(key=lambda item: item[0])

    with ZipFile(documents_zip, "w", ZIP_DEFLATED) as output:
        for arcname, source_path in all_entries:
            if source_path is not None:
                output.write(source_path, arcname)
            else:
                output.writestr(arcname, zip_blobs[arcname])
    return manifest


def package_locales(decoded, documents_zip, prebuilt_locales=None, target_bytes=DEFAULT_TARGET_BYTES, allow_v1=False):
    assets = decoded / "assets/fkg-localization"
    assets.mkdir(parents=True, exist_ok=True)
    web = PLUGIN / "web"
    modules = json.loads((web / "runtime-order.json").read_text(encoding="utf-8"))
    locale_schema, story_schema, builder, *runtime, adapter = [
        (web / name).read_text(encoding="utf-8-sig").rstrip()
        for name in ("src/shared/locale-schema.js", "src/shared/story-schema.js", "build-catalog.js", *modules, "adapter.js")
    ]
    css = (web / "src/hooks/input-hint.css").read_text(encoding="utf-8-sig")
    shutil.copyfile(web / "fonts/NotoSansSC.ttf", assets / "NotoSansSC.ttf")
    shutil.copyfile(web / "fonts/OFL.txt", assets / "OFL.txt")
    guard = """(() => {
  if (location.origin !== "https://dugrqaqinbtcq.cloudfront.net" ||
      location.pathname !== "/product/ynnFQcGDLfaUcGhp/index.html") return;
  const marker = Symbol.for("fkg.android.localization");
  if (window[marker]) return;
  window[marker] = true;

"""
    bootstrap = "\n\n".join([guard, locale_schema, story_schema, builder, *runtime, f"const inputHintCss = {json.dumps(css)};", adapter])
    (assets / "bootstrap.js").write_text(bootstrap + "\n})();\n", encoding="utf-8")
    return package_documents_zip(
        documents_zip,
        prebuilt_locales=prebuilt_locales,
        target_bytes=target_bytes,
        allow_v1=allow_v1,
    )


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("decoded", type=Path, nargs="?")
    parser.add_argument("documents_zip", type=Path, nargs="?")
    parser.add_argument("--locales-only", type=Path, metavar="DOCUMENTS_ZIP",
                        help="Build only the bundled Documents-locales.zip without patching an APK")
    parser.add_argument("--prebuilt-locales", type=Path, metavar="DIR",
                        help="Package a prebuilt release locales directory (with catalog-manifest.json and zh-CN/)")
    parser.add_argument("--target-kb", type=int, default=512,
                        help="Target size in KiB for character and voice-subtitle bundles (default: 512)")
    parser.add_argument("--allow-v1", action="store_true",
                        help="Allow legacy v1 character/voice files when bundling")
    options = parser.parse_args()
    target_bytes = options.target_kb * 1024
    if options.locales_only is not None:
        manifest = package_documents_zip(
            options.locales_only,
            prebuilt_locales=options.prebuilt_locales,
            target_bytes=target_bytes,
            allow_v1=options.allow_v1,
        )
        print(json.dumps({
            "documentsZip": str(options.locales_only.resolve()),
            "buildVersion": manifest.get("buildVersion"),
            "counts": manifest.get("counts"),
            "totals": manifest.get("totals"),
            "bundles": manifest.get("bundles"),
        }, ensure_ascii=False, indent=2))
    else:
        if options.decoded is None or options.documents_zip is None:
            parser.error("decoded and documents_zip are required unless --locales-only is specified")
        patch_game(options.decoded)
        package_locales(
            options.decoded,
            options.documents_zip,
            prebuilt_locales=options.prebuilt_locales,
            target_bytes=target_bytes,
            allow_v1=options.allow_v1,
        )
