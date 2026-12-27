package fkg.localization;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.DocumentsContract;
import android.widget.Toast;
import java.io.IOException;
import java.util.Collections;

public final class LocaleSetupActivity extends Activity {
    private static final String SETTINGS = "jp.co.dmm.games.flower.test.LOCALIZATION_SETTINGS";
    private static final String GAME_LAUNCHER =
            "com.dmm.games.android.sdk.store.DmmGamesStoreSdkMainActivity";
    private static final int PICK_LOCALES = 2101;
    private boolean selecting;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        selecting = state != null && state.getBoolean("selecting");
        if (selecting) return;
        boolean settings = settingsOnly();
        if (!settings) registerShortcut();
        if (!settings && LocaleFiles.preferences(this).getBoolean("configured", false)) {
            leave();
            return;
        }
        AlertDialog.Builder dialog = new AlertDialog.Builder(this)
                .setTitle("汉化目录")
                .setOnCancelListener(ignored -> leave());
        if (settings) {
            CharSequence[] actions = {
                    "选择 locales 目录",
                    "清除词库缓存（下次启动重新读取）",
                    "清除目录授权"
            };
            dialog.setItems(actions, (ignored, which) -> {
                if (which == 0) {
                    chooseDirectory();
                } else if (which == 1) {
                    LocaleFiles.clearCache(this);
                    Toast.makeText(this, "已清除词库缓存，下次重新加载游戏时重新读取。", Toast.LENGTH_LONG).show();
                    leave();
                } else if (which == 2) {
                    rememberDirectory(null);
                    settingsSaved();
                }
            }).setNegativeButton("返回", (ignored, button) -> leave());
        } else {
            dialog.setMessage("选择内部存储的 Documents/locales 以启用汉化，或直接进入日文原版。")
                    .setPositiveButton("选择 locales", (ignored, button) -> chooseDirectory())
                    .setNegativeButton("进入原版", (ignored, button) -> leave());
        }
        dialog.show();
    }

    private boolean settingsOnly() {
        return SETTINGS.equals(getIntent().getAction());
    }

    private void chooseDirectory() {
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                        | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        if (Build.VERSION.SDK_INT >= 26) {
            picker.putExtra(DocumentsContract.EXTRA_INITIAL_URI,
                    DocumentsContract.buildDocumentUri("com.android.externalstorage.documents",
                            "primary:Documents/locales"));
        }
        try {
            startActivityForResult(picker, PICK_LOCALES);
            selecting = true;
        } catch (android.content.ActivityNotFoundException error) {
            Toast.makeText(this, "无法打开系统文件选择器。", Toast.LENGTH_LONG).show();
            leave();
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        state.putBoolean("selecting", selecting);
        super.onSaveInstanceState(state);
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != PICK_LOCALES) return;
        selecting = false;
        Uri tree = data == null ? null : data.getData();
        if (result != RESULT_OK || tree == null) {
            leave();
            return;
        }
        try {
            if (!LocaleFiles.hasZhDirectory(this, tree)) {
                Toast.makeText(this, "请选中包含 zh-CN 子目录的 locales 文件夹。", Toast.LENGTH_LONG).show();
                chooseDirectory();
                return;
            }
            getContentResolver().takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            rememberDirectory(tree);
            settingsSaved();
        } catch (IOException | RuntimeException error) {
            android.util.Log.w("FKG-Localization", "Cannot authorize locale folder", error);
            Toast.makeText(this, "无法保存外置词库目录授权。", Toast.LENGTH_LONG).show();
            leave();
        }
    }

    private void rememberDirectory(Uri tree) {
        SharedPreferences preferences = LocaleFiles.preferences(this);
        String old = preferences.getString("tree", null);
        String current = tree == null ? null : tree.toString();
        preferences.edit().putString("tree", current).putBoolean("configured", true).apply();
        LocaleFiles.clearCache(this);
        if (old != null && !old.equals(current)) {
            try {
                getContentResolver().releasePersistableUriPermission(
                        Uri.parse(old), Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (SecurityException ignored) {
                // A moved or previously revoked directory may already have lost its grant.
            }
        }
    }

    private void settingsSaved() {
        if (settingsOnly()) {
            Toast.makeText(this, "已保存。下次重新加载游戏页面时生效。", Toast.LENGTH_LONG).show();
        }
        leave();
    }

    private void leave() {
        if (!settingsOnly()) {
            LocaleFiles.preferences(this).edit().putBoolean("configured", true).apply();
            Intent original = new Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_LAUNCHER)
                    .setClassName(this, GAME_LAUNCHER);
            startActivity(original);
        }
        finish();
    }

    private void registerShortcut() {
        if (Build.VERSION.SDK_INT < 25) return;
        ShortcutManager manager = getSystemService(ShortcutManager.class);
        if (manager == null) return;
        Intent intent = new Intent(SETTINGS).setClass(this, LocaleSetupActivity.class);
        try {
            manager.setDynamicShortcuts(Collections.singletonList(
                    new ShortcutInfo.Builder(this, "fkg-localization-settings")
                            .setShortLabel("汉化目录").setIntent(intent).build()));
        } catch (IllegalStateException | IllegalArgumentException error) {
            android.util.Log.w("FKG-Localization", "Launcher rejected localization shortcut", error);
        }
    }
}
