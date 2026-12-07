package com.mikumikuworld.editor;

import android.app.Activity;
import android.app.NativeActivity;
import android.media.AudioManager;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Color;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.inputmethod.InputMethodManager;
import android.content.Context;
import android.widget.EditText;
import android.util.Log;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import com.arthenica.ffmpegkit.FFmpegKit;
import com.arthenica.ffmpegkit.FFmpegSession;
import com.arthenica.ffmpegkit.ReturnCode;
import com.arthenica.ffmpegkit.SessionState;

public final class MainActivity extends NativeActivity {
    private static final int IMMERSIVE_FLAGS = View.SYSTEM_UI_FLAG_FULLSCREEN |
        View.SYSTEM_UI_FLAG_HIDE_NAVIGATION |
        View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY |
        View.SYSTEM_UI_FLAG_LAYOUT_STABLE |
        View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION |
        View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN;
    private static final int PICKER_REQUEST = 4107;
    private long pickerId;
    private boolean pickerSave;
    private String pickerExtensions;
    private EditText imeTarget;
    private boolean imeActive;
    private boolean clearingImeText;
    private final Map<String, Uri> pendingExports = new HashMap<>();
    private final Map<String, Uri> importedDocuments = new HashMap<>();
    private final Map<Long, FFmpegSession> ffmpegExportSessions = new ConcurrentHashMap<>();

    @Override
    protected void onCreate(android.os.Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        hideSystemBars();
        imeTarget = new EditText(this) {
            private boolean forwardsKey(int keyCode) {
                return keyCode == KeyEvent.KEYCODE_DEL || keyCode == KeyEvent.KEYCODE_ENTER ||
                    keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT ||
                    keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN ||
                    keyCode == KeyEvent.KEYCODE_TAB || keyCode == KeyEvent.KEYCODE_ESCAPE;
            }
            @Override public boolean onKeyDown(int keyCode, KeyEvent event) {
                if (forwardsKey(keyCode)) {
                    nativeKeyInput(keyCode, true);
                    return true;
                }
                return super.onKeyDown(keyCode, event);
            }
            @Override public boolean onKeyUp(int keyCode, KeyEvent event) {
                if (forwardsKey(keyCode)) {
                    nativeKeyInput(keyCode, false);
                    return true;
                }
                return super.onKeyUp(keyCode, event);
            }
        };
        imeTarget.setSingleLine(true);
        imeTarget.setInputType(android.text.InputType.TYPE_CLASS_TEXT |
            android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        imeTarget.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE |
            android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        imeTarget.setTextColor(Color.TRANSPARENT);
        imeTarget.setBackgroundColor(Color.TRANSPARENT);
        imeTarget.setAlpha(0.01f);
        imeTarget.setVisibility(View.GONE);
        imeTarget.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { }
            @Override public void afterTextChanged(Editable value) {
                if (clearingImeText || value.length() == 0)
                    return;
                String text = value.toString();
                clearingImeText = true;
                value.clear();
                clearingImeText = false;
                nativeTextInput(text);
            }
        });
        ViewGroup content = findViewById(android.R.id.content);
        content.addView(imeTarget, new ViewGroup.LayoutParams(1, 1));
    }

    @Override
    protected void onResume() {
        super.onResume();
        hideSystemBars();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus)
            hideSystemBars();
    }

    private void hideSystemBars() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            WindowInsetsController controller = getWindow().getInsetsController();
            if (controller != null) {
                controller.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                controller.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                return;
            }
        }
        getWindow().getDecorView().setSystemUiVisibility(IMMERSIVE_FLAGS);
    }

    public void openUrl(String url) {
        runOnUiThread(() -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
            } catch (Exception error) {
                Log.e("Canvas", "Could not open link: " + url, error);
            }
        });
    }

    public void setTextInputEnabled(boolean enabled) {
        runOnUiThread(() -> {
            if (imeTarget == null || imeActive == enabled)
                return;
            imeActive = enabled;
            InputMethodManager manager = (InputMethodManager)getSystemService(Context.INPUT_METHOD_SERVICE);
            if (enabled) {
                imeTarget.setVisibility(View.VISIBLE);
                imeTarget.requestFocus();
                imeTarget.postDelayed(() -> manager.showSoftInput(imeTarget, InputMethodManager.SHOW_IMPLICIT), 100);
            } else {
                manager.hideSoftInputFromWindow(imeTarget.getWindowToken(), 0);
                imeTarget.clearFocus();
                imeTarget.setVisibility(View.GONE);
            }
        });
    }

    public void requestDocument(long id, String title, boolean save, String extensions, String suggestedName) {
        runOnUiThread(() -> {
            pickerId = id;
            pickerSave = save;
            pickerExtensions = extensions;
            Intent intent = new Intent(save ? Intent.ACTION_CREATE_DOCUMENT : Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("*/*");
            String initialName = suggestedName == null ? "" : suggestedName.trim();
            String extension = defaultExtension();
            if (extension.startsWith("."))
                extension = extension.substring(1);
            if (save && extension != null && !extension.isEmpty()) {
                if (initialName.isEmpty() || initialName.equalsIgnoreCase("." + extension))
                    initialName = "chart";
                if (!initialName.toLowerCase(Locale.ROOT).endsWith("." + extension.toLowerCase(Locale.ROOT)))
                    initialName += "." + extension;
            }
            intent.putExtra(Intent.EXTRA_TITLE, initialName.isEmpty() ? title : initialName);
            if (!save) {
                String[] mimeTypes = mimeTypes(extensions);
                if (mimeTypes.length > 0)
                    intent.putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes);
            }
            startActivityForResult(intent, PICKER_REQUEST);
        });
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != PICKER_REQUEST)
            return;

        String localPath = "";
        if (resultCode == Activity.RESULT_OK && data != null && data.getData() != null) {
            Uri uri = data.getData();
            try {
                if (pickerSave) {
                    String displayName = displayName(uri);
                    if (displayName == null || displayName.isEmpty())
                        displayName = "chart" + defaultExtension();
                    String extension = defaultExtension();
                    if (extension.startsWith("."))
                        extension = extension.substring(1);
                    if (extension != null && !extension.isEmpty()
                            && !displayName.toLowerCase(Locale.ROOT).endsWith("." + extension.toLowerCase(Locale.ROOT))) {
                        displayName += "." + extension;
                        try {
                            Uri renamed = android.provider.DocumentsContract.renameDocument(getContentResolver(), uri, displayName);
                            if (renamed != null)
                                uri = renamed;
                        } catch (Exception ignored) {
                        }
                    }
                    File directory = new File(getFilesDir(), "exports");
                    if (!directory.exists())
                        directory.mkdirs();
                    File local = new File(directory, displayName);
                    pendingExports.put(local.getAbsolutePath(), uri);
                    localPath = local.getAbsolutePath();
                } else {
                    String displayName = displayName(uri);
                    if (displayName == null || displayName.isEmpty())
                        displayName = "import" + defaultExtension();
                    File directory = new File(getFilesDir(), "imports");
                    if (!directory.exists())
                        directory.mkdirs();
                    File local = new File(directory, System.currentTimeMillis() + "_" + new File(displayName).getName());
                    try (InputStream input = getContentResolver().openInputStream(uri);
                         OutputStream output = new FileOutputStream(local)) {
                        if (input == null)
                            throw new IllegalStateException("Could not read the selected document");
                        byte[] buffer = new byte[32768];
                        int count;
                        while ((count = input.read(buffer)) >= 0)
                            output.write(buffer, 0, count);
                    }
                    localPath = local.getAbsolutePath();
                    importedDocuments.put(localPath, uri);
                    try {
                        int granted = data.getFlags() & (Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                        getContentResolver().takePersistableUriPermission(uri, granted);
                    } catch (Exception ignored) {
                    }
                }
            } catch (Exception exception) {
                localPath = "";
            }
        }
        nativePickerResult(pickerId, localPath, pickerSave);
    }

    // Copies a local save back to the SAF document the file was picked from
    // (called by the editor after a successful save; untracked paths pass through)
    public boolean commitDocument(String filename) {
        Uri uri = pendingExports.remove(filename);
        boolean isNewExport = uri != null;
        if (uri == null)
            uri = importedDocuments.get(filename);
        if (uri == null)
            return true;
        File local = new File(filename);
        try (InputStream input = new java.io.FileInputStream(local);
             OutputStream output = getContentResolver().openOutputStream(uri, "wt")) {
            if (output == null)
                return false;
            byte[] buffer = new byte[32768];
            int count;
            while ((count = input.read(buffer)) >= 0)
                output.write(buffer, 0, count);
            output.flush();
            if (isNewExport)
                local.delete();
            return true;
        } catch (Exception exception) {
            return false;
        }
    }

    // Video export: runs the bundled FFmpegKit session. The native FfmpegEncoder
    // pipes raw RGBA frames into a FIFO this session reads from.
    public long startFfmpegExport(String[] arguments) {
        try {
            FFmpegSession session = FFmpegKit.executeWithArgumentsAsync(arguments, completed -> {
                Log.i("MMWFFmpeg", "FFmpeg completed with state " + completed.getState()
                        + ", return code " + completed.getReturnCode() + ": " + completed.getOutput());
            }, line -> Log.i("MMWFFmpegLog", line.getMessage()), null);
            if (session == null) {
                Log.e("MMWFFmpeg", "FFmpegKit returned no session");
                return 0;
            }
            long id = session.getSessionId();
            ffmpegExportSessions.put(id, session);
            return id;
        } catch (Throwable error) {
            Log.e("MMWFFmpeg", "Could not start FFmpegKit session", error);
            return 0;
        }
    }

    public int getFfmpegExportStatus(long id) {
        FFmpegSession session = ffmpegExportSessions.get(id);
        if (session == null)
            return -1;
        SessionState state = session.getState();
        if (state == SessionState.CREATED || state == SessionState.RUNNING)
            return Integer.MAX_VALUE;
        ReturnCode result = session.getReturnCode();
        if (result == null || !ReturnCode.isSuccess(result))
            Log.e("MMWFFmpeg", "FFmpeg session " + id + " failed with return code " + result + ": " + session.getOutput());
        ffmpegExportSessions.remove(id);
        return result == null ? -1 : result.getValue();
    }

    public void cancelFfmpegExport(long id) {
        FFmpegKit.cancel(id);
    }

    // Video export: foreground service + progress notification, and keep the screen
    // on while the encoder renders frames (called from the native VideoExporter).
    public void showExportVideoPlayer() {
        VideoExportService.resetProgress();
        runOnUiThread(() -> {
            startForegroundService(new Intent(this, VideoExportService.class));
            getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        });
    }

    public void hideExportVideoPlayer() {
        runOnUiThread(() -> {
            getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            stopService(new Intent(this, VideoExportService.class));
        });
    }

    public void updateExportProgress(long frames, long total, boolean finalizing) {
        VideoExportService.updateProgress(frames, total, finalizing);
    }

    // Absolute path of a bundled native library (for native dlopen, e.g. ONNX Runtime)
    public String nativeLibraryFile(String name) {
        return new File(getApplicationInfo().nativeLibraryDir, name).getAbsolutePath();
    }

    private String displayName(Uri uri) {
        try (Cursor cursor = getContentResolver().query(uri, null, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (index >= 0)
                    return cursor.getString(index);
            }
        } catch (Exception ignored) {
        }
        return uri.getLastPathSegment();
    }

    private String defaultExtension() {
        if (pickerExtensions == null)
            return ".ce";
        for (String value : pickerExtensions.split(";")) {
            value = value.trim();
            if (value.startsWith("*.") && value.length() > 2)
                return value.substring(1);
        }
        return ".ce";
    }

    private static String[] mimeTypes(String extensions) {
        if (extensions == null)
            return new String[0];
        java.util.ArrayList<String> result = new java.util.ArrayList<>();
        for (String pattern : extensions.split(";")) {
            pattern = pattern.trim().toLowerCase();
            if (pattern.startsWith("*.")) {
                String extension = pattern.substring(2);
                String mime;
                switch (extension) {
                    case "png": mime = "image/png"; break;
                    case "jpg":
                    case "jpeg": mime = "image/jpeg"; break;
                    case "mp3": mime = "audio/mpeg"; break;
                    case "wav": mime = "audio/wav"; break;
                    case "ogg": mime = "audio/ogg"; break;
                    case "flac": mime = "audio/flac"; break;
                    case "mp4": mime = "video/mp4"; break;
                    default: mime = null; break;
                }
                if (mime != null && !result.contains(mime))
                    result.add(mime);
            }
        }
        return result.toArray(new String[0]);
    }

    private static native void nativePickerResult(long id, String localPath, boolean save);
    private static native void nativeTextInput(String text);
    private static native void nativeKeyInput(int keyCode, boolean down);
}
