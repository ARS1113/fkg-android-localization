package fkg.localization;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import android.util.Log;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

final class LocaleFiles {
    static final String ASSETS = "fkg-localization/";
    private static final String TAG = "FKG-Localization";
    private static final String CACHE_DIR_NAME = "fkg-locale-cache";
    private static final String CACHE_META_FILE = "cache-meta.json";
    private static final String CACHE_CATALOG_FILE = "catalog.json";
    private static final int CACHE_FORMAT_VERSION = 1;
    private static final String[] TEXT_FOLDERS = {
            "ui", "stages", "items", "equipment", "garden", "archive", "story-meta",
            "flower-memory", "skills", "characters", "voice-subtitles"
    };
    private static final String MAIN_STORIES = "main and event story";
    private static final String[] STORY_FOLDERS = {"character story", MAIN_STORIES};
    private static final Pattern STORY_NAME = Pattern.compile("[a-f0-9]{32}\\.bin");
    private static final Pattern VALID_STORY_PATH =
            Pattern.compile("assets/event/(?:[a-zA-Z0-9_-]+/)*[a-f0-9]{32}\\.bin");
    private static final Set<String> SHARED_STORY_ROOTS =
            new HashSet<>(Arrays.asList("assets/event/new/", "assets/event/story/"));
    private static final int MAX_JSON_BYTES = 2 * 1024 * 1024;
    private static final int MAX_CACHE_CATALOG_BYTES = 32 * 1024 * 1024;
    private static final int MAX_JSON_DEPTH = 128;
    private static final byte[] HEX = "0123456789abcdef".getBytes(StandardCharsets.US_ASCII);

    static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("fkg-android-localization", Context.MODE_PRIVATE);
    }

    static boolean hasZhDirectory(Context context, Uri tree) throws IOException {
        Entry zh = list(context.getContentResolver(), tree, DocumentsContract.getTreeDocumentId(tree)).get("zh-CN/");
        return zh != null && zh.dir;
    }

    static void clearCache(Context context) {
        File dir = cacheDirectory(context);
        if (dir == null || !dir.isDirectory()) return;
        for (String name : new String[] {
                CACHE_META_FILE, CACHE_CATALOG_FILE,
                CACHE_META_FILE + ".tmp", CACHE_CATALOG_FILE + ".tmp"
        }) {
            File file = new File(dir, name);
            if (file.exists() && !file.delete()) {
                Log.w(TAG, "Failed to delete locale cache file: " + file.getName());
            }
        }
    }

    private static File cacheDirectory(Context context) {
        File base = context.getNoBackupFilesDir();
        if (base == null) base = context.getCacheDir();
        return base == null ? null : new File(base, CACHE_DIR_NAME);
    }

    static Snapshot read(Context context) throws IOException, JSONException {
        String savedTree = preferences(context).getString("tree", null);
        if (savedTree == null) throw new FileNotFoundException("No locale folder is selected");
        Uri tree = Uri.parse(savedTree);
        ContentResolver resolver = context.getContentResolver();
        Map<String, Entry> root = list(resolver, tree, DocumentsContract.getTreeDocumentId(tree));
        Entry configEntry = root.get("config.json");
        byte[] configBytes = configEntry == null ? null : readRawBytes(resolver, tree, configEntry, MAX_JSON_BYTES);
        JSONObject config = configBytes == null ? new JSONObject() : parseValidatedObject(configBytes);
        Object enabled = config.opt("enabled");
        if (Boolean.FALSE.equals(enabled)) return null;
        if (config.has("enabled") && !Boolean.TRUE.equals(enabled)) {
            throw new JSONException("config.json: enabled must be a boolean");
        }

        Entry language = root.get("zh-CN/");
        if (language == null || !language.dir) throw new FileNotFoundException("Missing zh-CN");
        Map<String, Entry> directories = list(resolver, tree, language.id);
        Entry ui = directories.get("ui and others/");
        if (ui == null || !ui.dir) throw new FileNotFoundException("Missing zh-CN/ui and others");

        boolean voiceSubtitles = !Boolean.FALSE.equals(config.opt("voiceSubtitles"));
        boolean cacheable = true;
        byte[] manifestBytes = null;
        Entry manifestEntry = root.get("catalog-manifest.json");
        if (manifestEntry != null && !manifestEntry.dir) {
            try {
                manifestBytes = readRawBytes(resolver, tree, manifestEntry, MAX_JSON_BYTES);
            } catch (IOException error) {
                Log.w(TAG, "Ignoring unreadable catalog-manifest.json for cache fingerprint", error);
                cacheable = false;
            }
        }

        Map<String, List<ScannedFile>> textFiles = new LinkedHashMap<>();
        for (String folder : TEXT_FOLDERS) {
            List<ScannedFile> folderFiles = new ArrayList<>();
            if (voiceSubtitles || !"voice-subtitles".equals(folder)) {
                Entry directory = folder.equals("ui") ? ui : directories.get(folder + "/");
                if (directory != null && directory.dir) {
                    boolean allowSpeakersSubdirs = "story-meta".equals(folder);
                    Deque<String[]> queue = new ArrayDeque<>();
                    queue.add(new String[] {directory.id, ""});
                    while (!queue.isEmpty()) {
                        String[] current = queue.removeFirst();
                        String currentDir = current[0];
                        String prefix = current[1];
                        for (Map.Entry<String, Entry> item : list(resolver, tree, currentDir).entrySet()) {
                            String name = item.getKey();
                            Entry entry = item.getValue();
                            if (entry.dir) {
                                String dirName = name.substring(0, name.length() - 1);
                                if (allowSpeakersSubdirs && (!prefix.isEmpty() || "speakers".equals(dirName))) {
                                    queue.addLast(new String[] {entry.id, prefix + dirName + "/"});
                                }
                            } else if (name.endsWith(".json")) {
                                if (entry.size < 0L || entry.lastModified <= 0L) cacheable = false;
                                folderFiles.add(new ScannedFile(prefix + name, entry));
                            }
                        }
                    }
                }
            }
            Collections.sort(folderFiles, Comparator.comparing(file -> file.relativeName));
            textFiles.put(folder, folderFiles);
        }

        Map<String, ScannedStory> scannedStories = new LinkedHashMap<>();
        for (String folder : STORY_FOLDERS) {
            Entry storyDir = directories.get(folder + "/");
            if (storyDir == null || !storyDir.dir) continue;
            List<Map.Entry<String, Entry>> entries = new ArrayList<>(list(resolver, tree, storyDir.id).entrySet());
            Collections.sort(entries, Comparator.comparing(Map.Entry::getKey));
            boolean isMain = MAIN_STORIES.equals(folder);
            for (Map.Entry<String, Entry> file : entries) {
                String name = file.getKey();
                Entry entry = file.getValue();
                if (!entry.dir && STORY_NAME.matcher(name).matches()) {
                    if (scannedStories.containsKey(name)) {
                        throw new JSONException("重复的剧情文件名 " + name);
                    }
                    if (entry.size < 0L || entry.lastModified <= 0L) cacheable = false;
                    scannedStories.put(name, new ScannedStory(name, isMain, entry));
                }
            }
        }

        String fingerprint = cacheable
                ? computeFingerprint(savedTree, configBytes, manifestBytes, textFiles, scannedStories)
                : null;
        if (fingerprint != null) {
            Snapshot cached = tryLoadCache(context, fingerprint);
            if (cached != null) return cached;
        }

        ByteArrayOutputStream out = new ByteArrayOutputStream(voiceSubtitles ? 1024 * 1024 : 512 * 1024);
        writeAscii(out, "{\"voiceSubtitles\":");
        writeAscii(out, voiceSubtitles ? "true" : "false");
        for (String key : new String[] {"voiceSubtitleBoxOpacity", "voiceSubtitleTextOpacity"}) {
            Object opacity = config.opt(key);
            if (opacity instanceof Number) {
                double value = ((Number) opacity).doubleValue();
                if (Double.isNaN(value) || Double.isInfinite(value)) {
                    throw new JSONException("config.json: " + key + " must be finite");
                }
                out.write(',');
                writeJsonString(out, key);
                out.write(':');
                writeAscii(out, JSONObject.numberToString((Number) opacity));
            }
        }

        JSONObject uiStoryPathsHolder = null;
        JSONObject storyMetaPathsHolder = null;
        for (String folder : TEXT_FOLDERS) {
            out.write(',');
            writeJsonString(out, folder);
            writeAscii(out, ":{\"json\":{");
            List<ScannedFile> folderFiles = textFiles.get(folder);
            int fileCount = 0;
            if (folderFiles != null) {
                for (ScannedFile scanned : folderFiles) {
                    byte[] raw = readRawBytes(resolver, tree, scanned.entry, MAX_JSON_BYTES);
                    ValidatedObject json = validateJsonObject(raw);
                    if (json.empty) continue;
                    if (fileCount++ > 0) out.write(',');
                    writeJsonString(out, scanned.relativeName);
                    out.write(':');
                    out.write(raw, json.offset, json.length);
                    if ("story-paths.json".equals(scanned.relativeName)) {
                        if ("story-meta".equals(folder)) {
                            storyMetaPathsHolder = new JSONObject(
                                    new String(raw, json.offset, json.length, StandardCharsets.UTF_8));
                        } else if ("ui".equals(folder)) {
                            uiStoryPathsHolder = new JSONObject(
                                    new String(raw, json.offset, json.length, StandardCharsets.UTF_8));
                        }
                    }
                }
            }
            if (folder.equals("ui") && fileCount == 0) {
                throw new FileNotFoundException("No UI dictionaries in zh-CN/ui and others");
            }
            writeAscii(out, "}}");
        }
        out.write('}');

        Map<String, Story> localStories = new LinkedHashMap<>();
        for (ScannedStory scanned : scannedStories.values()) {
            Uri document = DocumentsContract.buildDocumentUriUsingTree(tree, scanned.entry.id);
            if (scanned.entry.size == 0L) {
                throw new IOException("Cannot read " + scanned.name);
            } else if (scanned.entry.size < 0L) {
                try (InputStream stream = resolver.openInputStream(document)) {
                    if (stream == null || stream.read() == -1) throw new IOException("Cannot read " + scanned.name);
                }
            }
            localStories.put(scanned.name, new Story(document, scanned.main, scanned.name));
        }

        JSONObject pathIndex = resolveStoryPathsHolder(storyMetaPathsHolder, uiStoryPathsHolder);
        StoryIndex storyIndex = buildStoryIndex(pathIndex, localStories);
        Snapshot snapshot = new Snapshot(
                out.toByteArray(),
                storyIndex.byPath,
                storyIndex.fallbackByName);
        if (fingerprint != null) {
            saveCache(context, fingerprint, snapshot);
        }
        return snapshot;
    }

    private static String computeFingerprint(
            String savedTree,
            byte[] configBytes,
            byte[] manifestBytes,
            Map<String, List<ScannedFile>> textFiles,
            Map<String, ScannedStory> scannedStories) {
        MessageDigest digest = sha256Digest();
        updateField(digest, "v", Integer.toString(CACHE_FORMAT_VERSION));
        updateField(digest, "tree", savedTree);
        updateField(digest, "config", configBytes == null ? "<absent>" : sha256Hex(configBytes));
        updateField(digest, "manifest", manifestBytes == null ? "<absent>" : sha256Hex(manifestBytes));
        for (Map.Entry<String, List<ScannedFile>> folderEntry : textFiles.entrySet()) {
            String folder = folderEntry.getKey();
            for (ScannedFile file : folderEntry.getValue()) {
                updateField(digest, "j", folder + "/" + file.relativeName + "\0" + file.entry.id
                        + "\0" + file.entry.size + "\0" + file.entry.lastModified);
            }
        }
        List<String> storyNames = new ArrayList<>(scannedStories.keySet());
        Collections.sort(storyNames);
        for (String name : storyNames) {
            ScannedStory story = scannedStories.get(name);
            updateField(digest, "s", (story.main ? "1:" : "0:") + story.name + "\0" + story.entry.id
                    + "\0" + story.entry.size + "\0" + story.entry.lastModified);
        }
        return toHex(digest.digest());
    }

    private static void updateField(MessageDigest digest, String tag, String value) {
        digest.update(tag.getBytes(StandardCharsets.UTF_8));
        digest.update((byte) '=');
        digest.update(value.getBytes(StandardCharsets.UTF_8));
        digest.update((byte) '\n');
    }

    private static Snapshot tryLoadCache(Context context, String expectedFingerprint) {
        File dir = cacheDirectory(context);
        if (dir == null) return null;
        File metaFile = new File(dir, CACHE_META_FILE);
        File catalogFile = new File(dir, CACHE_CATALOG_FILE);
        if (!metaFile.isFile() || !catalogFile.isFile()) return null;
        try {
            byte[] metaRaw = readFileBytes(metaFile, MAX_JSON_BYTES);
            JSONObject meta = parseValidatedObject(metaRaw);
            Object version = meta.opt("cacheFormatVersion");
            if (!(version instanceof Number) || ((Number) version).intValue() != CACHE_FORMAT_VERSION) {
                clearCache(context);
                return null;
            }
            if (!expectedFingerprint.equals(meta.opt("fingerprint"))) {
                return null;
            }
            Object expectedSha = meta.opt("catalogSha256");
            Object expectedBytesObj = meta.opt("catalogBytes");
            if (!(expectedSha instanceof String) || !(expectedBytesObj instanceof Number)) {
                clearCache(context);
                return null;
            }
            long expectedBytes = ((Number) expectedBytesObj).longValue();
            if (expectedBytes <= 0L || expectedBytes > MAX_CACHE_CATALOG_BYTES || catalogFile.length() != expectedBytes) {
                clearCache(context);
                return null;
            }
            byte[] catalog = readFileBytes(catalogFile, MAX_CACHE_CATALOG_BYTES);
            if (catalog.length != expectedBytes || !expectedSha.equals(sha256Hex(catalog))) {
                clearCache(context);
                return null;
            }
            Object rawStories = meta.opt("stories");
            Object rawByPath = meta.opt("byPath");
            Object rawFallback = meta.opt("fallback");
            if (!(rawStories instanceof JSONArray) || !(rawByPath instanceof JSONArray)
                    || !(rawFallback instanceof JSONArray)) {
                clearCache(context);
                return null;
            }
            JSONArray storiesArr = (JSONArray) rawStories;
            List<Story> stories = new ArrayList<>(storiesArr.length());
            for (int i = 0; i < storiesArr.length(); i++) {
                Object rowObj = storiesArr.opt(i);
                if (!(rowObj instanceof JSONArray) || ((JSONArray) rowObj).length() != 3) {
                    clearCache(context);
                    return null;
                }
                JSONArray row = (JSONArray) rowObj;
                Object fileName = row.opt(0);
                Object docUri = row.opt(1);
                Object mainFlag = row.opt(2);
                if (!(fileName instanceof String) || !(docUri instanceof String) || !(mainFlag instanceof Number)) {
                    clearCache(context);
                    return null;
                }
                stories.add(new Story(Uri.parse((String) docUri), ((Number) mainFlag).intValue() != 0, (String) fileName));
            }
            JSONArray byPathArr = (JSONArray) rawByPath;
            Map<String, Story> storiesByPath = new LinkedHashMap<>();
            for (int i = 0; i < byPathArr.length(); i++) {
                Object rowObj = byPathArr.opt(i);
                if (!(rowObj instanceof JSONArray) || ((JSONArray) rowObj).length() != 2) {
                    clearCache(context);
                    return null;
                }
                JSONArray row = (JSONArray) rowObj;
                Object pathObj = row.opt(0);
                Object idxObj = row.opt(1);
                if (!(pathObj instanceof String) || !(idxObj instanceof Number)) {
                    clearCache(context);
                    return null;
                }
                int idx = ((Number) idxObj).intValue();
                if (idx < 0 || idx >= stories.size()) {
                    clearCache(context);
                    return null;
                }
                storiesByPath.put((String) pathObj, stories.get(idx));
            }
            JSONArray fallbackArr = (JSONArray) rawFallback;
            Map<String, Story> fallbackStoriesByName = new LinkedHashMap<>();
            for (int i = 0; i < fallbackArr.length(); i++) {
                Object idxObj = fallbackArr.opt(i);
                if (!(idxObj instanceof Number)) {
                    clearCache(context);
                    return null;
                }
                int idx = ((Number) idxObj).intValue();
                if (idx < 0 || idx >= stories.size()) {
                    clearCache(context);
                    return null;
                }
                Story story = stories.get(idx);
                fallbackStoriesByName.put(story.localFile, story);
            }
            return new Snapshot(catalog, storiesByPath, fallbackStoriesByName);
        } catch (IOException | JSONException | RuntimeException error) {
            Log.w(TAG, "Locale cache invalid or unreadable; rebuilding", error);
            clearCache(context);
            return null;
        }
    }

    private static void saveCache(Context context, String fingerprint, Snapshot snapshot) {
        File dir = cacheDirectory(context);
        if (dir == null) return;
        if (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) return;
        File catalogFile = new File(dir, CACHE_CATALOG_FILE);
        File metaFile = new File(dir, CACHE_META_FILE);
        try {
            writeAtomically(catalogFile, snapshot.catalog);
            byte[] metaBytes = serializeCacheMeta(fingerprint, snapshot);
            writeAtomically(metaFile, metaBytes);
        } catch (IOException error) {
            Log.w(TAG, "Failed to save locale cache", error);
            clearCache(context);
        }
    }

    private static byte[] serializeCacheMeta(String fingerprint, Snapshot snapshot) {
        List<Story> stories = new ArrayList<>();
        IdentityHashMap<Story, Integer> storyIndices = new IdentityHashMap<>();
        for (Story story : snapshot.storiesByPath.values()) {
            if (!storyIndices.containsKey(story)) {
                storyIndices.put(story, stories.size());
                stories.add(story);
            }
        }
        for (Story story : snapshot.fallbackStoriesByName.values()) {
            if (!storyIndices.containsKey(story)) {
                storyIndices.put(story, stories.size());
                stories.add(story);
            }
        }

        ByteArrayOutputStream out = new ByteArrayOutputStream(64 * 1024);
        writeAscii(out, "{\"cacheFormatVersion\":");
        writeAscii(out, Integer.toString(CACHE_FORMAT_VERSION));
        writeAscii(out, ",\"fingerprint\":");
        writeJsonString(out, fingerprint);
        writeAscii(out, ",\"catalogSha256\":");
        writeJsonString(out, sha256Hex(snapshot.catalog));
        writeAscii(out, ",\"catalogBytes\":");
        writeAscii(out, Integer.toString(snapshot.catalog.length));

        writeAscii(out, ",\"stories\":[");
        for (int i = 0; i < stories.size(); i++) {
            if (i > 0) out.write(',');
            Story story = stories.get(i);
            out.write('[');
            writeJsonString(out, story.localFile);
            out.write(',');
            writeJsonString(out, story.document.toString());
            out.write(',');
            out.write(story.main ? '1' : '0');
            out.write(']');
        }

        writeAscii(out, "],\"byPath\":[");
        int pathIdx = 0;
        for (Map.Entry<String, Story> entry : snapshot.storiesByPath.entrySet()) {
            if (pathIdx++ > 0) out.write(',');
            out.write('[');
            writeJsonString(out, entry.getKey());
            out.write(',');
            writeAscii(out, Integer.toString(storyIndices.get(entry.getValue())));
            out.write(']');
        }

        writeAscii(out, "],\"fallback\":[");
        int fallbackIdx = 0;
        for (Story story : snapshot.fallbackStoriesByName.values()) {
            if (fallbackIdx++ > 0) out.write(',');
            writeAscii(out, Integer.toString(storyIndices.get(story)));
        }
        writeAscii(out, "]}");
        return out.toByteArray();
    }

    private static void writeAtomically(File target, byte[] data) throws IOException {
        File temp = new File(target.getParentFile(), target.getName() + ".tmp");
        try (FileOutputStream output = new FileOutputStream(temp)) {
            output.write(data);
            output.flush();
        }
        if (!temp.renameTo(target)) {
            if (target.exists() && !target.delete()) {
                temp.delete();
                throw new IOException("Cannot replace cache file: " + target.getName());
            }
            if (!temp.renameTo(target)) {
                temp.delete();
                throw new IOException("Cannot rename cache file: " + target.getName());
            }
        }
    }

    private static byte[] readFileBytes(File file, int limit) throws IOException {
        long size = file.length();
        if (size > limit) throw new IOException("Cache file exceeds size limit");
        int initialCapacity = size > 0 ? (int) size : 4096;
        return readBytes(new FileInputStream(file), limit, initialCapacity);
    }

    private static MessageDigest sha256Digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }

    private static String sha256Hex(byte[] data) {
        return toHex(sha256Digest().digest(data));
    }

    private static String toHex(byte[] bytes) {
        byte[] out = new byte[bytes.length * 2];
        for (int i = 0; i < bytes.length; i++) {
            int b = bytes[i] & 0xFF;
            out[i * 2] = HEX[b >>> 4];
            out[i * 2 + 1] = HEX[b & 0x0F];
        }
        return new String(out, StandardCharsets.US_ASCII);
    }

    static JSONObject resolveStoryPathsHolder(JSONObject storyMetaHolder, JSONObject uiHolder) throws JSONException {
        JSONObject holder = storyMetaHolder != null ? storyMetaHolder : uiHolder;
        if (holder == null) return new JSONObject();
        Object raw = holder.opt("storyPaths");
        if (!(raw instanceof JSONObject)) {
            throw new JSONException("剧情路径索引 storyPaths 必须是对象");
        }
        return (JSONObject) raw;
    }

    static JSONObject resolveStoryPaths(JSONObject storyMetaFiles, JSONObject uiFiles) throws JSONException {
        JSONObject storyMetaHolder = storyMetaFiles != null && storyMetaFiles.has("story-paths.json")
                ? storyMetaFiles.getJSONObject("story-paths.json") : null;
        JSONObject uiHolder = uiFiles != null && uiFiles.has("story-paths.json")
                ? uiFiles.getJSONObject("story-paths.json") : null;
        return resolveStoryPathsHolder(storyMetaHolder, uiHolder);
    }

    // Mirrors PC story-paths.js validation and buildStoryRules routing.
    static StoryIndex buildStoryIndex(JSONObject pathIndex, Map<String, Story> localStories) throws JSONException {
        if (pathIndex == null) {
            throw new JSONException("剧情路径索引 storyPaths 必须是对象");
        }
        Map<String, Story> byPath = new LinkedHashMap<>();
        Map<String, String> owners = new LinkedHashMap<>();
        Iterator<String> keys = pathIndex.keys();
        while (keys.hasNext()) {
            String file = keys.next();
            Story story = localStories.get(file);
            if (story == null) {
                throw new JSONException("剧情路径缺少本地 BIN " + file);
            }
            Object rawPaths = pathIndex.opt(file);
            if (!(rawPaths instanceof JSONArray) || ((JSONArray) rawPaths).length() == 0) {
                throw new JSONException("剧情路径列表无效 " + file);
            }
            JSONArray paths = (JSONArray) rawPaths;
            String sharedRoot = null;
            Set<String> filePaths = new HashSet<>();
            for (int i = 0; i < paths.length(); i++) {
                Object rawPath = paths.opt(i);
                if (!(rawPath instanceof String) || !VALID_STORY_PATH.matcher((String) rawPath).matches()) {
                    throw new JSONException("非法剧情路径 " + file + " " + rawPath);
                }
                String path = (String) rawPath;
                if (owners.containsKey(path)) {
                    throw new JSONException("重复剧情路径 " + path + " " + owners.get(path) + " / " + file);
                }
                owners.put(path, file);
                byPath.put(path, story);
                filePaths.add(path);
                int slash = path.lastIndexOf('/');
                String remote = path.substring(slash + 1);
                if (remote.equals(file)) continue;
                String root = path.substring(0, slash + 1);
                if (story.main || !SHARED_STORY_ROOTS.contains(root)) {
                    throw new JSONException("仅初入手和个人剧情允许异名映射 " + path + " / " + file);
                }
                if (localStories.containsKey(remote) && !pathIndex.has(remote)) {
                    throw new JSONException("剧情路径与未登记 BIN 自动匹配冲突 " + path + " / " + file);
                }
                sharedRoot = root;
            }
            if (sharedRoot != null) {
                for (String path : filePaths) {
                    String root = path.substring(0, path.lastIndexOf('/') + 1);
                    if (!sharedRoot.equals(root)) {
                        throw new JSONException("共享译件禁止混用剧情目录 " + file);
                    }
                }
                if (!filePaths.contains(sharedRoot + file)) {
                    throw new JSONException("共享译件缺少自身路径 " + file);
                }
            }
        }
        Map<String, Story> fallbackByName = new LinkedHashMap<>();
        for (Map.Entry<String, Story> entry : localStories.entrySet()) {
            if (!pathIndex.has(entry.getKey())) {
                fallbackByName.put(entry.getKey(), entry.getValue());
            }
        }
        return new StoryIndex(byPath, fallbackByName);
    }

    private static Map<String, Entry> list(ContentResolver resolver, Uri tree, String directoryId) throws IOException {
        Map<String, Entry> children = new LinkedHashMap<>();
        if (directoryId == null) return children;
        Uri uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, directoryId);
        String[] columns = {
                Document.COLUMN_DOCUMENT_ID,
                Document.COLUMN_DISPLAY_NAME,
                Document.COLUMN_MIME_TYPE,
                Document.COLUMN_SIZE,
                Document.COLUMN_LAST_MODIFIED
        };
        try (Cursor cursor = resolver.query(uri, columns, null, null, null)) {
            if (cursor == null) throw new IOException("Cannot list locale folder");
            while (cursor.moveToNext()) {
                String name = cursor.getString(1);
                if (name == null || name.contains("/") || name.contains("\\")) continue;
                boolean isDir = Document.MIME_TYPE_DIR.equals(cursor.getString(2));
                if (isDir) name += "/";
                long size = cursor.isNull(3) ? -1L : cursor.getLong(3);
                long lastModified = cursor.isNull(4) ? -1L : cursor.getLong(4);
                children.put(name, new Entry(cursor.getString(0), isDir, size, lastModified));
            }
        }
        return children;
    }

    private static JSONObject parseValidatedObject(byte[] raw) throws JSONException {
        ValidatedObject json = validateJsonObject(raw);
        return new JSONObject(new String(raw, json.offset, json.length, StandardCharsets.UTF_8));
    }

    private static byte[] readRawBytes(ContentResolver resolver, Uri tree, Entry entry, int limit) throws IOException {
        if (entry.size > limit) throw new IOException("Localization file exceeds size limit");
        Uri uri = DocumentsContract.buildDocumentUriUsingTree(tree, entry.id);
        int initialCapacity = entry.size > 0 ? (int) Math.min(entry.size, limit) : 4096;
        return readBytes(resolver.openInputStream(uri), limit, initialCapacity);
    }

    static byte[] readBytes(InputStream stream, int limit, int initialCapacity) throws IOException {
        if (stream == null) throw new FileNotFoundException();
        try (InputStream input = stream) {
            ByteArrayOutputStream output = new ByteArrayOutputStream(Math.max(256, Math.min(initialCapacity, limit)));
            byte[] buffer = new byte[16384];
            int count;
            while ((count = input.read(buffer)) != -1) {
                if (output.size() + count > limit) throw new IOException("Localization file exceeds size limit");
                output.write(buffer, 0, count);
            }
            return output.toByteArray();
        }
    }

    static String readUtf8(InputStream stream, int limit) throws IOException {
        return new String(readBytes(stream, limit, 4096), StandardCharsets.UTF_8);
    }

    static ValidatedObject validateJsonObject(byte[] data) throws JSONException {
        JsonObjectValidator validator = new JsonObjectValidator(data);
        return validator.validate();
    }

    private static void writeAscii(ByteArrayOutputStream out, String ascii) {
        for (int i = 0; i < ascii.length(); i++) {
            out.write(ascii.charAt(i));
        }
    }

    private static void writeJsonString(ByteArrayOutputStream out, String value) {
        out.write('"');
        byte[] utf8 = value.getBytes(StandardCharsets.UTF_8);
        for (byte raw : utf8) {
            int c = raw & 0xFF;
            if (c == '"') {
                out.write('\\');
                out.write('"');
            } else if (c == '\\') {
                out.write('\\');
                out.write('\\');
            } else if (c < 0x20) {
                out.write('\\');
                if (c == '\b') out.write('b');
                else if (c == '\f') out.write('f');
                else if (c == '\n') out.write('n');
                else if (c == '\r') out.write('r');
                else if (c == '\t') out.write('t');
                else {
                    out.write('u');
                    out.write('0');
                    out.write('0');
                    out.write(HEX[(c >>> 4) & 0xF]);
                    out.write(HEX[c & 0xF]);
                }
            } else {
                out.write(c);
            }
        }
        out.write('"');
    }

    static final class ValidatedObject {
        final int offset;
        final int length;
        final boolean empty;

        ValidatedObject(int offset, int length, boolean empty) {
            this.offset = offset;
            this.length = length;
            this.empty = empty;
        }
    }

    private static final class JsonObjectValidator {
        private final byte[] data;
        private final int length;
        private int pos;

        JsonObjectValidator(byte[] data) {
            this.data = data;
            this.length = data.length;
        }

        ValidatedObject validate() throws JSONException {
            if (length >= 3 && (data[0] & 0xFF) == 0xEF && (data[1] & 0xFF) == 0xBB && (data[2] & 0xFF) == 0xBF) {
                pos = 3;
            }
            skipWhitespace();
            if (pos >= length || data[pos] != '{') {
                throw new JSONException("Expected JSON object");
            }
            int start = pos;
            boolean empty = scanObject(0);
            int end = pos;
            skipWhitespace();
            if (pos != length) {
                throw new JSONException("Trailing content after JSON object at byte " + pos);
            }
            return new ValidatedObject(start, end - start, empty);
        }

        private void skipWhitespace() {
            while (pos < length) {
                byte b = data[pos];
                if (b == ' ' || b == '\t' || b == '\n' || b == '\r') pos++;
                else break;
            }
        }

        private boolean scanObject(int depth) throws JSONException {
            if (depth > MAX_JSON_DEPTH) throw new JSONException("JSON nesting too deep");
            pos++; // '{'
            skipWhitespace();
            if (pos < length && data[pos] == '}') {
                pos++;
                return true;
            }
            while (true) {
                if (pos >= length || data[pos] != '"') {
                    throw new JSONException("Expected object key at byte " + pos);
                }
                scanString();
                skipWhitespace();
                if (pos >= length || data[pos] != ':') {
                    throw new JSONException("Expected ':' at byte " + pos);
                }
                pos++;
                skipWhitespace();
                scanValue(depth + 1);
                skipWhitespace();
                if (pos >= length) throw new JSONException("Unterminated JSON object");
                byte b = data[pos++];
                if (b == '}') return false;
                if (b != ',') throw new JSONException("Expected ',' or '}' at byte " + (pos - 1));
                skipWhitespace();
            }
        }

        private void scanArray(int depth) throws JSONException {
            if (depth > MAX_JSON_DEPTH) throw new JSONException("JSON nesting too deep");
            pos++; // '['
            skipWhitespace();
            if (pos < length && data[pos] == ']') {
                pos++;
                return;
            }
            while (true) {
                scanValue(depth + 1);
                skipWhitespace();
                if (pos >= length) throw new JSONException("Unterminated JSON array");
                byte b = data[pos++];
                if (b == ']') return;
                if (b != ',') throw new JSONException("Expected ',' or ']' at byte " + (pos - 1));
                skipWhitespace();
            }
        }

        private void scanValue(int depth) throws JSONException {
            if (pos >= length) throw new JSONException("Unexpected end of JSON");
            int c = data[pos] & 0xFF;
            if (c == '{') {
                scanObject(depth);
            } else if (c == '[') {
                scanArray(depth);
            } else if (c == '"') {
                scanString();
            } else if (c == 't') {
                expectLiteral("true");
            } else if (c == 'f') {
                expectLiteral("false");
            } else if (c == 'n') {
                expectLiteral("null");
            } else if (c == '-' || (c >= '0' && c <= '9')) {
                scanNumber();
            } else {
                throw new JSONException("Unexpected token at byte " + pos);
            }
        }

        private void expectLiteral(String literal) throws JSONException {
            int n = literal.length();
            if (pos + n > length) throw new JSONException("Truncated literal at byte " + pos);
            for (int i = 0; i < n; i++) {
                if (data[pos + i] != (byte) literal.charAt(i)) {
                    throw new JSONException("Invalid literal at byte " + pos);
                }
            }
            pos += n;
        }

        private void scanString() throws JSONException {
            pos++; // '"'
            while (pos < length) {
                int c = data[pos++] & 0xFF;
                if (c == '"') return;
                if (c == '\\') {
                    if (pos >= length) throw new JSONException("Unterminated string escape");
                    int esc = data[pos++] & 0xFF;
                    if (esc == '"' || esc == '\\' || esc == '/' || esc == 'b'
                            || esc == 'f' || esc == 'n' || esc == 'r' || esc == 't') {
                        continue;
                    }
                    if (esc == 'u') {
                        if (pos + 4 > length) throw new JSONException("Truncated unicode escape");
                        for (int i = 0; i < 4; i++) {
                            int h = data[pos++] & 0xFF;
                            if (!((h >= '0' && h <= '9') || (h >= 'a' && h <= 'f') || (h >= 'A' && h <= 'F'))) {
                                throw new JSONException("Invalid unicode escape at byte " + (pos - 1));
                            }
                        }
                        continue;
                    }
                    throw new JSONException("Invalid string escape at byte " + (pos - 1));
                }
                if (c < 0x20) throw new JSONException("Unescaped control char in string at byte " + (pos - 1));
                if (c < 0x80) continue;
                if (c >= 0xC2 && c <= 0xDF) {
                    expectUtf8Continuation();
                } else if (c == 0xE0) {
                    expectUtf8Range(0xA0, 0xBF);
                    expectUtf8Continuation();
                } else if ((c >= 0xE1 && c <= 0xEC) || (c >= 0xEE && c <= 0xEF)) {
                    expectUtf8Continuation();
                    expectUtf8Continuation();
                } else if (c == 0xED) {
                    expectUtf8Range(0x80, 0x9F);
                    expectUtf8Continuation();
                } else if (c == 0xF0) {
                    expectUtf8Range(0x90, 0xBF);
                    expectUtf8Continuation();
                    expectUtf8Continuation();
                } else if (c >= 0xF1 && c <= 0xF3) {
                    expectUtf8Continuation();
                    expectUtf8Continuation();
                    expectUtf8Continuation();
                } else if (c == 0xF4) {
                    expectUtf8Range(0x80, 0x8F);
                    expectUtf8Continuation();
                    expectUtf8Continuation();
                } else {
                    throw new JSONException("Invalid UTF-8 lead byte at byte " + (pos - 1));
                }
            }
            throw new JSONException("Unterminated string");
        }

        private void expectUtf8Continuation() throws JSONException {
            expectUtf8Range(0x80, 0xBF);
        }

        private void expectUtf8Range(int min, int max) throws JSONException {
            if (pos >= length) throw new JSONException("Truncated UTF-8 sequence");
            int b = data[pos++] & 0xFF;
            if (b < min || b > max) throw new JSONException("Invalid UTF-8 byte at byte " + (pos - 1));
        }

        private void scanNumber() throws JSONException {
            if (data[pos] == '-') pos++;
            if (pos >= length) throw new JSONException("Incomplete number");
            int c = data[pos] & 0xFF;
            if (c == '0') {
                pos++;
            } else if (c >= '1' && c <= '9') {
                pos++;
                while (pos < length && data[pos] >= '0' && data[pos] <= '9') pos++;
            } else {
                throw new JSONException("Invalid number at byte " + pos);
            }
            if (pos < length && data[pos] == '.') {
                pos++;
                if (pos >= length || data[pos] < '0' || data[pos] > '9') {
                    throw new JSONException("Invalid fraction at byte " + pos);
                }
                while (pos < length && data[pos] >= '0' && data[pos] <= '9') pos++;
            }
            if (pos < length && (data[pos] == 'e' || data[pos] == 'E')) {
                pos++;
                if (pos < length && (data[pos] == '+' || data[pos] == '-')) pos++;
                if (pos >= length || data[pos] < '0' || data[pos] > '9') {
                    throw new JSONException("Invalid exponent at byte " + pos);
                }
                while (pos < length && data[pos] >= '0' && data[pos] <= '9') pos++;
            }
        }
    }

    private static final class ScannedFile {
        final String relativeName;
        final Entry entry;

        ScannedFile(String relativeName, Entry entry) {
            this.relativeName = relativeName;
            this.entry = entry;
        }
    }

    private static final class ScannedStory {
        final String name;
        final boolean main;
        final Entry entry;

        ScannedStory(String name, boolean main, Entry entry) {
            this.name = name;
            this.main = main;
            this.entry = entry;
        }
    }

    static final class Entry {
        final String id;
        final boolean dir;
        final long size;
        final long lastModified;

        Entry(String id, boolean dir, long size, long lastModified) {
            this.id = id;
            this.dir = dir;
            this.size = size;
            this.lastModified = lastModified;
        }
    }

    static final class Story {
        final Uri document;
        final boolean main;
        final String localFile;

        Story(Uri document, boolean main, String localFile) {
            this.document = document;
            this.main = main;
            this.localFile = localFile;
        }
    }

    static final class StoryIndex {
        final Map<String, Story> byPath;
        final Map<String, Story> fallbackByName;

        StoryIndex(Map<String, Story> byPath, Map<String, Story> fallbackByName) {
            this.byPath = byPath;
            this.fallbackByName = fallbackByName;
        }
    }

    static final class Snapshot {
        final byte[] catalog;
        final Map<String, Story> storiesByPath;
        final Map<String, Story> fallbackStoriesByName;

        Snapshot(byte[] catalog, Map<String, Story> storiesByPath, Map<String, Story> fallbackStoriesByName) {
            this.catalog = catalog;
            this.storiesByPath = storiesByPath;
            this.fallbackStoriesByName = fallbackStoriesByName;
        }
    }
}
