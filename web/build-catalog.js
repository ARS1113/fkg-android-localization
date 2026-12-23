const coreUiFiles = ["layout.json", "interface.json", "character-menu.json", "equipment-menu.json", "additional-menus.json", "general-menus.json"];
const storyFilename = /^[a-f0-9]{32}\.bin$/u;
const dataFolders = ["stages", "items", "equipment", "garden", "archive", "story-meta", "flower-memory"];
let pendingRedirects = Promise.resolve();

function entriesOf(value) {
  return Object.entries(value ?? {}).filter(([, text]) => typeof text === "string" && text.trim());
}

function mergeEntries(target, value) {
  for (const [source, text] of entriesOf(value)) target[source] = text;
}

function rowsOf(value, field) {
  return (Array.isArray(value) ? value : []).filter((row) => {
    if (!Array.isArray(row) || typeof row[0] !== "string" || typeof row[1] !== "string") return false;
    if (["patterns", "itemRichPatterns", "whalePatterns", "missionPatterns", "htmlPatterns"].includes(field)) {
      try {
        new RegExp(row[0], "u");
        if (row[2] !== undefined && !Array.isArray(row[2])) return false;
      } catch {
        console.warn("[FKG 汉化] 略过无效的匹配规则", row[0]);
        return false;
      }
    }
    return true;
  });
}

function valuesByName(files) {
  return Object.keys(files).sort().map((name) => files[name]);
}

function buildCatalog(folders) {
  const files = Object.assign(Object.create(null), folders.ui?.json, ...dataFolders.map((name) => folders[name]?.json));
  const [layout, common, characterMenu, equipmentMenu, additionalMenus, generalMenus] = coreUiFiles.map((name) => files[name] ?? {});
  const extraUi = Object.fromEntries(Object.entries(files).filter(([name]) => !coreUiFiles.includes(name)));
  const ui = { ...common, entries: Object.create(null), patterns: [], richEntries: [], itemRichPatterns: [],
    systemTemplates: Object.create(null), textTemplates: Object.create(null), placeholderEntries: Object.create(null),
    htmlEntries: Object.create(null), htmlPatterns: [], scopedEntries: Object.create(null),
    bookProfileEntries: Object.create(null), graphicPreview: Object.create(null),
    materialEntries: Object.create(null), giftEntries: Object.create(null), gardenItemEntries: Object.create(null) };
  const flowerMemory = { names: Object.create(null), text: Object.create(null) };
  // Send each table once. The page indexes its files after extension messaging.
  const storySpeakerGroups = [];
  for (const file of [layout, common, ...valuesByName(folders.skills.json), generalMenus, ...valuesByName(extraUi)]) {
    for (const field of ["entries", "systemTemplates", "textTemplates", "placeholderEntries", "htmlEntries", "bookProfileEntries", "graphicPreview", "materialEntries", "giftEntries", "gardenItemEntries"]) {
      mergeEntries(ui[field], file[field]);
    }
    for (const field of ["patterns", "richEntries", "itemRichPatterns", "htmlPatterns"]) ui[field].push(...rowsOf(file[field], field));
    for (const [scope, entries] of Object.entries(file.scopedEntries ?? {})) {
      ui.scopedEntries[scope] ??= Object.create(null);
      mergeEntries(ui.scopedEntries[scope], entries);
    }
    mergeEntries(flowerMemory.names, file.flowerMemoryNames);
    for (const field of ["flowerMemoryEntries", "flowerMemoryAbilityFragments", "flowerMemoryAbilities"]) {
      mergeEntries(flowerMemory.text, file[field]);
    }
    const addSpeakerGroup = (group) => {
      const names = entriesOf(group?.names);
      if (!names.length || !Array.isArray(group?.files)) return;
      const groupFiles = group.files.filter(name => typeof name === "string" && storyFilename.test(name));
      if (groupFiles.length) storySpeakerGroups.push({ files: groupFiles, names: Object.fromEntries(names) });
    };
    const hasSingle = Object.hasOwn(file, "storySpeakers");
    const hasGroups = Object.hasOwn(file, "storySpeakerGroups");
    if (hasSingle && !hasGroups) {
      addSpeakerGroup(file.storySpeakers);
    } else if (hasGroups && !hasSingle && file.storySpeakerGroups && !Array.isArray(file.storySpeakerGroups) &&
        typeof file.storySpeakerGroups === "object") {
      for (const group of valuesByName(file.storySpeakerGroups)) addSpeakerGroup(group);
    }
  }
  const characters = valuesByName(folders.characters.json).filter((file) =>
    typeof file.baseName === "string" && file.baseName.trim() &&
    typeof file.variant === "string" && typeof file.displayName === "string" && file.displayName.trim());
  ui.patterns.push(...characters.flatMap((file) => rowsOf(file.patterns, "patterns")));
  ui.worldSearch = files["world-search.json"]?.worldSearch;
  ui.enchant = files["equipment-enchant.json"]?.enchant;
  ui.exchangeTerms = files["item-exchanges.json"]?.exchangeTerms;
  const gacha = files["gacha-seed-and-ticket.json"]?.gacha;
  ui.gacha = { entries: Object.fromEntries(entriesOf(gacha?.entries)), patterns: rowsOf(gacha?.patterns, "patterns") };
  const present = files["present-sources.json"]?.presentSources;
  ui.presentSources = {
    entries: Object.fromEntries(entriesOf(present?.entries)),
    names: Object.fromEntries(entriesOf(present?.names)),
    patterns: rowsOf(present?.patterns, "patterns"),
    datePatterns: rowsOf(present?.datePatterns, "patterns"),
  };
  const battleSkills = folders.skills.json["battle-skill-templates.json"]?.battleSkills;
  ui.battleSkills = { names: Object.fromEntries(entriesOf(battleSkills?.names)), patterns: rowsOf(battleSkills?.patterns, "patterns") };
  ui.navigationHelp = Object.fromEntries(entriesOf(files["navigation-help.json"]?.navigationHelp));
  ui.leaderCard = files["leader-card.json"]?.leaderCard;
  ui.skinShop = files["skin-and-packs.json"]?.skinShop;
  ui.whaleEntries = Object.fromEntries(entriesOf(files["whale-cruiser.json"]?.whaleEntries));
  ui.whalePatterns = rowsOf(files["whale-cruiser.json"]?.whalePatterns, "whalePatterns");
  ui.normalizedBlocklist = files['locale-policies.json']?.normalizedBlocklist ?? [];
  const templates = files["text-templates.json"];
  for (const field of ["itemDialogTemplates", "sourceTemplates", "dynamicTemplates", "templateArguments", "contextualTemplates", "dynamicArgumentSlots", "literalSlots", "templateArgEntries"]) ui[field] = templates?.[field];
  const missions = files["missions.json"];
  ui.missions = { entries: Object.fromEntries(entriesOf(missions?.missionEntries)),
    rewards: Object.fromEntries(entriesOf(missions?.missionRewardEntries)),
    patterns: rowsOf(missions?.missionPatterns, "missionPatterns") };
  const voiceSubtitles = Object.create(null);
  for (const file of valuesByName(folders["voice-subtitles"]?.json ?? {})) {
    for (const [resource, line] of Object.entries(file.voices ?? {})) {
      if (!/^[cf]\/[1-9]\d*\/[a-z0-9_]+$/u.test(resource) || typeof line?.zhCN !== "string" || !line.zhCN.trim()) continue;
      voiceSubtitles[resource] = Object.hasOwn(voiceSubtitles, resource) && voiceSubtitles[resource] !== line.zhCN
        ? undefined : line.zhCN;
    }
  }
  return { ui, characters, characterMenu, equipmentMenu, additionalMenus, generalMenus, flowerMemory, storySpeakerGroups,
    voiceSubtitles };
}
