  const safeStoryPack = /^(?:stories-\d{3}|(?:character|main-and-event)\/[a-z0-9][a-z0-9_-]*)\.json$/u;

  async function handleStoryPackRequest(message, send) {
    const requestId = typeof message.requestId === "string" ? message.requestId : "";
    const pack = typeof message.pack === "string" ? message.pack : "";
    if (!requestId || requestId.length > 128) return;
    if (!safeStoryPack.test(pack)) {
      send({ type: "story-pack-response", requestId, pack, error: "非法剧情分包路径" });
      return;
    }
    try {
      const url = new URL("__fkg_localization__/stories/" + pack, location.href);
      const response = await fetch(url, { cache: "no-store", credentials: "omit" });
      if (!response.ok) throw new Error(`HTTP ${response.status}`);
      const rawText = await response.text();
      const bytes = typeof TextEncoder !== "undefined" ? new TextEncoder().encode(rawText).length : rawText.length;
      const data = JSON.parse(rawText.replace(/^\uFEFF/u, ""));
      if (!data || Array.isArray(data) || typeof data !== "object") throw new Error("剧情分包必须是 JSON 对象");
      send({ type: "story-pack-response", requestId, pack, data, bytes });
    } catch (error) {
      send({ type: "story-pack-response", requestId, pack, error: String(error) });
    }
  }

  async function loadAndroidFont(send) {
    try {
      const url = new URL("__fkg_localization__/NotoSansSC.ttf", location.href);
      const response = await fetch(url, { credentials: "omit" });
      if (!response.ok) throw new Error(`HTTP ${response.status}`);
      const font = new FontFace("Noto Sans SC", await response.arrayBuffer(), { weight: "100 900" });
      document.fonts.add(await font.load());
      send({ type: "font-ready", status: "loaded" });
    } catch (error) {
      console.warn("[FKG 汉化] 无法加载随包字体", error);
    }
  }

  fetch(new URL("__fkg_localization__/catalog.json", location.href), {
    cache: "no-store",
    credentials: "omit",
  }).then((response) => {
    if (!response.ok) throw new Error(`HTTP ${response.status}`);
    return response.json();
  }).then((folders) => {
    const ns = window.__FKG_L10N__;
    const { channel, send } = ns.api;
    const catalog = buildCatalog(folders);
    ns.config = Object.freeze({
      voiceSubtitles: folders.voiceSubtitles !== false,
      voiceSubtitleBoxOpacity: folders.voiceSubtitleBoxOpacity,
      voiceSubtitleTextOpacity: folders.voiceSubtitleTextOpacity,
      navigatorInteraction: folders.navigatorInteraction === true,
    });
    let catalogSent = false;
    window.addEventListener("message", (event) => {
      const message = event.data;
      if (event.source !== window || event.origin !== location.origin || message?.channel !== channel) return;
      if (message.type === "story-pack-request") {
        void handleStoryPackRequest(message, send);
        return;
      }
      if (message.type === "catalog-request" && !catalogSent) {
        catalogSent = true;
        send({ ...catalog, type: "catalog" });
      }
    });
    ns.api.start();

    const addInputHintStyle = () => {
      const style = document.createElement("style");
      style.textContent = inputHintCss;
      (document.head ?? document.documentElement).append(style);
    };
    if (document.documentElement) addInputHintStyle();
    else document.addEventListener("DOMContentLoaded", addInputHintStyle, { once: true });
    void loadAndroidFont(send);
  }).catch((error) => {
    console.error("[FKG 汉化] 无法加载外置词库", error);
  });
