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
    });
    const onCatalogRequest = (event) => {
      if (event.source !== window || event.origin !== location.origin ||
          event.data?.channel !== channel || event.data.type !== "catalog-request") return;
      window.removeEventListener("message", onCatalogRequest);
      send({ ...catalog, type: "catalog" });
    };
    window.addEventListener("message", onCatalogRequest);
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
