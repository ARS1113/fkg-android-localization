"""Apply the Android localization hooks to a fresh Apktool decode of the game."""

import argparse
import json
from pathlib import Path
import shutil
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


def package_locales(decoded, documents_zip):
    assets = decoded / "assets/fkg-localization"
    assets.mkdir(parents=True, exist_ok=True)
    web = PLUGIN / "web"
    modules = json.loads((web / "runtime-order.json").read_text(encoding="utf-8"))
    schema, builder, *runtime, adapter = [
        (web / name).read_text(encoding="utf-8-sig").rstrip()
        for name in ("src/shared/locale-schema.js", "build-catalog.js", *modules, "adapter.js")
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
    bootstrap = "\n\n".join([guard, schema, builder, *runtime, f"const inputHintCss = {json.dumps(css)};", adapter])
    (assets / "bootstrap.js").write_text(bootstrap + "\n})();\n", encoding="utf-8")
    locales = PLUGIN / "Documents/locales"
    with ZipFile(documents_zip, "w", ZIP_DEFLATED) as output:
        for path in sorted(locales.rglob("*")):
            if path.is_file():
                output.write(path, path.relative_to(locales.parent).as_posix())


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("decoded", type=Path)
    parser.add_argument("documents_zip", type=Path)
    options = parser.parse_args()
    patch_game(options.decoded)
    package_locales(options.decoded, options.documents_zip)
