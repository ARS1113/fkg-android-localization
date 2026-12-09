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
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;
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

        JSONObject folders = new JSONObject();
        folders.put("voiceSubtitles", !Boolean.FALSE.equals(config.opt("voiceSubtitles")));
        for (String key : new String[] {"voiceSubtitleBoxOpacity", "voiceSubtitleTextOpacity"}) {
            Object opacity = config.opt(key);
            if (opacity instanceof Number) folders.put(key, opacity);
        }
        Map<String, Story> stories = new LinkedHashMap<>();
        for (String folder : TEXT_FOLDERS) {
            JSONObject files = new JSONObject();
            String directory = folder.equals("ui") ? ui : directories.get(folder + "/");
            for (Map.Entry<String, String> file : list(resolver, tree, directory).entrySet()) {
                if (file.getKey().endsWith(".json")) {
                    JSONObject dictionary = readJson(resolver, tree, file.getValue());
                    if (dictionary.length() > 0) files.put(file.getKey(), dictionary);
                }
            }
            if (folder.equals("ui") && files.length() == 0) {
                throw new FileNotFoundException("No UI dictionaries in zh-CN/ui and others");
            }
            folders.put(folder, new JSONObject().put("json", files));
        }
        for (String folder : STORY_FOLDERS) {
            for (Map.Entry<String, String> file : list(resolver, tree, directories.get(folder + "/")).entrySet()) {
                if (STORY_NAME.matcher(file.getKey()).matches()) {
                    Uri document = DocumentsContract.buildDocumentUriUsingTree(tree, file.getValue());
                    try (InputStream stream = resolver.openInputStream(document)) {
                        if (stream == null || stream.read() == -1) throw new IOException("Cannot read " + file.getKey());
                    }
                    stories.put(file.getKey(), new Story(document, MAIN_STORIES.equals(folder)));
                }
            }
        }
        return new Snapshot(folders.toString().getBytes(StandardCharsets.UTF_8), stories);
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

        Story(Uri document, boolean main) {
            this.document = document;
            this.main = main;
        }
    }

    static final class Snapshot {
        final byte[] catalog;
        final Map<String, Story> stories;

        Snapshot(byte[] catalog, Map<String, Story> stories) {
            this.catalog = catalog;
            this.stories = stories;
        }
    }
}
