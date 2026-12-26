package eu.siacs.conversations.utils;

import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import eu.siacs.conversations.Config;
import eu.siacs.conversations.entities.Message;

/**
 * Encodes the attachment bundle that travels as the plaintext of one OMEMO encrypted message.
 * The outer stanza only carries an {@code <attachments bundle="omemo"/>} marker without URLs
 * (and therefore without AES-GCM keys); the caption and all attachment URLs are encrypted.
 */
public final class AttachmentGroupCodec {

    public static final String BUNDLE_OMEMO = "omemo";

    private AttachmentGroupCodec() {
    }

    public static class Bundle {
        public final String id;
        public final String caption;
        public final int count;
        public final List<Message.FileParams> slotParams;
        public final List<String> slotGeos;

        Bundle(final String id, final String caption, final int count,
               final List<Message.FileParams> slotParams, final List<String> slotGeos) {
            this.id = id;
            this.caption = caption;
            this.count = count;
            this.slotParams = slotParams;
            this.slotGeos = slotGeos;
        }
    }

    public static String encode(final String groupId, final List<Message> members, final String caption) {
        try {
            final JSONObject root = new JSONObject();
            root.put("v", 1);
            root.put("id", groupId);
            root.put("caption", caption == null ? "" : caption);
            final JSONArray items = new JSONArray();
            for (final Message member : members) {
                final JSONObject item = new JSONObject();
                if (member.isGeoUri()) {
                    item.put("geo", member.getRawBody());
                } else {
                    final Message.FileParams params = member.getFileParams();
                    if (params == null || params.url == null) {
                        continue;
                    }
                    item.put("url", params.url);
                    if (params.size != null) item.put("size", params.size);
                    if (params.width > 0) item.put("width", params.width);
                    if (params.height > 0) item.put("height", params.height);
                    if (params.runtime > 0) item.put("runtime", params.runtime);
                    final String name = params.getName();
                    if (name != null && !name.isEmpty()) item.put("name", name);
                    final String mediaType = params.getMediaType();
                    if (mediaType != null && !mediaType.isEmpty()) item.put("mediaType", mediaType);
                    final String description = params.getDescription();
                    if (description != null && !description.isEmpty()) item.put("desc", description);
                }
                items.put(item);
            }
            root.put("items", items);
            return root.toString();
        } catch (Exception e) {
            Log.d(Config.LOGTAG, "unable to encode encrypted attachment bundle", e);
            return null;
        }
    }

    public static Bundle decode(final String raw) {
        if (raw == null || raw.isEmpty()) {
            return null;
        }
        try {
            final JSONObject root = new JSONObject(raw);
            if (root.optInt("v", 0) != 1) {
                return null;
            }
            final String id = root.optString("id", null);
            final String caption = root.optString("caption", "");
            final JSONArray items = root.optJSONArray("items");
            if (items == null || items.length() <= 1) {
                return null;
            }
            final List<Message.FileParams> slotParams =
                    new ArrayList<>(Collections.nCopies(items.length(), (Message.FileParams) null));
            final List<String> slotGeos =
                    new ArrayList<>(Collections.nCopies(items.length(), (String) null));
            for (int i = 0; i < items.length(); i++) {
                final JSONObject item = items.optJSONObject(i);
                if (item == null) {
                    return null;
                }
                if (item.has("geo")) {
                    final String geo = item.optString("geo", null);
                    if (geo == null || geo.isEmpty()) return null;
                    slotGeos.set(i, geo);
                } else {
                    final String url = item.optString("url", null);
                    if (url == null || url.isEmpty()) return null;
                    final Message.FileParams params = new Message.FileParams();
                    params.url = url;
                    if (item.has("size") && !item.isNull("size")) {
                        params.size = item.optLong("size");
                    }
                    params.width = item.optInt("width", 0);
                    params.height = item.optInt("height", 0);
                    params.runtime = item.optInt("runtime", 0);
                    final String name = item.optString("name", null);
                    if (name != null && !name.isEmpty()) params.setName(name);
                    final String mediaType = item.optString("mediaType", null);
                    if (mediaType != null && !mediaType.isEmpty()) params.setMediaType(mediaType);
                    final String description = item.optString("desc", null);
                    if (description != null && !description.isEmpty()) params.setDescription(description);
                    slotParams.set(i, params);
                }
            }
            return new Bundle(id, caption, items.length(), slotParams, slotGeos);
        } catch (Exception e) {
            Log.d(Config.LOGTAG, "unable to decode encrypted attachment bundle", e);
            return null;
        }
    }
}
