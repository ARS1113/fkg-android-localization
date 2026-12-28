(() => {
  "use strict";
  const ns = window.__FKG_L10N__;

  function canUseShakeBreast(game, navigator) {
    if (!navigator?._bodyImageSprite?.bitmap?.texture) return false;
    const navNs = game?.UIcomponent?.Navigation;
    const consts = game?.consts?.ConstNavigationCharacter;
    if (!navNs?.ShakeBreast) return false;
    const type = navigator._navigaterType;
    const legacyTypes = [
      consts?.NAVIGATION_CHARACTER_TYPE_NAZUNA_NORMAL,
      consts?.NAVIGATION_CHARACTER_TYPE_NAZUNA_DEFAULT,
      consts?.NAVIGATION_CHARACTER_TYPE_NAZUNA_SKIN,
      consts?.NAVIGATION_CHARACTER_TYPE_PADDINGTON,
      consts?.NAVIGATION_CHARACTER_TYPE_ARCHA,
      consts?.NAVIGATION_CHARACTER_TYPE_TENRAI,
    ];
    if (type != null && legacyTypes.includes(type)) return true;
    return Boolean(navNs.ShakeBreastParameterTable?.Instance?.getFindById?.(type));
  }

  function finishNavigatorWithoutShake(navigator) {
    if (navigator._fkgShakeFallbackTimer !== undefined) {
      clearTimeout(navigator._fkgShakeFallbackTimer);
      navigator._fkgShakeFallbackTimer = undefined;
    }
    if (navigator._shakeBreast) {
      try {
        navigator.removeChild?.(navigator._shakeBreast);
        navigator._shakeBreast.destroy?.();
      } catch {}
      navigator._shakeBreast = null;
    }
    if (navigator._characterBase == null || navigator._fkgShakeFallbackDone) return;
    navigator._fkgShakeFallbackDone = true;
    navigator._reservationExecuteEvent?.dispatch?.();
    navigator.checkCompleteAllFileLoaded?.();
  }

  function installNavigatorInteraction(game) {
    if (ns.config?.navigatorInteraction !== true) return;
    const navCtor = game?.UIcomponent?.Navigation?.NavigationCharacter;
    if (!navCtor?.prototype) return;

    ns.patchProto(navCtor, "ifLoadedThenShow", "android-nav-interaction:ifLoadedThenShow", (original) => function (...args) {
      if (this.isLoaded && !this._isMypage && Boolean(this._balloon?.parent) &&
          !this._shakeBreast && canUseShakeBreast(game, this)) {
        try {
          this.shakeSetting();
          if (this._shakeBreast && !this._shakeBreast._loadComp) {
            this._fkgShakeFallbackTimer = setTimeout(() => {
              this._fkgShakeFallbackTimer = undefined;
              if (this._characterBase != null && this._shakeBreast && !this._shakeBreast._loadComp && this.alpha === 0) {
                finishNavigatorWithoutShake(this);
              }
            }, 3000);
          }
          return;
        } catch (error) {
          console.warn("[FKG 汉化] 引导员互动初始化失败，已回退原版显示", error);
          finishNavigatorWithoutShake(this);
          return;
        }
      }
      return original.apply(this, args);
    });

    ns.patchProto(navCtor, "shakeSetting", "android-nav-interaction:shakeSetting", (original) => function (...args) {
      const result = original.apply(this, args);
      const shake = this._shakeBreast;
      if (shake && !shake._fkgTouchBound && typeof shake.on === "function") {
        shake._fkgTouchBound = true;
        const touchState = { inside: false, lastX: 0, lastY: 0, lastAt: 0 };
        const isTopSceneNavigator = () => {
          const main = window.game?.GameMain?.getSharedInstance?.();
          const top = main?._sceneList?.[main?._nowSceneIndex];
          if (!top?._nowLayer) return true;
          for (let node = this; node; node = node.parent) {
            if (node === top._nowLayer) return true;
          }
          return false;
        };
        const isPointInBreast = (event) => {
          const point = event?.data?.global;
          if (!point || typeof point.x !== "number" || typeof point.y !== "number") return false;
          const target = shake._breastSprite ?? shake;
          if (typeof target.containsPoint === "function") return Boolean(target.containsPoint(point));
          const bounds = target.getBounds?.();
          return Boolean(bounds?.contains?.(point.x, point.y));
        };
        const resetTouch = () => {
          touchState.inside = false;
        };
        shake.on("pointerdown", (event) => {
          if (event?.data?.pointerType === "mouse") return;
          if (!isTopSceneNavigator()) return;
          const point = event?.data?.global;
          touchState.inside = true;
          touchState.lastX = point?.x ?? 0;
          touchState.lastY = point?.y ?? 0;
          touchState.lastAt = Date.now();
          this.onMouseOverBreast(event);
        });
        shake.on("pointermove", (event) => {
          if (event?.data?.pointerType === "mouse") return;
          if (shake.worldVisible === false || !isTopSceneNavigator()) {
            resetTouch();
            return;
          }
          if (!isPointInBreast(event)) {
            touchState.inside = false;
            return;
          }
          const point = event.data.global;
          const now = Date.now();
          if (!touchState.inside) {
            touchState.inside = true;
            if (now - touchState.lastAt >= 60) {
              touchState.lastX = point.x;
              touchState.lastY = point.y;
              touchState.lastAt = now;
              this.onMouseOverBreast(event);
            }
            return;
          }
          const dx = point.x - touchState.lastX;
          const dy = point.y - touchState.lastY;
          if (dx * dx + dy * dy >= 784 && now - touchState.lastAt >= 110) {
            touchState.lastX = point.x;
            touchState.lastY = point.y;
            touchState.lastAt = now;
            this.onMouseOverBreast(event);
          }
        });
        shake.on("pointerup", resetTouch);
        shake.on("pointerupoutside", resetTouch);
        shake.on("pointercancel", resetTouch);
      }
      return result;
    });

    ns.patchProto(navCtor, "onMouseOverBreast", "android-nav-interaction:onMouseOverBreast", (original) => function (...args) {
      if (!this._shakeBreast || !this._balloon?.balloonText) return;
      return original.apply(this, args);
    });

    ns.patchProto(navCtor, "shakeBrestFilterLoadComplete", "android-nav-interaction:filterDone", (original) => function (...args) {
      if (this._fkgShakeFallbackTimer !== undefined) {
        clearTimeout(this._fkgShakeFallbackTimer);
        this._fkgShakeFallbackTimer = undefined;
      }
      return original.apply(this, args);
    });

    ns.patchProto(navCtor, "destroy", "android-nav-interaction:destroy", (original) => function (...args) {
      if (this._fkgShakeFallbackTimer !== undefined) {
        clearTimeout(this._fkgShakeFallbackTimer);
        this._fkgShakeFallbackTimer = undefined;
      }
      return original.apply(this, args);
    });

    const shakeCtor = game?.UIcomponent?.Navigation?.ShakeBreast;
    ns.patchProto(shakeCtor, "loadCompFilterTex", "android-nav-interaction:loadCompFilterTex", (original) => function (...args) {
      try {
        return original.apply(this, args);
      } catch (error) {
        console.warn("[FKG 汉化] 引导员互动滤镜渲染失败，已回退原版显示", error);
        if (this.parent && this.parent._shakeBreast === this) {
          finishNavigatorWithoutShake(this.parent);
        }
      }
    });
  }

  function installAvailable() {
    const game = typeof root === "undefined" ? window.root : root;
    ns.api.installGachaScope(game);
    ns.api.installFontMetrics(window.PIXI?.TextMetrics);
    ns.api.installText(window.PIXI?.Text?.prototype);
    ns.api.installStoryScripts(game?.scenedata?.SceneEventScript);
    ns.api.installCharacterStatTitles(game, window.PIXI);
    ns.api.installCharacterRoleDialog(game);
    ns.api.installEquipmentStatusPanel(game);
    ns.api.installMaterialStorage(game);
    ns.api.installItemTextLayout(game);
    ns.api.installPartyPreparationNotices(game);
    if (game) ns.api.installWhaleTextLayout(game);
    ns.api.installBattleSkillText(game);
    ns.api.installBattleText(game);
    ns.api.installRichItemMessages(game?.util?.StringUtil, game?.TEXT, game);
    ns.api.installExchangeConfirmations(game, window.PIXI);
    ns.api.installSkinShop(game);
    ns.api.installShopConfirmations(game);
    ns.api.installConfirmationTextBounds(game);
    ns.api.installUtilityScreens(game, window.PIXI);
    ns.api.installItemPackTitles(game);
    ns.api.installFlowerMemoryBook(game);
    ns.api.installExchangeSourceText(game);
    ns.api.installArchive(game);
    ns.api.installPopups(game);
    ns.api.installInputHints(game, window.fgui?.GTextInput);
    ns.api.installDomDialogs(game);
    ns.api.installLayouter(game);
    ns.api.installWrapBounds(game);
    ns.api.installTextTemplates(game);
    ns.api.installItemGetAll(game);
    ns.api.installPlayLog(game);
    ns.api.installMasterData(game);
    if (game) {
      ns.api.installMissionText(game);
      ns.api.installClaimText(game);
    }
    ns.api.installNavigationHelp(game);
    installNavigatorInteraction(game);
    ns.api.installFairyTextMetrics(window.fgui?.GTextField);
    ns.api.installTexturePadding(window.fgui?.UITextField?.prototype);
    for (const constructor of [window.MultiStyleText, game?.util?.MultiStyleText]) {
      if (Object.hasOwn(constructor?.prototype ?? {}, "updateText")) {
        ns.api.installTexturePadding(constructor.prototype);
        ns.api.installText(constructor.prototype, true);
      }
    }
    ns.api.installCapacityLayout(game);
    ns.api.installRewardListLayout(game, window.PIXI);
    ns.api.installAutoFit(game?.ui?.parts?.AutoCenteringText?.prototype, game?.ui?.parts?.ANCHOR);
    if (game) ns.api.installBookProfile(game);
    ns.api.installGraphicPreview(game?.scenedata?.SceneOption?.GraphicOption?.prototype);
    ns.api.installAbilityLayout(game?.scenedata?.SceneKnight?.KnightDetail?.prototype);
    if (game) ns.api.installAbilityPopup(game);
    if (ns.state.catalog && game) {
      const knight = game.scenedata?.SceneKnight;
      ns.api.installListMenus(game, "CHARACTER", knight?.CHARA_SORT, ns.state.catalog.characterMenu);
      ns.api.installListMenus(game, "EQUIPMENT", knight?.EQUIP_SORT, ns.state.catalog.equipmentMenu);
      const menus = ns.state.catalog.additionalMenus;
      ns.api.installListMenus(game, "KINIGHT_FLOWER_MEMORY", knight?.FLOWER_MEMORY_SORTTYPE, menus?.flowerMemory, {
        filterType: "KNIGHT_FLOWER_MEMORY",
      });
      ns.api.installListMenus(game, "CHARACTER_QUEST", knight?.CHARA_QUEST_SORT_KEY, menus?.characterQuest, {
        filterIds: knight?.CHARA_QUEST_FILTER,
      });
      ns.api.installListMenus(game, "EQUIPMENT_MATERIAL", knight?.EQUIP_STORAGE_SORT, menus?.storage);
      ns.api.installListMenus(game, "EQUIPMENT_MATERIAL_SELL", knight?.EQUIPMENT_MATERIAL_SELL_SORT ?? knight?.EQUIP_STORAGE_SORT, menus?.storage);
      ns.api.installListMenus(game, "EQUIPMENT_SYNTHESIS_MATERIAL_SELECT", knight?.EQUIPMENT_SYNTHESIS_MATERIAL_SELECT_SORT ?? knight?.EQUIP_STORAGE_SORT, menus?.storage);
      ns.api.installListMenus(game, "WHALE_CRUISER", game.scenedata?.SceneWhaleChara?.WHALE_CRUISER_SORT_KEY, menus?.whaleCruiser);
      ns.api.installListMenus(game, "KARAKURI_CHARACTER", knight?.CHARA_SORT, ns.state.catalog.characterMenu, { filterType: "CHARACTER" });
      ns.api.installFormationSort(game, menus?.formation);
      ns.api.installPresetNames(game);
      ns.api.installPlayerText(game);
      ns.api.installLeaderCard(game);
      ns.api.installGeneralMenus(game, ns.state.catalog.generalMenus);
      ns.api.refreshMasterData(game);
    }
  }

  function start() {
    ns.state.fontReady = false;
    ns.api.installCatalog();
    window.addEventListener('message', (event) => {
      if (event.source === window && event.origin === location.origin &&
          event.data?.channel === ns.api.channel && event.data.type === 'font-ready' &&
          event.data.status === 'loaded' && !ns.state.fontReady) {
        ns.state.fontReady = true;
        ns.state.fontStatus = event.data.status;
        ns.invalidateVisibleText();
        ns.api.refreshVoiceSubtitleFont?.();
        console.info('[FKG 汉化] 字体', ns.state.fontStatus);
      }
    });
    let timer;
    let attempts = 0;
    let gameReady = false;
    let lastInstallError;
    const voiceEnabled = ns.config?.voiceSubtitles !== false;
    let voiceStatus = voiceEnabled ? "waiting" : "disabled";
    function tick() {
      attempts++;
      const app = typeof root === "undefined" ? window.root : root;
      if (voiceEnabled) {
        try {
          voiceStatus = ns.api.installVoiceSubtitles(app, window.PIXI, window.Howl);
        } catch {
          voiceStatus = "waiting";
        }
      }
      if (!ns.state.catalog) ns.api.send({ type: "catalog-request" });
      let installed = false;
      try {
        installAvailable();
        installed = true;
      } catch (error) {
        if (lastInstallError !== String(error)) {
          lastInstallError = String(error);
          console.warn('[FKG 汉化] 游戏接口安装失败', error);
        }
      }
      gameReady = Boolean(installed && app?.masterdata?.MasterData?.prototype?.SetMasterData &&
        app?.ui?.layout?.Layouter?.prototype?.getText && app?.util?.StringUtil?.convertHtml &&
        app?.scenes?.SceneDialogMessage && window.PIXI?.Text && (window.MultiStyleText || app?.util?.MultiStyleText));
      ns.state.gameReady = gameReady;
      ns.state.voiceInstallStatus = voiceStatus;
      const ready = gameReady && (!voiceEnabled || voiceStatus === "manager-hooked" || voiceStatus === "native") &&
        ns.state.catalog && document.readyState === "complete";
      if (ready || attempts >= 180) {
        if (timer !== undefined) clearInterval(timer);
        timer = undefined;
        ns.state.polling = false;
      }
    }
    timer = setInterval(tick, 250);
    ns.state.polling = true;
    window.addEventListener("load", tick, { once: true });
    window.addEventListener("message", (event) => {
      if (event.source === window && event.origin === location.origin &&
          event.data?.channel === ns.api.channel && event.data.type === "catalog") tick();
    });
    window.addEventListener("pagehide", (event) => {
      if (!event.persisted) {
        clearInterval(timer);
        ns.state.polling = false;
      }
    });
    tick();
  }
  Object.assign(ns.api, { start });
})();
