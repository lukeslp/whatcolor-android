/*
 * File Purpose: Connect the bundled page to Android Back, app settings,
 *   sharing and file export.
 * Primary Components: the message listener the page posts to (see
 *   assets/shell.js), the Android share sheet, and the "save as" picker.
 * Inputs/Outputs: JSON messages from the app's own origin in; a share
 *   intent or a file written where the person chose out; a reply that
 *   settles the page's promise.
 */
package one.whatcoloristhis.offline;

import android.annotation.SuppressLint;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.provider.Settings;
import android.util.Base64;
import android.webkit.WebView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.webkit.JavaScriptReplyProxy;
import androidx.webkit.WebMessageCompat;
import androidx.webkit.WebViewCompat;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.io.OutputStream;

final class ShellBridge implements WebViewCompat.WebMessageListener {

    /** The object the page sees: window.WhatColorShell.postMessage(...). */
    static final String JS_NAME = "WhatColorShell";
    /** An export is a few kilobytes of JSON; refuse anything far from that. */
    private static final int MAX_FILE_CHARS = 8 * 1024 * 1024;

    private final WhatColorActivity activity;
    private final ActivityResultLauncher<Intent> saveAs;
    private byte[] pendingBytes;
    private int pendingId;
    private JavaScriptReplyProxy pendingReply;

    ShellBridge(WhatColorActivity activity, WebView webView) {
        this.activity = activity;
        this.saveAs = activity.registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(), result -> {
                    Intent data = result.getData();
                    Uri target = result.getResultCode() == android.app.Activity.RESULT_OK && data != null
                            ? data.getData() : null;
                    finishSave(target);
                });
    }

    @Override
    public void onPostMessage(@NonNull WebView view, @NonNull WebMessageCompat message,
            @NonNull Uri sourceOrigin, boolean isMainFrame, @NonNull JavaScriptReplyProxy reply) {
        if (!isMainFrame || !WhatColorActivity.APP_ORIGIN.equals(sourceOrigin.toString())) return;
        String text = message.getData();
        if (text == null) return;
        try {
            JSONObject request = new JSONObject(text);
            String kind = request.optString("kind");
            if ("dialog-state".equals(kind)) {
                activity.setDialogOpen(request.getBoolean("open"));
            } else if ("app-settings".equals(kind)) {
                Intent settings = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", activity.getPackageName(), null));
                try {
                    activity.startActivity(settings);
                } catch (ActivityNotFoundException ignored) {
                    // The page also gives the manual path through Settings.
                }
            } else if ("share-text".equals(kind)) {
                shareText(request.optString("title"), request.optString("text"));
            } else if ("save-file".equals(kind)) {
                saveFile(request.optInt("id"), request.optString("name"), request.optString("type"),
                        request.optString("base64"), reply);
            }
        } catch (JSONException ignored) {
            // Not one of the shell's messages.
        }
    }

    /** The Share button: the color's name, hex and link go to the Android share sheet. */
    private void shareText(String title, String text) {
        if (text.isEmpty()) return;
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_TEXT, text);
        if (!title.isEmpty()) send.putExtra(Intent.EXTRA_SUBJECT, title);
        try {
            activity.startActivity(Intent.createChooser(send, null));
        } catch (ActivityNotFoundException ignored) {
            // No app takes text; the page has already told the person it shared.
        }
    }

    /** Export: the person picks where the file goes; the app needs no storage permission for that. */
    private void saveFile(int id, String name, String type, String base64, JavaScriptReplyProxy reply) {
        if (pendingBytes != null) settle(false);
        if (base64.length() > MAX_FILE_CHARS) {
            answer(reply, id, false);
            return;
        }
        byte[] bytes;
        try {
            bytes = Base64.decode(base64, Base64.DEFAULT);
        } catch (IllegalArgumentException e) {
            answer(reply, id, false);
            return;
        }
        pendingBytes = bytes;
        pendingId = id;
        pendingReply = reply;
        String safeName = name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_");
        Intent create = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        create.addCategory(Intent.CATEGORY_OPENABLE);
        create.setType(type.contains("/") ? type : "application/octet-stream");
        create.putExtra(Intent.EXTRA_TITLE, safeName.isEmpty() ? "whatcolor-export" : safeName);
        try {
            saveAs.launch(create);
        } catch (ActivityNotFoundException e) {
            settle(false);
        }
    }

    private void finishSave(Uri target) {
        if (pendingBytes == null) return;
        boolean written = false;
        if (target != null) {
            try (OutputStream out = activity.getContentResolver().openOutputStream(target, "wt")) {
                if (out != null) {
                    out.write(pendingBytes);
                    written = true;
                }
            } catch (IOException | SecurityException e) {
                written = false;
            }
        }
        settle(written);
    }

    private void settle(boolean ok) {
        JavaScriptReplyProxy reply = pendingReply;
        int id = pendingId;
        pendingBytes = null;
        pendingReply = null;
        answer(reply, id, ok);
    }

    // A reply proxy only exists when the WebView has the message listener feature.
    @SuppressLint("RequiresFeature")
    private static void answer(JavaScriptReplyProxy reply, int id, boolean ok) {
        if (reply == null) return;
        try {
            reply.postMessage(new JSONObject().put("id", id).put("ok", ok).toString());
        } catch (JSONException ignored) {
            // Two fixed keys; cannot happen.
        }
    }
}
