package fkg.localization;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import java.io.ByteArrayOutputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

final class LocaleFiles {
    static final String ASSETS = "fkg-localization/";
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

    static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("fkg-android-localization", Context.MODE_PRIVATE);
    }

    static boolean hasZhDirectory(Context context, Uri tree) throws IOException {
        return list(context.getContentResolver(), tree, DocumentsContract.getTreeDocumentId(tree))
                .containsKey("zh-CN" + "/");
    }

    static Snapshot read(Context context) throws IOException, JSONException {
        String savedTree = preferences(context).getString("tree", null);
        if (savedTree == null) throw new FileNotFoundException("No locale folder is selected");
        Uri tree = Uri.parse(savedTree);
        ContentResolver resolver = context.getContentResolver();
        Map<String, String> root = list(resolver, tree, DocumentsContract.getTreeDocumentId(tree));
        String configId = root.get("config.json");
        JSONObject config = configId == null ? new JSONObject() : readJson(resolver, tree, configId);
        Object enabled = config.opt("enabled");
        if (Boolean.FALSE.equals(enabled)) return null;
        if (config.has("enabled") && !Boolean.TRUE.equals(enabled)) {
            throw new JSONException("config.json: enabled must be a boolean");
        }

        String language = root.get("zh-CN/");
        if (language == null) throw new FileNotFoundException("Missing zh-CN");
        Map<String, String> directories = list(resolver, tree, language);
        String ui = directories.get("ui and others/");
        if (ui == null) throw new FileNotFoundException("Missing zh-CN/ui and others");

        boolean voiceSubtitles = !Boolean.FALSE.equals(config.opt("voiceSubtitles"));
        JSONObject folders = new JSONObject();
        folders.put("voiceSubtitles", voiceSubtitles);
        for (String key : new String[] {"voiceSubtitleBoxOpacity", "voiceSubtitleTextOpacity"}) {
            Object opacity = config.opt(key);
            if (opacity instanceof Number) folders.put(key, opacity);
        }
        JSONObject uiFiles = null;
        JSONObject storyMetaFiles = null;
        for (String folder : TEXT_FOLDERS) {
            JSONObject files = new JSONObject();
            if (!voiceSubtitles && "voice-subtitles".equals(folder)) {
                folders.put(folder, new JSONObject().put("json", files));
                continue;
            }
            String directory = folder.equals("ui") ? ui : directories.get(folder + "/");
            if (directory != null) {
                boolean allowSpeakersSubdirs = "story-meta".equals(folder);
                Deque<String[]> queue = new ArrayDeque<>();
                queue.add(new String[] {directory, ""});
                while (!queue.isEmpty()) {
                    String[] current = queue.removeFirst();
                    String currentDir = current[0];
                    String prefix = current[1];
                    for (Map.Entry<String, String> entry : list(resolver, tree, currentDir).entrySet()) {
                        String name = entry.getKey();
                        if (name.endsWith("/")) {
                            String dirName = name.substring(0, name.length() - 1);
                            if (allowSpeakersSubdirs && (!prefix.isEmpty() || "speakers".equals(dirName))) {
                                queue.addLast(new String[] {entry.getValue(), prefix + dirName + "/"});
                            }
                        } else if (name.endsWith(".json")) {
                            JSONObject dictionary = readJson(resolver, tree, entry.getValue());
                            if (dictionary.length() > 0) files.put(prefix + name, dictionary);
                        }
                    }
                }
            }
            if (folder.equals("ui")) {
                if (files.length() == 0) {
                    throw new FileNotFoundException("No UI dictionaries in zh-CN/ui and others");
                }
                uiFiles = files;
            } else if (folder.equals("story-meta")) {
                storyMetaFiles = files;
            }
            folders.put(folder, new JSONObject().put("json", files));
        }

        Map<String, Story> localStories = new LinkedHashMap<>();
        for (String folder : STORY_FOLDERS) {
            for (Map.Entry<String, String> file : list(resolver, tree, directories.get(folder + "/")).entrySet()) {
                String name = file.getKey();
                if (STORY_NAME.matcher(name).matches()) {
                    if (localStories.containsKey(name)) {
                        throw new JSONException("重复的剧情文件名 " + name);
                    }
                    Uri document = DocumentsContract.buildDocumentUriUsingTree(tree, file.getValue());
                    try (InputStream stream = resolver.openInputStream(document)) {
                        if (stream == null || stream.read() == -1) throw new IOException("Cannot read " + name);
                    }
                    localStories.put(name, new Story(document, MAIN_STORIES.equals(folder), name));
                }
            }
        }

        JSONObject pathIndex = resolveStoryPaths(storyMetaFiles, uiFiles);
        StoryIndex storyIndex = buildStoryIndex(pathIndex, localStories);
        return new Snapshot(
                folders.toString().getBytes(StandardCharsets.UTF_8),
                storyIndex.byPath,
                storyIndex.fallbackByName);
    }

    static JSONObject resolveStoryPaths(JSONObject storyMetaFiles, JSONObject uiFiles) throws JSONException {
        JSONObject holder = null;
        if (storyMetaFiles != null && storyMetaFiles.has("story-paths.json")) {
            holder = storyMetaFiles.getJSONObject("story-paths.json");
        } else if (uiFiles != null && uiFiles.has("story-paths.json")) {
            holder = uiFiles.getJSONObject("story-paths.json");
        }
        if (holder == null) return new JSONObject();
        Object raw = holder.opt("storyPaths");
        if (!(raw instanceof JSONObject)) {
            throw new JSONException("剧情路径索引 storyPaths 必须是对象");
        }
        return (JSONObject) raw;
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

    private static Map<String, String> list(ContentResolver resolver, Uri tree, String directoryId) throws IOException {
        Map<String, String> children = new LinkedHashMap<>();
        if (directoryId == null) return children;
        Uri uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, directoryId);
        String[] columns = {Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE};
        try (Cursor cursor = resolver.query(uri, columns, null, null, null)) {
            if (cursor == null) throw new IOException("Cannot list locale folder");
            while (cursor.moveToNext()) {
                String name = cursor.getString(1);
                if (name == null || name.contains("/") || name.contains("\\")) continue;
                if (Document.MIME_TYPE_DIR.equals(cursor.getString(2))) name += "/";
                children.put(name, cursor.getString(0));
            }
        }
        return children;
    }

    private static JSONObject readJson(ContentResolver resolver, Uri tree, String documentId)
            throws IOException, JSONException {
        Uri uri = DocumentsContract.buildDocumentUriUsingTree(tree, documentId);
        String text = readUtf8(resolver.openInputStream(uri), MAX_JSON_BYTES);
        if (!text.isEmpty() && text.charAt(0) == '\uFEFF') text = text.substring(1);
        return new JSONObject(text);
    }

    static String readUtf8(InputStream stream, int limit) throws IOException {
        if (stream == null) throw new FileNotFoundException();
        try (InputStream input = stream) {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) {
                if (output.size() + count > limit) throw new IOException("Localization file exceeds size limit");
                output.write(buffer, 0, count);
            }
            return new String(output.toByteArray(), StandardCharsets.UTF_8);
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
