  fetch(new URL("__fkg_localization__/catalog.json", location.href), {
    cache: "no-store",
    credentials: "omit",
  }).then((response) => {
    if (!response.ok) throw new Error(`HTTP ${response.status}`);
    return response.json();
  }).then((folders) => {
    const channel = "fkg-localization-v1";
    const catalog = buildCatalog(folders);
    const onCatalogRequest = (event) => {
      if (event.source !== window || event.origin !== location.origin ||
          event.data?.channel !== channel || event.data.type !== "catalog-request") return;
      window.postMessage({ ...catalog, channel, type: "catalog" }, location.origin);
      window.removeEventListener("message", onCatalogRequest);
    };
    window.addEventListener("message", onCatalogRequest);
    startLocalization();
  }).catch((error) => {
    console.error("[FKG 汉化] 无法加载外置词库", error);
  });
